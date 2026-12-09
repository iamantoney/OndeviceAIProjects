package com.example.engine

import com.example.data.EngineLoadState
import com.example.data.HardwareBackend
import com.example.data.LanguageOption
import com.example.data.SherpaModelType
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

data class SherpaTranscriptionOutput(
    val text: String,
    val detectedLanguageCode: String,
    val modelType: SherpaModelType,
    val latencyMs: Long
)

data class ResolvedSherpaFiles(
    val rootDir: File,
    val detectedType: SherpaModelType,
    val tokensPath: String,
    val whisperEncoder: String = "",
    val whisperDecoder: String = "",
    val moonshinePreprocessor: String = "",
    val moonshineEncoder: String = "",
    val moonshineUncachedDecoder: String = "",
    val moonshineCachedDecoder: String = "",
    val senseVoiceModel: String = ""
)

/**
 * Dedicated offline Sherpa-ONNX Stage 1 ASR engine manager.
 * Supports Whisper (tiny/base/small INT8), Moonshine (tiny/base), and SenseVoice-Small
 * loaded directly from unpacked directories in app-private storage.
 *
 * Runs on its own dedicated single-threaded dispatcher so it never contends with LiteRT-LM.
 */
class SherpaOnnxAsrManager {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "sherpa-onnx-asr").apply { isDaemon = true }
    }
    private val asrDispatcher = executor.asCoroutineDispatcher()
    private val mutex = Mutex()

    private var recognizer: OfflineRecognizer? = null
    private var loadedDir: String = ""
    private var loadedType: SherpaModelType = SherpaModelType.AUTO
    private var loadedLanguageIso: String = ""

    private val _loadState = MutableStateFlow(EngineLoadState())
    val loadState: StateFlow<EngineLoadState> = _loadState.asStateFlow()

    suspend fun loadModel(
        modelDir: String,
        preferredType: SherpaModelType = SherpaModelType.AUTO,
        languageIso2: String = ""
    ): Result<SherpaModelType> = withContext(asrDispatcher) {
        mutex.withLock {
            loadModelInternal(modelDir, preferredType, languageIso2)
        }
    }

    private fun loadModelInternal(
        modelDir: String,
        preferredType: SherpaModelType,
        languageIso2: String
    ): Result<SherpaModelType> {
        if (modelDir.isBlank()) {
            val err = "No Sherpa-ONNX model directory assigned. Download Whisper, Moonshine, or SenseVoice from the Catalog."
            _loadState.value = EngineLoadState(error = err)
            return Result.failure(IllegalArgumentException(err))
        }

        val dir = File(modelDir)
        if (!dir.exists() || !dir.isDirectory) {
            val err = "Sherpa-ONNX model directory missing on disk: ${dir.name}"
            _loadState.value = EngineLoadState(error = err)
            return Result.failure(IllegalStateException(err))
        }

        val normalizedLang = languageIso2.trim().lowercase()
        if (recognizer != null && loadedDir == dir.absolutePath && loadedLanguageIso == normalizedLang) {
            return Result.success(loadedType)
        }

        val resolved = inspectSherpaDirectory(dir, preferredType)
        if (resolved == null) {
            val err = "Could not find Whisper, Moonshine, or SenseVoice ONNX files + tokens.txt inside ${dir.name}."
            _loadState.value = EngineLoadState(error = err)
            return Result.failure(IllegalStateException(err))
        }

        releaseInternal()
        _loadState.value = EngineLoadState(
            isLoading = true,
            loadedPath = dir.absolutePath,
            detailLabel = resolved.detectedType.label
        )

        return try {
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val modelConfig = when (resolved.detectedType) {
                SherpaModelType.WHISPER -> OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = resolved.whisperEncoder,
                        decoder = resolved.whisperDecoder,
                        language = normalizedLang,
                        task = "transcribe",
                        tailPaddings = 0
                    ),
                    tokens = resolved.tokensPath,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                )

                SherpaModelType.MOONSHINE -> OfflineModelConfig(
                    moonshine = OfflineMoonshineModelConfig(
                        preprocessor = resolved.moonshinePreprocessor,
                        encoder = resolved.moonshineEncoder,
                        uncachedDecoder = resolved.moonshineUncachedDecoder,
                        cachedDecoder = resolved.moonshineCachedDecoder
                    ),
                    tokens = resolved.tokensPath,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                )

                SherpaModelType.SENSE_VOICE -> OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = resolved.senseVoiceModel,
                        language = normalizedLang.ifBlank { "auto" },
                        useInverseTextNormalization = true
                    ),
                    tokens = resolved.tokensPath,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                )

                SherpaModelType.AUTO -> throw IllegalStateException("Unresolved Sherpa-ONNX model architecture.")
            }

            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
                modelConfig = modelConfig
            )

            val instance = OfflineRecognizer(assetManager = null, config = config)
            recognizer = instance
            loadedDir = dir.absolutePath
            loadedType = resolved.detectedType
            loadedLanguageIso = normalizedLang

            _loadState.value = EngineLoadState(
                isLoading = false,
                isLoaded = true,
                loadedPath = dir.absolutePath,
                activeBackend = HardwareBackend.CPU,
                detailLabel = resolved.detectedType.label,
                error = null
            )
            Result.success(resolved.detectedType)
        } catch (t: Throwable) {
            releaseInternal()
            val msg = t.message ?: "Failed to initialize Sherpa-ONNX (${resolved.detectedType.label})."
            _loadState.value = EngineLoadState(error = msg)
            Result.failure(t)
        }
    }

    suspend fun transcribeWav(
        modelDir: String,
        preferredType: SherpaModelType,
        languageCode: String,
        wavBytes: ByteArray
    ): SherpaTranscriptionOutput = withContext(asrDispatcher) {
        mutex.withLock {
            val langOption = LanguageOption.findByCode(languageCode)
            val loadResult = loadModelInternal(modelDir, preferredType, langOption.iso2)
            if (loadResult.isFailure) {
                throw loadResult.exceptionOrNull()
                    ?: IllegalStateException("Sherpa-ONNX failed to load model.")
            }
            val activeRecognizer = recognizer
                ?: throw IllegalStateException("Sherpa-ONNX recognizer not initialized.")

            val samples = wavBytesToFloatSamples(wavBytes)
            if (samples.isEmpty()) {
                throw IllegalArgumentException("Recorded audio is empty.")
            }

            val startMs = System.currentTimeMillis()
            val stream = activeRecognizer.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate = 16_000)
                activeRecognizer.decode(stream)
                val result = activeRecognizer.getResult(stream)
                val elapsed = System.currentTimeMillis() - startMs
                val rawLang = result.lang.trim().removePrefix("<|").removeSuffix("|>")
                val cleanedText = result.text.trim()

                SherpaTranscriptionOutput(
                    text = cleanedText,
                    detectedLanguageCode = rawLang.ifBlank { langOption.code },
                    modelType = loadedType,
                    latencyMs = elapsed
                )
            } finally {
                runCatching { stream.release() }
            }
        }
    }

    suspend fun unload() = withContext(asrDispatcher) {
        mutex.withLock {
            releaseInternal()
        }
    }

    fun isDirLoaded(modelDir: String): Boolean =
        modelDir.isNotBlank() && recognizer != null && loadedDir == File(modelDir).absolutePath

    private fun releaseInternal() {
        runCatching { recognizer?.release() }
        recognizer = null
        loadedDir = ""
        loadedType = SherpaModelType.AUTO
        loadedLanguageIso = ""
        _loadState.value = EngineLoadState()
    }

    companion object {
        /**
         * Inspects an unpacked Sherpa-ONNX directory (and up to 2 nested levels) to identify
         * Whisper, Moonshine, or SenseVoice ONNX model files + tokens.txt automatically.
         */
        fun inspectSherpaDirectory(
            rootDir: File,
            preferredType: SherpaModelType = SherpaModelType.AUTO
        ): ResolvedSherpaFiles? {
            if (!rootDir.exists() || !rootDir.isDirectory) return null

            val allFiles = rootDir.walkTopDown()
                .maxDepth(3)
                .filter { it.isFile }
                .toList()

            val tokensFile = allFiles.firstOrNull { it.name.endsWith("tokens.txt", ignoreCase = true) }
                ?: return null
            val onnxFiles = allFiles.filter { it.name.endsWith(".onnx", ignoreCase = true) }
            if (onnxFiles.isEmpty()) return null

            fun pickPreferInt8(predicate: (File) -> Boolean): File? {
                val matches = onnxFiles.filter(predicate)
                return matches.firstOrNull { it.name.contains(".int8.", ignoreCase = true) }
                    ?: matches.firstOrNull()
            }

            // 1. Moonshine check (4 ONNX files: preprocess, encode, uncached_decode, cached_decode)
            val preprocess = pickPreferInt8 { it.name.contains("preprocess", ignoreCase = true) }
            val moonEncode = pickPreferInt8 {
                val n = it.name.lowercase()
                n.contains("encode") && !n.contains("whisper") && !n.contains("encoder")
            } ?: pickPreferInt8 { it.name.lowercase().startsWith("encode") }
            val uncached = pickPreferInt8 { it.name.contains("uncached", ignoreCase = true) }
            val cached = pickPreferInt8 {
                val n = it.name.lowercase()
                n.contains("cached") && !n.contains("uncached")
            }

            val hasMoonshine = preprocess != null && moonEncode != null && uncached != null && cached != null
            if (hasMoonshine && (preferredType == SherpaModelType.MOONSHINE || preferredType == SherpaModelType.AUTO)) {
                return ResolvedSherpaFiles(
                    rootDir = tokensFile.parentFile ?: rootDir,
                    detectedType = SherpaModelType.MOONSHINE,
                    tokensPath = tokensFile.absolutePath,
                    moonshinePreprocessor = preprocess!!.absolutePath,
                    moonshineEncoder = moonEncode!!.absolutePath,
                    moonshineUncachedDecoder = uncached!!.absolutePath,
                    moonshineCachedDecoder = cached!!.absolutePath
                )
            }

            // 2. Whisper check (encoder + decoder ONNX)
            val whisperEnc = pickPreferInt8 { it.name.contains("encoder", ignoreCase = true) }
            val whisperDec = pickPreferInt8 { it.name.contains("decoder", ignoreCase = true) }
            val hasWhisper = whisperEnc != null && whisperDec != null
            if (hasWhisper && (preferredType == SherpaModelType.WHISPER || preferredType == SherpaModelType.AUTO)) {
                return ResolvedSherpaFiles(
                    rootDir = tokensFile.parentFile ?: rootDir,
                    detectedType = SherpaModelType.WHISPER,
                    tokensPath = tokensFile.absolutePath,
                    whisperEncoder = whisperEnc!!.absolutePath,
                    whisperDecoder = whisperDec!!.absolutePath
                )
            }

            // 3. SenseVoice check (single model.int8.onnx or model.onnx)
            val senseModel = pickPreferInt8 {
                val n = it.name.lowercase()
                n.startsWith("model") || n.contains("sense")
            } ?: onnxFiles.firstOrNull()

            if (senseModel != null && (preferredType == SherpaModelType.SENSE_VOICE || preferredType == SherpaModelType.AUTO)) {
                return ResolvedSherpaFiles(
                    rootDir = tokensFile.parentFile ?: rootDir,
                    detectedType = SherpaModelType.SENSE_VOICE,
                    tokensPath = tokensFile.absolutePath,
                    senseVoiceModel = senseModel.absolutePath
                )
            }

            return null
        }

        /**
         * Converts 16kHz 16-bit mono WAV (with 44-byte RIFF header) or raw PCM bytes
         * into normalized FloatArray samples in [-1.0f, 1.0f] for Sherpa-ONNX.
         */
        fun wavBytesToFloatSamples(bytes: ByteArray): FloatArray {
            if (bytes.size < 2) return FloatArray(0)
            val offset = if (
                bytes.size > 44 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte()
            ) {
                findWavDataOffset(bytes)
            } else {
                0
            }
            val pcmLen = (bytes.size - offset).coerceAtLeast(0)
            val sampleCount = pcmLen / 2
            val out = FloatArray(sampleCount)
            val bb = ByteBuffer.wrap(bytes, offset, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until sampleCount) {
                out[i] = bb.short.toFloat() / 32768.0f
            }
            return out
        }

        private fun findWavDataOffset(wav: ByteArray): Int {
            // Standard PCM WAV header is 44 bytes; scan safely for "data" chunk if extra metadata exists
            var pos = 12
            while (pos + 8 <= wav.size) {
                val id = String(wav, pos, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(wav, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (id == "data") {
                    return (pos + 8).coerceAtMost(wav.size)
                }
                if (chunkSize < 0) break
                pos += 8 + chunkSize
            }
            return 44.coerceAtMost(wav.size)
        }
    }
}
