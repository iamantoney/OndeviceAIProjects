package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LangChatApplication
import com.example.data.AsrMode
import com.example.data.CatalogEngineKind
import com.example.data.CatalogModel
import com.example.data.ChatSpeaker
import com.example.data.ClusterPeer
import com.example.data.DownloadState
import com.example.data.EngineLoadState
import com.example.data.HardwareBackend
import com.example.data.LanguageOption
import com.example.data.ModelSlot
import com.example.data.NodeRole
import com.example.data.OutputFormatMode
import com.example.data.PipelinePhase
import com.example.data.PromptTemplates
import com.example.data.ReplyOption
import com.example.data.StageExecutionTarget
import com.example.data.TranscriptResult
import com.example.data.TranslationResult
import com.example.mesh.MeshWorkerService
import com.example.mesh.WorkerRuntimeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LangChatApplication
    private val settingsRepo = app.settingsRepository
    private val chatHistoryRepo = app.chatHistoryRepository
    private val engineManager = app.engineManager
    private val sherpaAsrManager = app.sherpaAsrManager
    private val modelFileManager = app.modelFileManager
    private val clusterManager = app.clusterManager
    private val speechController = app.speechController
    private val ttsSpeaker = app.ttsSpeaker
    private val orchestrator = app.pipelineOrchestrator

    private val _pipeline = MutableStateFlow(PipelineUiState())
    private val _customReply = MutableStateFlow(CustomReplyUiState())
    private val _contextRecommend = MutableStateFlow(ContextRecommendationUiState())
    private val _bannerMessage = MutableStateFlow<String?>(null)
    private val _manualPeerHealth = MutableStateFlow<Map<String, ClusterPeer>>(emptyMap())
    private val _localIp = MutableStateFlow(clusterManager.getLocalWifiIpAddress())

    private var pipelineJob: Job? = null
    private var customReplyJob: Job? = null
    private var contextRecommendJob: Job? = null

    private data class AudioBundle(
        val isListening: Boolean,
        val amplitude: Float,
        val partial: String,
        val speakingIdx: Int?
    )

    private data class EngineBundle(
        val litertStates: Map<ModelSlot, EngineLoadState>,
        val sherpaState: EngineLoadState,
        val downloads: Map<ModelSlot, DownloadState>
    )

    private data class ClusterBundle(
        val discovered: List<ClusterPeer>,
        val manualHealth: Map<String, ClusterPeer>,
        val isDiscovering: Boolean,
        val discoveryStatus: String,
        val workerState: WorkerRuntimeState,
        val localIp: String
    )

    private data class ConversationBundle(
        val customReply: CustomReplyUiState,
        val history: List<com.example.data.ChatMessage>,
        val contextRec: ContextRecommendationUiState
    )

    private val audioBundleFlow = combine(
        speechController.isListening,
        speechController.amplitude,
        speechController.partialText,
        ttsSpeaker.speakingReplyIndex
    ) { listening, amp, partial, speaking ->
        AudioBundle(listening, amp, partial, speaking)
    }

    private val engineBundleFlow = combine(
        engineManager.slotStates,
        sherpaAsrManager.loadState,
        modelFileManager.downloads
    ) { litert, sherpa, downloads ->
        EngineBundle(litert, sherpa, downloads)
    }

    private val clusterBundleFlow = combine(
        clusterManager.discoveredPeers,
        _manualPeerHealth,
        clusterManager.isDiscovering,
        clusterManager.discoveryStatus,
        MeshWorkerService.runtimeState
    ) { discovered, manualHealth, discovering, status, worker ->
        ClusterBundle(discovered, manualHealth, discovering, status, worker, _localIp.value)
    }

    private val conversationBundleFlow = combine(
        _customReply,
        chatHistoryRepo.messages,
        _contextRecommend
    ) { customReply, history, contextRec ->
        ConversationBundle(customReply, history, contextRec)
    }

    private val baseFlow = combine(
        settingsRepo.settingsFlow,
        _pipeline,
        audioBundleFlow,
        engineBundleFlow,
        conversationBundleFlow
    ) { settings, pipeline, audio, engines, conv ->
        val isDictating = conv.customReply.isDictatingEnglish
        val effectiveCustomReply = if (isDictating) {
            conv.customReply.copy(dictationPartial = audio.partial)
        } else {
            conv.customReply.copy(dictationPartial = "")
        }

        MainUiState(
            settings = settings,
            pipeline = pipeline,
            customReply = effectiveCustomReply,
            chatHistory = conv.history,
            contextRecommend = conv.contextRec,
            isListening = audio.isListening && !isDictating,
            amplitude = audio.amplitude,
            partialTranscript = if (isDictating) "" else audio.partial,
            speakingReplyIndex = audio.speakingIdx,
            engineStates = engines.litertStates,
            sherpaLoadState = engines.sherpaState,
            downloads = engines.downloads
        )
    }

    val uiState: StateFlow<MainUiState> = combine(
        baseFlow,
        clusterBundleFlow,
        _bannerMessage
    ) { base, cluster, banner ->
        val mergedManual = base.settings.manualPeers.map { peer ->
            cluster.manualHealth[peer.id] ?: peer
        }
        val mergedPeers = (cluster.discovered + mergedManual)
            .distinctBy { "${it.host}:${it.port}:${it.role.wireValue}" }

        base.copy(
            peers = mergedPeers,
            isDiscovering = cluster.isDiscovering,
            discoveryStatus = cluster.discoveryStatus,
            workerState = cluster.workerState,
            localWifiIp = cluster.localIp,
            bannerMessage = banner
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(localWifiIp = clusterManager.getLocalWifiIpAddress())
    )

    // --- Interpret / Speech / Pipeline Actions ---

    fun onToggleListen() {
        val state = uiState.value
        if (state.isListening) {
            stopListeningAndRun()
            return
        }

        // Arbitrate microphone cleanly if English reply dictation was active
        if (state.customReply.isDictatingEnglish) {
            speechController.cancelAll()
            _customReply.update { it.copy(isDictatingEnglish = false, dictationPartial = "") }
        }

        ttsSpeaker.stop()
        pipelineJob?.cancel()
        _pipeline.value = PipelineUiState(phase = PipelinePhase.LISTENING)

        when (state.settings.asrMode) {
            AsrMode.SPEECH_RECOGNIZER -> {
                val startMs = System.currentTimeMillis()
                val langCode = state.settings.selectedLanguageCode
                val langOption = LanguageOption.findByCode(langCode)
                speechController.startSpeechRecognizer(
                    languageCode = langCode,
                    onResult = { text, tag ->
                        val elapsed = System.currentTimeMillis() - startMs
                        val transcript = TranscriptResult(
                            detectedLanguage = langOption.displayName,
                            languageTag = tag,
                            nativeText = text,
                            rawOutput = text,
                            executedBy = "LOCAL · MIC",
                            latencyMs = elapsed
                        )
                        _pipeline.value = PipelineUiState(
                            phase = PipelinePhase.TRANSLATING,
                            transcript = transcript
                        )
                        runPipelineFromTranscript(transcript)
                    },
                    onError = { err ->
                        _pipeline.update {
                            it.copy(phase = PipelinePhase.ERROR, error = err)
                        }
                    }
                )
            }

            AsrMode.SHERPA_ONNX -> {
                speechController.startWavRecording(
                    statusHint = "Recording 16kHz PCM for Sherpa-ONNX..."
                ) { err ->
                    _pipeline.update {
                        it.copy(phase = PipelinePhase.ERROR, error = err)
                    }
                }
            }

            AsrMode.LITERT_AUDIO -> {
                speechController.startWavRecording(
                    statusHint = "Recording 16kHz WAV for LiteRT Audio..."
                ) { err ->
                    _pipeline.update {
                        it.copy(phase = PipelinePhase.ERROR, error = err)
                    }
                }
            }
        }
    }

    private fun stopListeningAndRun() {
        val state = uiState.value
        when (state.settings.asrMode) {
            AsrMode.SPEECH_RECOGNIZER -> {
                speechController.stopSpeechRecognizer()
            }

            AsrMode.SHERPA_ONNX, AsrMode.LITERT_AUDIO -> {
                val wavBytes = speechController.stopWavRecordingAndBuildWav()
                if (wavBytes.size <= 44) {
                    _pipeline.value = PipelineUiState(
                        phase = PipelinePhase.ERROR,
                        error = "No audio recorded. Tap Listen and speak before tapping Stop."
                    )
                    return
                }
                _pipeline.value = PipelineUiState(phase = PipelinePhase.TRANSCRIBING)
                runPipelineFromWav(wavBytes)
            }
        }
    }

    private fun runPipelineFromWav(wavBytes: ByteArray) {
        pipelineJob?.cancel()
        val snapshotSettings = uiState.value.settings
        val snapshotPeers = uiState.value.peers
        val snapshotHistory = chatHistoryRepo.getLastN(snapshotSettings.contextHistoryCount)

        pipelineJob = viewModelScope.launch {
            try {
                orchestrator.runFromAudioWav(
                    wavBytes = wavBytes,
                    settings = snapshotSettings,
                    peers = snapshotPeers,
                    recentHistory = snapshotHistory,
                    onTranscriptReady = { transcript ->
                        _pipeline.update {
                            it.copy(transcript = transcript, error = null)
                        }
                    },
                    onExecutionMode = { isParallel ->
                        _pipeline.update {
                            it.copy(
                                phase = if (isParallel) PipelinePhase.PARALLEL_PROCESSING else PipelinePhase.TRANSLATING,
                                isParallelRun = isParallel,
                                isStage2Running = true,
                                isStage3Running = isParallel,
                                streamingTranslationText = "",
                                streamingRepliesText = ""
                            )
                        }
                    },
                    onTranslationChunk = { chunk ->
                        _pipeline.update {
                            it.copy(streamingTranslationText = it.streamingTranslationText + chunk)
                        }
                    },
                    onTranslationReady = { translation ->
                        handleTranslationComplete(translation, snapshotSettings.saveChatHistory)
                    },
                    onRepliesChunk = { chunk ->
                        _pipeline.update {
                            it.copy(streamingRepliesText = it.streamingRepliesText + chunk)
                        }
                    },
                    onRepliesReady = { replies ->
                        _pipeline.update { current ->
                            val allDone = current.translation != null
                            current.copy(
                                phase = if (allDone) PipelinePhase.COMPLETE else PipelinePhase.PARALLEL_PROCESSING,
                                isStage3Running = false,
                                replies = replies,
                                error = null
                            )
                        }
                    }
                )
                finalizePipelinePhase()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _pipeline.update {
                    it.copy(
                        phase = PipelinePhase.ERROR,
                        isStage2Running = false,
                        isStage3Running = false,
                        error = e.message ?: "Pipeline execution failed."
                    )
                }
            }
        }
    }

    private fun runPipelineFromTranscript(transcript: TranscriptResult) {
        pipelineJob?.cancel()
        val snapshotSettings = uiState.value.settings
        val snapshotPeers = uiState.value.peers
        val snapshotHistory = chatHistoryRepo.getLastN(snapshotSettings.contextHistoryCount)

        pipelineJob = viewModelScope.launch {
            try {
                orchestrator.runFromTranscript(
                    transcript = transcript,
                    settings = snapshotSettings,
                    peers = snapshotPeers,
                    recentHistory = snapshotHistory,
                    onExecutionMode = { isParallel ->
                        _pipeline.update {
                            it.copy(
                                phase = if (isParallel) PipelinePhase.PARALLEL_PROCESSING else PipelinePhase.TRANSLATING,
                                isParallelRun = isParallel,
                                isStage2Running = true,
                                isStage3Running = isParallel,
                                streamingTranslationText = "",
                                streamingRepliesText = ""
                            )
                        }
                    },
                    onTranslationChunk = { chunk ->
                        _pipeline.update {
                            it.copy(streamingTranslationText = it.streamingTranslationText + chunk)
                        }
                    },
                    onTranslationReady = { translation ->
                        handleTranslationComplete(translation, snapshotSettings.saveChatHistory)
                    },
                    onRepliesChunk = { chunk ->
                        _pipeline.update {
                            it.copy(streamingRepliesText = it.streamingRepliesText + chunk)
                        }
                    },
                    onRepliesReady = { replies ->
                        _pipeline.update { current ->
                            val allDone = current.translation != null
                            current.copy(
                                phase = if (allDone) PipelinePhase.COMPLETE else PipelinePhase.PARALLEL_PROCESSING,
                                isStage3Running = false,
                                replies = replies,
                                error = null
                            )
                        }
                    }
                )
                finalizePipelinePhase()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _pipeline.update {
                    it.copy(
                        phase = PipelinePhase.ERROR,
                        isStage2Running = false,
                        isStage3Running = false,
                        error = e.message ?: "LLM inference failed."
                    )
                }
            }
        }
    }

    private fun handleTranslationComplete(translation: TranslationResult, autoSave: Boolean) {
        _pipeline.update { current ->
            val stage3Active = current.isParallelRun && current.replies == null
            val nextPhase = when {
                current.replies != null -> PipelinePhase.COMPLETE
                current.isParallelRun -> PipelinePhase.PARALLEL_PROCESSING
                else -> PipelinePhase.GENERATING_REPLIES
            }
            current.copy(
                phase = nextPhase,
                isStage2Running = false,
                isStage3Running = if (current.isParallelRun) stage3Active else true,
                translation = translation,
                savedToHistory = autoSave,
                error = null
            )
        }
        if (autoSave) {
            viewModelScope.launch {
                chatHistoryRepo.appendMessage(
                    speaker = ChatSpeaker.SPEAKER,
                    languageName = translation.detectedLanguage,
                    languageTag = translation.languageTag,
                    nativeText = translation.nativeText,
                    romanizedText = translation.romanizedText,
                    englishText = translation.englishTranslation
                )
            }
        }
    }

    private fun finalizePipelinePhase() {
        _pipeline.update { current ->
            if (current.phase != PipelinePhase.ERROR) {
                current.copy(
                    phase = PipelinePhase.COMPLETE,
                    isStage2Running = false,
                    isStage3Running = false
                )
            } else current
        }
    }

    fun cancelPipeline() {
        speechController.cancelAll()
        engineManager.cancelActiveInference()
        pipelineJob?.cancel()
        pipelineJob = null
        ttsSpeaker.stop()
        _pipeline.update { current ->
            current.copy(
                phase = if (current.transcript != null) PipelinePhase.COMPLETE else PipelinePhase.IDLE,
                isStage2Running = false,
                isStage3Running = false,
                error = null
            )
        }
    }

    fun clearSession() {
        cancelPipeline()
        cancelCustomReply()
        cancelContextRecommendation()
        _pipeline.value = PipelineUiState()
        _customReply.update {
            it.copy(
                result = null,
                streamingText = "",
                savedToHistory = false,
                error = null
            )
        }
        _contextRecommend.update {
            it.copy(
                result = null,
                streamingText = "",
                error = null
            )
        }
    }

    fun toggleSpeakReply(index: Int, text: String, languageTag: String) {
        ttsSpeaker.toggleSpeak(index, text, languageTag)
    }

    // --- Custom English Reply Composer & Dictation ---

    fun updateCustomReplyInput(text: String) {
        _customReply.update { it.copy(englishInput = text, error = null) }
    }

    fun setCustomReplyTargetLanguage(code: String) {
        _customReply.update { it.copy(targetLanguageOverrideCode = code, error = null) }
    }

    fun onToggleEnglishDictation() {
        val state = uiState.value
        if (state.customReply.isDictatingEnglish) {
            speechController.stopSpeechRecognizer()
            _customReply.update { it.copy(isDictatingEnglish = false, dictationPartial = "") }
            return
        }

        // Arbitrate microphone if main pipeline was listening
        if (state.isListening) {
            speechController.cancelAll()
            _pipeline.update {
                if (it.phase == PipelinePhase.LISTENING) it.copy(phase = PipelinePhase.IDLE) else it
            }
        }
        ttsSpeaker.stop()
        _customReply.update { it.copy(isDictatingEnglish = true, dictationPartial = "", error = null) }

        speechController.startSpeechRecognizer(
            languageCode = "en-US",
            onResult = { recognizedText, _ ->
                _customReply.update { current ->
                    val merged = if (current.englishInput.isBlank()) {
                        recognizedText
                    } else {
                        "${current.englishInput.trimEnd()} $recognizedText"
                    }
                    current.copy(
                        englishInput = merged,
                        isDictatingEnglish = false,
                        dictationPartial = "",
                        error = null
                    )
                }
            },
            onError = { err ->
                _customReply.update {
                    it.copy(isDictatingEnglish = false, dictationPartial = "", error = err)
                }
            }
        )
    }

    fun generateCustomEnglishReply() {
        val state = uiState.value
        val englishText = state.customReply.englishInput.trim()
        if (englishText.isBlank()) {
            _customReply.update { it.copy(error = "Type or dictate your reply in English first.") }
            return
        }

        val targetLang = state.resolvedReplyTargetLanguage
        if (targetLang.code.equals("auto", ignoreCase = true)) {
            _customReply.update {
                it.copy(error = "Select a target language above (e.g., Hindi, Swedish, Japanese) so LangChat knows which language to romanize into.")
            }
            return
        }

        if (state.customReply.isDictatingEnglish) {
            speechController.stopSpeechRecognizer()
        }

        customReplyJob?.cancel()
        val snapshotSettings = state.settings
        val snapshotPeers = state.peers
        val snapshotHistory = chatHistoryRepo.getLastN(snapshotSettings.contextHistoryCount)

        _customReply.update {
            it.copy(
                isDictatingEnglish = false,
                dictationPartial = "",
                isGenerating = true,
                streamingText = "",
                result = null,
                savedToHistory = false,
                error = null
            )
        }

        customReplyJob = viewModelScope.launch {
            try {
                val result = orchestrator.runCustomEnglishReply(
                    englishInput = englishText,
                    targetLanguage = targetLang,
                    recentHistory = snapshotHistory,
                    settings = snapshotSettings,
                    peers = snapshotPeers,
                    onTokenChunk = { chunk ->
                        _customReply.update { it.copy(streamingText = it.streamingText + chunk) }
                    }
                )
                val autoSave = snapshotSettings.saveChatHistory
                _customReply.update {
                    it.copy(
                        isGenerating = false,
                        result = result,
                        savedToHistory = autoSave,
                        error = null
                    )
                }
                if (autoSave) {
                    chatHistoryRepo.appendMessage(
                        speaker = ChatSpeaker.YOU,
                        languageName = result.targetLanguage,
                        languageTag = result.languageTag,
                        nativeText = result.nativeText,
                        romanizedText = result.romanizedText,
                        englishText = result.englishInput
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _customReply.update {
                    it.copy(
                        isGenerating = false,
                        error = e.message ?: "Failed to romanize your reply."
                    )
                }
            }
        }
    }

    fun cancelCustomReply() {
        customReplyJob?.cancel()
        customReplyJob = null
        engineManager.cancelActiveInference()
        _customReply.update { it.copy(isGenerating = false) }
    }

    fun clearCustomReply() {
        cancelCustomReply()
        _customReply.update {
            it.copy(
                englishInput = "",
                result = null,
                streamingText = "",
                savedToHistory = false,
                error = null
            )
        }
    }

    // --- Chat History & Multi-Device Last-N Context Recommendation ---

    fun saveCurrentSpeakerTurnToHistory() {
        val translation = uiState.value.pipeline.translation ?: return
        if (uiState.value.pipeline.savedToHistory) return
        viewModelScope.launch {
            chatHistoryRepo.appendMessage(
                speaker = ChatSpeaker.SPEAKER,
                languageName = translation.detectedLanguage,
                languageTag = translation.languageTag,
                nativeText = translation.nativeText,
                romanizedText = translation.romanizedText,
                englishText = translation.englishTranslation
            )
            _pipeline.update { it.copy(savedToHistory = true) }
            _bannerMessage.value = "Saved turn to chat history"
        }
    }

    fun saveCustomReplyToHistory() {
        val res = uiState.value.customReply.result ?: return
        if (uiState.value.customReply.savedToHistory) return
        viewModelScope.launch {
            chatHistoryRepo.appendMessage(
                speaker = ChatSpeaker.YOU,
                languageName = res.targetLanguage,
                languageTag = res.languageTag,
                nativeText = res.nativeText,
                romanizedText = res.romanizedText,
                englishText = res.englishInput
            )
            _customReply.update { it.copy(savedToHistory = true) }
            _bannerMessage.value = "Saved your reply to chat history"
        }
    }

    fun saveSuggestedReplyToHistory(reply: ReplyOption, languageName: String, languageTag: String) {
        viewModelScope.launch {
            chatHistoryRepo.appendMessage(
                speaker = ChatSpeaker.YOU,
                languageName = languageName.ifBlank { "Auto" },
                languageTag = languageTag.ifBlank { "en-US" },
                nativeText = reply.native,
                romanizedText = reply.romanized,
                englishText = reply.english
            )
            _bannerMessage.value = "Saved reply to chat history"
        }
    }

    fun deleteChatMessage(messageId: String) {
        viewModelScope.launch { chatHistoryRepo.deleteMessage(messageId) }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            chatHistoryRepo.clearHistory()
            _bannerMessage.value = "Cleared saved chat history"
        }
    }

    fun setSaveChatHistory(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSaveChatHistory(enabled) }
    }

    fun setIncludeHistoryInStage3(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setIncludeHistoryInStage3(enabled) }
    }

    fun setContextHistoryCount(count: Int) {
        viewModelScope.launch { settingsRepo.setContextHistoryCount(count) }
    }

    fun selectContextTargetDevice(deviceId: String) {
        _contextRecommend.update { it.copy(selectedDeviceId = deviceId, error = null) }
    }

    fun sendLastNChatForRecommendation(deviceIdOverride: String? = null) {
        val state = uiState.value
        val n = state.settings.contextHistoryCount
        val recentTurns = chatHistoryRepo.getLastN(n)
        if (recentTurns.isEmpty()) {
            _contextRecommend.update {
                it.copy(error = "No saved chat messages yet. Listen to a speaker or save a reply first.")
            }
            return
        }

        val chosenDeviceId = deviceIdOverride ?: state.contextRecommend.selectedDeviceId
        val healthyPeers = state.peers.filter { it.isHealthy }
        val resolvedPeer: ClusterPeer? = when (chosenDeviceId) {
            CONTEXT_DEVICE_LOCAL -> null
            CONTEXT_DEVICE_AUTO -> {
                healthyPeers.firstOrNull { it.role == NodeRole.WORKER_REPLY }
                    ?: healthyPeers.firstOrNull { it.role == NodeRole.WORKER_TRANSLATE }
                    ?: healthyPeers.firstOrNull()
            }
            else -> {
                val exact = state.peers.firstOrNull { it.id == chosenDeviceId }
                if (exact == null || !exact.isHealthy) {
                    _contextRecommend.update {
                        it.copy(
                            selectedDeviceId = chosenDeviceId,
                            error = "Selected device is offline. Ping peers in Mesh or choose another device."
                        )
                    }
                    return
                }
                exact
            }
        }

        val targetLang = state.resolvedReplyTargetLanguage.let { candidate ->
            if (candidate.code != "auto") candidate
            else LanguageOption("auto", "the conversation language", "Multi")
        }
        val deviceLabel = resolvedPeer?.let { "LAN · ${it.deviceName}" } ?: "THIS PHONE (LOCAL)"

        contextRecommendJob?.cancel()
        val snapshotSettings = state.settings
        _contextRecommend.update {
            it.copy(
                selectedDeviceId = chosenDeviceId,
                isGenerating = true,
                streamingText = "",
                result = null,
                turnsSentCount = recentTurns.size,
                targetDeviceLabel = deviceLabel,
                targetLanguageName = targetLang.displayName,
                targetLanguageTag = targetLang.code,
                error = null
            )
        }

        contextRecommendJob = viewModelScope.launch {
            try {
                val res = orchestrator.runContextRecommendedReplies(
                    history = recentTurns,
                    targetLanguage = targetLang,
                    targetPeer = resolvedPeer,
                    settings = snapshotSettings,
                    onTokenChunk = { chunk ->
                        _contextRecommend.update { it.copy(streamingText = it.streamingText + chunk) }
                    }
                )
                _contextRecommend.update {
                    it.copy(
                        isGenerating = false,
                        result = res,
                        error = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _contextRecommend.update {
                    it.copy(
                        isGenerating = false,
                        error = e.message ?: "Failed to generate context recommendation."
                    )
                }
            }
        }
    }

    fun cancelContextRecommendation() {
        contextRecommendJob?.cancel()
        contextRecommendJob = null
        engineManager.cancelActiveInference()
        _contextRecommend.update { it.copy(isGenerating = false) }
    }

    fun clearContextRecommendation() {
        cancelContextRecommendation()
        _contextRecommend.update { it.copy(result = null, streamingText = "", error = null) }
    }

    // --- General, Speed Tuning, Stage Routing & Language Settings ---

    fun setStageTarget(slot: ModelSlot, target: StageExecutionTarget) {
        viewModelScope.launch {
            settingsRepo.setStageTarget(slot, target)
            _bannerMessage.value = "${slot.stageCode} routed to ${target.label}"
        }
    }

    fun setSelectedLanguage(code: String) {
        viewModelScope.launch { settingsRepo.setSelectedLanguage(code) }
    }

    fun toggleTheme(currentlyDark: Boolean) {
        viewModelScope.launch { settingsRepo.setDarkThemeOverride(!currentlyDark) }
    }

    fun setAsrMode(mode: AsrMode) {
        viewModelScope.launch { settingsRepo.setAsrMode(mode) }
    }

    fun setHardwareBackend(backend: HardwareBackend) {
        viewModelScope.launch { settingsRepo.setHardwareBackend(backend) }
    }

    fun setUseSharedLocalModel(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setUseSharedLocalModel(enabled) }
    }

    fun setDisableThinkingMode(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDisableThinkingMode(enabled) }
    }

    fun setEnableLanStreaming(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setEnableLanStreaming(enabled) }
    }

    fun setTranslateMaxTokens(tokens: Int) {
        viewModelScope.launch { settingsRepo.setTranslateMaxTokens(tokens) }
    }

    fun setRepliesMaxTokens(tokens: Int) {
        viewModelScope.launch { settingsRepo.setRepliesMaxTokens(tokens) }
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    // --- Mesh Cluster Controls ---

    fun setNodeRole(role: NodeRole) {
        viewModelScope.launch {
            settingsRepo.setNodeRole(role)
            if (role == NodeRole.COORDINATOR && uiState.value.workerState.isRunning) {
                MeshWorkerService.stop(app)
            }
        }
    }

    fun setWorkerPort(port: Int) {
        viewModelScope.launch { settingsRepo.setWorkerPort(port) }
    }

    fun startWorkerNode() {
        _localIp.value = clusterManager.getLocalWifiIpAddress()
        MeshWorkerService.start(app)
    }

    fun stopWorkerNode() {
        MeshWorkerService.stop(app)
    }

    fun toggleLanDiscovery() {
        _localIp.value = clusterManager.getLocalWifiIpAddress()
        if (uiState.value.isDiscovering) {
            clusterManager.stopDiscovery()
        } else {
            clusterManager.startDiscovery()
        }
    }

    fun pingAllPeers() {
        _localIp.value = clusterManager.getLocalWifiIpAddress()
        val currentPeers = uiState.value.peers
        if (currentPeers.isEmpty()) return
        clusterManager.refreshHealthFor(currentPeers) { updated ->
            if (updated.isManual) {
                _manualPeerHealth.update { it + (updated.id to updated) }
            }
        }
    }

    fun addManualPeer(deviceName: String, role: NodeRole, host: String, port: Int) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) return
        val peer = ClusterPeer(
            id = "manual-${UUID.randomUUID().toString().take(8)}",
            deviceName = deviceName.trim().ifBlank { cleanHost },
            role = role,
            host = cleanHost,
            port = port.coerceIn(1024, 65535),
            isManual = true,
            isHealthy = true
        )
        viewModelScope.launch {
            val updatedList = uiState.value.settings.manualPeers
                .filterNot { it.host == peer.host && it.port == peer.port } + peer
            settingsRepo.saveManualPeers(updatedList)
            clusterManager.refreshHealthFor(listOf(peer)) { checked ->
                _manualPeerHealth.update { it + (checked.id to checked) }
            }
        }
    }

    fun removeManualPeer(peerId: String) {
        viewModelScope.launch {
            val updatedList = uiState.value.settings.manualPeers.filterNot { it.id == peerId }
            settingsRepo.saveManualPeers(updatedList)
            _manualPeerHealth.update { it - peerId }
        }
    }

    // --- Models & Curated Catalog Management ---

    fun downloadCatalogModel(model: CatalogModel, bearerToken: String) {
        viewModelScope.launch {
            if (bearerToken.isNotBlank()) {
                settingsRepo.setDownloadAuthToken(bearerToken)
            }
            val isSherpa = model.engineKind == CatalogEngineKind.SHERPA_ONNX
            val result = modelFileManager.downloadFromUrl(
                slot = model.slot,
                url = model.downloadUrl,
                bearerToken = bearerToken,
                customDisplayName = model.name,
                isSherpaArchive = isSherpa
            )
            result.onSuccess { imported ->
                if (imported.isSherpaDirectory) {
                    val detected = if (model.sherpaType != com.example.data.SherpaModelType.AUTO) {
                        model.sherpaType
                    } else {
                        imported.detectedSherpaType
                    }
                    settingsRepo.setSherpaModel(
                        modelDir = imported.absolutePath,
                        displayName = model.name,
                        sizeBytes = imported.sizeBytes,
                        modelType = detected
                    )
                    settingsRepo.setAsrMode(AsrMode.SHERPA_ONNX)
                    _bannerMessage.value = "Installed ${model.name} (${detected.label}) for 01 ASR"
                } else {
                    settingsRepo.setModelSlot(model.slot, imported.absolutePath, model.name, imported.sizeBytes)
                    _bannerMessage.value = "Downloaded ${model.name} for ${model.slot.stageCode}"
                }
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _bannerMessage.value = err.message ?: "Catalog download failed."
                }
            }
        }
    }

    fun importModelFile(slot: ModelSlot, uri: Uri) {
        val expectSherpa = slot == ModelSlot.TRANSCRIBE && uiState.value.settings.asrMode == AsrMode.SHERPA_ONNX
        viewModelScope.launch {
            val result = modelFileManager.importFromUri(slot, uri, expectSherpaArchive = expectSherpa)
            result.onSuccess { imported ->
                if (imported.isSherpaDirectory) {
                    settingsRepo.setSherpaModel(
                        modelDir = imported.absolutePath,
                        displayName = imported.displayName,
                        sizeBytes = imported.sizeBytes,
                        modelType = imported.detectedSherpaType
                    )
                    settingsRepo.setAsrMode(AsrMode.SHERPA_ONNX)
                    _bannerMessage.value = "Imported Sherpa-ONNX ${imported.detectedSherpaType.label}: ${imported.displayName}"
                } else {
                    settingsRepo.setModelSlot(slot, imported.absolutePath, imported.displayName, imported.sizeBytes)
                    _bannerMessage.value = "Imported ${imported.displayName} for ${slot.stageCode}"
                }
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _bannerMessage.value = err.message ?: "Model import failed."
                }
            }
        }
    }

    fun downloadModelFromUrl(slot: ModelSlot, url: String, bearerToken: String) {
        val isSherpa = slot == ModelSlot.TRANSCRIBE && uiState.value.settings.asrMode == AsrMode.SHERPA_ONNX
        viewModelScope.launch {
            if (bearerToken.isNotBlank()) {
                settingsRepo.setDownloadAuthToken(bearerToken)
            }
            val result = modelFileManager.downloadFromUrl(
                slot = slot,
                url = url,
                bearerToken = bearerToken,
                isSherpaArchive = isSherpa
            )
            result.onSuccess { downloaded ->
                if (downloaded.isSherpaDirectory) {
                    settingsRepo.setSherpaModel(
                        modelDir = downloaded.absolutePath,
                        displayName = downloaded.displayName,
                        sizeBytes = downloaded.sizeBytes,
                        modelType = downloaded.detectedSherpaType
                    )
                    settingsRepo.setAsrMode(AsrMode.SHERPA_ONNX)
                    _bannerMessage.value = "Installed Sherpa-ONNX ${downloaded.detectedSherpaType.label} for 01 ASR"
                } else {
                    settingsRepo.setModelSlot(slot, downloaded.absolutePath, downloaded.displayName, downloaded.sizeBytes)
                    _bannerMessage.value = "Downloaded ${downloaded.displayName} for ${slot.stageCode}"
                }
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _bannerMessage.value = err.message ?: "Model download failed."
                }
            }
        }
    }

    fun cancelDownload(slot: ModelSlot) {
        modelFileManager.cancelDownload(slot)
    }

    fun loadModelSlot(slot: ModelSlot) {
        val settings = uiState.value.settings
        if (slot == ModelSlot.TRANSCRIBE && settings.asrMode == AsrMode.SHERPA_ONNX) {
            if (!settings.isSherpaAssigned) {
                _bannerMessage.value = "Download or import a Sherpa-ONNX archive for 01 ASR first."
                return
            }
            viewModelScope.launch {
                val langOpt = LanguageOption.findByCode(settings.selectedLanguageCode)
                val res = sherpaAsrManager.loadModel(
                    modelDir = settings.sherpaModelDir,
                    preferredType = settings.sherpaModelType,
                    languageIso2 = langOpt.iso2
                )
                res.onSuccess { type ->
                    _bannerMessage.value = "01 ASR Sherpa-ONNX (${type.label}) loaded"
                }.onFailure { err ->
                    _bannerMessage.value = err.message ?: "Failed to load Sherpa-ONNX model"
                }
            }
            return
        }

        val path = settings.effectiveModelPath(slot)
        if (path.isBlank()) {
            _bannerMessage.value = "Assign a .litertlm file for ${slot.stageCode} first."
            return
        }
        viewModelScope.launch {
            val result = engineManager.loadModel(
                slot = slot,
                modelPath = path,
                preferredBackend = settings.hardwareBackend,
                enableAudio = (slot == ModelSlot.TRANSCRIBE)
            )
            result.onSuccess { activeBackend ->
                _bannerMessage.value = "${slot.stageCode} loaded on ${activeBackend.label}"
            }.onFailure { err ->
                _bannerMessage.value = err.message ?: "Failed to load ${slot.stageCode}"
            }
        }
    }

    fun unloadModelSlot(slot: ModelSlot) {
        viewModelScope.launch {
            if (slot == ModelSlot.TRANSCRIBE && uiState.value.settings.asrMode == AsrMode.SHERPA_ONNX) {
                sherpaAsrManager.unload()
                _bannerMessage.value = "Unloaded Sherpa-ONNX ASR from memory"
            } else {
                engineManager.unloadSlot(slot)
                _bannerMessage.value = "Unloaded ${slot.stageCode} from memory"
            }
        }
    }

    fun removeModelSlot(slot: ModelSlot) {
        viewModelScope.launch {
            val settings = uiState.value.settings
            if (slot == ModelSlot.TRANSCRIBE && settings.asrMode == AsrMode.SHERPA_ONNX) {
                val dir = settings.sherpaModelDir
                sherpaAsrManager.unload()
                modelFileManager.deleteFileIfManaged(dir)
                settingsRepo.clearSherpaModel()
            } else {
                val path = settings.slotConfig(slot).filePath
                engineManager.unloadSlot(slot)
                modelFileManager.deleteFileIfManaged(path)
                settingsRepo.clearModelSlot(slot)
            }
        }
    }

    // --- Prompt Studio Controls ---

    fun setOutputFormatMode(mode: OutputFormatMode, applyDefaultTemplates: Boolean = false) {
        viewModelScope.launch {
            settingsRepo.setOutputFormatMode(mode, applyDefaultTemplates)
            if (applyDefaultTemplates) {
                _bannerMessage.value = "Applied ${mode.label} default prompts"
            }
        }
    }

    fun updateTranscribePrompt(text: String) {
        viewModelScope.launch { settingsRepo.setTranscribePrompt(text) }
    }

    fun updateTranslatePrompt(text: String) {
        viewModelScope.launch { settingsRepo.setTranslatePrompt(text) }
    }

    fun updateRepliesPrompt(text: String) {
        viewModelScope.launch { settingsRepo.setRepliesPrompt(text) }
    }

    fun updateCustomReplyPrompt(text: String) {
        viewModelScope.launch { settingsRepo.setCustomReplyPrompt(text) }
    }

    fun updateContextRecommendPrompt(text: String) {
        viewModelScope.launch { settingsRepo.setContextRecommendPrompt(text) }
    }

    fun resetPromptForSlot(slot: ModelSlot) {
        val mode = uiState.value.settings.promptConfig.outputFormatMode
        val defaults = PromptTemplates.defaultsFor(mode)
        viewModelScope.launch {
            when (slot) {
                ModelSlot.TRANSCRIBE -> settingsRepo.setTranscribePrompt(defaults.transcribeAudioPrompt)
                ModelSlot.TRANSLATE -> settingsRepo.setTranslatePrompt(defaults.translatePrompt)
                ModelSlot.REPLY -> settingsRepo.setRepliesPrompt(defaults.repliesPrompt)
            }
            _bannerMessage.value = "Reset ${slot.stageCode} prompt to ${mode.label} default"
        }
    }

    fun resetCustomReplyPrompt() {
        val mode = uiState.value.settings.promptConfig.outputFormatMode
        val defaults = PromptTemplates.defaultsFor(mode)
        viewModelScope.launch {
            settingsRepo.setCustomReplyPrompt(defaults.customReplyPrompt)
            _bannerMessage.value = "Reset 04 MY REPLY prompt to ${mode.label} default"
        }
    }

    fun resetContextRecommendPrompt() {
        val mode = uiState.value.settings.promptConfig.outputFormatMode
        val defaults = PromptTemplates.defaultsFor(mode)
        viewModelScope.launch {
            settingsRepo.setContextRecommendPrompt(defaults.contextRecommendPrompt)
            _bannerMessage.value = "Reset 05 CONTEXT REPLY prompt to ${mode.label} default"
        }
    }
}
