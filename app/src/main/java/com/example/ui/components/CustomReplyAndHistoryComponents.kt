package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChatMessage
import com.example.data.ChatSpeaker
import com.example.data.ClusterPeer
import com.example.data.LanguageOption
import com.example.data.ReplyOption
import com.example.ui.CONTEXT_DEVICE_AUTO
import com.example.ui.CONTEXT_DEVICE_LOCAL
import com.example.ui.ContextRecommendationUiState
import com.example.ui.CustomReplyUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val TTS_INDEX_CUSTOM_REPLY = 100
const val TTS_INDEX_CONTEXT_BASE = 200
const val TTS_INDEX_CONTEXT_RAW = 299

@Composable
fun MyReplyComposerCard(
    customReply: CustomReplyUiState,
    targetLanguage: LanguageOption,
    speakingReplyIndex: Int?,
    onInputChange: (String) -> Unit,
    onPickTargetLanguage: () -> Unit,
    onToggleDictateEnglish: () -> Unit,
    onSubmitRomanize: () -> Unit,
    onCancelRomanize: () -> Unit,
    onClearReply: () -> Unit,
    onToggleSpeak: (index: Int, text: String, languageTag: String) -> Unit,
    onSaveReplyToHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val needsTargetPick = targetLanguage.code.equals("auto", ignoreCase = true)

    MonoCard(
        emphasized = customReply.isDictatingEnglish || customReply.isGenerating || customReply.result != null,
        modifier = modifier
            .animateContentSize()
            .testTag("my_reply_composer_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MonoTag(text = stringResource(R.string.stage_my_reply), inverted = true)
                Box(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .border(
                            1.dp,
                            if (needsTargetPick) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(6.dp)
                        )
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onPickTargetLanguage)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("custom_reply_target_lang_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (needsTargetPick) "PICK TARGET" else "→ ${targetLanguage.displayName.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (customReply.englishInput.isNotBlank() || customReply.result != null) {
                IconButton(
                    onClick = onClearReply,
                    modifier = Modifier.testTag("custom_reply_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_clear),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Reply Back in English → Romanized",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = "Type or dictate what you want to say in English to get phonetic pronunciation and TTS.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            OutlinedTextField(
                value = customReply.englishInput,
                onValueChange = onInputChange,
                placeholder = { Text("e.g. Where is the nearest train station?") },
                textStyle = MaterialTheme.typography.bodyMedium,
                minLines = 1,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmitRomanize() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_reply_english_input")
            )

            // English Dictation Mic Button (48dp+ touch target)
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (customReply.isDictatingEnglish) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .border(
                        1.dp,
                        if (customReply.isDictatingEnglish) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable(onClick = onToggleDictateEnglish)
                    .testTag("custom_reply_dictate_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (customReply.isDictatingEnglish) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = stringResource(
                        if (customReply.isDictatingEnglish) R.string.cd_stop_dictation else R.string.cd_dictate_english
                    ),
                    tint = if (customReply.isDictatingEnglish) MaterialTheme.colorScheme.onError
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        if (customReply.isDictatingEnglish) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MonoTag(text = "EN MIC LIVE", isSignal = true)
                Text(
                    text = customReply.dictationPartial.ifBlank { "Speak your reply in English..." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!customReply.error.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = customReply.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Button(
            onClick = {
                if (customReply.isGenerating) onCancelRomanize() else onSubmitRomanize()
            },
            enabled = customReply.isGenerating || customReply.englishInput.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (customReply.isGenerating) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("custom_reply_romanize_button")
        ) {
            Icon(
                imageVector = if (customReply.isGenerating) Icons.Default.Stop else Icons.AutoMirrored.Filled.Send,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (customReply.isGenerating) "CANCEL" else stringResource(R.string.action_romanize_reply),
                style = MaterialTheme.typography.labelLarge
            )
        }

        // Live streaming output
        if (customReply.isGenerating) {
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (customReply.streamingText.isNotBlank()) {
                    customReply.streamingText.trimStart() + "▌"
                } else {
                    "Translating & romanizing into ${targetLanguage.displayName}..."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("custom_reply_streaming_text")
            )
        }

        // Finished Romanized Custom Reply
        customReply.result?.let { res ->
            var showRaw by rememberSaveable(res.rawOutput) { mutableStateOf(res.isRawFallback) }
            val isSpeaking = speakingReplyIndex == TTS_INDEX_CUSTOM_REPLY

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MonoTag(text = res.targetLanguage)
                    if (res.isRawFallback) {
                        MonoTag(text = stringResource(R.string.badge_raw_output))
                    }
                    if (customReply.savedToHistory) {
                        MonoTag(text = "SAVED")
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${res.executedBy} · ${res.latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!res.isRawFallback && res.rawOutput.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                                .clickable { showRaw = !showRaw }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                .testTag("custom_reply_raw_toggle")
                        ) {
                            Text(
                                text = if (showRaw) stringResource(R.string.action_parsed_toggle)
                                else stringResource(R.string.action_raw_toggle),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isSpeaking) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .clickable {
                        val speakText = res.nativeText.ifBlank { res.romanizedText.ifBlank { res.rawOutput } }
                        onToggleSpeak(TTS_INDEX_CUSTOM_REPLY, speakText, res.languageTag)
                    }
                    .padding(12.dp)
                    .testTag("custom_reply_result_card"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                val fg = if (isSpeaking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                val fgMuted = if (isSpeaking) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f)
                else MaterialTheme.colorScheme.onSurfaceVariant

                Column(modifier = Modifier.weight(1f)) {
                    if (showRaw || res.isRawFallback) {
                        Text(
                            text = res.rawOutput.ifBlank { res.romanizedText },
                            style = MaterialTheme.typography.bodyLarge,
                            color = fg
                        )
                    } else {
                        Text(
                            text = "SAY ALOUD (ROMANIZED)",
                            style = MaterialTheme.typography.labelSmall,
                            color = fgMuted
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = res.romanizedText,
                            style = MaterialTheme.typography.headlineSmall,
                            color = fg
                        )
                        if (res.nativeText.isNotBlank() && !res.nativeText.equals(res.romanizedText, ignoreCase = true)) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = res.nativeText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = fgMuted
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                if (isSpeaking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = stringResource(
                                if (isSpeaking) R.string.cd_stop_speaking else R.string.cd_speak_reply
                            ),
                            tint = fg,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    if (!customReply.savedToHistory) {
                        IconButton(
                            onClick = onSaveReplyToHistory,
                            modifier = Modifier.testTag("custom_reply_save_history_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.BookmarkBorder,
                                contentDescription = stringResource(R.string.cd_save_to_history),
                                tint = fg,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ContextRecommendedRepliesSection(
    state: ContextRecommendationUiState,
    speakingReplyIndex: Int?,
    onCancel: () -> Unit,
    onClear: () -> Unit,
    onToggleSpeak: (index: Int, text: String, languageTag: String) -> Unit,
    onSaveReplyToHistory: (ReplyOption, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.isGenerating && state.result == null && state.error.isNullOrBlank()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("context_recommend_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!state.error.isNullOrBlank()) {
            MonoCard(
                borderColor = MaterialTheme.colorScheme.error,
                containerColor = MaterialTheme.colorScheme.errorContainer
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MonoTag(text = "CONTEXT ADVISOR NOTICE", isSignal = true)
                    IconButton(onClick = onClear) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_clear))
                    }
                }
                Text(
                    text = state.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        if (state.isGenerating) {
            if (state.streamingText.isNotBlank()) {
                StreamingStageCard(
                    stageLabel = "05 CTX · LAST ${state.turnsSentCount} → ${state.targetDeviceLabel}",
                    streamingText = state.streamingText,
                    isParallel = false,
                    modifier = Modifier.testTag("context_recommend_streaming")
                )
            } else {
                StageSkeletonBars(
                    label = "05 CTX · SENDING LAST ${state.turnsSentCount} TO ${state.targetDeviceLabel}"
                )
            }
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("CANCEL CONTEXT REQUEST", style = MaterialTheme.typography.labelMedium)
            }
        }

        state.result?.let { repliesResult ->
            var showRaw by rememberSaveable(repliesResult.rawOutput) {
                mutableStateOf(repliesResult.replies.isEmpty())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MonoTag(text = "05 CTX · LAST ${state.turnsSentCount}", inverted = true)
                    if (repliesResult.isRawFallback) {
                        MonoTag(text = stringResource(R.string.badge_raw_output))
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${repliesResult.executedBy} · ${repliesResult.latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (repliesResult.replies.isNotEmpty() && repliesResult.rawOutput.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                                .clickable { showRaw = !showRaw }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (showRaw) stringResource(R.string.action_parsed_toggle)
                                else stringResource(R.string.action_raw_toggle),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    IconButton(onClick = onClear) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_clear), modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (showRaw || repliesResult.replies.isEmpty()) {
                val isSpeakingRaw = speakingReplyIndex == TTS_INDEX_CONTEXT_RAW
                MonoCard(
                    emphasized = isSpeakingRaw,
                    onClick = { onToggleSpeak(TTS_INDEX_CONTEXT_RAW, repliesResult.rawOutput, state.targetLanguageTag) }
                ) {
                    Text(
                        text = "CONTEXT ADVISOR OUTPUT · TAP TO SPEAK",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = repliesResult.rawOutput,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                repliesResult.replies.forEachIndexed { idx, reply ->
                    val ttsIndex = TTS_INDEX_CONTEXT_BASE + idx
                    val isSpeaking = speakingReplyIndex == ttsIndex
                    MonoCard(
                        emphasized = isSpeaking,
                        containerColor = if (isSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        onClick = {
                            val speakText = reply.native.ifBlank { reply.romanized }
                            onToggleSpeak(ttsIndex, speakText, state.targetLanguageTag)
                        },
                        modifier = Modifier.testTag("context_reply_card_$idx")
                    ) {
                        val fg = if (isSpeaking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        val fgMuted = if (isSpeaking) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f)
                        else MaterialTheme.colorScheme.onSurfaceVariant

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "CTX 0${idx + 1} · ${reply.tone.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fgMuted
                                )
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = reply.romanized,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = fg
                                )
                                if (reply.native.isNotBlank() && !reply.native.equals(reply.romanized, ignoreCase = true)) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = reply.native,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = fgMuted
                                    )
                                }
                                if (reply.english.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = reply.english,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = fg
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(
                                            1.dp,
                                            if (isSpeaking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(8.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = stringResource(
                                            if (isSpeaking) R.string.cd_stop_speaking else R.string.cd_speak_reply
                                        ),
                                        tint = fg,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        onSaveReplyToHistory(reply, state.targetLanguageName, state.targetLanguageTag)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BookmarkBorder,
                                        contentDescription = stringResource(R.string.cd_save_to_history),
                                        tint = fg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatHistoryBottomSheet(
    history: List<ChatMessage>,
    saveChatHistory: Boolean,
    includeHistoryInStage3: Boolean,
    contextWindowN: Int,
    peers: List<ClusterPeer>,
    selectedDeviceId: String,
    onDismiss: () -> Unit,
    onToggleSaveHistory: (Boolean) -> Unit,
    onToggleIncludeInStage3: (Boolean) -> Unit,
    onSelectContextWindowN: (Int) -> Unit,
    onSelectTargetDevice: (String) -> Unit,
    onSendLastNToDevice: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onClearAllHistory: () -> Unit
) {
    val windowOptions = listOf(3, 5, 6, 10, 20)
    val effectiveTurnsCount = history.size.coerceAtMost(contextWindowN)
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SAVED CONVERSATION & CONTEXT DISPATCH",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Chat History (${history.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
                if (history.isNotEmpty()) {
                    TextButton(
                        onClick = onClearAllHistory,
                        modifier = Modifier.testTag("history_clear_all_button")
                    ) {
                        Text("CLEAR ALL", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Persistence toggles
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Save Chat History", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Saves heard turns & your replies locally on this phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = saveChatHistory,
                        onCheckedChange = onToggleSaveHistory,
                        modifier = Modifier.testTag("toggle_save_chat_history")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Include Last N in Stage 3", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Feeds recent turns into 03 RPL automatically after listening.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = includeHistoryInStage3,
                        onCheckedChange = onToggleIncludeInStage3,
                        modifier = Modifier.testTag("toggle_include_history_stage3")
                    )
                }
            }

            // Last N window selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "LAST N MESSAGES TO SEND",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    windowOptions.forEach { count ->
                        val active = contextWindowN == count
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable { onSelectContextWindowN(count) }
                                .testTag("history_window_n_$count"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "LAST $count",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Target device selector (LAN Worker peers + Local Coordinator)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "RECOMMEND RESPONSE ON DEVICE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DeviceChoiceChip(
                        label = "AUTO (BEST LAN)",
                        selected = selectedDeviceId == CONTEXT_DEVICE_AUTO,
                        onClick = { onSelectTargetDevice(CONTEXT_DEVICE_AUTO) },
                        testTag = "context_device_auto"
                    )
                    peers.forEach { peer ->
                        DeviceChoiceChip(
                            label = if (peer.isHealthy) "LAN · ${peer.deviceName} (${peer.role.shortCode})"
                            else "OFFLINE · ${peer.deviceName}",
                            selected = selectedDeviceId == peer.id,
                            onClick = { onSelectTargetDevice(peer.id) },
                            testTag = "context_device_${peer.id}"
                        )
                    }
                    DeviceChoiceChip(
                        label = "THIS PHONE (LOCAL)",
                        selected = selectedDeviceId == CONTEXT_DEVICE_LOCAL,
                        onClick = { onSelectTargetDevice(CONTEXT_DEVICE_LOCAL) },
                        testTag = "context_device_local"
                    )
                }
            }

            Button(
                onClick = {
                    onSendLastNToDevice()
                    onDismiss()
                },
                enabled = history.isNotEmpty(),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("send_last_n_recommend_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (history.isEmpty()) {
                        "NO SAVED CHAT YET"
                    } else {
                        stringResource(R.string.action_send_last_n, effectiveTurnsCount)
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (history.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Conversations appear here as you listen and reply. Then send the last N turns to any Wi-Fi phone for context-aware reply recommendations.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(history.asReversed(), key = { it.id }) { msg ->
                        val isYou = msg.speaker == ChatSpeaker.YOU
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isYou) MaterialTheme.colorScheme.surfaceVariant
                                    else MaterialTheme.colorScheme.surface
                                )
                                .border(
                                    1.dp,
                                    if (isYou) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MonoTag(text = msg.speaker.label, inverted = isYou)
                                    MonoTag(text = msg.languageName)
                                    if (msg.timestampMs > 0L) {
                                        Text(
                                            text = timeFormat.format(Date(msg.timestampMs)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onDeleteMessage(msg.id) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.cd_delete_history_item),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (msg.romanizedText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = msg.romanizedText,
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            if (msg.nativeText.isNotBlank() && !msg.nativeText.equals(msg.romanizedText, ignoreCase = true)) {
                                Text(
                                    text = msg.nativeText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (msg.englishText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = msg.englishText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        )
    }
}
