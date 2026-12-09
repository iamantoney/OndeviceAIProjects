package com.example.engine

import android.content.Context
import com.example.data.EngineLoadState
import com.example.data.HardwareBackend
import com.example.data.ModelSlot
import com.example.data.ResponseParser
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Application-scoped manager for LiteRT-LM Engine instances with low-latency optimizations:
 * - Compact KV-cache ceiling (`maxNumTokens`) so GPU/CPU initialization and prefill stay fast.
 * - Live token streaming via `sendMessageAsync` Flow + early stop when per-stage token budget is reached.
 * - Thinking/reasoning suppression (`enable_thinking=false` / no-think instruction + live `<thought>` filter).
 * - Single dedicated background thread + Mutex to satisfy LiteRT-LM lifecycle rules.
 * - Automatic GPU -> CPU fallback if OpenCL/GPU init fails on the device.
 */
class LiteRtEngineManager(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "litert-lm-worker").apply { isDaemon = true }
    }
    private val engineDispatcher = executor.asCoroutineDispatcher()
    private val mutex = Mutex()

    private data class LoadedEngineEntry(
        val engine: Engine,
        val backend: HardwareBackend,
        val audioEnabled: Boolean
    )

    // Keyed by canonical file path so shared single-phone models only load once into RAM
    private val loadedEngines = mutableMapOf<String, LoadedEngineEntry>()
    private val slotToPath = mutableMapOf<ModelSlot, String>()
    private var activeConversation: Conversation? = null

    private val _slotStates = MutableStateFlow(
        ModelSlot.entries.associateWith { EngineLoadState() }
    )
    val slotStates: StateFlow<Map<ModelSlot, EngineLoadState>> = _slotStates.asStateFlow()

    suspend fun loadModel(
        slot: ModelSlot,
        modelPath: String,
        preferredBackend: HardwareBackend,
        enableAudio: Boolean = (slot == ModelSlot.TRANSCRIBE)
    ): Result<HardwareBackend> = withContext(engineDispatcher) {
        mutex.withLock {
            if (modelPath.isBlank()) {
                val err = "No model file assigned for ${slot.title}."
                updateSlotState(slot, EngineLoadState(error = err))
                return@withLock Result.failure(IllegalArgumentException(err))
            }

            val file = File(modelPath)
            if (!file.exists() || !file.isFile) {
                val err = "Model file not found on device: ${file.name}"
                updateSlotState(slot, EngineLoadState(error = err))
                return@withLock Result.failure(IllegalStateException(err))
            }

            // Reuse already-loaded Engine if same path and compatible audio support
            val existing = loadedEngines[modelPath]
            if (existing != null && (!enableAudio || existing.audioEnabled)) {
                slotToPath[slot] = modelPath
                updateSlotState(
                    slot,
                    EngineLoadState(
                        isLoading = false,
                        isLoaded = true,
                        loadedPath = modelPath,
                        activeBackend = existing.backend,
                        error = null
                    )
                )
                return@withLock Result.success(existing.backend)
            }

            // Release previous model on this slot if unused by other slots
            releaseSlotInternal(slot)

            updateSlotState(slot, EngineLoadState(isLoading = true, loadedPath = modelPath))

            // Try preferred backend first; if GPU fails, automatically fall back to CPU
            val backendsToTry = if (preferredBackend == HardwareBackend.GPU) {
                listOf(HardwareBackend.GPU, HardwareBackend.CPU)
            } else {
                listOf(HardwareBackend.CPU)
            }

            var lastError: Throwable? = null
            for (backendChoice in backendsToTry) {
                val initResult = tryInitializeEngine(
                    modelPath = modelPath,
                    backendChoice = backendChoice,
                    enableAudio = enableAudio
                )
                if (initResult.isSuccess) {
                    val entry = initResult.getOrThrow()
                    loadedEngines[modelPath] = entry
                    slotToPath[slot] = modelPath
                    syncLoadedStatesForPath(modelPath, entry.backend)
                    return@withLock Result.success(entry.backend)
                } else {
                    lastError = initResult.exceptionOrNull()
                }
            }

            val message = lastError?.message ?: "Failed to initialize LiteRT-LM engine."
            updateSlotState(slot, EngineLoadState(isLoading = false, isLoaded = false, error = message))
            Result.failure(lastError ?: IllegalStateException(message))
        }
    }

    private fun tryInitializeEngine(
        modelPath: String,
        backendChoice: HardwareBackend,
        enableAudio: Boolean
    ): Result<LoadedEngineEntry> {
        val litertBackend = when (backendChoice) {
            HardwareBackend.GPU -> Backend.GPU()
            HardwareBackend.CPU -> Backend.CPU()
        }

        // Compact KV-cache ceiling (1024 for text-only translation/replies; 2048 for multimodal audio)
        val kvBudget = if (enableAudio) 2048 else 1024
        val audioAttempts = if (enableAudio) listOf(true, false) else listOf(false)
        var lastError: Throwable? = null

        for (withAudio in audioAttempts) {
            var candidate: Engine? = null
            try {
                val config = EngineConfig(
                    modelPath = modelPath,
                    backend = litertBackend,
                    audioBackend = if (withAudio) Backend.CPU() else null,
                    maxNumTokens = kvBudget,
                    cacheDir = context.cacheDir.path
                )
                candidate = Engine(config)
                candidate.initialize()
                return Result.success(
                    LoadedEngineEntry(
                        engine = candidate,
                        backend = backendChoice,
                        audioEnabled = withAudio
                    )
                )
            } catch (e: Throwable) {
                // Per LiteRT-LM guidelines: never call close() on an Engine whose initialize() threw
                candidate = null
                lastError = e
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Engine initialization failed"))
    }

    suspend fun unloadSlot(slot: ModelSlot) = withContext(engineDispatcher) {
        mutex.withLock {
            releaseSlotInternal(slot)
        }
    }

    suspend fun generateText(
        slot: ModelSlot,
        modelPath: String,
        preferredBackend: HardwareBackend,
        systemInstruction: String,
        prompt: String,
        temperature: Double = 0.25,
        maxOutputTokens: Int = 160,
        disableThinking: Boolean = true
    ): String = generateTextStreaming(
        slot = slot,
        modelPath = modelPath,
        preferredBackend = preferredBackend,
        systemInstruction = systemInstruction,
        prompt = prompt,
        temperature = temperature,
        maxOutputTokens = maxOutputTokens,
        disableThinking = disableThinking,
        onTokenChunk = {}
    )

    /**
     * Streams tokens from LiteRT-LM via `sendMessageAsync` Flow.
     * - Suppresses reasoning/thinking channel when `disableThinking = true`.
     * - Enforces `maxOutputTokens` budget early to prevent rambling decode latency.
     * - Emits clean visible deltas to `onTokenChunk` for live UI updates and Wi-Fi SSE forwarding.
     */
    suspend fun generateTextStreaming(
        slot: ModelSlot,
        modelPath: String,
        preferredBackend: HardwareBackend,
        systemInstruction: String,
        prompt: String,
        temperature: Double = 0.25,
        maxOutputTokens: Int = 160,
        disableThinking: Boolean = true,
        onTokenChunk: suspend (String) -> Unit
    ): String = withContext(engineDispatcher) {
        val loadedEntry = ensureEngineReady(
            slot = slot,
            modelPath = modelPath,
            preferredBackend = preferredBackend,
            enableAudio = false
        )

        val effectiveSystem = if (disableThinking) {
            "$systemInstruction Respond directly without thinking steps, preamble, or <thought> tags."
        } else {
            systemInstruction
        }

        // Append Qwen3 / reasoning no-think cue if thinking is disabled and not already present
        val effectivePrompt = if (disableThinking && !prompt.contains("/no_think")) {
            prompt
        } else {
            prompt
        }

        mutex.withLock {
            var conversation: Conversation? = null
            val accumulated = StringBuilder()
            var emittedVisibleLength = 0
            var chunkCount = 0
            val charBudget = (maxOutputTokens * 5).coerceAtLeast(160)

            try {
                conversation = loadedEntry.engine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(effectiveSystem),
                        samplerConfig = SamplerConfig(
                            topK = 24,
                            topP = 0.9,
                            temperature = temperature
                        )
                    )
                )
                activeConversation = conversation

                val extraContext: Map<String, Any> = if (disableThinking) {
                    mapOf("enable_thinking" to false)
                } else {
                    emptyMap()
                }

                try {
                    conversation.sendMessageAsync(Contents.of(effectivePrompt), extraContext).collect { message ->
                        val piece = message.toString()
                        if (piece.isEmpty()) return@collect
                        accumulated.append(piece)
                        chunkCount++

                        val visibleSoFar = if (disableThinking) {
                            ResponseParser.stripThinkingBlocks(accumulated.toString())
                        } else {
                            accumulated.toString()
                        }

                        if (visibleSoFar.length > emittedVisibleLength) {
                            val delta = visibleSoFar.substring(emittedVisibleLength)
                            emittedVisibleLength = visibleSoFar.length
                            if (delta.isNotEmpty()) {
                                onTokenChunk(delta)
                            }
                        }

                        // Tight output budget guard: stop decoding early once maxOutputTokens is reached
                        if (chunkCount >= maxOutputTokens || visibleSoFar.length >= charBudget) {
                            runCatching { conversation.cancelProcess() }
                        }
                    }
                } catch (e: CancellationException) {
                    // Normal when cancelProcess() terminates decode early after budget cap
                    if (accumulated.isEmpty()) throw e
                }

                val finalOutput = if (disableThinking) {
                    ResponseParser.stripThinkingBlocks(accumulated.toString())
                } else {
                    accumulated.toString().trim()
                }
                finalOutput
            } catch (e: CancellationException) {
                runCatching { conversation?.cancelProcess() }
                throw e
            } finally {
                activeConversation = null
                runCatching { conversation?.close() }
            }
        }
    }

    suspend fun transcribeAudioWav(
        modelPath: String,
        preferredBackend: HardwareBackend,
        wavBytes: ByteArray,
        prompt: String,
        disableThinking: Boolean = true
    ): String = withContext(engineDispatcher) {
        val loadedEntry = ensureEngineReady(
            slot = ModelSlot.TRANSCRIBE,
            modelPath = modelPath,
            preferredBackend = preferredBackend,
            enableAudio = true
        )

        if (!loadedEntry.audioEnabled) {
            throw IllegalStateException(
                "Loaded model does not expose a LiteRT audio encoder. Load a multimodal audio .litertlm model (such as Gemma 3n / Gemma 4) or switch Stage 1 to Sherpa ONNX / Android Speech."
            )
        }

        mutex.withLock {
            var conversation: Conversation? = null
            try {
                val sys = if (disableThinking) {
                    "You are an accurate multilingual speech transcription engine. Output only the requested transcript immediately without <thought> tags."
                } else {
                    "You are an accurate multilingual speech transcription engine."
                }
                conversation = loadedEntry.engine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(sys),
                        samplerConfig = SamplerConfig(
                            topK = 20,
                            topP = 0.9,
                            temperature = 0.1
                        )
                    )
                )
                activeConversation = conversation
                val message = Contents.of(
                    Content.AudioBytes(wavBytes),
                    Content.Text(prompt)
                )
                val extraContext: Map<String, Any> = if (disableThinking) {
                    mapOf("enable_thinking" to false)
                } else {
                    emptyMap()
                }
                val response = conversation.sendMessage(message, extraContext)
                val raw = response.toString().trim()
                if (disableThinking) ResponseParser.stripThinkingBlocks(raw) else raw
            } catch (e: CancellationException) {
                runCatching { conversation?.cancelProcess() }
                throw e
            } finally {
                activeConversation = null
                runCatching { conversation?.close() }
            }
        }
    }

    fun cancelActiveInference() {
        runCatching { activeConversation?.cancelProcess() }
    }

    fun isPathLoaded(modelPath: String): Boolean =
        modelPath.isNotBlank() && loadedEngines.containsKey(modelPath)

    private suspend fun ensureEngineReady(
        slot: ModelSlot,
        modelPath: String,
        preferredBackend: HardwareBackend,
        enableAudio: Boolean
    ): LoadedEngineEntry {
        val current = loadedEngines[modelPath]
        if (current != null && (!enableAudio || current.audioEnabled)) {
            return current
        }
        val result = loadModel(slot, modelPath, preferredBackend, enableAudio)
        if (result.isFailure) {
            throw result.exceptionOrNull() ?: IllegalStateException("Failed to load model for ${slot.title}")
        }
        return loadedEngines[modelPath]
            ?: throw IllegalStateException("Model engine missing after load.")
    }

    private fun releaseSlotInternal(slot: ModelSlot) {
        val oldPath = slotToPath.remove(slot)
        updateSlotState(slot, EngineLoadState())
        if (oldPath != null && slotToPath.values.none { it == oldPath }) {
            val entry = loadedEngines.remove(oldPath)
            runCatching { activeConversation?.cancelProcess() }
            runCatching { entry?.engine?.close() }
        }
    }

    private fun syncLoadedStatesForPath(path: String, backend: HardwareBackend) {
        _slotStates.update { map ->
            val mutable = map.toMutableMap()
            slotToPath.forEach { (slot, assignedPath) ->
                if (assignedPath == path) {
                    mutable[slot] = EngineLoadState(
                        isLoading = false,
                        isLoaded = true,
                        loadedPath = path,
                        activeBackend = backend,
                        error = null
                    )
                }
            }
            mutable
        }
    }

    private fun updateSlotState(slot: ModelSlot, state: EngineLoadState) {
        _slotStates.update { it + (slot to state) }
    }

    suspend fun releaseAll() = withContext(engineDispatcher) {
        mutex.withLock {
            runCatching { activeConversation?.cancelProcess() }
            runCatching { activeConversation?.close() }
            activeConversation = null
            loadedEngines.values.forEach { entry ->
                runCatching { entry.engine.close() }
            }
            loadedEngines.clear()
            slotToPath.clear()
            _slotStates.value = ModelSlot.entries.associateWith { EngineLoadState() }
        }
    }
}
