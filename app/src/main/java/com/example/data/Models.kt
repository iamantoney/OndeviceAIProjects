package com.example.data

enum class NodeRole(val wireValue: String, val label: String, val shortCode: String, val description: String) {
    COORDINATOR(
        wireValue = "COORDINATOR",
        label = "Coordinator",
        shortCode = "COORD",
        description = "Primary mic & UI phone. Dispatches Stage 2 & Stage 3 in parallel across LAN workers."
    ),
    WORKER_TRANSCRIBE(
        wireValue = "TRANSCRIBE",
        label = "Worker: Transcribe",
        shortCode = "01 ASR",
        description = "Dedicated audio transcription node (Sherpa-ONNX Whisper/Moonshine/SenseVoice or LiteRT Audio)."
    ),
    WORKER_TRANSLATE(
        wireValue = "TRANSLATE",
        label = "Worker: Translate",
        shortCode = "02 TRN",
        description = "Dedicated translation & romanization LLM node streaming Stage 2 over Wi-Fi."
    ),
    WORKER_REPLY(
        wireValue = "REPLY",
        label = "Worker: Replies",
        shortCode = "03 RPL",
        description = "Dedicated conversational reply LLM node streaming Stage 3 in parallel with Stage 2."
    );

    companion object {
        fun fromWire(value: String?): NodeRole =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: COORDINATOR
    }
}

enum class ModelSlot(val key: String, val title: String, val stageCode: String, val roleHint: String) {
    TRANSCRIBE(
        key = "transcribe",
        title = "Transcribe Speech Engine",
        stageCode = "01 ASR",
        roleHint = "Sherpa-ONNX (Whisper, Moonshine, SenseVoice) or multimodal .litertlm audio"
    ),
    TRANSLATE(
        key = "translate",
        title = "Translate & Romanize LLM",
        stageCode = "02 TRN",
        roleHint = "Fast 1B–2B .litertlm (Gemma 3 1B, Qwen 2.5 1.5B, Gemma 3n E2B)"
    ),
    REPLY(
        key = "reply",
        title = "Contextual Replies LLM",
        stageCode = "03 RPL",
        roleHint = "Fast 1.5B–2B .litertlm for max speed, or Gemma E4B in parallel multi-device mode"
    )
}

enum class HardwareBackend(val label: String) {
    GPU("GPU"),
    CPU("CPU")
}

enum class StageExecutionTarget(val label: String, val shortLabel: String, val description: String) {
    AUTO(
        label = "Auto",
        shortLabel = "AUTO",
        description = "Use healthy LAN worker if connected, otherwise run locally on this phone."
    ),
    LOCAL_ONLY(
        label = "This Phone",
        shortLabel = "THIS PHONE",
        description = "Always run this stage locally on the Coordinator device."
    ),
    LAN_ONLY(
        label = "LAN Worker",
        shortLabel = "LAN",
        description = "Route strictly to a connected Wi-Fi Worker phone."
    )
}

enum class ChatSpeaker(val wireValue: String, val label: String) {
    SPEAKER("SPEAKER", "Speaker"),
    YOU("YOU", "You");

    companion object {
        fun fromWire(value: String?): ChatSpeaker =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: SPEAKER
    }
}

data class ChatMessage(
    val id: String,
    val timestampMs: Long,
    val speaker: ChatSpeaker,
    val languageName: String,
    val languageTag: String,
    val nativeText: String,
    val romanizedText: String,
    val englishText: String
)

enum class AsrMode(val label: String, val subtitle: String, val shortBadge: String) {
    SPEECH_RECOGNIZER(
        label = "Android Speech",
        subtitle = "Built-in on-device SpeechRecognizer (ready immediately)",
        shortBadge = "MIC"
    ),
    SHERPA_ONNX(
        label = "Sherpa ONNX",
        subtitle = "Dedicated offline Whisper, Moonshine, or SenseVoice encoder (150–400ms)",
        shortBadge = "ONNX"
    ),
    LITERT_AUDIO(
        label = "LiteRT Audio",
        subtitle = "16kHz WAV capture sent to local or LAN multimodal LiteRT-LM",
        shortBadge = "WAV"
    );

    fun next(): AsrMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class SherpaModelType(val label: String) {
    AUTO("Auto Detect"),
    WHISPER("Whisper"),
    MOONSHINE("Moonshine"),
    SENSE_VOICE("SenseVoice")
}

enum class OutputFormatMode(val label: String, val description: String, val shortBadge: String) {
    PIPE_DELIMITED(
        label = "Pipe-Delimited Fast (|)",
        description = "Default fastest mode (~60% fewer decode tokens). Outputs Romanized|Native|English per line with instant raw fallback.",
        shortBadge = "PIPE"
    ),
    JSON_WITH_RAW_FALLBACK(
        label = "JSON + Raw Fallback",
        description = "Requests structured JSON for romanization & 3 reply cards, and automatically displays raw LLM output if JSON fails.",
        shortBadge = "JSON+RAW"
    ),
    FREEFORM_TEXT(
        label = "Freeform Plain Text",
        description = "No structured format required. Displays the LLM's natural text response directly and extracts speakable lines for TTS.",
        shortBadge = "FREEFORM"
    )
}

data class LanguageOption(
    val code: String,
    val displayName: String,
    val nativeHint: String
) {
    /** ISO-639-1 2-letter code used by Whisper / SenseVoice (empty for auto). */
    val iso2: String
        get() = if (code.equals("auto", ignoreCase = true)) "" else code.substringBefore("-").lowercase()

    companion object {
        val CommonLanguages: List<LanguageOption> = listOf(
            LanguageOption("auto", "Auto Detect", "Multi"),
            LanguageOption("hi-IN", "Hindi", "हिन्दी"),
            LanguageOption("sv-SE", "Swedish", "Svenska"),
            LanguageOption("ja-JP", "Japanese", "日本語"),
            LanguageOption("es-ES", "Spanish", "Español"),
            LanguageOption("ar-SA", "Arabic", "العربية"),
            LanguageOption("ko-KR", "Korean", "한국어"),
            LanguageOption("zh-CN", "Mandarin", "中文"),
            LanguageOption("fr-FR", "French", "Français"),
            LanguageOption("de-DE", "German", "Deutsch"),
            LanguageOption("ru-RU", "Russian", "Русский"),
            LanguageOption("ta-IN", "Tamil", "தமிழ்"),
            LanguageOption("th-TH", "Thai", "ไทย"),
            LanguageOption("pt-BR", "Portuguese", "Português"),
            LanguageOption("it-IT", "Italian", "Italiano"),
            LanguageOption("tr-TR", "Turkish", "Türkçe"),
            LanguageOption("vi-VN", "Vietnamese", "Tiếng Việt"),
            LanguageOption("en-US", "English", "English")
        )

        fun findByCode(code: String): LanguageOption =
            CommonLanguages.firstOrNull { it.code.equals(code, ignoreCase = true) }
                ?: CommonLanguages.firstOrNull { it.iso2.isNotEmpty() && it.iso2.equals(code, ignoreCase = true) }
                ?: CommonLanguages.first()

        fun guessBcp47FromLanguageName(name: String): String {
            val lower = name.trim().lowercase()
            return when {
                lower == "hi" || lower.contains("hindi") || lower.contains("हिन्दी") -> "hi-IN"
                lower == "sv" || lower.contains("swed") || lower.contains("svenska") -> "sv-SE"
                lower == "ja" || lower.contains("japan") || lower.contains("日本") -> "ja-JP"
                lower == "es" || lower.contains("spanish") || lower.contains("español") -> "es-ES"
                lower == "ar" || lower.contains("arab") || lower.contains("عرب") -> "ar-SA"
                lower == "ko" || lower.contains("korean") || lower.contains("한국") -> "ko-KR"
                lower == "zh" || lower == "yue" || lower.contains("chinese") || lower.contains("mandarin") || lower.contains("中文") -> "zh-CN"
                lower == "fr" || lower.contains("french") || lower.contains("français") -> "fr-FR"
                lower == "de" || lower.contains("german") || lower.contains("deutsch") -> "de-DE"
                lower == "ru" || lower.contains("russian") || lower.contains("рус") -> "ru-RU"
                lower == "ta" || lower.contains("tamil") || lower.contains("தமிழ்") -> "ta-IN"
                lower == "th" || lower.contains("thai") || lower.contains("ไทย") -> "th-TH"
                lower == "pt" || lower.contains("portug") -> "pt-BR"
                lower == "it" || lower.contains("italian") -> "it-IT"
                lower == "tr" || lower.contains("turk") -> "tr-TR"
                lower == "vi" || lower.contains("viet") -> "vi-VN"
                lower == "en" || lower.contains("english") -> "en-US"
                else -> "en-US"
            }
        }
    }
}

data class PromptConfig(
    val outputFormatMode: OutputFormatMode = OutputFormatMode.PIPE_DELIMITED,
    val transcribeAudioPrompt: String = PromptTemplates.DEFAULT_TRANSCRIBE_PIPE,
    val translatePrompt: String = PromptTemplates.DEFAULT_TRANSLATE_PIPE,
    val repliesPrompt: String = PromptTemplates.DEFAULT_REPLIES_PIPE,
    val customReplyPrompt: String = PromptTemplates.DEFAULT_CUSTOM_REPLY_PIPE,
    val contextRecommendPrompt: String = PromptTemplates.DEFAULT_CONTEXT_RECOMMEND_PIPE
)

data class ModelSlotConfig(
    val slot: ModelSlot,
    val filePath: String = "",
    val displayName: String = "",
    val fileSizeBytes: Long = 0L
) {
    val isAssigned: Boolean get() = filePath.isNotBlank()
}

data class EngineLoadState(
    val isLoading: Boolean = false,
    val isLoaded: Boolean = false,
    val loadedPath: String = "",
    val activeBackend: HardwareBackend? = null,
    val detailLabel: String = "",
    val error: String? = null
)

data class DownloadState(
    val slot: ModelSlot,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val isDownloading: Boolean = false,
    val statusText: String = "",
    val error: String? = null
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

data class ClusterPeer(
    val id: String,
    val deviceName: String,
    val role: NodeRole,
    val host: String,
    val port: Int,
    val modelName: String = "",
    val asrEngine: String = "",
    val supportsStreaming: Boolean = true,
    val isManual: Boolean = false,
    val isHealthy: Boolean = true,
    val lastPingMs: Long? = null
) {
    val endpoint: String get() = "http://$host:$port"
}

data class TranscriptResult(
    val detectedLanguage: String,
    val languageTag: String,
    val nativeText: String,
    val rawOutput: String,
    val executedBy: String,
    val latencyMs: Long
)

data class TranslationResult(
    val detectedLanguage: String,
    val languageTag: String,
    val nativeText: String,
    val romanizedText: String,
    val englishTranslation: String,
    val rawOutput: String,
    val isRawFallback: Boolean,
    val executedBy: String,
    val latencyMs: Long
)

data class ReplyOption(
    val tone: String,
    val romanized: String,
    val native: String,
    val english: String
)

data class RepliesResult(
    val replies: List<ReplyOption>,
    val rawOutput: String,
    val isRawFallback: Boolean,
    val executedBy: String,
    val latencyMs: Long
)

data class CustomReplyResult(
    val targetLanguage: String,
    val languageTag: String,
    val englishInput: String,
    val romanizedText: String,
    val nativeText: String,
    val rawOutput: String,
    val isRawFallback: Boolean,
    val executedBy: String,
    val latencyMs: Long
)

enum class PipelinePhase {
    IDLE,
    LISTENING,
    TRANSCRIBING,
    TRANSLATING,
    GENERATING_REPLIES,
    PARALLEL_PROCESSING,
    COMPLETE,
    ERROR
}

data class AppSettings(
    val nodeRole: NodeRole = NodeRole.COORDINATOR,
    val workerPort: Int = 8766,
    val asrMode: AsrMode = AsrMode.SPEECH_RECOGNIZER,
    val hardwareBackend: HardwareBackend = HardwareBackend.GPU,
    val useSharedLocalModel: Boolean = true,
    val asrTarget: StageExecutionTarget = StageExecutionTarget.AUTO,
    val translateTarget: StageExecutionTarget = StageExecutionTarget.AUTO,
    val replyTarget: StageExecutionTarget = StageExecutionTarget.AUTO,
    val saveChatHistory: Boolean = true,
    val includeHistoryInStage3: Boolean = true,
    val contextHistoryCount: Int = 6,
    val selectedLanguageCode: String = "auto",
    val darkThemeOverride: Boolean? = null,
    val downloadAuthToken: String = "",
    val disableThinkingMode: Boolean = true,
    val enableLanStreaming: Boolean = true,
    val translateMaxTokens: Int = 128,
    val repliesMaxTokens: Int = 160,
    val sherpaModelDir: String = "",
    val sherpaModelName: String = "",
    val sherpaModelSizeBytes: Long = 0L,
    val sherpaModelType: SherpaModelType = SherpaModelType.AUTO,
    val promptConfig: PromptConfig = PromptConfig(),
    val transcribeModel: ModelSlotConfig = ModelSlotConfig(ModelSlot.TRANSCRIBE),
    val translateModel: ModelSlotConfig = ModelSlotConfig(ModelSlot.TRANSLATE),
    val replyModel: ModelSlotConfig = ModelSlotConfig(ModelSlot.REPLY),
    val manualPeers: List<ClusterPeer> = emptyList()
) {
    val isSherpaAssigned: Boolean get() = sherpaModelDir.isNotBlank()

    fun stageTarget(slot: ModelSlot): StageExecutionTarget = when (slot) {
        ModelSlot.TRANSCRIBE -> asrTarget
        ModelSlot.TRANSLATE -> translateTarget
        ModelSlot.REPLY -> replyTarget
    }

    fun slotConfig(slot: ModelSlot): ModelSlotConfig = when (slot) {
        ModelSlot.TRANSCRIBE -> transcribeModel
        ModelSlot.TRANSLATE -> translateModel
        ModelSlot.REPLY -> replyModel
    }

    /**
     * When single-phone shared LLM mode is enabled, Reply falls back to the Translate model path
     * so the user only needs one loaded local .litertlm model in RAM.
     */
    fun effectiveModelPath(slot: ModelSlot): String = when (slot) {
        ModelSlot.TRANSCRIBE -> if (asrMode == AsrMode.SHERPA_ONNX) sherpaModelDir else transcribeModel.filePath
        ModelSlot.TRANSLATE -> translateModel.filePath
        ModelSlot.REPLY -> if (useSharedLocalModel && translateModel.filePath.isNotBlank()) {
            translateModel.filePath
        } else {
            replyModel.filePath.ifBlank { translateModel.filePath }
        }
    }

    fun effectiveModelDisplayName(slot: ModelSlot): String = when (slot) {
        ModelSlot.TRANSCRIBE -> if (asrMode == AsrMode.SHERPA_ONNX) sherpaModelName else transcribeModel.displayName
        ModelSlot.TRANSLATE -> translateModel.displayName
        ModelSlot.REPLY -> if (useSharedLocalModel && translateModel.filePath.isNotBlank()) {
            translateModel.displayName
        } else {
            replyModel.displayName.ifBlank { translateModel.displayName }
        }
    }
}
