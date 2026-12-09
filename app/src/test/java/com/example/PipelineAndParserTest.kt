package com.example

import com.example.data.AppSettings
import com.example.data.ChatHistoryRepository
import com.example.data.ChatMessage
import com.example.data.ChatSpeaker
import com.example.data.ClusterPeer
import com.example.data.NodeRole
import com.example.data.OutputFormatMode
import com.example.data.PromptTemplates
import com.example.data.ResponseParser
import com.example.data.SherpaModelType
import com.example.data.StageExecutionTarget
import com.example.data.TranscriptResult
import com.example.engine.SherpaOnnxAsrManager
import com.example.pipeline.PipelineOrchestrator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PipelineAndParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun stripThinkingBlocks_removesThoughtAndThinkTagsAndFences() {
        val raw = "<thought>Let me translate this carefully.</thought>\n```text\nHindi|Namaste|Hello\n```"
        assertEquals("Hindi|Namaste|Hello", ResponseParser.stripThinkingBlocks(raw))

        val unclosed = "Japanese|Konnichiwa|Hello<think>still reasoning..."
        assertEquals("Japanese|Konnichiwa|Hello", ResponseParser.stripThinkingBlocks(unclosed))
    }

    @Test
    fun parseTranscriptOutput_pipeDelimited_parsesLanguageAndNativeText() {
        val result = ResponseParser.parseTranscriptOutput(
            rawResponse = "Japanese|おはようございます",
            fallbackLanguage = "Auto Detect",
            fallbackLanguageTag = "auto",
            executedBy = "LOCAL · LITERT",
            latencyMs = 210L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertEquals("Japanese", result.detectedLanguage)
        assertEquals("おはようございます", result.nativeText)
        assertEquals("ja-JP", result.languageTag)
    }

    @Test
    fun parseTranslationOutput_pipeDelimited_threeAndTwoColumns() {
        val transcript = TranscriptResult(
            detectedLanguage = "Auto Detect",
            languageTag = "auto",
            nativeText = "नमस्ते, आप कैसे हैं?",
            rawOutput = "नमस्ते, आप कैसे हैं?",
            executedBy = "LOCAL · WHISPER",
            latencyMs = 190L
        )
        val threeCol = ResponseParser.parseTranslationOutput(
            rawResponse = "<thought>hidden</thought>\nHindi|Namaste, aap kaise hain?|Hello, how are you?",
            transcript = transcript,
            executedBy = "LAN · Phone2",
            latencyMs = 310L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertFalse(threeCol.isRawFallback)
        assertEquals("Hindi", threeCol.detectedLanguage)
        assertEquals("hi-IN", threeCol.languageTag)
        assertEquals("Namaste, aap kaise hain?", threeCol.romanizedText)
        assertEquals("Hello, how are you?", threeCol.englishTranslation)

        val twoCol = ResponseParser.parseTranslationOutput(
            rawResponse = "Namaste, aap kaise hain?|Hello, how are you?",
            transcript = transcript.copy(detectedLanguage = "Hindi", languageTag = "hi-IN"),
            executedBy = "LOCAL",
            latencyMs = 280L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertFalse(twoCol.isRawFallback)
        assertEquals("Hindi", twoCol.detectedLanguage)
        assertEquals("Namaste, aap kaise hain?", twoCol.romanizedText)
        assertEquals("Hello, how are you?", twoCol.englishTranslation)
    }

    @Test
    fun parseRepliesOutput_pipeDelimited_handlesThreeTwoFourColumnsHeadersAndNumbering() {
        val threeColInput = """
            Romanized|NativeScript|English
            ---|---|---
            1. Haan, bilkul!|हाँ, बिल्कुल!|Yes, absolutely!
            2. Abhi thoda busy hoon.|अभी थोड़ा व्यस्त हूँ।|I'm a bit busy right now.
            3. Kya aap phir se bol sakte hain?|क्या आप फिर से बोल सकते हैं?|Could you say that again?
        """.trimIndent()

        val parsed3 = ResponseParser.parseRepliesOutput(
            rawResponse = threeColInput,
            executedBy = "LAN · Phone3",
            latencyMs = 450L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertFalse(parsed3.isRawFallback)
        assertEquals(3, parsed3.replies.size)
        assertEquals("Friendly", parsed3.replies[0].tone)
        assertEquals("Haan, bilkul!", parsed3.replies[0].romanized)
        assertEquals("हाँ, बिल्कुल!", parsed3.replies[0].native)
        assertEquals("Yes, absolutely!", parsed3.replies[0].english)

        val twoColInput = """
            Haan, bilkul!|Yes, absolutely!
            Theek hai.|Okay.
        """.trimIndent()
        val parsed2 = ResponseParser.parseRepliesOutput(
            rawResponse = twoColInput,
            executedBy = "LOCAL",
            latencyMs = 300L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertFalse(parsed2.isRawFallback)
        assertEquals(2, parsed2.replies.size)
        assertEquals("Haan, bilkul!", parsed2.replies[0].romanized)
        assertEquals("Haan, bilkul!", parsed2.replies[0].native)
        assertEquals("Yes, absolutely!", parsed2.replies[0].english)

        val fourColInput = "Warm|Arigatou|ありがとう|Thank you"
        val parsed4 = ResponseParser.parseRepliesOutput(
            rawResponse = fourColInput,
            executedBy = "LOCAL",
            latencyMs = 250L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertEquals(1, parsed4.replies.size)
        assertEquals("Warm", parsed4.replies[0].tone)
        assertEquals("Arigatou", parsed4.replies[0].romanized)
        assertEquals("ありがとう", parsed4.replies[0].native)
        assertEquals("Thank you", parsed4.replies[0].english)
    }

    @Test
    fun parseRepliesOutput_pipeDelimited_fallsBackGracefullyWhenNoPipes() {
        val raw = "Just a freeform sentence without any pipes."
        val parsed = ResponseParser.parseRepliesOutput(
            rawResponse = raw,
            executedBy = "LOCAL",
            latencyMs = 200L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertTrue(parsed.isRawFallback)
        assertEquals(raw, parsed.rawOutput)
    }

    @Test
    fun sherpaWavBytesToFloatSamples_skipsRiffHeaderAndNormalizesPcm16() {
        val pcmSamples = shortArrayOf(0, 16384, -32768)
        val wav = ByteBuffer.allocate(44 + pcmSamples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII))
        wav.putInt(36 + pcmSamples.size * 2)
        wav.put("WAVE".toByteArray(Charsets.US_ASCII))
        wav.put("fmt ".toByteArray(Charsets.US_ASCII))
        wav.putInt(16) // PCM chunk size
        wav.putShort(1) // PCM format
        wav.putShort(1) // mono
        wav.putInt(16_000)
        wav.putInt(32_000)
        wav.putShort(2)
        wav.putShort(16)
        wav.put("data".toByteArray(Charsets.US_ASCII))
        wav.putInt(pcmSamples.size * 2)
        pcmSamples.forEach { wav.putShort(it) }

        val floats = SherpaOnnxAsrManager.wavBytesToFloatSamples(wav.array())
        assertEquals(3, floats.size)
        assertEquals(0.0f, floats[0], 0.0001f)
        assertEquals(0.5f, floats[1], 0.0001f)
        assertEquals(-1.0f, floats[2], 0.0001f)
    }

    @Test
    fun sherpaInspectDirectory_detectsWhisperMoonshineAndSenseVoice() {
        // Whisper (prefers .int8.onnx over fp32)
        val whisperDir = tempFolder.newFolder("whisper-base")
        File(whisperDir, "base-tokens.txt").writeText("a 0\n")
        File(whisperDir, "base-encoder.onnx").writeBytes(byteArrayOf(1))
        File(whisperDir, "base-encoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(whisperDir, "base-decoder.int8.onnx").writeBytes(byteArrayOf(1))

        val resolvedWhisper = SherpaOnnxAsrManager.inspectSherpaDirectory(whisperDir)
        assertNotNull(resolvedWhisper)
        assertEquals(SherpaModelType.WHISPER, resolvedWhisper!!.detectedType)
        assertTrue(resolvedWhisper.whisperEncoder.endsWith("base-encoder.int8.onnx"))

        // Moonshine
        val moonDir = tempFolder.newFolder("moonshine-tiny")
        File(moonDir, "tokens.txt").writeText("a 0\n")
        File(moonDir, "preprocess.onnx").writeBytes(byteArrayOf(1))
        File(moonDir, "encode.int8.onnx").writeBytes(byteArrayOf(1))
        File(moonDir, "uncached_decode.int8.onnx").writeBytes(byteArrayOf(1))
        File(moonDir, "cached_decode.int8.onnx").writeBytes(byteArrayOf(1))

        val resolvedMoon = SherpaOnnxAsrManager.inspectSherpaDirectory(moonDir)
        assertNotNull(resolvedMoon)
        assertEquals(SherpaModelType.MOONSHINE, resolvedMoon!!.detectedType)

        // SenseVoice
        val senseDir = tempFolder.newFolder("sense-voice")
        File(senseDir, "tokens.txt").writeText("a 0\n")
        File(senseDir, "model.int8.onnx").writeBytes(byteArrayOf(1))

        val resolvedSense = SherpaOnnxAsrManager.inspectSherpaDirectory(senseDir)
        assertNotNull(resolvedSense)
        assertEquals(SherpaModelType.SENSE_VOICE, resolvedSense!!.detectedType)
    }

    @Test
    fun pipelineOrchestrator_canRunStagesInParallel_onlyWhenDevicesDiffer() {
        // Single phone (both local) -> sequential
        assertFalse(PipelineOrchestrator.canRunStagesInParallel(emptyList()))

        // Unhealthy peer -> sequential
        val unhealthyTranslate = ClusterPeer(
            id = "p1",
            deviceName = "Phone 2",
            host = "192.168.1.20",
            port = 8766,
            role = NodeRole.WORKER_TRANSLATE,
            isHealthy = false
        )
        assertFalse(PipelineOrchestrator.canRunStagesInParallel(listOf(unhealthyTranslate)))

        // 1 healthy remote translate worker + local reply -> different devices -> PARALLEL
        val healthyTranslate = unhealthyTranslate.copy(isHealthy = true)
        assertTrue(PipelineOrchestrator.canRunStagesInParallel(listOf(healthyTranslate)))

        // 2 healthy remote workers on different IPs -> PARALLEL
        val healthyReply = ClusterPeer(
            id = "p2",
            deviceName = "Phone 3",
            host = "192.168.1.21",
            port = 8766,
            role = NodeRole.WORKER_REPLY,
            isHealthy = true
        )
        assertTrue(PipelineOrchestrator.canRunStagesInParallel(listOf(healthyTranslate, healthyReply)))

        // Same physical host:port serving both roles -> sequential
        val sameHostReply = healthyReply.copy(host = "192.168.1.20", port = 8766)
        assertFalse(PipelineOrchestrator.canRunStagesInParallel(listOf(healthyTranslate, sameHostReply)))
    }

    @Test
    fun pipelineOrchestrator_respectsPerStageLocalOnlyAndHybridParallelism() {
        val lanTranslate = ClusterPeer(
            id = "p1",
            deviceName = "Phone 2",
            host = "192.168.1.20",
            port = 8766,
            role = NodeRole.WORKER_TRANSLATE,
            isHealthy = true
        )
        val lanReply = ClusterPeer(
            id = "p2",
            deviceName = "Phone 3",
            host = "192.168.1.21",
            port = 8766,
            role = NodeRole.WORKER_REPLY,
            isHealthy = true
        )

        // Pin both Stage 2 and Stage 3 to THIS PHONE -> sequential even though LAN peers exist
        val allLocalSettings = AppSettings(
            translateTarget = StageExecutionTarget.LOCAL_ONLY,
            replyTarget = StageExecutionTarget.LOCAL_ONLY
        )
        assertFalse(PipelineOrchestrator.canRunStagesInParallel(allLocalSettings, listOf(lanTranslate, lanReply)))

        // Hybrid: Coordinator runs Stage 2 locally (LOCAL_ONLY) while Phone 3 runs Stage 3 (AUTO) -> PARALLEL
        val hybridSettings = AppSettings(
            translateTarget = StageExecutionTarget.LOCAL_ONLY,
            replyTarget = StageExecutionTarget.AUTO
        )
        assertTrue(PipelineOrchestrator.canRunStagesInParallel(hybridSettings, listOf(lanTranslate, lanReply)))

        // LAN_ONLY with missing peer -> cannot run parallel
        val missingLanSettings = AppSettings(
            translateTarget = StageExecutionTarget.LOCAL_ONLY,
            replyTarget = StageExecutionTarget.LAN_ONLY
        )
        assertFalse(PipelineOrchestrator.canRunStagesInParallel(missingLanSettings, listOf(lanTranslate)))
    }

    @Test
    fun parseCustomReplyOutput_supportsPipeThreeColumnAndRawFallback() {
        val pipeParsed = ResponseParser.parseCustomReplyOutput(
            rawResponse = "<thought>thinking</thought>\nSumimasen, eki wa doko desu ka?|すみません、駅はどこですか？",
            englishInput = "Excuse me, where is the station?",
            targetLanguage = "Japanese",
            languageTag = "ja-JP",
            executedBy = "LOCAL · GPU",
            latencyMs = 240L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertFalse(pipeParsed.isRawFallback)
        assertEquals("Sumimasen, eki wa doko desu ka?", pipeParsed.romanizedText)
        assertEquals("すみません、駅はどこですか？", pipeParsed.nativeText)
        assertEquals("ja-JP", pipeParsed.languageTag)

        val threeColPipe = ResponseParser.parseCustomReplyOutput(
            rawResponse = "Hindi|Dhanyavaad|धन्यवाद",
            englishInput = "Thank you",
            targetLanguage = "Hindi",
            languageTag = "hi-IN",
            executedBy = "LAN · Phone2",
            latencyMs = 180L,
            mode = OutputFormatMode.PIPE_DELIMITED
        )
        assertFalse(threeColPipe.isRawFallback)
        assertEquals("Dhanyavaad", threeColPipe.romanizedText)
        assertEquals("धन्यवाद", threeColPipe.nativeText)

        val freeformParsed = ResponseParser.parseCustomReplyOutput(
            rawResponse = "Arigatou gozaimasu",
            englishInput = "Thank you very much",
            targetLanguage = "Japanese",
            languageTag = "ja-JP",
            executedBy = "LOCAL · CPU",
            latencyMs = 300L,
            mode = OutputFormatMode.FREEFORM_TEXT
        )
        assertTrue(freeformParsed.isRawFallback)
        assertEquals("Arigatou gozaimasu", freeformParsed.romanizedText)
    }

    @Test
    fun chatHistoryRepository_persistsSlicesLastNAndFormatsContextPrompt() = runTest {
        val historyFile = File(tempFolder.root, "test_history.json")
        val repo = ChatHistoryRepository(historyFile)

        repo.appendMessage(ChatSpeaker.SPEAKER, "Japanese", "ja-JP", "いらっしゃいませ", "Irasshaimase", "Welcome!")
        repo.appendMessage(ChatSpeaker.YOU, "Japanese", "ja-JP", "二人です", "Futari desu", "Table for two.")
        repo.appendMessage(ChatSpeaker.SPEAKER, "Japanese", "ja-JP", "禁煙席ですか？", "Kin'en-seki desu ka?", "Non-smoking seat?")

        // Verify disk persistence by constructing a second instance on the same file
        val reloaded = ChatHistoryRepository(historyFile)
        assertEquals(3, reloaded.messages.value.size)

        val lastTwo = reloaded.getLastN(2)
        assertEquals(2, lastTwo.size)
        assertEquals(ChatSpeaker.YOU, lastTwo[0].speaker)
        assertEquals(ChatSpeaker.SPEAKER, lastTwo[1].speaker)

        val formatted = PromptTemplates.formatChatHistory(lastTwo)
        assertTrue(formatted.contains("You (Japanese)"))
        assertTrue(formatted.contains("Speaker (Japanese)"))

        val prompt = PromptTemplates.renderContextRecommendPrompt(
            template = PromptTemplates.DEFAULT_CONTEXT_RECOMMEND_PIPE,
            targetLanguage = "Japanese",
            chatHistoryBlock = formatted
        )
        assertTrue(prompt.contains("Table for two."))
        assertTrue(prompt.contains("Non-smoking seat?"))

        reloaded.deleteMessage(lastTwo[0].id)
        assertEquals(2, reloaded.messages.value.size)

        reloaded.clearHistory()
        assertTrue(reloaded.messages.value.isEmpty())
    }
}
