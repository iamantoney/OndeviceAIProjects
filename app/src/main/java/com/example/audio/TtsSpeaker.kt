package com.example.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

class TtsSpeaker(context: Context) {

    private var tts: TextToSpeech? = null
    private var isReady = false

    private val _speakingReplyIndex = MutableStateFlow<Int?>(null)
    val speakingReplyIndex: StateFlow<Int?> = _speakingReplyIndex.asStateFlow()

    private val _ttsError = MutableStateFlow<String?>(null)
    val ttsError: StateFlow<String?> = _ttsError.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            isReady = (status == TextToSpeech.SUCCESS)
            if (isReady) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        _speakingReplyIndex.value = null
                    }

                    @Deprecated("Deprecated in Android API")
                    override fun onError(utteranceId: String?) {
                        _speakingReplyIndex.value = null
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _speakingReplyIndex.value = null
                    }
                })
            }
        }
    }

    fun toggleSpeak(replyIndex: Int, text: String, languageTag: String) {
        if (_speakingReplyIndex.value == replyIndex) {
            stop()
            return
        }
        speak(replyIndex, text, languageTag)
    }

    fun speak(replyIndex: Int, text: String, languageTag: String) {
        val engine = tts
        if (!isReady || engine == null) {
            _ttsError.value = "Text-to-Speech engine is initializing."
            return
        }
        val cleanText = text.trim()
        if (cleanText.isBlank()) return

        _ttsError.value = null
        val targetLocale = if (languageTag.isNotBlank() && languageTag != "auto") {
            Locale.forLanguageTag(languageTag)
        } else {
            Locale.getDefault()
        }

        val langStatus = engine.setLanguage(targetLocale)
        if (langStatus == TextToSpeech.LANG_MISSING_DATA || langStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Fall back to default locale so romanized or English text can still be spoken
            engine.setLanguage(Locale.US)
        }

        _speakingReplyIndex.value = replyIndex
        val utteranceId = "reply_${replyIndex}_${UUID.randomUUID()}"
        engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stop() {
        runCatching { tts?.stop() }
        _speakingReplyIndex.value = null
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
    }
}
