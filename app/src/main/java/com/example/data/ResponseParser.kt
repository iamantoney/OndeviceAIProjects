package com.example.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Low-latency, resilient LLM output parser supporting 3 modes:
 * 1. PIPE_DELIMITED (Default): Ultra-fast `|`-separated lines (~60% fewer decode tokens than JSON).
 *    - Stage 1: `Language|NativeScript`
 *    - Stage 2: `Language|Romanized|English` (or `Romanized|English`)
 *    - Stage 3: `Romanized|Native|English` (or `Romanized|English`, or `Tone|Romanized|Native|English`)
 * 2. JSON_WITH_RAW_FALLBACK: Extracts balanced JSON objects/arrays and falls back to pipe/raw output.
 * 3. FREEFORM_TEXT: Displays raw text directly while extracting speakable lines for tap-to-speak TTS.
 *
 * All modes automatically strip hidden `<thought>...</thought>` / `<think>...</think>` blocks.
 */
object ResponseParser {

    private val thoughtBlockRegex = Regex(
        pattern = """<(?:thought|think)>.*?</(?:thought|think)>""",
        options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val unclosedThoughtRegex = Regex(
        pattern = """<(?:thought|think)>.*$""",
        options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val leadingListPrefixRegex = Regex("""^\s*(?:\d+[.):-]|[-*•])\s*""")

    fun stripThinkingBlocks(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutClosed = thoughtBlockRegex.replace(raw, "")
        val withoutOpen = unclosedThoughtRegex.replace(withoutClosed, "")
        return stripCodeFences(withoutOpen).trim()
    }

    fun parseTranscriptOutput(
        rawResponse: String,
        fallbackLanguage: String,
        fallbackLanguageTag: String,
        executedBy: String,
        latencyMs: Long,
        mode: OutputFormatMode
    ): TranscriptResult {
        val cleanedRaw = stripThinkingBlocks(rawResponse)

        if (mode == OutputFormatMode.PIPE_DELIMITED) {
            val firstLine = cleanedRaw.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            if (firstLine.contains("|")) {
                val parts = firstLine.split("|").map { it.trim().trim('"') }.filter { it.isNotEmpty() }
                if (parts.size >= 2) {
                    val lang = parts[0].ifBlank { fallbackLanguage }
                    val native = parts.drop(1).joinToString(" ").trim()
                    val tag = if (fallbackLanguageTag != "auto") {
                        fallbackLanguageTag
                    } else {
                        LanguageOption.guessBcp47FromLanguageName(lang)
                    }
                    return TranscriptResult(
                        detectedLanguage = lang,
                        languageTag = tag,
                        nativeText = native,
                        rawOutput = cleanedRaw,
                        executedBy = executedBy,
                        latencyMs = latencyMs
                    )
                }
            }
        }

        if (mode == OutputFormatMode.JSON_WITH_RAW_FALLBACK) {
            val jsonObj = extractJsonObject(cleanedRaw)
            if (jsonObj != null) {
                val native = jsonObj.optString("native_text").ifBlank {
                    jsonObj.optString("text").ifBlank { jsonObj.optString("transcript") }
                }
                if (native.isNotBlank()) {
                    val lang = jsonObj.optString("detected_language").ifBlank { fallbackLanguage }
                    val tag = jsonObj.optString("language_tag").ifBlank {
                        if (fallbackLanguageTag != "auto") fallbackLanguageTag
                        else LanguageOption.guessBcp47FromLanguageName(lang)
                    }
                    return TranscriptResult(
                        detectedLanguage = lang,
                        languageTag = tag,
                        nativeText = native.trim(),
                        rawOutput = cleanedRaw,
                        executedBy = executedBy,
                        latencyMs = latencyMs
                    )
                }
            }
        }

        // Freeform / raw fallback: check optional "[Language] text" prefix
        val bracketMatch = Regex("""^\[([^\]]+)]\s*(.+)$""", RegexOption.DOT_MATCHES_ALL).find(cleanedRaw)
        val detectedLang = bracketMatch?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { fallbackLanguage }
        val text = bracketMatch?.groupValues?.getOrNull(2)?.trim().orEmpty().ifBlank { cleanedRaw }
        val tag = if (fallbackLanguageTag != "auto") {
            fallbackLanguageTag
        } else {
            LanguageOption.guessBcp47FromLanguageName(detectedLang)
        }

        return TranscriptResult(
            detectedLanguage = detectedLang,
            languageTag = tag,
            nativeText = text,
            rawOutput = cleanedRaw,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    fun parseTranslationOutput(
        rawResponse: String,
        transcript: TranscriptResult,
        executedBy: String,
        latencyMs: Long,
        mode: OutputFormatMode
    ): TranslationResult {
        val cleanedRaw = stripThinkingBlocks(rawResponse)

        if (mode == OutputFormatMode.PIPE_DELIMITED) {
            parsePipeTranslation(cleanedRaw, transcript, executedBy, latencyMs)?.let { return it }
        }

        if (mode == OutputFormatMode.JSON_WITH_RAW_FALLBACK) {
            parseJsonTranslation(cleanedRaw, transcript, executedBy, latencyMs)?.let { return it }
            // Resilient cross-fallback: if user edited prompt to use pipes while in JSON mode
            parsePipeTranslation(cleanedRaw, transcript, executedBy, latencyMs)?.let { return it }
        }

        // Graceful Raw Output Mode
        return TranslationResult(
            detectedLanguage = transcript.detectedLanguage,
            languageTag = if (transcript.languageTag != "auto") {
                transcript.languageTag
            } else {
                LanguageOption.guessBcp47FromLanguageName(transcript.detectedLanguage)
            },
            nativeText = transcript.nativeText,
            romanizedText = "",
            englishTranslation = cleanedRaw,
            rawOutput = cleanedRaw,
            isRawFallback = true,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    fun parseRepliesOutput(
        rawResponse: String,
        executedBy: String,
        latencyMs: Long,
        mode: OutputFormatMode
    ): RepliesResult {
        val cleanedRaw = stripThinkingBlocks(rawResponse)

        if (mode == OutputFormatMode.PIPE_DELIMITED) {
            val pipeList = extractRepliesFromPipe(cleanedRaw)
            if (pipeList.isNotEmpty()) {
                return RepliesResult(
                    replies = pipeList,
                    rawOutput = cleanedRaw,
                    isRawFallback = false,
                    executedBy = executedBy,
                    latencyMs = latencyMs
                )
            }
        }

        if (mode == OutputFormatMode.JSON_WITH_RAW_FALLBACK) {
            val parsedList = extractRepliesFromJson(cleanedRaw)
            if (parsedList.isNotEmpty()) {
                return RepliesResult(
                    replies = parsedList,
                    rawOutput = cleanedRaw,
                    isRawFallback = false,
                    executedBy = executedBy,
                    latencyMs = latencyMs
                )
            }
            val pipeFallback = extractRepliesFromPipe(cleanedRaw)
            if (pipeFallback.isNotEmpty()) {
                return RepliesResult(
                    replies = pipeFallback,
                    rawOutput = cleanedRaw,
                    isRawFallback = false,
                    executedBy = executedBy,
                    latencyMs = latencyMs
                )
            }
        }

        // Freeform / fallback: best-effort numbered/bulleted split so TTS still works cleanly
        val heuristicReplies = extractHeuristicReplies(cleanedRaw)
        return RepliesResult(
            replies = heuristicReplies,
            rawOutput = cleanedRaw,
            isRawFallback = true,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    fun parseCustomReplyOutput(
        rawResponse: String,
        englishInput: String,
        targetLanguage: String,
        languageTag: String,
        executedBy: String,
        latencyMs: Long,
        mode: OutputFormatMode
    ): CustomReplyResult {
        val cleanedRaw = stripThinkingBlocks(rawResponse)
        val resolvedTag = if (languageTag.isNotBlank() && !languageTag.equals("auto", ignoreCase = true)) {
            languageTag
        } else {
            LanguageOption.guessBcp47FromLanguageName(targetLanguage)
        }

        if (mode == OutputFormatMode.PIPE_DELIMITED) {
            parsePipeCustomReply(
                cleanedRaw = cleanedRaw,
                englishInput = englishInput,
                targetLanguage = targetLanguage,
                languageTag = resolvedTag,
                executedBy = executedBy,
                latencyMs = latencyMs
            )?.let { return it }
        }

        if (mode == OutputFormatMode.JSON_WITH_RAW_FALLBACK) {
            parseJsonCustomReply(
                cleanedRaw = cleanedRaw,
                englishInput = englishInput,
                targetLanguage = targetLanguage,
                languageTag = resolvedTag,
                executedBy = executedBy,
                latencyMs = latencyMs
            )?.let { return it }
            parsePipeCustomReply(
                cleanedRaw = cleanedRaw,
                englishInput = englishInput,
                targetLanguage = targetLanguage,
                languageTag = resolvedTag,
                executedBy = executedBy,
                latencyMs = latencyMs
            )?.let { return it }
        }

        val firstNonEmptyLine = cleanedRaw.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return CustomReplyResult(
            targetLanguage = targetLanguage,
            languageTag = resolvedTag,
            englishInput = englishInput,
            romanizedText = firstNonEmptyLine.ifBlank { cleanedRaw },
            nativeText = "",
            rawOutput = cleanedRaw,
            isRawFallback = true,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    private fun parsePipeCustomReply(
        cleanedRaw: String,
        englishInput: String,
        targetLanguage: String,
        languageTag: String,
        executedBy: String,
        latencyMs: Long
    ): CustomReplyResult? {
        val pipeLine = cleanedRaw.lines()
            .map { leadingListPrefixRegex.replace(it.trim(), "").trim() }
            .firstOrNull { line ->
                line.contains("|") &&
                    !line.replace("|", "").replace("-", "").replace(":", "").isBlank() &&
                    !line.lowercase().startsWith("romanized|")
            } ?: return null

        val parts = pipeLine.split("|").map { it.trim().trim('"') }
        if (parts.size < 2) return null

        val romanized: String
        val native: String
        if (parts.size >= 3 && parts[0].equals(targetLanguage, ignoreCase = true)) {
            romanized = parts[1]
            native = parts[2]
        } else {
            romanized = parts[0]
            native = parts[1]
        }
        if (romanized.isBlank() && native.isBlank()) return null

        return CustomReplyResult(
            targetLanguage = targetLanguage,
            languageTag = languageTag,
            englishInput = englishInput,
            romanizedText = romanized.ifBlank { native },
            nativeText = native.ifBlank { romanized },
            rawOutput = cleanedRaw,
            isRawFallback = false,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    private fun parseJsonCustomReply(
        cleanedRaw: String,
        englishInput: String,
        targetLanguage: String,
        languageTag: String,
        executedBy: String,
        latencyMs: Long
    ): CustomReplyResult? {
        val obj = extractJsonObject(cleanedRaw) ?: return null
        val romanized = obj.optString("romanized").ifBlank {
            obj.optString("romanized_text").ifBlank { obj.optString("transliteration") }
        }
        val native = obj.optString("native").ifBlank {
            obj.optString("native_text").ifBlank { obj.optString("translation") }
        }
        if (romanized.isBlank() && native.isBlank()) return null

        return CustomReplyResult(
            targetLanguage = targetLanguage,
            languageTag = languageTag,
            englishInput = englishInput,
            romanizedText = romanized.ifBlank { native }.trim(),
            nativeText = native.ifBlank { romanized }.trim(),
            rawOutput = cleanedRaw,
            isRawFallback = false,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    private fun parsePipeTranslation(
        cleanedRaw: String,
        transcript: TranscriptResult,
        executedBy: String,
        latencyMs: Long
    ): TranslationResult? {
        val pipeLine = cleanedRaw.lines()
            .map { it.trim() }
            .firstOrNull { it.contains("|") && !it.startsWith("---") }
            ?: return null

        val parts = pipeLine.split("|").map { it.trim().trim('"') }
        if (parts.size < 2) return null

        val lang: String
        val romanized: String
        val english: String

        if (parts.size >= 3) {
            lang = parts[0].ifBlank { transcript.detectedLanguage }
            romanized = parts[1]
            english = parts.drop(2).joinToString(" | ").trim()
        } else {
            lang = transcript.detectedLanguage
            romanized = parts[0]
            english = parts[1]
        }

        if (romanized.isBlank() && english.isBlank()) return null

        val tag = if (lang.isNotBlank() && !lang.equals("Auto Detect", ignoreCase = true) && !lang.equals("Auto", ignoreCase = true)) {
            LanguageOption.guessBcp47FromLanguageName(lang)
        } else if (transcript.languageTag != "auto") {
            transcript.languageTag
        } else {
            "en-US"
        }

        return TranslationResult(
            detectedLanguage = lang.ifBlank { transcript.detectedLanguage },
            languageTag = tag,
            nativeText = transcript.nativeText,
            romanizedText = romanized.ifBlank { transcript.nativeText },
            englishTranslation = english.ifBlank { cleanedRaw },
            rawOutput = cleanedRaw,
            isRawFallback = false,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    private fun parseJsonTranslation(
        cleanedRaw: String,
        transcript: TranscriptResult,
        executedBy: String,
        latencyMs: Long
    ): TranslationResult? {
        val jsonObj = extractJsonObject(cleanedRaw) ?: return null
        val english = jsonObj.optString("english_translation").ifBlank {
            jsonObj.optString("english").ifBlank { jsonObj.optString("translation") }
        }
        val romanized = jsonObj.optString("romanized_text").ifBlank {
            jsonObj.optString("romanized").ifBlank { jsonObj.optString("transliteration") }
        }
        val native = jsonObj.optString("native_text").ifBlank { transcript.nativeText }
        val lang = jsonObj.optString("detected_language").ifBlank { transcript.detectedLanguage }
        val tag = jsonObj.optString("language_tag").ifBlank {
            if (transcript.languageTag != "auto") transcript.languageTag
            else LanguageOption.guessBcp47FromLanguageName(lang)
        }

        if (english.isBlank() && romanized.isBlank()) return null

        return TranslationResult(
            detectedLanguage = lang,
            languageTag = tag,
            nativeText = native,
            romanizedText = romanized.ifBlank { native },
            englishTranslation = english.ifBlank { cleanedRaw },
            rawOutput = cleanedRaw,
            isRawFallback = false,
            executedBy = executedBy,
            latencyMs = latencyMs
        )
    }

    internal fun extractRepliesFromPipe(text: String): List<ReplyOption> {
        val defaultTones = listOf("Friendly", "Neutral", "Polite")
        val lines = text.lines()
            .map { leadingListPrefixRegex.replace(it.trim(), "").trim() }
            .filter { it.contains("|") }
            // Skip markdown table header dividers like "---|---"
            .filterNot { it.replace("|", "").replace("-", "").replace(":", "").isBlank() }

        if (lines.isEmpty()) return emptyList()

        val result = mutableListOf<ReplyOption>()
        for (line in lines) {
            val parts = line.split("|").map { it.trim().trim('"') }
            if (parts.size < 2) continue

            // Skip literal header echo if model echoed "Romanized|Native|English"
            if (parts[0].equals("romanized", ignoreCase = true) &&
                (parts[1].equals("english", ignoreCase = true) || parts[1].startsWith("native", ignoreCase = true))
            ) {
                continue
            }

            val index = result.size
            val fallbackTone = defaultTones.getOrElse(index) { "Option ${index + 1}" }

            val reply = when {
                parts.size >= 4 -> ReplyOption(
                    tone = parts[0].ifBlank { fallbackTone },
                    romanized = parts[1].ifBlank { parts[2] },
                    native = parts[2].ifBlank { parts[1] },
                    english = parts.drop(3).joinToString(" | ").trim()
                )
                parts.size == 3 -> ReplyOption(
                    tone = fallbackTone,
                    romanized = parts[0].ifBlank { parts[1] },
                    native = parts[1].ifBlank { parts[0] },
                    english = parts[2]
                )
                else -> ReplyOption(
                    tone = fallbackTone,
                    romanized = parts[0],
                    native = parts[0],
                    english = parts[1]
                )
            }
            if (reply.romanized.isNotBlank() || reply.english.isNotBlank()) {
                result.add(reply)
            }
            if (result.size >= 3) break
        }
        return result
    }

    private fun extractRepliesFromJson(text: String): List<ReplyOption> {
        val obj = extractJsonObject(text)
        val arr: JSONArray? = when {
            obj != null -> obj.optJSONArray("replies")
                ?: obj.optJSONArray("options")
                ?: obj.optJSONArray("responses")
            else -> extractJsonArray(text)
        }
        if (arr == null || arr.length() == 0) return emptyList()

        val defaultTones = listOf("Friendly", "Neutral", "Polite")
        val list = mutableListOf<ReplyOption>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val tone = item.optString("tone").ifBlank { defaultTones.getOrElse(i) { "Reply ${i + 1}" } }
            val romanized = item.optString("romanized").ifBlank { item.optString("romanized_text") }
            val native = item.optString("native").ifBlank { item.optString("native_text") }
            val english = item.optString("english").ifBlank { item.optString("meaning") }
            if (romanized.isNotBlank() || native.isNotBlank() || english.isNotBlank()) {
                list.add(
                    ReplyOption(
                        tone = tone.trim(),
                        romanized = romanized.ifBlank { native }.trim(),
                        native = native.ifBlank { romanized }.trim(),
                        english = english.trim()
                    )
                )
            }
        }
        return list
    }

    private fun extractHeuristicReplies(raw: String): List<ReplyOption> {
        if (raw.isBlank()) return emptyList()
        val blocks = raw.split(Regex("""(?m)(?=^\s*(?:\d+[.)]|[-*•])\s+)"""))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (blocks.size < 2) return emptyList()

        val defaultTones = listOf("Option 01", "Option 02", "Option 03")
        return blocks.take(3).mapIndexed { index, block ->
            val cleaned = block.replace(Regex("""^\s*(?:\d+[.)]|[-*•])\s+"""), "").trim()
            val lines = cleaned.lines().map { it.trim() }.filter { it.isNotBlank() }
            val primary = lines.firstOrNull().orEmpty()
            val secondary = lines.drop(1).joinToString("\n")
            ReplyOption(
                tone = defaultTones.getOrElse(index) { "Option 0${index + 1}" },
                romanized = primary,
                native = primary,
                english = secondary
            )
        }
    }

    internal fun extractJsonObject(raw: String): JSONObject? {
        val unfenced = stripCodeFences(raw)
        val start = unfenced.indexOf('{')
        if (start == -1) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until unfenced.length) {
            val c = unfenced[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            val candidate = unfenced.substring(start, i + 1)
                            return runCatching { JSONObject(candidate) }.getOrNull()
                        }
                    }
                }
            }
        }
        return runCatching {
            val end = unfenced.lastIndexOf('}')
            if (end > start) JSONObject(unfenced.substring(start, end + 1)) else null
        }.getOrNull()
    }

    private fun extractJsonArray(raw: String): JSONArray? {
        val unfenced = stripCodeFences(raw)
        val start = unfenced.indexOf('[')
        val end = unfenced.lastIndexOf(']')
        if (start == -1 || end <= start) return null
        return runCatching { JSONArray(unfenced.substring(start, end + 1)) }.getOrNull()
    }

    private fun stripCodeFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.contains("```")) return trimmed
        return trimmed
            .replace(Regex("""```(?:json|JSON|text|txt)?\s*"""), "")
            .replace("```", "")
            .trim()
    }
}
