package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Dual-mode on-device speech capture controller:
 * 1. Android SpeechRecognizer (prefer offline, real-time partial results + RMS meter).
 * 2. Direct 16kHz 16-bit mono PCM -> WAV recording for local or LAN multimodal LiteRT-LM audio inference.
 */
class SpeechCaptureController(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var speechRecognizer: SpeechRecognizer? = null
    private var audioRecord: AudioRecord? = null
    private var recordJob: Job? = null
    private val pcmBuffer = ByteArrayOutputStream()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    fun startSpeechRecognizer(
        languageCode: String,
        onResult: (transcript: String, detectedLanguageTag: String) -> Unit,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            stopInternal()
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("Android on-device SpeechRecognizer is unavailable on this device. Switch Stage 1 to LiteRT Audio or use manual input.")
                return@post
            }

            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer = recognizer
            _partialText.value = ""
            _amplitude.value = 0f
            _isListening.value = true

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    // Normalize typical SpeechRecognizer rmsdB (-2..12) to 0..1
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                    _amplitude.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _amplitude.value = 0f
                }

                override fun onError(error: Int) {
                    val message = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected. Try speaking clearly closer to the mic."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out with no speech."
                        SpeechRecognizer.ERROR_AUDIO -> "Audio capture error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Offline language pack unavailable for this language. Try downloading offline speech in Android settings or use LiteRT Audio."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Try again."
                        else -> "Speech recognition error (code $error)."
                    }
                    cleanupSpeechRecognizer()
                    onError(message)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    cleanupSpeechRecognizer()
                    if (best.isBlank()) {
                        onError("No speech recognized.")
                    } else {
                        onResult(best, languageCode)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialText.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (languageCode != "auto" && languageCode.isNotBlank()) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageCode)
                }
            }

            runCatching { recognizer.startListening(intent) }.onFailure { err ->
                cleanupSpeechRecognizer()
                onError(err.message ?: "Failed to start SpeechRecognizer.")
            }
        }
    }

    fun stopSpeechRecognizer() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            _isListening.value = false
            _amplitude.value = 0f
        }
    }

    @SuppressLint("MissingPermission")
    fun startWavRecording(
        statusHint: String = "Recording 16kHz WAV audio...",
        onError: (String) -> Unit
    ) {
        stopInternal()
        val sampleRate = 16_000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBuf <= 0) {
            onError("Device does not support 16kHz PCM audio recording.")
            return
        }

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                audioFormat,
                minBuf * 2
            )
        } catch (e: SecurityException) {
            onError("Microphone permission denied.")
            return
        } catch (e: Exception) {
            onError(e.message ?: "Failed to initialize AudioRecord.")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("AudioRecord failed to initialize.")
            return
        }

        pcmBuffer.reset()
        audioRecord = recorder
        _partialText.value = statusHint
        _isListening.value = true

        recorder.startRecording()
        recordJob = ioScope.launch {
            val readBuf = ShortArray(minBuf / 2)
            val byteBuf = ByteArray(readBuf.size * 2)
            while (isActive && _isListening.value) {
                val readCount = recorder.read(readBuf, 0, readBuf.size)
                if (readCount > 0) {
                    var sumSquares = 0.0
                    for (i in 0 until readCount) {
                        val s = readBuf[i].toInt()
                        sumSquares += s * s
                        byteBuf[i * 2] = (s and 0xFF).toByte()
                        byteBuf[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }
                    synchronized(pcmBuffer) {
                        pcmBuffer.write(byteBuf, 0, readCount * 2)
                    }
                    val rms = sqrt(sumSquares / readCount).toFloat() / 32768f
                    _amplitude.value = (rms * 5.5f).coerceIn(0.05f, 1f)
                }
            }
        }
    }

    fun stopWavRecordingAndBuildWav(): ByteArray {
        _isListening.value = false
        _amplitude.value = 0f
        _partialText.value = ""
        recordJob?.cancel()
        recordJob = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        val rawPcm = synchronized(pcmBuffer) {
            val bytes = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            bytes
        }
        return wrapPcmAsWav(rawPcm, sampleRate = 16_000, channels = 1, bitsPerSample = 16)
    }

    fun cancelAll() {
        mainHandler.post { stopInternal() }
    }

    private fun stopInternal() {
        cleanupSpeechRecognizer()
        recordJob?.cancel()
        recordJob = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        synchronized(pcmBuffer) { pcmBuffer.reset() }
        _isListening.value = false
        _amplitude.value = 0f
        _partialText.value = ""
    }

    private fun cleanupSpeechRecognizer() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        _isListening.value = false
        _amplitude.value = 0f
    }

    companion object {
        fun wrapPcmAsWav(
            pcmData: ByteArray,
            sampleRate: Int = 16_000,
            channels: Int = 1,
            bitsPerSample: Int = 16
        ): ByteArray {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val blockAlign = channels * bitsPerSample / 8
            val totalDataLen = pcmData.size + 36
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM subchunk size
                putShort(1.toShort()) // AudioFormat = PCM
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort(blockAlign.toShort())
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcmData.size)
            }.array()
            return header + pcmData
        }
    }
}
