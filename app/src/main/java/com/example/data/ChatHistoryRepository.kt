package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Local-only persistent chat history store backed by an atomic JSON file in app-private storage.
 * Keeps bilingual conversation turns (Speaker + You) offline on the Coordinator phone and provides
 * fast slicing of the last N turns for local or remote LAN context-aware reply recommendations.
 */
class ChatHistoryRepository(private val historyFile: File) {

    constructor(context: Context) : this(File(context.filesDir, "langchat_chat_history.json"))

    private val mutex = Mutex()
    private val _messages = MutableStateFlow<List<ChatMessage>>(loadFromDiskSync())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    suspend fun appendMessage(
        speaker: ChatSpeaker,
        languageName: String,
        languageTag: String,
        nativeText: String,
        romanizedText: String,
        englishText: String
    ): ChatMessage = withContext(Dispatchers.IO) {
        val message = ChatMessage(
            id = UUID.randomUUID().toString().take(12),
            timestampMs = System.currentTimeMillis(),
            speaker = speaker,
            languageName = languageName.ifBlank { "Auto" },
            languageTag = languageTag.ifBlank { "en-US" },
            nativeText = nativeText.trim(),
            romanizedText = romanizedText.trim(),
            englishText = englishText.trim()
        )
        mutex.withLock {
            val updated = (_messages.value + message).takeLast(MAX_SAVED_MESSAGES)
            _messages.value = updated
            writeToDiskLocked(updated)
        }
        message
    }

    suspend fun deleteMessage(messageId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _messages.value.filterNot { it.id == messageId }
            _messages.value = updated
            writeToDiskLocked(updated)
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _messages.value = emptyList()
            writeToDiskLocked(emptyList())
        }
    }

    fun getLastN(n: Int): List<ChatMessage> {
        val safeN = n.coerceAtLeast(1)
        return _messages.value.takeLast(safeN)
    }

    private fun loadFromDiskSync(): List<ChatMessage> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            val raw = historyFile.readText(Charsets.UTF_8)
            parseJson(raw)
        }.getOrDefault(emptyList())
    }

    private fun writeToDiskLocked(items: List<ChatMessage>) {
        runCatching {
            historyFile.parentFile?.mkdirs()
            val tempFile = File(historyFile.parentFile, "${historyFile.name}.tmp")
            tempFile.writeText(toJson(items), Charsets.UTF_8)
            if (!tempFile.renameTo(historyFile)) {
                historyFile.writeText(toJson(items), Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }

    companion object {
        private const val MAX_SAVED_MESSAGES = 200

        private val fieldRegex = Regex(""""(\w+)"\s*:\s*(?:"((?:\\.|[^"\\])*)"|(-?\d+))""")

        fun toJson(items: List<ChatMessage>): String = buildString {
            append('[')
            items.forEachIndexed { index, msg ->
                if (index > 0) append(',')
                append('{')
                append("\"id\":\"").append(escapeJson(msg.id)).append("\",")
                append("\"timestampMs\":").append(msg.timestampMs).append(',')
                append("\"speaker\":\"").append(escapeJson(msg.speaker.wireValue)).append("\",")
                append("\"languageName\":\"").append(escapeJson(msg.languageName)).append("\",")
                append("\"languageTag\":\"").append(escapeJson(msg.languageTag)).append("\",")
                append("\"nativeText\":\"").append(escapeJson(msg.nativeText)).append("\",")
                append("\"romanizedText\":\"").append(escapeJson(msg.romanizedText)).append("\",")
                append("\"englishText\":\"").append(escapeJson(msg.englishText)).append('"')
                append('}')
            }
            append(']')
        }

        fun parseJson(raw: String): List<ChatMessage> {
            val trimmed = raw.trim()
            if (trimmed.isBlank() || !trimmed.startsWith("[")) return emptyList()
            val objects = splitTopLevelObjects(trimmed)
            return objects.mapNotNull { objStr ->
                val fields = mutableMapOf<String, String>()
                fieldRegex.findAll(objStr).forEach { match ->
                    val key = match.groupValues[1]
                    val strVal = match.groupValues[2]
                    val numVal = match.groupValues[3]
                    fields[key] = if (numVal.isNotEmpty()) numVal else unescapeJson(strVal)
                }
                if (fields.isEmpty()) return@mapNotNull null
                ChatMessage(
                    id = fields["id"].orEmpty().ifBlank { UUID.randomUUID().toString().take(12) },
                    timestampMs = fields["timestampMs"]?.toLongOrNull() ?: 0L,
                    speaker = ChatSpeaker.fromWire(fields["speaker"]),
                    languageName = fields["languageName"].orEmpty().ifBlank { "Auto" },
                    languageTag = fields["languageTag"].orEmpty().ifBlank { "en-US" },
                    nativeText = fields["nativeText"].orEmpty(),
                    romanizedText = fields["romanizedText"].orEmpty(),
                    englishText = fields["englishText"].orEmpty()
                )
            }
        }

        private fun splitTopLevelObjects(jsonArray: String): List<String> {
            val out = mutableListOf<String>()
            var depth = 0
            var inString = false
            var escaped = false
            var start = -1
            for (i in jsonArray.indices) {
                val c = jsonArray[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == '"') inString = false
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> {
                            if (depth == 0) start = i
                            depth++
                        }
                        '}' -> {
                            depth--
                            if (depth == 0 && start >= 0) {
                                out.add(jsonArray.substring(start, i + 1))
                                start = -1
                            }
                        }
                    }
                }
            }
            return out
        }

        private fun escapeJson(value: String): String = buildString(value.length + 8) {
            for (c in value) {
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(c)
                }
            }
        }

        private fun unescapeJson(value: String): String = buildString(value.length) {
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '\\' && i + 1 < value.length) {
                    when (value[i + 1]) {
                        '\\' -> append('\\')
                        '"' -> append('"')
                        'n' -> append('\n')
                        'r' -> append('\r')
                        't' -> append('\t')
                        else -> append(value[i + 1])
                    }
                    i += 2
                } else {
                    append(c)
                    i++
                }
            }
        }
    }
}
