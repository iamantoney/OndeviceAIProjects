package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ModelSlot
import com.example.data.OutputFormatMode
import com.example.data.PromptTemplates
import com.example.ui.MainUiState
import com.example.ui.components.MonoCard
import com.example.ui.components.MonoTag
import com.example.ui.components.ScreenHeader

@Composable
fun PromptsScreen(
    state: MainUiState,
    onSelectOutputMode: (OutputFormatMode, applyDefaults: Boolean) -> Unit,
    onUpdateTranscribePrompt: (String) -> Unit,
    onUpdateTranslatePrompt: (String) -> Unit,
    onUpdateRepliesPrompt: (String) -> Unit,
    onUpdateCustomReplyPrompt: (String) -> Unit,
    onUpdateContextRecommendPrompt: (String) -> Unit,
    onResetPrompt: (ModelSlot) -> Unit,
    onResetCustomReplyPrompt: () -> Unit,
    onResetContextRecommendPrompt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val promptConfig = state.settings.promptConfig

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.prompts_title),
            subtitle = stringResource(R.string.prompts_subtitle),
            trailing = {
                MonoTag(
                    text = promptConfig.outputFormatMode.shortBadge,
                    inverted = true
                )
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Output Mode Selector (JSON + Raw Fallback vs Freeform Plain Text)
            item(key = "output_mode_card") {
                MonoCard(emphasized = true) {
                    Text(
                        text = "LLM OUTPUT MODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Choose how LangChat parses local model responses",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutputFormatMode.entries.forEach { mode ->
                            val selected = promptConfig.outputFormatMode == mode
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { onSelectOutputMode(mode, false) }
                                    .padding(12.dp)
                                    .testTag("output_mode_${mode.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (mode == OutputFormatMode.PIPE_DELIMITED) {
                                        MonoTag(text = "FASTEST", inverted = !selected)
                                    }
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { onSelectOutputMode(promptConfig.outputFormatMode, true) },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("apply_mode_defaults_button")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${stringResource(R.string.action_apply_mode_defaults)} (${promptConfig.outputFormatMode.label.uppercase()})",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            // Stage 1: Audio Transcribe Prompt
            item(key = "prompt_transcribe") {
                PromptEditorCard(
                    stageCode = "01 ASR",
                    title = "Audio Transcribe Prompt",
                    subtitle = "Used when Stage 1 runs on a local or LAN multimodal LiteRT audio model.",
                    value = promptConfig.transcribeAudioPrompt,
                    variables = emptyList(),
                    onValueChange = onUpdateTranscribePrompt,
                    onReset = { onResetPrompt(ModelSlot.TRANSCRIBE) },
                    testTagPrefix = "prompt_transcribe"
                )
            }

            // Stage 2: Translate & Romanize Prompt
            item(key = "prompt_translate") {
                PromptEditorCard(
                    stageCode = "02 TRN",
                    title = "Translate & Romanize Prompt",
                    subtitle = "Converts heard text into English phonetic romanization + English meaning (or any freeform response you want).",
                    value = promptConfig.translatePrompt,
                    variables = listOf(
                        PromptTemplates.VAR_DETECTED_LANG,
                        PromptTemplates.VAR_RAW_TRANSCRIPT
                    ),
                    onValueChange = onUpdateTranslatePrompt,
                    onReset = { onResetPrompt(ModelSlot.TRANSLATE) },
                    testTagPrefix = "prompt_translate"
                )
            }

            // Stage 3: 3 Contextual Replies Prompt
            item(key = "prompt_replies") {
                PromptEditorCard(
                    stageCode = "03 RPL",
                    title = "3 Contextual Replies Prompt",
                    subtitle = "Generates 3 foreign-language spoken replies in parallel right after Stage 1 using {{RAW_TRANSCRIPT}} (~60% faster in Pipe mode).",
                    value = promptConfig.repliesPrompt,
                    variables = listOf(
                        PromptTemplates.VAR_DETECTED_LANG,
                        PromptTemplates.VAR_NATIVE_TEXT,
                        PromptTemplates.VAR_ENGLISH_TRANSLATION,
                        PromptTemplates.VAR_RAW_TRANSCRIPT,
                        PromptTemplates.VAR_CHAT_HISTORY
                    ),
                    onValueChange = onUpdateRepliesPrompt,
                    onReset = { onResetPrompt(ModelSlot.REPLY) },
                    testTagPrefix = "prompt_replies"
                )
            }

            // Stage 4: Custom English Reply -> Romanized Prompt
            item(key = "prompt_custom_reply") {
                PromptEditorCard(
                    stageCode = "04 MY REPLY",
                    title = "Custom English Reply Prompt",
                    subtitle = "Translates your typed or dictated English reply into natural spoken target language + phonetic romanization.",
                    value = promptConfig.customReplyPrompt,
                    variables = listOf(
                        PromptTemplates.VAR_TARGET_LANG,
                        PromptTemplates.VAR_USER_ENGLISH_REPLY,
                        PromptTemplates.VAR_CHAT_HISTORY
                    ),
                    onValueChange = onUpdateCustomReplyPrompt,
                    onReset = onResetCustomReplyPrompt,
                    testTagPrefix = "prompt_custom_reply"
                )
            }

            // Stage 5: Last-N Chat Context Recommender Prompt
            item(key = "prompt_context_recommend") {
                PromptEditorCard(
                    stageCode = "05 CTX REPLY",
                    title = "Last-N Context Reply Advisor Prompt",
                    subtitle = "Sent to a remote Wi-Fi device (or local Coordinator) with the last N saved chat turns to recommend context-aware next replies.",
                    value = promptConfig.contextRecommendPrompt,
                    variables = listOf(
                        PromptTemplates.VAR_TARGET_LANG,
                        PromptTemplates.VAR_CHAT_HISTORY
                    ),
                    onValueChange = onUpdateContextRecommendPrompt,
                    onReset = onResetContextRecommendPrompt,
                    testTagPrefix = "prompt_context_recommend"
                )
            }

            item(key = "sync_note") {
                MonoCard {
                    Text(
                        text = "WI-FI CLUSTER PROMPT SYNC",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Edits save automatically. When running in 3-phone Wi-Fi cluster mode, the Coordinator sends your edited prompt templates to each Worker phone at inference time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun PromptEditorCard(
    stageCode: String,
    title: String,
    subtitle: String,
    value: String,
    variables: List<String>,
    onValueChange: (String) -> Unit,
    onReset: () -> Unit,
    testTagPrefix: String
) {
    // Keep responsive local text state synced with DataStore updates (e.g. Reset Default)
    var localText by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value != localText) {
            localText = value
        }
    }

    MonoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MonoTag(text = stageCode, inverted = true)
            TextButton(
                onClick = onReset,
                modifier = Modifier.testTag("${testTagPrefix}_reset")
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.action_reset_default), style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (variables.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "TAP TO INSERT PLACEHOLDER",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                variables.forEach { variable ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                val separator = if (localText.isNotEmpty() && !localText.endsWith(" ") && !localText.endsWith("\n")) " " else ""
                                val updated = localText + separator + variable
                                localText = updated
                                onValueChange(updated)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = variable,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = localText,
            onValueChange = { updated ->
                localText = updated
                onValueChange(updated)
            },
            textStyle = MaterialTheme.typography.bodyMedium,
            minLines = 5,
            maxLines = 14,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${testTagPrefix}_input")
        )
    }
}
