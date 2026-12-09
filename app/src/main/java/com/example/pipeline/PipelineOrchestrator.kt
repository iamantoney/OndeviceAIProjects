package com.example.pipeline

import com.example.data.AppSettings
import com.example.data.AsrMode
import com.example.data.ChatMessage
import com.example.data.ClusterPeer
import com.example.data.CustomReplyResult
import com.example.data.LanguageOption
import com.example.data.ModelSlot
import com.example.data.NodeRole
import com.example.data.PromptTemplates
import com.example.data.RepliesResult
import com.example.data.ResponseParser
import com.example.data.StageExecutionTarget
import com.example.data.TranscriptResult
import com.example.data.TranslationResult
import com.example.engine.LiteRtEngineManager
import com.example.engine.SherpaOnnxAsrManager
import com.example.mesh.MeshLanClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Coordinates the LangChat local + Wi-Fi LAN inference pipeline:
 * - Per-stage Coordinator routing (AUTO | THIS PHONE / LOCAL_ONLY | LAN_ONLY) for 01 ASR, 02 TRN, 03 RPL.
 * - Hybrid parallel execution: whenever 02 TRN and 03 RPL resolve to DIFFERENT physical devices
 *   (e.g., Coordinator local + 1 LAN worker, or 2 separate LAN workers), both run concurrently with SSE streaming.
 * - Custom English Reply romanizer (`runCustomEnglishReply`) streaming EN -> target Romanized + Native.
 * - Multi-device Context Advisor (`runContextRecommendedReplies`) sending the last N saved chat turns
 *   to any chosen LAN worker phone (or local Coordinator) to recommend context-aware spoken responses.
 */
class PipelineOrchestrator(
    private val engineManager: LiteRtEngineManager,
    private val sherpaAsrManager: SherpaOnnxAsrManager,
    private val lanClient: MeshLanClient
) {

    fun canRunStagesInParallel(settings: AppSettings, peers: List<ClusterPeer>): Boolean =
        Companion.canRunStagesInParallel(settings, peers)

    fun canRunStagesInParallel(peers: List<ClusterPeer>): Boolean =
        Companion.canRunStagesInParallel(AppSettings(), peers)

    companion object {
        fun resolvePeerForStage(
            slot: ModelSlot,
            settings: AppSettings,
            peers: List<ClusterPeer>
        ): ClusterPeer? {
            val target = settings.stageTarget(slot)
            if (target == StageExecutionTarget.LOCAL_ONLY) return null
            val role = when (slot) {
                ModelSlot.TRANSCRIBE -> NodeRole.WORKER_TRANSCRIBE
                ModelSlot.TRANSLATE -> NodeRole.WORKER_TRANSLATE
                ModelSlot.REPLY -> NodeRole.WORKER_REPLY
            }
            return peers.firstOrNull { it.role == role && it.isHealthy }
        }

        fun canRunStagesInParallel(peers: List<ClusterPeer>): Boolean =
            canRunStagesInParallel(AppSettings(), peers)

        fun canRunStagesInParallel(settings: AppSettings, peers: List<ClusterPeer>): Boolean {
            val trnTarget = when (settings.translateTarget) {
                StageExecutionTarget.LOCAL_ONLY -> "LOCAL"
                StageExecutionTarget.LAN_ONLY ->
                    resolvePeerForStage(ModelSlot.TRANSLATE, settings, peers)?.endpoint ?: return false
                StageExecutionTarget.AUTO ->
                    resolvePeerForStage(ModelSlot.TRANSLATE, settings, peers)?.endpoint ?: "LOCAL"
            }
            val rplTarget = when (settings.replyTarget) {
                StageExecutionTarget.LOCAL_ONLY -> "LOCAL"
                StageExecutionTarget.LAN_ONLY ->
                    resolvePeerForStage(ModelSlot.REPLY, settings, peers)?.endpoint ?: return false
                StageExecutionTarget.AUTO ->
                    resolvePeerForStage(ModelSlot.REPLY, settings, peers)?.endpoint ?: "LOCAL"
            }
            return trnTarget != rplTarget
        }
    }

    suspend fun runFromAudioWav(
        wavBytes: ByteArray,
        settings: AppSettings,
        peers: List<ClusterPeer>,
        recentHistory: List<ChatMessage> = emptyList(),
        onTranscriptReady: (TranscriptResult) -> Unit,
        onExecutionMode: (isParallel: Boolean) -> Unit,
        onTranslationChunk: (String) -> Unit,
        onTranslationReady: (TranslationResult) -> Unit,
        onRepliesChunk: (String) -> Unit,
        onRepliesReady: (RepliesResult) -> Unit
    ) {
        val langOption = LanguageOption.findByCode(settings.selectedLanguageCode)
        val prompt = settings.promptConfig.transcribeAudioPrompt.ifBlank {
            PromptTemplates.defaultsFor(settings.promptConfig.outputFormatMode).transcribeAudioPrompt
        }

        val asrTarget = settings.asrTarget
        val remoteTranscribePeer = resolvePeerForStage(ModelSlot.TRANSCRIBE, settings, peers)

        val transcript = when {
            asrTarget == StageExecutionTarget.LOCAL_ONLY -> {
                runLocalAudioStage(wavBytes, prompt, settings, langOption)
            }
            asrTarget == StageExecutionTarget.LAN_ONLY -> {
                val peer = remoteTranscribePeer ?: throw IllegalStateException(
                    "01 ASR is pinned to LAN Worker, but no healthy Transcribe worker is connected. Switch 01 ASR to Auto or This Phone in Mesh."
                )
                executeRemoteAudioStage(peer, wavBytes, prompt, settings, langOption)
            }
            remoteTranscribePeer != null -> {
                runCatching {
                    executeRemoteAudioStage(remoteTranscribePeer, wavBytes, prompt, settings, langOption)
                }.getOrElse { lanError ->
                    runLocalAudioFallbackOrThrow(wavBytes, prompt, settings, langOption, lanError)
                }
            }
            else -> {
                runLocalAudioStage(wavBytes, prompt, settings, langOption)
            }
        }

        if (transcript.nativeText.isBlank()) {
            throw IllegalStateException("No speech detected in the recorded audio. Try speaking closer to the mic.")
        }

        onTranscriptReady(transcript)
        runStagesTwoAndThree(
            transcript = transcript,
            settings = settings,
            peers = peers,
            recentHistory = recentHistory,
            onExecutionMode = onExecutionMode,
            onTranslationChunk = onTranslationChunk,
            onTranslationReady = onTranslationReady,
            onRepliesChunk = onRepliesChunk,
            onRepliesReady = onRepliesReady
        )
    }

    suspend fun runFromTranscript(
        transcript: TranscriptResult,
        settings: AppSettings,
        peers: List<ClusterPeer>,
        recentHistory: List<ChatMessage> = emptyList(),
        onExecutionMode: (isParallel: Boolean) -> Unit,
        onTranslationChunk: (String) -> Unit,
        onTranslationReady: (TranslationResult) -> Unit,
        onRepliesChunk: (String) -> Unit,
        onRepliesReady: (RepliesResult) -> Unit
    ) {
        runStagesTwoAndThree(
            transcript = transcript,
            settings = settings,
            peers = peers,
            recentHistory = recentHistory,
            onExecutionMode = onExecutionMode,
            onTranslationChunk = onTranslationChunk,
            onTranslationReady = onTranslationReady,
            onRepliesChunk = onRepliesChunk,
            onRepliesReady = onRepliesReady
        )
    }

    /**
     * Translates & phonetically romanizes a user's custom English reply into the target language.
     * Respects Stage 2 (02 TRN) routing (AUTO / LOCAL_ONLY / LAN_ONLY) and falls back to local
     * Stage 3 (03 RPL) model if Stage 2 is unassigned locally.
     */
    suspend fun runCustomEnglishReply(
        englishInput: String,
        targetLanguage: LanguageOption,
        recentHistory: List<ChatMessage>,
        settings: AppSettings,
        peers: List<ClusterPeer>,
        onTokenChunk: (String) -> Unit
    ): CustomReplyResult {
        val cleanEnglish = englishInput.trim()
        if (cleanEnglish.isBlank()) {
            throw IllegalArgumentException("Enter or dictate your reply in English first.")
        }
        val mode = settings.promptConfig.outputFormatMode
        val historyBlock = if (recentHistory.isNotEmpty()) {
            PromptTemplates.formatChatHistory(recentHistory.takeLast(4))
        } else ""

        val prompt = PromptTemplates.renderCustomReplyPrompt(
            template = settings.promptConfig.customReplyPrompt,
            targetLanguage = targetLanguage.displayName,
            userEnglishReply = cleanEnglish,
            chatHistoryBlock = historyBlock,
            mode = mode
        )
        val systemInstruction = "You translate English replies into natural spoken ${targetLanguage.displayName} with easy-to-pronounce English phonetic romanization."

        val (raw, nodeLabel, latencyMs) = executeTextStage(
            slot = ModelSlot.TRANSLATE,
            fallbackLocalSlot = ModelSlot.REPLY,
            workerRole = NodeRole.WORKER_TRANSLATE,
            endpointPath = "/translate",
            prompt = prompt,
            systemInstruction = systemInstruction,
            temperature = 0.25,
            maxOutputTokens = settings.translateMaxTokens,
            settings = settings,
            peers = peers,
            onTokenChunk = onTokenChunk
        )

        return ResponseParser.parseCustomReplyOutput(
            rawResponse = raw,
            englishInput = cleanEnglish,
            targetLanguage = targetLanguage.displayName,
            languageTag = targetLanguage.code,
            executedBy = nodeLabel,
            latencyMs = latencyMs,
            mode = mode
        )
    }

    /**
     * Sends the last N saved chat turns to a specific remote LAN Worker device (or runs locally on
     * Coordinator if targetPeer == null) to recommend 3 context-aware spoken responses.
     */
    suspend fun runContextRecommendedReplies(
        history: List<ChatMessage>,
        targetLanguage: LanguageOption,
        targetPeer: ClusterPeer?,
        settings: AppSettings,
        onTokenChunk: (String) -> Unit
    ): RepliesResult {
        if (history.isEmpty()) {
            throw IllegalStateException("No saved chat history yet. Record or save at least one turn first.")
        }

        val mode = settings.promptConfig.outputFormatMode
        val historyBlock = PromptTemplates.formatChatHistory(history)
        val prompt = PromptTemplates.renderContextRecommendPrompt(
            template = settings.promptConfig.contextRecommendPrompt,
            targetLanguage = targetLanguage.displayName,
            chatHistoryBlock = historyBlock,
            mode = mode
        )
        val systemInstruction = "You recommend 3 concise, context-aware spoken next replies based on the recent conversation history."

        val (raw, nodeLabel, latencyMs) = if (targetPeer != null) {
            val res = lanClient.remoteContextReply(
                peer = targetPeer,
                history = history,
                targetLanguage = targetLanguage.displayName,
                prompt = prompt,
                systemInstruction = systemInstruction,
                temperature = 0.55,
                maxOutputTokens = settings.repliesMaxTokens,
                disableThinking = settings.disableThinkingMode,
                enableStreaming = settings.enableLanStreaming,
                onTokenChunk = { chunk -> onTokenChunk(chunk) }
            )
            Triple(res.rawOutput, "LAN · ${res.deviceName}", res.latencyMs)
        } else {
            val chosenSlot = listOf(ModelSlot.REPLY, ModelSlot.TRANSLATE)
                .firstOrNull { settings.effectiveModelPath(it).isNotBlank() }
                ?: throw IllegalStateException(
                    "No local .litertlm model is assigned on this Coordinator phone. Download or load a model in Models, or select a Wi-Fi Worker peer."
                )
            val localPath = settings.effectiveModelPath(chosenSlot)
            val start = System.currentTimeMillis()
            val out = engineManager.generateTextStreaming(
                slot = chosenSlot,
                modelPath = localPath,
                preferredBackend = settings.hardwareBackend,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = 0.55,
                maxOutputTokens = settings.repliesMaxTokens,
                disableThinking = settings.disableThinkingMode,
                onTokenChunk = { chunk -> onTokenChunk(chunk) }
            )
            Triple(out, "LOCAL · ${settings.hardwareBackend.label}", System.currentTimeMillis() - start)
        }

        return ResponseParser.parseRepliesOutput(
            rawResponse = raw,
            executedBy = nodeLabel,
            latencyMs = latencyMs,
            mode = mode
        )
    }

    private suspend fun executeRemoteAudioStage(
        peer: ClusterPeer,
        wavBytes: ByteArray,
        prompt: String,
        settings: AppSettings,
        langOption: LanguageOption
    ): TranscriptResult {
        val res = lanClient.remoteTranscribe(
            peer = peer,
            wavBytes = wavBytes,
            prompt = prompt,
            languageCode = settings.selectedLanguageCode,
            disableThinking = settings.disableThinkingMode
        )
        return if (res.asrEngine.startsWith("SHERPA", ignoreCase = true)) {
            val detectedLangOption = if (res.detectedLanguage.isNotBlank()) {
                LanguageOption.findByCode(res.detectedLanguage)
            } else {
                langOption
            }
            val langDisplay = if (res.detectedLanguage.isNotBlank() && detectedLangOption.code == "auto") {
                res.detectedLanguage.uppercase()
            } else {
                detectedLangOption.displayName
            }
            val tag = if (detectedLangOption.code != "auto") {
                detectedLangOption.code
            } else {
                LanguageOption.guessBcp47FromLanguageName(langDisplay)
            }
            TranscriptResult(
                detectedLanguage = langDisplay,
                languageTag = tag,
                nativeText = res.rawOutput.trim(),
                rawOutput = res.rawOutput.trim(),
                executedBy = "LAN · ${res.deviceName} · ${res.asrEngine.removePrefix("SHERPA_")}",
                latencyMs = res.latencyMs
            )
        } else {
            ResponseParser.parseTranscriptOutput(
                rawResponse = res.rawOutput,
                fallbackLanguage = langOption.displayName,
                fallbackLanguageTag = langOption.code,
                executedBy = "LAN · ${res.deviceName}",
                latencyMs = res.latencyMs,
                mode = settings.promptConfig.outputFormatMode
            )
        }
    }

    private suspend fun runLocalAudioFallbackOrThrow(
        wavBytes: ByteArray,
        prompt: String,
        settings: AppSettings,
        langOption: LanguageOption,
        lanError: Throwable
    ): TranscriptResult {
        return when {
            settings.asrMode == AsrMode.SHERPA_ONNX && settings.isSherpaAssigned ->
                runLocalSherpaTranscribe(wavBytes, settings, langOption)
            settings.transcribeModel.isAssigned ->
                runLocalLiteRtAudioTranscribe(wavBytes, settings.transcribeModel.filePath, prompt, settings, langOption)
            settings.isSherpaAssigned ->
                runLocalSherpaTranscribe(wavBytes, settings, langOption)
            else -> throw lanError
        }
    }

    private suspend fun runLocalAudioStage(
        wavBytes: ByteArray,
        prompt: String,
        settings: AppSettings,
        langOption: LanguageOption
    ): TranscriptResult {
        return if (settings.asrMode == AsrMode.SHERPA_ONNX) {
            if (!settings.isSherpaAssigned) {
                throw IllegalStateException(
                    "Stage 1 Sherpa-ONNX needs a Whisper, Moonshine, or SenseVoice model on this phone. Open Models → Curated Catalog to download one in one tap, or route 01 ASR to Auto/LAN."
                )
            }
            runLocalSherpaTranscribe(wavBytes, settings, langOption)
        } else {
            val localPath = settings.transcribeModel.filePath
            if (localPath.isBlank()) {
                throw IllegalStateException(
                    "Stage 1 LiteRT Audio needs a multimodal .litertlm model on this phone, or switch Stage 1 to Sherpa ONNX / Android Speech."
                )
            }
            runLocalLiteRtAudioTranscribe(wavBytes, localPath, prompt, settings, langOption)
        }
    }

    private suspend fun runLocalSherpaTranscribe(
        wavBytes: ByteArray,
        settings: AppSettings,
        langOption: LanguageOption
    ): TranscriptResult {
        val output = sherpaAsrManager.transcribeWav(
            modelDir = settings.sherpaModelDir,
            preferredType = settings.sherpaModelType,
            languageCode = settings.selectedLanguageCode,
            wavBytes = wavBytes
        )
        val detectedOption = if (output.detectedLanguageCode.isNotBlank()) {
            LanguageOption.findByCode(output.detectedLanguageCode)
        } else {
            langOption
        }
        val detectedDisplay = if (output.detectedLanguageCode.isNotBlank() && detectedOption.code == "auto") {
            output.detectedLanguageCode.uppercase()
        } else {
            detectedOption.displayName
        }
        val tag = if (detectedOption.code != "auto") {
            detectedOption.code
        } else {
            LanguageOption.guessBcp47FromLanguageName(detectedDisplay)
        }

        return TranscriptResult(
            detectedLanguage = detectedDisplay,
            languageTag = tag,
            nativeText = output.text,
            rawOutput = output.text,
            executedBy = "LOCAL · ${output.modelType.label.uppercase()}",
            latencyMs = output.latencyMs
        )
    }

    private suspend fun runLocalLiteRtAudioTranscribe(
        wavBytes: ByteArray,
        modelPath: String,
        prompt: String,
        settings: AppSettings,
        langOption: LanguageOption
    ): TranscriptResult {
        val start = System.currentTimeMillis()
        val raw = engineManager.transcribeAudioWav(
            modelPath = modelPath,
            preferredBackend = settings.hardwareBackend,
            wavBytes = wavBytes,
            prompt = prompt,
            disableThinking = settings.disableThinkingMode
        )
        return ResponseParser.parseTranscriptOutput(
            rawResponse = raw,
            fallbackLanguage = langOption.displayName,
            fallbackLanguageTag = langOption.code,
            executedBy = "LOCAL · LITERT",
            latencyMs = System.currentTimeMillis() - start,
            mode = settings.promptConfig.outputFormatMode
        )
    }

    private suspend fun runStagesTwoAndThree(
        transcript: TranscriptResult,
        settings: AppSettings,
        peers: List<ClusterPeer>,
        recentHistory: List<ChatMessage>,
        onExecutionMode: (isParallel: Boolean) -> Unit,
        onTranslationChunk: (String) -> Unit,
        onTranslationReady: (TranslationResult) -> Unit,
        onRepliesChunk: (String) -> Unit,
        onRepliesReady: (RepliesResult) -> Unit
    ) {
        val isParallel = canRunStagesInParallel(settings, peers)
        onExecutionMode(isParallel)

        if (isParallel) {
            coroutineScope {
                val translationJob = async {
                    executeTranslationStage(
                        transcript = transcript,
                        settings = settings,
                        peers = peers,
                        onTokenChunk = onTranslationChunk
                    ).also(onTranslationReady)
                }
                val repliesJob = async {
                    executeRepliesStage(
                        transcript = transcript,
                        translation = null,
                        recentHistory = recentHistory,
                        settings = settings,
                        peers = peers,
                        onTokenChunk = onRepliesChunk
                    ).also(onRepliesReady)
                }
                awaitAll(translationJob, repliesJob)
            }
        } else {
            val translation = executeTranslationStage(
                transcript = transcript,
                settings = settings,
                peers = peers,
                onTokenChunk = onTranslationChunk
            )
            onTranslationReady(translation)

            val replies = executeRepliesStage(
                transcript = transcript,
                translation = translation,
                recentHistory = recentHistory,
                settings = settings,
                peers = peers,
                onTokenChunk = onRepliesChunk
            )
            onRepliesReady(replies)
        }
    }

    private suspend fun executeTranslationStage(
        transcript: TranscriptResult,
        settings: AppSettings,
        peers: List<ClusterPeer>,
        onTokenChunk: (String) -> Unit
    ): TranslationResult {
        val mode = settings.promptConfig.outputFormatMode
        val translatePrompt = PromptTemplates.renderTranslatePrompt(
            template = settings.promptConfig.translatePrompt,
            detectedLanguage = transcript.detectedLanguage,
            rawTranscript = transcript.nativeText,
            mode = mode
        )
        val (translateRaw, translateNode, translateMs) = executeTextStage(
            slot = ModelSlot.TRANSLATE,
            fallbackLocalSlot = null,
            workerRole = NodeRole.WORKER_TRANSLATE,
            endpointPath = "/translate",
            prompt = translatePrompt,
            systemInstruction = "You are a fast, precise multilingual translator and phonetic romanizer.",
            temperature = 0.2,
            maxOutputTokens = settings.translateMaxTokens,
            settings = settings,
            peers = peers,
            onTokenChunk = onTokenChunk
        )
        return ResponseParser.parseTranslationOutput(
            rawResponse = translateRaw,
            transcript = transcript,
            executedBy = translateNode,
            latencyMs = translateMs,
            mode = mode
        )
    }

    private suspend fun executeRepliesStage(
        transcript: TranscriptResult,
        translation: TranslationResult?,
        recentHistory: List<ChatMessage>,
        settings: AppSettings,
        peers: List<ClusterPeer>,
        onTokenChunk: (String) -> Unit
    ): RepliesResult {
        val mode = settings.promptConfig.outputFormatMode
        val historyBlock = if (settings.includeHistoryInStage3 && recentHistory.isNotEmpty()) {
            PromptTemplates.formatChatHistory(recentHistory.takeLast(settings.contextHistoryCount))
        } else {
            ""
        }
        val repliesPrompt = PromptTemplates.renderRepliesPrompt(
            template = settings.promptConfig.repliesPrompt,
            detectedLanguage = translation?.detectedLanguage ?: transcript.detectedLanguage,
            nativeText = translation?.nativeText ?: transcript.nativeText,
            englishTranslation = translation?.englishTranslation?.ifBlank { translation.rawOutput } ?: "",
            rawTranscript = transcript.nativeText,
            chatHistoryBlock = historyBlock,
            mode = mode
        )
        val (repliesRaw, repliesNode, repliesMs) = executeTextStage(
            slot = ModelSlot.REPLY,
            fallbackLocalSlot = null,
            workerRole = NodeRole.WORKER_REPLY,
            endpointPath = "/replies",
            prompt = repliesPrompt,
            systemInstruction = "You generate 3 ultra-concise, natural spoken replies in the speaker's language.",
            temperature = 0.55,
            maxOutputTokens = settings.repliesMaxTokens,
            settings = settings,
            peers = peers,
            onTokenChunk = onTokenChunk
        )
        return ResponseParser.parseRepliesOutput(
            rawResponse = repliesRaw,
            executedBy = repliesNode,
            latencyMs = repliesMs,
            mode = mode
        )
    }

    private suspend fun executeTextStage(
        slot: ModelSlot,
        fallbackLocalSlot: ModelSlot?,
        workerRole: NodeRole,
        endpointPath: String,
        prompt: String,
        systemInstruction: String,
        temperature: Double,
        maxOutputTokens: Int,
        settings: AppSettings,
        peers: List<ClusterPeer>,
        onTokenChunk: (String) -> Unit
    ): Triple<String, String, Long> {
        val stageTarget = settings.stageTarget(slot)
        val remotePeer = resolvePeerForStage(slot, settings, peers)

        if (stageTarget == StageExecutionTarget.LAN_ONLY && remotePeer == null) {
            throw IllegalStateException(
                "${slot.stageCode} is set to LAN Worker only, but no healthy ${workerRole.label} peer is connected. Switch ${slot.stageCode} to Auto or This Phone in Mesh."
            )
        }

        if (remotePeer != null) {
            val remoteAttempt = runCatching {
                if (settings.enableLanStreaming && remotePeer.supportsStreaming) {
                    lanClient.remoteGenerateTextStreaming(
                        peer = remotePeer,
                        endpointPath = endpointPath,
                        prompt = prompt,
                        systemInstruction = systemInstruction,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens,
                        disableThinking = settings.disableThinkingMode,
                        onTokenChunk = { chunk -> onTokenChunk(chunk) }
                    )
                } else {
                    lanClient.remoteGenerateText(
                        peer = remotePeer,
                        endpointPath = endpointPath,
                        prompt = prompt,
                        systemInstruction = systemInstruction,
                        temperature = temperature,
                        maxOutputTokens = maxOutputTokens,
                        disableThinking = settings.disableThinkingMode
                    )
                }
            }
            if (remoteAttempt.isSuccess) {
                val res = remoteAttempt.getOrThrow()
                return Triple(res.rawOutput, "LAN · ${res.deviceName}", res.latencyMs)
            }
            if (stageTarget == StageExecutionTarget.LAN_ONLY) {
                throw remoteAttempt.exceptionOrNull()
                    ?: IllegalStateException("LAN worker ${remotePeer.deviceName} failed for ${slot.stageCode}.")
            }
            val localFallbackPath = resolveLocalPath(slot, fallbackLocalSlot, settings).second
            if (localFallbackPath.isBlank()) {
                throw remoteAttempt.exceptionOrNull()
                    ?: IllegalStateException("LAN worker ${remotePeer.deviceName} failed and no local model is assigned.")
            }
        }

        val (effectiveSlot, localPath) = resolveLocalPath(slot, fallbackLocalSlot, settings)
        if (localPath.isBlank()) {
            throw IllegalStateException(
                "No local .litertlm model loaded on this Coordinator phone for ${slot.title}. Open Models → Curated Catalog to download a fast model, or switch ${slot.stageCode} to Auto/LAN."
            )
        }

        val start = System.currentTimeMillis()
        val raw = engineManager.generateTextStreaming(
            slot = effectiveSlot,
            modelPath = localPath,
            preferredBackend = settings.hardwareBackend,
            systemInstruction = systemInstruction,
            prompt = prompt,
            temperature = temperature,
            maxOutputTokens = maxOutputTokens,
            disableThinking = settings.disableThinkingMode,
            onTokenChunk = { chunk -> onTokenChunk(chunk) }
        )
        return Triple(raw, "LOCAL · ${settings.hardwareBackend.label}", System.currentTimeMillis() - start)
    }

    private fun resolveLocalPath(
        primarySlot: ModelSlot,
        fallbackSlot: ModelSlot?,
        settings: AppSettings
    ): Pair<ModelSlot, String> {
        val primaryPath = settings.effectiveModelPath(primarySlot)
        if (primaryPath.isNotBlank()) return primarySlot to primaryPath
        if (fallbackSlot != null) {
            val fallbackPath = settings.effectiveModelPath(fallbackSlot)
            if (fallbackPath.isNotBlank()) return fallbackSlot to fallbackPath
        }
        return primarySlot to ""
    }
}
