package com.example.ui

import com.example.data.AppSettings
import com.example.data.ChatMessage
import com.example.data.ClusterPeer
import com.example.data.CustomReplyResult
import com.example.data.DownloadState
import com.example.data.EngineLoadState
import com.example.data.LanguageOption
import com.example.data.ModelSlot
import com.example.data.PipelinePhase
import com.example.data.RepliesResult
import com.example.data.TranscriptResult
import com.example.data.TranslationResult
import com.example.mesh.WorkerRuntimeState
import com.example.pipeline.PipelineOrchestrator

const val CONTEXT_DEVICE_AUTO = "AUTO"
const val CONTEXT_DEVICE_LOCAL = "LOCAL"

data class PipelineUiState(
    val phase: PipelinePhase = PipelinePhase.IDLE,
    val isStage2Running: Boolean = false,
    val isStage3Running: Boolean = false,
    val isParallelRun: Boolean = false,
    val streamingTranslationText: String = "",
    val streamingRepliesText: String = "",
    val transcript: TranscriptResult? = null,
    val translation: TranslationResult? = null,
    val replies: RepliesResult? = null,
    val savedToHistory: Boolean = false,
    val error: String? = null
)

data class CustomReplyUiState(
    val englishInput: String = "",
    val targetLanguageOverrideCode: String? = null,
    val isDictatingEnglish: Boolean = false,
    val dictationPartial: String = "",
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val result: CustomReplyResult? = null,
    val savedToHistory: Boolean = false,
    val error: String? = null
)

data class ContextRecommendationUiState(
    val selectedDeviceId: String = CONTEXT_DEVICE_AUTO,
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val result: RepliesResult? = null,
    val turnsSentCount: Int = 0,
    val targetDeviceLabel: String = "",
    val targetLanguageName: String = "",
    val targetLanguageTag: String = "en-US",
    val error: String? = null
)

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val pipeline: PipelineUiState = PipelineUiState(),
    val customReply: CustomReplyUiState = CustomReplyUiState(),
    val chatHistory: List<ChatMessage> = emptyList(),
    val contextRecommend: ContextRecommendationUiState = ContextRecommendationUiState(),
    val isListening: Boolean = false,
    val amplitude: Float = 0f,
    val partialTranscript: String = "",
    val speakingReplyIndex: Int? = null,
    val engineStates: Map<ModelSlot, EngineLoadState> = emptyMap(),
    val sherpaLoadState: EngineLoadState = EngineLoadState(),
    val downloads: Map<ModelSlot, DownloadState> = emptyMap(),
    val peers: List<ClusterPeer> = emptyList(),
    val isDiscovering: Boolean = false,
    val discoveryStatus: String = "",
    val workerState: WorkerRuntimeState = WorkerRuntimeState(),
    val localWifiIp: String = "",
    val bannerMessage: String? = null
) {
    val isParallelClusterReady: Boolean
        get() = PipelineOrchestrator.canRunStagesInParallel(settings, peers)

    /**
     * Resolves the destination language for Custom English Reply & Context Recommendations:
     * 1. Explicit target override chosen in the My Reply card
     * 2. Active Stage 2 detected language
     * 3. Active Stage 1 detected language
     * 4. Most recent saved chat message with a concrete non-English language
     * 5. Global selected spoken language picker (if not Auto Detect)
     */
    val resolvedReplyTargetLanguage: LanguageOption
        get() {
            val override = customReply.targetLanguageOverrideCode
            if (!override.isNullOrBlank() && !override.equals("auto", ignoreCase = true)) {
                return LanguageOption.findByCode(override)
            }
            pipeline.translation?.let { tr ->
                if (tr.languageTag.isNotBlank() && !tr.languageTag.equals("auto", ignoreCase = true)) {
                    val found = LanguageOption.findByCode(tr.languageTag)
                    if (found.code != "auto") return found
                }
                if (tr.detectedLanguage.isNotBlank() && !tr.detectedLanguage.equals("Auto Detect", ignoreCase = true)) {
                    val guessed = LanguageOption.guessBcp47FromLanguageName(tr.detectedLanguage)
                    return LanguageOption(guessed, tr.detectedLanguage, tr.detectedLanguage)
                }
            }
            pipeline.transcript?.let { ts ->
                if (ts.languageTag.isNotBlank() && !ts.languageTag.equals("auto", ignoreCase = true)) {
                    val found = LanguageOption.findByCode(ts.languageTag)
                    if (found.code != "auto") return found
                }
            }
            chatHistory.asReversed().firstOrNull {
                it.languageTag.isNotBlank() && !it.languageTag.equals("auto", ignoreCase = true)
            }?.let { recent ->
                val found = LanguageOption.findByCode(recent.languageTag)
                if (found.code != "auto") return found
                return LanguageOption(recent.languageTag, recent.languageName, recent.languageName)
            }
            if (!settings.selectedLanguageCode.equals("auto", ignoreCase = true)) {
                return LanguageOption.findByCode(settings.selectedLanguageCode)
            }
            return LanguageOption.CommonLanguages.first()
        }
}
