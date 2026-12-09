package com.example.data

enum class CatalogEngineKind(val badge: String) {
    SHERPA_ONNX("SHERPA ONNX"),
    LITERT_LM("LITERT-LM")
}

data class CatalogModel(
    val id: String,
    val name: String,
    val slot: ModelSlot,
    val engineKind: CatalogEngineKind,
    val sherpaType: SherpaModelType = SherpaModelType.AUTO,
    val sizeLabel: String,
    val expectedLatency: String,
    val downloadUrl: String,
    val requiresAuthToken: Boolean = false,
    val recommended: Boolean = false,
    val notes: String
)

/**
 * Curated low-latency on-device models for each stage of LangChat:
 * - Stage 1 (ASR): Sherpa-ONNX archives (.tar.bz2) for Whisper, Moonshine, and SenseVoice,
 *   plus optional multimodal LiteRT-LM Gemma E2B.
 * - Stage 2 (Translate & Romanize): Fast 1B–2B LiteRT-LM models (Gemma 3 1B, Qwen 2.5 1.5B, Gemma 3n E2B).
 * - Stage 3 (Replies): Fast 1.5B–2B models or Gemma E4B when running in parallel on a 3rd phone.
 */
object ModelCatalog {

    val allModels: List<CatalogModel> = listOf(
        // --- STAGE 1: DEDICATED ASR (SHERPA-ONNX) ---
        CatalogModel(
            id = "sherpa_whisper_base",
            name = "Whisper Base Multilingual (INT8)",
            slot = ModelSlot.TRANSCRIBE,
            engineKind = CatalogEngineKind.SHERPA_ONNX,
            sherpaType = SherpaModelType.WHISPER,
            sizeLabel = "~140 MB",
            expectedLatency = "200–400 ms",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2",
            recommended = true,
            notes = "99+ languages with auto-detection. Best balance of speed and multilingual accuracy."
        ),
        CatalogModel(
            id = "sherpa_whisper_tiny",
            name = "Whisper Tiny Multilingual (INT8)",
            slot = ModelSlot.TRANSCRIBE,
            engineKind = CatalogEngineKind.SHERPA_ONNX,
            sherpaType = SherpaModelType.WHISPER,
            sizeLabel = "~75 MB",
            expectedLatency = "120–250 ms",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2",
            notes = "Smallest multilingual Whisper model for older phones and ultra-fast transcription."
        ),
        CatalogModel(
            id = "sherpa_sensevoice_small",
            name = "SenseVoice Small (ZH/EN/JA/KO/YUE)",
            slot = ModelSlot.TRANSCRIBE,
            engineKind = CatalogEngineKind.SHERPA_ONNX,
            sherpaType = SherpaModelType.SENSE_VOICE,
            sizeLabel = "~160 MB",
            expectedLatency = "70–180 ms",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17.tar.bz2",
            recommended = true,
            notes = "Non-autoregressive encoder: 5x–15x faster than Whisper for Chinese, Japanese, Korean, Cantonese & English."
        ),
        CatalogModel(
            id = "sherpa_moonshine_tiny",
            name = "Moonshine Tiny (INT8 · EN)",
            slot = ModelSlot.TRANSCRIBE,
            engineKind = CatalogEngineKind.SHERPA_ONNX,
            sherpaType = SherpaModelType.MOONSHINE,
            sizeLabel = "~95 MB",
            expectedLatency = "80–160 ms",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-tiny-en-int8.tar.bz2",
            notes = "Variable-length audio encoder (no 30s padding). Ultra-low latency for English speech."
        ),
        CatalogModel(
            id = "sherpa_moonshine_base",
            name = "Moonshine Base (INT8 · EN)",
            slot = ModelSlot.TRANSCRIBE,
            engineKind = CatalogEngineKind.SHERPA_ONNX,
            sherpaType = SherpaModelType.MOONSHINE,
            sizeLabel = "~180 MB",
            expectedLatency = "140–280 ms",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-base-en-int8.tar.bz2",
            notes = "Higher-accuracy variable-length Moonshine encoder without Whisper's 30-second window overhead."
        ),

        // --- STAGE 2: FAST TRANSLATE & ROMANIZE LLMs (.litertlm) ---
        CatalogModel(
            id = "qwen25_1_5b_translate",
            name = "Qwen 2.5 1.5B Instruct (INT8)",
            slot = ModelSlot.TRANSLATE,
            engineKind = CatalogEngineKind.LITERT_LM,
            sizeLabel = "~1.6 GB",
            expectedLatency = "300–600 ms",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            recommended = true,
            notes = "Open download (no token needed). Strong non-Latin Romanization for Hindi, Arabic, CJK & Korean."
        ),
        CatalogModel(
            id = "gemma3_1b_translate",
            name = "Gemma 3 1B IT (INT4 · .litertlm)",
            slot = ModelSlot.TRANSLATE,
            engineKind = CatalogEngineKind.LITERT_LM,
            sizeLabel = "~555 MB",
            expectedLatency = "250–500 ms",
            downloadUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.litertlm",
            requiresAuthToken = true,
            recommended = true,
            notes = "Ultra-light 1B GPU model hitting 50–100+ tok/s on mobile. Requires Hugging Face Gemma access token."
        ),
        CatalogModel(
            id = "gemma3n_e2b_translate",
            name = "Gemma 3n E2B IT (INT4 · .litertlm)",
            slot = ModelSlot.TRANSLATE,
            engineKind = CatalogEngineKind.LITERT_LM,
            sizeLabel = "~2.9 GB",
            expectedLatency = "450–800 ms",
            downloadUrl = "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm",
            requiresAuthToken = true,
            notes = "High-accuracy multimodal edge model. Also usable in Stage 1 LiteRT Audio mode."
        ),

        // --- STAGE 3: CONTEXTUAL REPLIES LLMs (.litertlm) ---
        CatalogModel(
            id = "qwen25_1_5b_reply",
            name = "Qwen 2.5 1.5B Instruct (INT8)",
            slot = ModelSlot.REPLY,
            engineKind = CatalogEngineKind.LITERT_LM,
            sizeLabel = "~1.6 GB",
            expectedLatency = "450–800 ms",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            recommended = true,
            notes = "Open download (no token needed). Fast parallel reply generation with Pipe-Delimited mode."
        ),
        CatalogModel(
            id = "gemma3n_e2b_reply",
            name = "Gemma 3n E2B IT (INT4 · .litertlm)",
            slot = ModelSlot.REPLY,
            engineKind = CatalogEngineKind.LITERT_LM,
            sizeLabel = "~2.9 GB",
            expectedLatency = "550–900 ms",
            downloadUrl = "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm",
            requiresAuthToken = true,
            recommended = true,
            notes = "Fast & natural conversational replies. Runs in parallel with Stage 2 on a 2nd/3rd phone."
        ),
        CatalogModel(
            id = "gemma3n_e4b_reply",
            name = "Gemma 3n E4B IT (INT4 · .litertlm)",
            slot = ModelSlot.REPLY,
            engineKind = CatalogEngineKind.LITERT_LM,
            sizeLabel = "~4.4 GB",
            expectedLatency = "900–1500 ms",
            downloadUrl = "https://huggingface.co/google/gemma-3n-E4B-it-litert-lm/resolve/main/gemma-3n-E4B-it-int4.litertlm",
            requiresAuthToken = true,
            notes = "Highest conversational nuance. Ideal on dedicated Phone 3 in parallel so it never blocks Stage 2."
        )
    )

    fun forSlot(slot: ModelSlot): List<CatalogModel> = allModels.filter { it.slot == slot }
}
