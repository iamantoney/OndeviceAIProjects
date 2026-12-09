package com.example.mesh

import android.util.Base64
import com.example.data.ChatMessage
import com.example.data.ClusterPeer
import com.example.data.NodeRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class RemoteInferenceResponse(
    val rawOutput: String,
    val latencyMs: Long,
    val deviceName: String,
    val detectedLanguage: String = "",
    val asrEngine: String = ""
)

data class PeerHealthResult(
    val isHealthy: Boolean,
    val pingMs: Long,
    val deviceName: String,
    val role: NodeRole,
    val modelName: String,
    val asrEngine: String = "",
    val supportsStreaming: Boolean = true
)

class MeshLanClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val pingClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .build()

    private val inferenceClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun pingPeer(peer: ClusterPeer): PeerHealthResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        runCatching {
            val request = Request.Builder()
                .url("${peer.endpoint}/health")
                .get()
                .build()
            pingClient.newCall(request).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (!response.isSuccessful) {
                    return@withContext PeerHealthResult(
                        isHealthy = false,
                        pingMs = elapsed,
                        deviceName = peer.deviceName,
                        role = peer.role,
                        modelName = peer.modelName,
                        asrEngine = peer.asrEngine,
                        supportsStreaming = peer.supportsStreaming
                    )
                }
                val json = JSONObject(response.body?.string().orEmpty())
                PeerHealthResult(
                    isHealthy = true,
                    pingMs = elapsed,
                    deviceName = json.optString("device").ifBlank { peer.deviceName },
                    role = NodeRole.fromWire(json.optString("role").ifBlank { peer.role.wireValue }),
                    modelName = json.optString("model").ifBlank { peer.modelName },
                    asrEngine = json.optString("asr_engine"),
                    supportsStreaming = json.optBoolean("streaming", false)
                )
            }
        }.getOrElse {
            PeerHealthResult(
                isHealthy = false,
                pingMs = System.currentTimeMillis() - start,
                deviceName = peer.deviceName,
                role = peer.role,
                modelName = peer.modelName,
                asrEngine = peer.asrEngine,
                supportsStreaming = peer.supportsStreaming
            )
        }
    }

    suspend fun remoteTranscribe(
        peer: ClusterPeer,
        wavBytes: ByteArray,
        prompt: String,
        languageCode: String = "auto",
        disableThinking: Boolean = true
    ): RemoteInferenceResponse = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("audio_base64", Base64.encodeToString(wavBytes, Base64.NO_WRAP))
            put("prompt", prompt)
            put("language_code", languageCode)
            put("disable_thinking", disableThinking)
        }
        postInference(peer, "/transcribe", payload)
    }

    suspend fun remoteGenerateText(
        peer: ClusterPeer,
        endpointPath: String,
        prompt: String,
        systemInstruction: String,
        temperature: Double,
        maxOutputTokens: Int = 160,
        disableThinking: Boolean = true
    ): RemoteInferenceResponse = withContext(Dispatchers.IO) {
        val payload = buildTextPayload(prompt, systemInstruction, temperature, maxOutputTokens, disableThinking)
        postInference(peer, endpointPath, payload)
    }

    /**
     * Streams tokens over Server-Sent Events (SSE) from `${endpointPath}/stream` on a Worker phone.
     * Automatically falls back to the non-streaming JSON endpoint if the peer returns 404 or doesn't support SSE.
     */
    suspend fun remoteGenerateTextStreaming(
        peer: ClusterPeer,
        endpointPath: String,
        prompt: String,
        systemInstruction: String,
        temperature: Double,
        maxOutputTokens: Int = 160,
        disableThinking: Boolean = true,
        onTokenChunk: suspend (String) -> Unit
    ): RemoteInferenceResponse = withContext(Dispatchers.IO) {
        val payload = buildTextPayload(prompt, systemInstruction, temperature, maxOutputTokens, disableThinking)
        if (!peer.supportsStreaming) {
            return@withContext postInference(peer, endpointPath, payload)
        }

        val start = System.currentTimeMillis()
        val request = Request.Builder()
            .url("${peer.endpoint}$endpointPath/stream")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        val call = inferenceClient.newCall(request)
        call.execute().use { response ->
            if (response.code == 404) {
                // Backward compatibility with workers without SSE streaming
                return@withContext postInference(peer, endpointPath, payload)
            }
            if (!response.isSuccessful) {
                val rawErr = response.body?.string().orEmpty()
                val err = runCatching { JSONObject(rawErr).optString("error") }.getOrNull()
                    .orEmpty()
                    .ifBlank { "HTTP ${response.code}" }
                throw IllegalStateException("LAN peer ${peer.deviceName} failed: $err")
            }

            val body = response.body ?: throw IllegalStateException("Empty stream from ${peer.deviceName}")
            val assembled = StringBuilder()
            var finalOutput: String? = null
            var deviceName = peer.deviceName

            BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8)).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val dataStr = line.removePrefix("data:").trim()
                    if (dataStr.isEmpty()) continue

                    val obj = runCatching { JSONObject(dataStr) }.getOrNull() ?: continue
                    val err = obj.optString("error")
                    if (err.isNotBlank()) {
                        throw IllegalStateException("LAN peer ${peer.deviceName}: $err")
                    }

                    val delta = obj.optString("delta")
                    if (delta.isNotEmpty()) {
                        assembled.append(delta)
                        onTokenChunk(delta)
                    }

                    if (obj.optBoolean("done", false)) {
                        val raw = obj.optString("raw_output")
                        if (raw.isNotBlank()) finalOutput = raw
                        val dev = obj.optString("device")
                        if (dev.isNotBlank()) deviceName = dev
                        break
                    }
                }
            }

            val elapsed = System.currentTimeMillis() - start
            RemoteInferenceResponse(
                rawOutput = finalOutput ?: assembled.toString().trim(),
                latencyMs = elapsed,
                deviceName = deviceName
            )
        }
    }

    /**
     * Dispatches the last N chat history turns to a specific LAN worker peer's /context-reply/stream
     * (or /context-reply) endpoint so that device can recommend context-aware spoken responses.
     */
    suspend fun remoteContextReply(
        peer: ClusterPeer,
        history: List<ChatMessage>,
        targetLanguage: String,
        prompt: String,
        systemInstruction: String,
        temperature: Double,
        maxOutputTokens: Int = 180,
        disableThinking: Boolean = true,
        enableStreaming: Boolean = true,
        onTokenChunk: suspend (String) -> Unit = {}
    ): RemoteInferenceResponse = withContext(Dispatchers.IO) {
        val payload = buildTextPayload(prompt, systemInstruction, temperature, maxOutputTokens, disableThinking).apply {
            put("target_language", targetLanguage)
            val arr = JSONArray()
            history.forEach { msg ->
                arr.put(
                    JSONObject().apply {
                        put("speaker", msg.speaker.label)
                        put("language", msg.languageName)
                        put("language_tag", msg.languageTag)
                        put("native", msg.nativeText)
                        put("romanized", msg.romanizedText)
                        put("english", msg.englishText)
                        put("timestamp_ms", msg.timestampMs)
                    }
                )
            }
            put("history", arr)
        }

        if (!enableStreaming || !peer.supportsStreaming) {
            return@withContext postInference(peer, "/context-reply", payload)
        }

        val start = System.currentTimeMillis()
        val request = Request.Builder()
            .url("${peer.endpoint}/context-reply/stream")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        inferenceClient.newCall(request).execute().use { response ->
            if (response.code == 404) {
                // Backward compatibility with workers running an earlier build without /context-reply
                return@withContext remoteGenerateTextStreaming(
                    peer = peer,
                    endpointPath = "/replies",
                    prompt = prompt,
                    systemInstruction = systemInstruction,
                    temperature = temperature,
                    maxOutputTokens = maxOutputTokens,
                    disableThinking = disableThinking,
                    onTokenChunk = onTokenChunk
                )
            }
            if (!response.isSuccessful) {
                val rawErr = response.body?.string().orEmpty()
                val err = runCatching { JSONObject(rawErr).optString("error") }.getOrNull()
                    .orEmpty()
                    .ifBlank { "HTTP ${response.code}" }
                throw IllegalStateException("LAN peer ${peer.deviceName} failed: $err")
            }

            val body = response.body ?: throw IllegalStateException("Empty stream from ${peer.deviceName}")
            val assembled = StringBuilder()
            var finalOutput: String? = null
            var deviceName = peer.deviceName

            BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8)).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val dataStr = line.removePrefix("data:").trim()
                    if (dataStr.isEmpty()) continue

                    val obj = runCatching { JSONObject(dataStr) }.getOrNull() ?: continue
                    val err = obj.optString("error")
                    if (err.isNotBlank()) {
                        throw IllegalStateException("LAN peer ${peer.deviceName}: $err")
                    }

                    val delta = obj.optString("delta")
                    if (delta.isNotEmpty()) {
                        assembled.append(delta)
                        onTokenChunk(delta)
                    }

                    if (obj.optBoolean("done", false)) {
                        val raw = obj.optString("raw_output")
                        if (raw.isNotBlank()) finalOutput = raw
                        val dev = obj.optString("device")
                        if (dev.isNotBlank()) deviceName = dev
                        break
                    }
                }
            }

            RemoteInferenceResponse(
                rawOutput = finalOutput ?: assembled.toString().trim(),
                latencyMs = System.currentTimeMillis() - start,
                deviceName = deviceName
            )
        }
    }

    private fun buildTextPayload(
        prompt: String,
        systemInstruction: String,
        temperature: Double,
        maxOutputTokens: Int,
        disableThinking: Boolean
    ): JSONObject = JSONObject().apply {
        put("prompt", prompt)
        put("system_instruction", systemInstruction)
        put("temperature", temperature)
        put("max_tokens", maxOutputTokens)
        put("disable_thinking", disableThinking)
    }

    private fun postInference(
        peer: ClusterPeer,
        endpointPath: String,
        payload: JSONObject
    ): RemoteInferenceResponse {
        val start = System.currentTimeMillis()
        val request = Request.Builder()
            .url("${peer.endpoint}$endpointPath")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        inferenceClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            if (!response.isSuccessful) {
                val err = json?.optString("error").orEmpty().ifBlank { "HTTP ${response.code}" }
                throw IllegalStateException("LAN peer ${peer.deviceName} failed: $err")
            }
            val output = json?.optString("raw_output").orEmpty()
            val device = json?.optString("device").orEmpty().ifBlank { peer.deviceName }
            val detectedLang = json?.optString("detected_language").orEmpty()
            val asrEngine = json?.optString("asr_engine").orEmpty()
            val elapsed = System.currentTimeMillis() - start
            return RemoteInferenceResponse(
                rawOutput = output,
                latencyMs = elapsed,
                deviceName = device,
                detectedLanguage = detectedLang,
                asrEngine = asrEngine
            )
        }
    }
}
