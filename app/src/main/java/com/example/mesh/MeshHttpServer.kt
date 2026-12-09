package com.example.mesh

import android.os.Build
import android.util.Base64
import com.example.data.AppSettings
import com.example.data.AsrMode
import com.example.data.ModelSlot
import com.example.data.NodeRole
import com.example.engine.LiteRtEngineManager
import com.example.engine.SherpaOnnxAsrManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

data class WorkerServerStats(
    val isRunning: Boolean = false,
    val port: Int = 8766,
    val requestsServed: Int = 0,
    val lastActivity: String = "Idle — waiting for Coordinator requests"
)

/**
 * Compact, zero-bloat coroutine HTTP/1.1 + SSE streaming server for Worker phones on local Wi-Fi LAN.
 * Exposes:
 * - GET  /health              (Node role, model, Sherpa/LiteRT ASR engine, streaming=true)
 * - POST /transcribe          (16kHz WAV -> Sherpa-ONNX Whisper/Moonshine/SenseVoice OR LiteRT Audio)
 * - POST /translate           (Standard JSON response)
 * - POST /translate/stream    (Real-time text/event-stream SSE token streaming)
 * - POST /replies             (Standard JSON response)
 * - POST /replies/stream      (Real-time text/event-stream SSE token streaming)
 * - POST /context-reply       (Last-N chat history -> context-aware recommended replies)
 * - POST /context-reply/stream(Real-time SSE streaming context-aware recommended replies)
 */
class MeshHttpServer(
    private val engineManager: LiteRtEngineManager,
    private val sherpaAsrManager: SherpaOnnxAsrManager,
    private val currentSettingsProvider: () -> AppSettings
) {
    private var serverSocket: ServerSocket? = null
    private var serverScope: CoroutineScope? = null
    private var acceptJob: Job? = null

    private val _stats = MutableStateFlow(WorkerServerStats())
    val stats: StateFlow<WorkerServerStats> = _stats.asStateFlow()

    fun start(port: Int) {
        stop()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serverScope = scope
        val socket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
        serverSocket = socket
        _stats.value = WorkerServerStats(
            isRunning = true,
            port = port,
            requestsServed = 0,
            lastActivity = "Listening on port $port (SSE ready)"
        )

        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    handleClient(client)
                }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        serverScope?.cancel()
        serverScope = null
        _stats.value = _stats.value.copy(
            isRunning = false,
            lastActivity = "Worker stopped"
        )
    }

    private suspend fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 120_000
            sock.tcpNoDelay = true // Flush SSE token chunks with minimal Wi-Fi latency
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()

            val requestLine = readLineCrlf(input) ?: return
            val parts = requestLine.trim().split(" ")
            if (parts.size < 2) {
                writeJsonResponse(output, 400, "Bad Request", JSONObject().put("error", "Malformed request"))
                return
            }
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore("?")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineCrlf(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyBytes = if (contentLength > 0) readExactBytes(input, contentLength) else ByteArray(0)
            val bodyText = bodyBytes.toString(StandardCharsets.UTF_8)

            try {
                when {
                    method == "GET" && path == "/health" -> handleHealth(output)
                    method == "POST" && path == "/transcribe" -> handleTranscribe(output, bodyText)
                    method == "POST" && path == "/translate" -> handleTextStage(output, ModelSlot.TRANSLATE, bodyText, stream = false)
                    method == "POST" && path == "/translate/stream" -> handleTextStage(output, ModelSlot.TRANSLATE, bodyText, stream = true)
                    method == "POST" && path == "/replies" -> handleTextStage(output, ModelSlot.REPLY, bodyText, stream = false)
                    method == "POST" && path == "/replies/stream" -> handleTextStage(output, ModelSlot.REPLY, bodyText, stream = true)
                    method == "POST" && path == "/context-reply" -> handleContextReply(output, bodyText, stream = false)
                    method == "POST" && path == "/context-reply/stream" -> handleContextReply(output, bodyText, stream = true)
                    else -> writeJsonResponse(
                        output,
                        404,
                        "Not Found",
                        JSONObject().put("error", "Unknown endpoint: $method $path")
                    )
                }
            } catch (e: Throwable) {
                runCatching {
                    writeJsonResponse(
                        output,
                        500,
                        "Internal Server Error",
                        JSONObject().put("error", e.message ?: "Worker inference error")
                    )
                }
            }
        }
    }

    private fun handleHealth(output: OutputStream) {
        val settings = currentSettingsProvider()
        val activeSlot = roleToSlot(settings.nodeRole)
        val useSherpa = activeSlot == ModelSlot.TRANSCRIBE &&
            (settings.asrMode == AsrMode.SHERPA_ONNX || (settings.isSherpaAssigned && !settings.transcribeModel.isAssigned))

        val modelName = when {
            useSherpa -> settings.sherpaModelName
            activeSlot != null -> settings.effectiveModelDisplayName(activeSlot)
            else -> ""
        }
        val loaded = when {
            useSherpa -> sherpaAsrManager.isDirLoaded(settings.sherpaModelDir)
            activeSlot != null -> engineManager.isPathLoaded(settings.effectiveModelPath(activeSlot))
            else -> false
        }
        val asrEngine = if (activeSlot == ModelSlot.TRANSCRIBE) {
            if (useSherpa) "SHERPA_ONNX" else "LITERT_AUDIO"
        } else {
            ""
        }

        val resp = JSONObject().apply {
            put("status", "ok")
            put("device", Build.MODEL ?: "Android Worker")
            put("role", settings.nodeRole.wireValue)
            put("model", modelName)
            put("loaded", loaded)
            put("asr_engine", asrEngine)
            put("streaming", true)
        }
        writeJsonResponse(output, 200, "OK", resp)
    }

    private suspend fun handleTranscribe(output: OutputStream, bodyText: String) {
        val settings = currentSettingsProvider()
        if (settings.nodeRole != NodeRole.WORKER_TRANSCRIBE && settings.nodeRole != NodeRole.COORDINATOR) {
            writeJsonResponse(
                output,
                503,
                "Service Unavailable",
                JSONObject().put("error", "Node role is ${settings.nodeRole.label}, not Transcribe.")
            )
            return
        }

        val req = JSONObject(bodyText)
        val audioB64 = req.optString("audio_base64")
        val prompt = req.optString("prompt").ifBlank { settings.promptConfig.transcribeAudioPrompt }
        val languageCode = req.optString("language_code").ifBlank { settings.selectedLanguageCode }
        val disableThinking = req.optBoolean("disable_thinking", settings.disableThinkingMode)

        if (audioB64.isBlank()) {
            writeJsonResponse(output, 400, "Bad Request", JSONObject().put("error", "Missing audio_base64"))
            return
        }
        val wavBytes = Base64.decode(audioB64, Base64.DEFAULT)

        val useSherpa = (settings.asrMode == AsrMode.SHERPA_ONNX && settings.isSherpaAssigned) ||
            (settings.isSherpaAssigned && !settings.transcribeModel.isAssigned)

        if (useSherpa) {
            updateActivity("Sherpa-ONNX transcribing ${wavBytes.size / 1024} KB audio...")
            val result = sherpaAsrManager.transcribeWav(
                modelDir = settings.sherpaModelDir,
                preferredType = settings.sherpaModelType,
                languageCode = languageCode,
                wavBytes = wavBytes
            )
            recordCompleted("Sherpa ${result.modelType.label} transcribed in ${result.latencyMs}ms")
            val resp = JSONObject().apply {
                put("raw_output", result.text)
                put("detected_language", result.detectedLanguageCode)
                put("asr_engine", "SHERPA_${result.modelType.label.uppercase()}")
                put("latency_ms", result.latencyMs)
                put("device", Build.MODEL ?: "Android Worker")
            }
            writeJsonResponse(output, 200, "OK", resp)
            return
        }

        val modelPath = settings.transcribeModel.filePath
        if (modelPath.isBlank()) {
            writeJsonResponse(
                output,
                503,
                "Service Unavailable",
                JSONObject().put("error", "No Sherpa-ONNX or LiteRT audio model assigned on this Transcribe worker.")
            )
            return
        }

        val startMs = System.currentTimeMillis()
        updateActivity("LiteRT transcribing ${wavBytes.size / 1024} KB audio...")
        val rawOutput = engineManager.transcribeAudioWav(
            modelPath = modelPath,
            preferredBackend = settings.hardwareBackend,
            wavBytes = wavBytes,
            prompt = prompt,
            disableThinking = disableThinking
        )
        val elapsed = System.currentTimeMillis() - startMs
        recordCompleted("LiteRT audio transcribed in ${elapsed}ms")

        val resp = JSONObject().apply {
            put("raw_output", rawOutput)
            put("asr_engine", "LITERT_AUDIO")
            put("latency_ms", elapsed)
            put("device", Build.MODEL ?: "Android Worker")
        }
        writeJsonResponse(output, 200, "OK", resp)
    }

    private suspend fun handleTextStage(
        output: OutputStream,
        slot: ModelSlot,
        bodyText: String,
        stream: Boolean
    ) {
        val settings = currentSettingsProvider()
        val req = JSONObject(bodyText)
        val prompt = req.optString("prompt")
        val systemInstruction = req.optString("system_instruction").ifBlank {
            "You are a concise, accurate multilingual AI assistant."
        }
        val defaultTemp = if (slot == ModelSlot.TRANSLATE) 0.2 else 0.55
        val temperature = req.optDouble("temperature", defaultTemp)
        val defaultMaxTokens = if (slot == ModelSlot.TRANSLATE) {
            settings.translateMaxTokens
        } else {
            settings.repliesMaxTokens
        }
        val maxOutputTokens = req.optInt("max_tokens", defaultMaxTokens).coerceIn(32, 1024)
        val disableThinking = req.optBoolean("disable_thinking", settings.disableThinkingMode)

        if (prompt.isBlank()) {
            writeJsonResponse(output, 400, "Bad Request", JSONObject().put("error", "Missing prompt"))
            return
        }
        val modelPath = settings.effectiveModelPath(slot)
        if (modelPath.isBlank()) {
            writeJsonResponse(
                output,
                503,
                "Service Unavailable",
                JSONObject().put("error", "No LiteRT model assigned for ${slot.title} on this worker.")
            )
            return
        }

        val startMs = System.currentTimeMillis()
        val deviceName = Build.MODEL ?: "Android Worker"

        if (!stream) {
            updateActivity("Running ${slot.stageCode} inference...")
            val rawOutput = engineManager.generateText(
                slot = slot,
                modelPath = modelPath,
                preferredBackend = settings.hardwareBackend,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                disableThinking = disableThinking
            )
            val elapsed = System.currentTimeMillis() - startMs
            recordCompleted("${slot.stageCode} completed in ${elapsed}ms")

            val resp = JSONObject().apply {
                put("raw_output", rawOutput)
                put("latency_ms", elapsed)
                put("device", deviceName)
            }
            writeJsonResponse(output, 200, "OK", resp)
            return
        }

        // SSE Streaming Response: flush headers immediately, then emit every token delta live
        updateActivity("Streaming ${slot.stageCode} tokens over Wi-Fi...")
        writeSseHeaders(output)

        try {
            val rawOutput = engineManager.generateTextStreaming(
                slot = slot,
                modelPath = modelPath,
                preferredBackend = settings.hardwareBackend,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                disableThinking = disableThinking,
                onTokenChunk = { delta ->
                    val frame = JSONObject().put("delta", delta)
                    writeSseEvent(output, frame)
                }
            )
            val elapsed = System.currentTimeMillis() - startMs
            recordCompleted("${slot.stageCode} streamed in ${elapsed}ms")

            val doneFrame = JSONObject().apply {
                put("done", true)
                put("raw_output", rawOutput)
                put("latency_ms", elapsed)
                put("device", deviceName)
            }
            writeSseEvent(output, doneFrame)
        } catch (e: Throwable) {
            val errFrame = JSONObject().put("error", e.message ?: "Stream inference failed")
            runCatching { writeSseEvent(output, errFrame) }
        }
    }

    private suspend fun handleContextReply(
        output: OutputStream,
        bodyText: String,
        stream: Boolean
    ) {
        val settings = currentSettingsProvider()
        val req = JSONObject(bodyText)
        val historyArr = req.optJSONArray("history")
        val turnsCount = historyArr?.length() ?: 0
        val targetLang = req.optString("target_language").ifBlank { "the conversation language" }

        // Prefer the caller's rendered prompt, or synthesize one from the structured history array
        var prompt = req.optString("prompt")
        if (prompt.isBlank() && historyArr != null && historyArr.length() > 0) {
            val historyLines = buildString {
                for (i in 0 until historyArr.length()) {
                    val item = historyArr.optJSONObject(i) ?: continue
                    val speaker = item.optString("speaker").ifBlank { "Speaker" }
                    val lang = item.optString("language").ifBlank { targetLang }
                    val english = item.optString("english")
                    val romanized = item.optString("romanized")
                    val native = item.optString("native")
                    val body = listOf(english, romanized, native).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    append("$speaker ($lang): $body\n")
                }
            }.trim()
            prompt = com.example.data.PromptTemplates.renderContextRecommendPrompt(
                template = settings.promptConfig.contextRecommendPrompt,
                targetLanguage = targetLang,
                chatHistoryBlock = historyLines,
                mode = settings.promptConfig.outputFormatMode
            )
        }

        if (prompt.isBlank()) {
            writeJsonResponse(output, 400, "Bad Request", JSONObject().put("error", "Missing prompt or chat history"))
            return
        }

        // Resolve whichever text LLM slot this worker device has available (Reply -> Translate -> Transcribe)
        val preferredOrder = when (settings.nodeRole) {
            NodeRole.WORKER_TRANSLATE -> listOf(ModelSlot.TRANSLATE, ModelSlot.REPLY)
            else -> listOf(ModelSlot.REPLY, ModelSlot.TRANSLATE)
        }
        val chosenSlot = preferredOrder.firstOrNull { settings.effectiveModelPath(it).isNotBlank() }
        val modelPath = chosenSlot?.let { settings.effectiveModelPath(it) }.orEmpty()

        if (chosenSlot == null || modelPath.isBlank()) {
            writeJsonResponse(
                output,
                503,
                "Service Unavailable",
                JSONObject().put("error", "No LiteRT LLM assigned on this worker to generate context recommendations.")
            )
            return
        }

        val systemInstruction = req.optString("system_instruction").ifBlank {
            "You recommend 3 concise, context-aware spoken replies based on recent conversation history."
        }
        val temperature = req.optDouble("temperature", 0.55)
        val maxOutputTokens = req.optInt("max_tokens", settings.repliesMaxTokens).coerceIn(48, 1024)
        val disableThinking = req.optBoolean("disable_thinking", settings.disableThinkingMode)
        val startMs = System.currentTimeMillis()
        val deviceName = Build.MODEL ?: "Android Worker"

        if (!stream) {
            updateActivity("Recommending reply from last $turnsCount turns...")
            val rawOutput = engineManager.generateText(
                slot = chosenSlot,
                modelPath = modelPath,
                preferredBackend = settings.hardwareBackend,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                disableThinking = disableThinking
            )
            val elapsed = System.currentTimeMillis() - startMs
            recordCompleted("Context reply ($turnsCount turns) in ${elapsed}ms")
            val resp = JSONObject().apply {
                put("raw_output", rawOutput)
                put("latency_ms", elapsed)
                put("device", deviceName)
            }
            writeJsonResponse(output, 200, "OK", resp)
            return
        }

        updateActivity("Streaming context reply ($turnsCount turns) over Wi-Fi...")
        writeSseHeaders(output)
        try {
            val rawOutput = engineManager.generateTextStreaming(
                slot = chosenSlot,
                modelPath = modelPath,
                preferredBackend = settings.hardwareBackend,
                systemInstruction = systemInstruction,
                prompt = prompt,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                disableThinking = disableThinking,
                onTokenChunk = { delta ->
                    writeSseEvent(output, JSONObject().put("delta", delta))
                }
            )
            val elapsed = System.currentTimeMillis() - startMs
            recordCompleted("Context reply ($turnsCount turns) streamed in ${elapsed}ms")
            val doneFrame = JSONObject().apply {
                put("done", true)
                put("raw_output", rawOutput)
                put("latency_ms", elapsed)
                put("device", deviceName)
            }
            writeSseEvent(output, doneFrame)
        } catch (e: Throwable) {
            runCatching { writeSseEvent(output, JSONObject().put("error", e.message ?: "Context reply stream failed")) }
        }
    }

    private fun roleToSlot(role: NodeRole): ModelSlot? = when (role) {
        NodeRole.WORKER_TRANSCRIBE -> ModelSlot.TRANSCRIBE
        NodeRole.WORKER_TRANSLATE -> ModelSlot.TRANSLATE
        NodeRole.WORKER_REPLY -> ModelSlot.REPLY
        NodeRole.COORDINATOR -> null
    }

    private fun updateActivity(message: String) {
        _stats.value = _stats.value.copy(lastActivity = message)
    }

    private fun recordCompleted(message: String) {
        _stats.value = _stats.value.copy(
            requestsServed = _stats.value.requestsServed + 1,
            lastActivity = message
        )
    }

    private fun readLineCrlf(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString(StandardCharsets.UTF_8.name())
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray {
        val result = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(result, offset, length - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == length) result else result.copyOf(offset)
    }

    private fun writeSseHeaders(output: OutputStream) {
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/event-stream; charset=utf-8\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        output.write(headers)
        output.flush()
    }

    private fun writeSseEvent(output: OutputStream, payload: JSONObject) {
        val line = "data: ${payload}\n\n".toByteArray(StandardCharsets.UTF_8)
        output.write(line)
        output.flush()
    }

    private fun writeJsonResponse(output: OutputStream, statusCode: Int, statusText: String, json: JSONObject) {
        val body = json.toString().toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        output.write(headers)
        output.write(body)
        output.flush()
    }
}
