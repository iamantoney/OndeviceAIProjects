package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.langChatDataStore: DataStore<Preferences> by preferencesDataStore(name = "langchat_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val NODE_ROLE = stringPreferencesKey("node_role")
        val WORKER_PORT = intPreferencesKey("worker_port")
        val ASR_MODE = stringPreferencesKey("asr_mode")
        val HARDWARE_BACKEND = stringPreferencesKey("hardware_backend")
        val SHARED_LOCAL_MODEL = booleanPreferencesKey("shared_local_model")
        val ASR_TARGET = stringPreferencesKey("stage_target_asr")
        val TRANSLATE_TARGET = stringPreferencesKey("stage_target_translate")
        val REPLY_TARGET = stringPreferencesKey("stage_target_reply")
        val SAVE_CHAT_HISTORY = booleanPreferencesKey("save_chat_history")
        val INCLUDE_HISTORY_STAGE3 = booleanPreferencesKey("include_history_stage3")
        val CONTEXT_HISTORY_COUNT = intPreferencesKey("context_history_count")
        val SELECTED_LANG = stringPreferencesKey("selected_language")
        val DARK_THEME_MODE = stringPreferencesKey("dark_theme_mode") // "system", "light", "dark"
        val DOWNLOAD_AUTH_TOKEN = stringPreferencesKey("download_auth_token")

        // Low-latency inference tuning
        val DISABLE_THINKING = booleanPreferencesKey("disable_thinking_mode")
        val ENABLE_LAN_STREAMING = booleanPreferencesKey("enable_lan_streaming")
        val TRANSLATE_MAX_TOKENS = intPreferencesKey("translate_max_tokens")
        val REPLIES_MAX_TOKENS = intPreferencesKey("replies_max_tokens")

        // Sherpa-ONNX Stage 1 ASR model
        val SHERPA_MODEL_DIR = stringPreferencesKey("sherpa_model_dir")
        val SHERPA_MODEL_NAME = stringPreferencesKey("sherpa_model_name")
        val SHERPA_MODEL_SIZE = longPreferencesKey("sherpa_model_size")
        val SHERPA_MODEL_TYPE = stringPreferencesKey("sherpa_model_type")

        // Prompt configuration
        val OUTPUT_FORMAT_MODE = stringPreferencesKey("output_format_mode")
        val PROMPT_TRANSCRIBE = stringPreferencesKey("prompt_transcribe")
        val PROMPT_TRANSLATE = stringPreferencesKey("prompt_translate")
        val PROMPT_REPLIES = stringPreferencesKey("prompt_replies")
        val PROMPT_CUSTOM_REPLY = stringPreferencesKey("prompt_custom_reply")
        val PROMPT_CONTEXT_RECOMMEND = stringPreferencesKey("prompt_context_recommend")

        // LiteRT-LM Model slots
        val MODEL_TRANSCRIBE_PATH = stringPreferencesKey("model_transcribe_path")
        val MODEL_TRANSCRIBE_NAME = stringPreferencesKey("model_transcribe_name")
        val MODEL_TRANSCRIBE_SIZE = longPreferencesKey("model_transcribe_size")

        val MODEL_TRANSLATE_PATH = stringPreferencesKey("model_translate_path")
        val MODEL_TRANSLATE_NAME = stringPreferencesKey("model_translate_name")
        val MODEL_TRANSLATE_SIZE = longPreferencesKey("model_translate_size")

        val MODEL_REPLY_PATH = stringPreferencesKey("model_reply_path")
        val MODEL_REPLY_NAME = stringPreferencesKey("model_reply_name")
        val MODEL_REPLY_SIZE = longPreferencesKey("model_reply_size")

        // Manual LAN peers JSON
        val MANUAL_PEERS_JSON = stringPreferencesKey("manual_peers_json")
    }

    val settingsFlow: Flow<AppSettings> = context.langChatDataStore.data.map { prefs ->
        val outputMode = prefs[Keys.OUTPUT_FORMAT_MODE]
            ?.let { runCatching { OutputFormatMode.valueOf(it) }.getOrNull() }
            ?: OutputFormatMode.PIPE_DELIMITED

        val defaultPrompts = PromptTemplates.defaultsFor(outputMode)

        AppSettings(
            nodeRole = NodeRole.fromWire(prefs[Keys.NODE_ROLE]),
            workerPort = prefs[Keys.WORKER_PORT] ?: 8766,
            asrMode = prefs[Keys.ASR_MODE]
                ?.let { runCatching { AsrMode.valueOf(it) }.getOrNull() }
                ?: AsrMode.SPEECH_RECOGNIZER,
            hardwareBackend = prefs[Keys.HARDWARE_BACKEND]
                ?.let { runCatching { HardwareBackend.valueOf(it) }.getOrNull() }
                ?: HardwareBackend.GPU,
            useSharedLocalModel = prefs[Keys.SHARED_LOCAL_MODEL] ?: true,
            asrTarget = prefs[Keys.ASR_TARGET]
                ?.let { runCatching { StageExecutionTarget.valueOf(it) }.getOrNull() }
                ?: StageExecutionTarget.AUTO,
            translateTarget = prefs[Keys.TRANSLATE_TARGET]
                ?.let { runCatching { StageExecutionTarget.valueOf(it) }.getOrNull() }
                ?: StageExecutionTarget.AUTO,
            replyTarget = prefs[Keys.REPLY_TARGET]
                ?.let { runCatching { StageExecutionTarget.valueOf(it) }.getOrNull() }
                ?: StageExecutionTarget.AUTO,
            saveChatHistory = prefs[Keys.SAVE_CHAT_HISTORY] ?: true,
            includeHistoryInStage3 = prefs[Keys.INCLUDE_HISTORY_STAGE3] ?: true,
            contextHistoryCount = (prefs[Keys.CONTEXT_HISTORY_COUNT] ?: 6).coerceIn(1, 30),
            selectedLanguageCode = prefs[Keys.SELECTED_LANG] ?: "auto",
            darkThemeOverride = when (prefs[Keys.DARK_THEME_MODE]) {
                "dark" -> true
                "light" -> false
                else -> null
            },
            downloadAuthToken = prefs[Keys.DOWNLOAD_AUTH_TOKEN] ?: "",
            disableThinkingMode = prefs[Keys.DISABLE_THINKING] ?: true,
            enableLanStreaming = prefs[Keys.ENABLE_LAN_STREAMING] ?: true,
            translateMaxTokens = (prefs[Keys.TRANSLATE_MAX_TOKENS] ?: 128).coerceIn(48, 1024),
            repliesMaxTokens = (prefs[Keys.REPLIES_MAX_TOKENS] ?: 160).coerceIn(64, 1024),
            sherpaModelDir = prefs[Keys.SHERPA_MODEL_DIR] ?: "",
            sherpaModelName = prefs[Keys.SHERPA_MODEL_NAME] ?: "",
            sherpaModelSizeBytes = prefs[Keys.SHERPA_MODEL_SIZE] ?: 0L,
            sherpaModelType = prefs[Keys.SHERPA_MODEL_TYPE]
                ?.let { runCatching { SherpaModelType.valueOf(it) }.getOrNull() }
                ?: SherpaModelType.AUTO,
            promptConfig = PromptConfig(
                outputFormatMode = outputMode,
                transcribeAudioPrompt = prefs[Keys.PROMPT_TRANSCRIBE] ?: defaultPrompts.transcribeAudioPrompt,
                translatePrompt = prefs[Keys.PROMPT_TRANSLATE] ?: defaultPrompts.translatePrompt,
                repliesPrompt = prefs[Keys.PROMPT_REPLIES] ?: defaultPrompts.repliesPrompt,
                customReplyPrompt = prefs[Keys.PROMPT_CUSTOM_REPLY] ?: defaultPrompts.customReplyPrompt,
                contextRecommendPrompt = prefs[Keys.PROMPT_CONTEXT_RECOMMEND] ?: defaultPrompts.contextRecommendPrompt
            ),
            transcribeModel = ModelSlotConfig(
                slot = ModelSlot.TRANSCRIBE,
                filePath = prefs[Keys.MODEL_TRANSCRIBE_PATH] ?: "",
                displayName = prefs[Keys.MODEL_TRANSCRIBE_NAME] ?: "",
                fileSizeBytes = prefs[Keys.MODEL_TRANSCRIBE_SIZE] ?: 0L
            ),
            translateModel = ModelSlotConfig(
                slot = ModelSlot.TRANSLATE,
                filePath = prefs[Keys.MODEL_TRANSLATE_PATH] ?: "",
                displayName = prefs[Keys.MODEL_TRANSLATE_NAME] ?: "",
                fileSizeBytes = prefs[Keys.MODEL_TRANSLATE_SIZE] ?: 0L
            ),
            replyModel = ModelSlotConfig(
                slot = ModelSlot.REPLY,
                filePath = prefs[Keys.MODEL_REPLY_PATH] ?: "",
                displayName = prefs[Keys.MODEL_REPLY_NAME] ?: "",
                fileSizeBytes = prefs[Keys.MODEL_REPLY_SIZE] ?: 0L
            ),
            manualPeers = parseManualPeers(prefs[Keys.MANUAL_PEERS_JSON])
        )
    }

    suspend fun setNodeRole(role: NodeRole) {
        context.langChatDataStore.edit { it[Keys.NODE_ROLE] = role.wireValue }
    }

    suspend fun setWorkerPort(port: Int) {
        context.langChatDataStore.edit { it[Keys.WORKER_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun setAsrMode(mode: AsrMode) {
        context.langChatDataStore.edit { it[Keys.ASR_MODE] = mode.name }
    }

    suspend fun setHardwareBackend(backend: HardwareBackend) {
        context.langChatDataStore.edit { it[Keys.HARDWARE_BACKEND] = backend.name }
    }

    suspend fun setUseSharedLocalModel(enabled: Boolean) {
        context.langChatDataStore.edit { it[Keys.SHARED_LOCAL_MODEL] = enabled }
    }

    suspend fun setSelectedLanguage(code: String) {
        context.langChatDataStore.edit { it[Keys.SELECTED_LANG] = code }
    }

    suspend fun setDarkThemeOverride(dark: Boolean?) {
        context.langChatDataStore.edit {
            it[Keys.DARK_THEME_MODE] = when (dark) {
                true -> "dark"
                false -> "light"
                null -> "system"
            }
        }
    }

    suspend fun setDownloadAuthToken(token: String) {
        context.langChatDataStore.edit { it[Keys.DOWNLOAD_AUTH_TOKEN] = token.trim() }
    }

    suspend fun setDisableThinkingMode(enabled: Boolean) {
        context.langChatDataStore.edit { it[Keys.DISABLE_THINKING] = enabled }
    }

    suspend fun setEnableLanStreaming(enabled: Boolean) {
        context.langChatDataStore.edit { it[Keys.ENABLE_LAN_STREAMING] = enabled }
    }

    suspend fun setTranslateMaxTokens(tokens: Int) {
        context.langChatDataStore.edit { it[Keys.TRANSLATE_MAX_TOKENS] = tokens.coerceIn(48, 1024) }
    }

    suspend fun setRepliesMaxTokens(tokens: Int) {
        context.langChatDataStore.edit { it[Keys.REPLIES_MAX_TOKENS] = tokens.coerceIn(64, 1024) }
    }

    suspend fun setSherpaModel(
        modelDir: String,
        displayName: String,
        sizeBytes: Long,
        modelType: SherpaModelType
    ) {
        context.langChatDataStore.edit { prefs ->
            prefs[Keys.SHERPA_MODEL_DIR] = modelDir
            prefs[Keys.SHERPA_MODEL_NAME] = displayName
            prefs[Keys.SHERPA_MODEL_SIZE] = sizeBytes
            prefs[Keys.SHERPA_MODEL_TYPE] = modelType.name
        }
    }

    suspend fun clearSherpaModel() = setSherpaModel("", "", 0L, SherpaModelType.AUTO)

    suspend fun setStageTarget(slot: ModelSlot, target: StageExecutionTarget) {
        context.langChatDataStore.edit { prefs ->
            when (slot) {
                ModelSlot.TRANSCRIBE -> prefs[Keys.ASR_TARGET] = target.name
                ModelSlot.TRANSLATE -> prefs[Keys.TRANSLATE_TARGET] = target.name
                ModelSlot.REPLY -> prefs[Keys.REPLY_TARGET] = target.name
            }
        }
    }

    suspend fun setSaveChatHistory(enabled: Boolean) {
        context.langChatDataStore.edit { it[Keys.SAVE_CHAT_HISTORY] = enabled }
    }

    suspend fun setIncludeHistoryInStage3(enabled: Boolean) {
        context.langChatDataStore.edit { it[Keys.INCLUDE_HISTORY_STAGE3] = enabled }
    }

    suspend fun setContextHistoryCount(count: Int) {
        context.langChatDataStore.edit { it[Keys.CONTEXT_HISTORY_COUNT] = count.coerceIn(1, 30) }
    }

    suspend fun setOutputFormatMode(mode: OutputFormatMode, applyDefaultTemplates: Boolean = false) {
        context.langChatDataStore.edit { prefs ->
            prefs[Keys.OUTPUT_FORMAT_MODE] = mode.name
            if (applyDefaultTemplates) {
                val defaults = PromptTemplates.defaultsFor(mode)
                prefs[Keys.PROMPT_TRANSCRIBE] = defaults.transcribeAudioPrompt
                prefs[Keys.PROMPT_TRANSLATE] = defaults.translatePrompt
                prefs[Keys.PROMPT_REPLIES] = defaults.repliesPrompt
                prefs[Keys.PROMPT_CUSTOM_REPLY] = defaults.customReplyPrompt
                prefs[Keys.PROMPT_CONTEXT_RECOMMEND] = defaults.contextRecommendPrompt
            }
        }
    }

    suspend fun setTranscribePrompt(prompt: String) {
        context.langChatDataStore.edit { it[Keys.PROMPT_TRANSCRIBE] = prompt }
    }

    suspend fun setTranslatePrompt(prompt: String) {
        context.langChatDataStore.edit { it[Keys.PROMPT_TRANSLATE] = prompt }
    }

    suspend fun setRepliesPrompt(prompt: String) {
        context.langChatDataStore.edit { it[Keys.PROMPT_REPLIES] = prompt }
    }

    suspend fun setCustomReplyPrompt(prompt: String) {
        context.langChatDataStore.edit { it[Keys.PROMPT_CUSTOM_REPLY] = prompt }
    }

    suspend fun setContextRecommendPrompt(prompt: String) {
        context.langChatDataStore.edit { it[Keys.PROMPT_CONTEXT_RECOMMEND] = prompt }
    }

    suspend fun setModelSlot(slot: ModelSlot, filePath: String, displayName: String, sizeBytes: Long) {
        context.langChatDataStore.edit { prefs ->
            when (slot) {
                ModelSlot.TRANSCRIBE -> {
                    prefs[Keys.MODEL_TRANSCRIBE_PATH] = filePath
                    prefs[Keys.MODEL_TRANSCRIBE_NAME] = displayName
                    prefs[Keys.MODEL_TRANSCRIBE_SIZE] = sizeBytes
                }
                ModelSlot.TRANSLATE -> {
                    prefs[Keys.MODEL_TRANSLATE_PATH] = filePath
                    prefs[Keys.MODEL_TRANSLATE_NAME] = displayName
                    prefs[Keys.MODEL_TRANSLATE_SIZE] = sizeBytes
                }
                ModelSlot.REPLY -> {
                    prefs[Keys.MODEL_REPLY_PATH] = filePath
                    prefs[Keys.MODEL_REPLY_NAME] = displayName
                    prefs[Keys.MODEL_REPLY_SIZE] = sizeBytes
                }
            }
        }
    }

    suspend fun clearModelSlot(slot: ModelSlot) = setModelSlot(slot, "", "", 0L)

    suspend fun saveManualPeers(peers: List<ClusterPeer>) {
        val arr = JSONArray()
        peers.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("deviceName", p.deviceName)
                    put("role", p.role.wireValue)
                    put("host", p.host)
                    put("port", p.port)
                    put("modelName", p.modelName)
                    put("asrEngine", p.asrEngine)
                    put("supportsStreaming", p.supportsStreaming)
                }
            )
        }
        context.langChatDataStore.edit { it[Keys.MANUAL_PEERS_JSON] = arr.toString() }
    }

    private fun parseManualPeers(json: String?): List<ClusterPeer> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val host = obj.optString("host")
                    if (host.isBlank()) continue
                    add(
                        ClusterPeer(
                            id = obj.optString("id").ifBlank { "manual-$host-${obj.optInt("port", 8766)}" },
                            deviceName = obj.optString("deviceName").ifBlank { host },
                            role = NodeRole.fromWire(obj.optString("role")),
                            host = host,
                            port = obj.optInt("port", 8766),
                            modelName = obj.optString("modelName"),
                            asrEngine = obj.optString("asrEngine"),
                            supportsStreaming = obj.optBoolean("supportsStreaming", true),
                            isManual = true,
                            isHealthy = true
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
