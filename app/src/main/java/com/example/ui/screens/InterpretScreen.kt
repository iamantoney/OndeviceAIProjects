package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.AsrMode
import com.example.data.LanguageOption
import com.example.data.OutputFormatMode
import com.example.data.PipelinePhase
import com.example.data.RepliesResult
import com.example.data.ReplyOption
import com.example.data.TranscriptResult
import com.example.data.TranslationResult
import com.example.ui.MainUiState
import com.example.ui.components.ChatHistoryBottomSheet
import com.example.ui.components.ClusterTopologyStrip
import com.example.ui.components.ContextRecommendedRepliesSection
import com.example.ui.components.LiveWaveformCanvas
import com.example.ui.components.MonoCard
import com.example.ui.components.MonoTag
import com.example.ui.components.MyReplyComposerCard
import com.example.ui.components.ScreenHeader
import com.example.ui.components.StageSkeletonBars
import com.example.ui.components.StreamingStageCard

private enum class LanguageSheetPurpose {
    SPOKEN_HINT,
    REPLY_TARGET
}

private enum class PendingMicRequest {
    MAIN_LISTEN,
    ENGLISH_DICTATION
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterpretScreen(
    state: MainUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onToggleListen: () -> Unit,
    onCancelPipeline: () -> Unit,
    onClearSession: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onToggleAsrMode: () -> Unit,
    onToggleSpeakReply: (index: Int, text: String, languageTag: String) -> Unit,
    onUpdateCustomReplyInput: (String) -> Unit,
    onSelectCustomReplyTargetLanguage: (String) -> Unit,
    onToggleEnglishDictation: () -> Unit,
    onSubmitCustomReply: () -> Unit,
    onCancelCustomReply: () -> Unit,
    onClearCustomReply: () -> Unit,
    onSaveSpeakerTurnToHistory: () -> Unit,
    onSaveCustomReplyToHistory: () -> Unit,
    onSaveSuggestedReplyToHistory: (ReplyOption, String, String) -> Unit,
    onToggleSaveChatHistory: (Boolean) -> Unit,
    onToggleIncludeHistoryInStage3: (Boolean) -> Unit,
    onSelectContextWindowN: (Int) -> Unit,
    onSelectContextTargetDevice: (String) -> Unit,
    onSendLastNToDevice: () -> Unit,
    onCancelContextRecommendation: () -> Unit,
    onClearContextRecommendation: () -> Unit,
    onDeleteChatMessage: (String) -> Unit,
    onClearAllHistory: () -> Unit,
    onNavigateToMesh: () -> Unit,
    onNavigateToModels: () -> Unit,
    onNavigateToPrompts: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var languageSheetPurpose by remember { mutableStateOf<LanguageSheetPurpose?>(null) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var micPermissionError by remember { mutableStateOf<String?>(null) }
    var pendingMicRequest by remember { mutableStateOf<PendingMicRequest?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingMicRequest
        pendingMicRequest = null
        if (granted) {
            micPermissionError = null
            when (pending) {
                PendingMicRequest.MAIN_LISTEN -> onToggleListen()
                PendingMicRequest.ENGLISH_DICTATION -> onToggleEnglishDictation()
                null -> Unit
            }
        } else {
            micPermissionError = "Microphone permission is required for live on-device speech capture."
        }
    }

    fun requestMicOrRun(request: PendingMicRequest, action: () -> Unit) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            micPermissionError = null
            action()
        } else {
            pendingMicRequest = request
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val selectedLang = remember(state.settings.selectedLanguageCode) {
        LanguageOption.findByCode(state.settings.selectedLanguageCode)
    }

    val isBusy = state.pipeline.phase in setOf(
        PipelinePhase.TRANSCRIBING,
        PipelinePhase.TRANSLATING,
        PipelinePhase.GENERATING_REPLIES,
        PipelinePhase.PARALLEL_PROCESSING
    ) || state.pipeline.isStage2Running || state.pipeline.isStage3Running

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.interpret_title),
            subtitle = stringResource(R.string.interpret_subtitle),
            trailing = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Chat History & Last-N Context Dispatch trigger
                    Box(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .background(
                                if (state.chatHistory.isNotEmpty()) MaterialTheme.colorScheme.surfaceVariant
                                else MaterialTheme.colorScheme.surface
                            )
                            .clickable { showHistorySheet = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("open_history_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = stringResource(R.string.cd_open_history),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${state.chatHistory.size}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    if (state.pipeline.transcript != null || state.pipeline.error != null) {
                        IconButton(
                            onClick = onClearSession,
                            modifier = Modifier.testTag("clear_session_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_clear)
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.testTag("toggle_theme_button")
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = stringResource(R.string.cd_toggle_theme)
                        )
                    }
                }
            }
        )

        ClusterTopologyStrip(
            settings = state.settings,
            peers = state.peers,
            engineStates = state.engineStates,
            sherpaLoadState = state.sherpaLoadState,
            isParallelReady = state.isParallelClusterReady,
            onNodeClick = onNavigateToMesh,
            modifier = Modifier.testTag("cluster_topology_strip")
        )

        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Permission or pipeline error banner
            val activeError = micPermissionError ?: state.pipeline.error
            if (!activeError.isNullOrBlank()) {
                item(key = "error_banner") {
                    MonoCard(
                        borderColor = MaterialTheme.colorScheme.error,
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            MonoTag(text = "PIPELINE NOTICE", isSignal = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onNavigateToModels) {
                                    Text("MODELS", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(onClick = onNavigateToMesh) {
                                    Text("MESH", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = activeError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // Empty state
            if (state.pipeline.transcript == null &&
                !state.isListening &&
                state.pipeline.phase == PipelinePhase.IDLE
            ) {
                item(key = "empty_state") {
                    EmptyInterpretCard(
                        outputMode = state.settings.promptConfig.outputFormatMode,
                        onNavigateToModels = onNavigateToModels,
                        onNavigateToMesh = onNavigateToMesh,
                        onNavigateToPrompts = onNavigateToPrompts
                    )
                }
            }

            // Stage 1: Heard
            if (state.pipeline.phase == PipelinePhase.TRANSCRIBING) {
                item(key = "s1_loading") {
                    val asrLabel = if (state.settings.asrMode == AsrMode.SHERPA_ONNX) {
                        "01 ASR · SHERPA-ONNX TRANSCRIBING"
                    } else {
                        "01 ASR · TRANSCRIBING AUDIO"
                    }
                    StageSkeletonBars(label = asrLabel)
                }
            } else {
                state.pipeline.transcript?.let { transcript ->
                    item(key = "s1_card") {
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn() + slideInVertically { it / 6 }
                        ) {
                            HeardStageCard(transcript = transcript)
                        }
                    }
                }
            }

            // Stage 2: Meaning (Live Stream -> Romanized + English OR Raw LLM Output)
            val translation = state.pipeline.translation
            if (translation != null) {
                item(key = "s2_card") {
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn() + slideInVertically { it / 6 }
                    ) {
                        MeaningStageCard(
                            translation = translation,
                            isSavedToHistory = state.pipeline.savedToHistory,
                            onSaveToHistory = onSaveSpeakerTurnToHistory
                        )
                    }
                }
            } else if (state.pipeline.isStage2Running || state.pipeline.phase == PipelinePhase.TRANSLATING) {
                item(key = "s2_loading") {
                    if (state.pipeline.streamingTranslationText.isNotBlank()) {
                        StreamingStageCard(
                            stageLabel = stringResource(R.string.stage_meaning),
                            streamingText = state.pipeline.streamingTranslationText,
                            isParallel = state.pipeline.isParallelRun,
                            modifier = Modifier.testTag("stage_meaning_streaming")
                        )
                    } else {
                        StageSkeletonBars(
                            label = "02 TRN · TRANSLATING & ROMANIZING",
                            trailingBadge = if (state.pipeline.isParallelRun) "PARALLEL" else null
                        )
                    }
                }
            }

            // Stage 3: 3 Contextual Replies (Live Stream -> Structured Cards OR Raw Output + TTS)
            val replies = state.pipeline.replies
            if (replies != null) {
                val targetLangTag = state.pipeline.translation?.languageTag
                    ?: state.pipeline.transcript?.languageTag
                    ?: "en-US"
                val targetLangName = state.pipeline.translation?.detectedLanguage
                    ?: state.pipeline.transcript?.detectedLanguage
                    ?: "Auto"
                item(key = "s3_card") {
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn() + slideInVertically { it / 6 }
                    ) {
                        RepliesStageSection(
                            repliesResult = replies,
                            languageName = targetLangName,
                            languageTag = targetLangTag,
                            speakingReplyIndex = state.speakingReplyIndex,
                            onToggleSpeak = onToggleSpeakReply,
                            onSaveReply = onSaveSuggestedReplyToHistory
                        )
                    }
                }
            } else if (state.pipeline.isStage3Running || state.pipeline.phase == PipelinePhase.GENERATING_REPLIES) {
                item(key = "s3_loading") {
                    if (state.pipeline.streamingRepliesText.isNotBlank()) {
                        StreamingStageCard(
                            stageLabel = stringResource(R.string.stage_replies),
                            streamingText = state.pipeline.streamingRepliesText,
                            isParallel = state.pipeline.isParallelRun,
                            modifier = Modifier.testTag("stage_replies_streaming")
                        )
                    } else {
                        StageSkeletonBars(
                            label = "03 RPL · FORMING 3 REPLIES",
                            trailingBadge = if (state.pipeline.isParallelRun) "PARALLEL" else null
                        )
                    }
                }
            }

            // Stage 5: Context-Aware Recommended Replies from another device (when triggered)
            if (state.contextRecommend.isGenerating ||
                state.contextRecommend.result != null ||
                !state.contextRecommend.error.isNullOrBlank()
            ) {
                item(key = "s5_context_recommend") {
                    ContextRecommendedRepliesSection(
                        state = state.contextRecommend,
                        speakingReplyIndex = state.speakingReplyIndex,
                        onCancel = onCancelContextRecommendation,
                        onClear = onClearContextRecommendation,
                        onToggleSpeak = onToggleSpeakReply,
                        onSaveReplyToHistory = onSaveSuggestedReplyToHistory
                    )
                }
            }

            // Stage 4: Always-Available Custom English Reply -> Romanized Composer
            item(key = "s4_my_reply_composer") {
                MyReplyComposerCard(
                    customReply = state.customReply,
                    targetLanguage = state.resolvedReplyTargetLanguage,
                    speakingReplyIndex = state.speakingReplyIndex,
                    onInputChange = onUpdateCustomReplyInput,
                    onPickTargetLanguage = { languageSheetPurpose = LanguageSheetPurpose.REPLY_TARGET },
                    onToggleDictateEnglish = {
                        if (state.customReply.isDictatingEnglish) {
                            onToggleEnglishDictation()
                        } else {
                            requestMicOrRun(PendingMicRequest.ENGLISH_DICTATION, onToggleEnglishDictation)
                        }
                    },
                    onSubmitRomanize = onSubmitCustomReply,
                    onCancelRomanize = onCancelCustomReply,
                    onClearReply = onClearCustomReply,
                    onToggleSpeak = onToggleSpeakReply,
                    onSaveReplyToHistory = onSaveCustomReplyToHistory
                )
            }

            // Quick Multi-Device Last-N Context Dispatch Bar (whenever history exists)
            if (state.chatHistory.isNotEmpty()) {
                item(key = "quick_context_dispatch") {
                    val effectiveN = state.chatHistory.size.coerceAtMost(state.settings.contextHistoryCount)
                    MonoCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "CHAT CONTEXT · ${state.chatHistory.size} SAVED TURNS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Send last $effectiveN messages to a Wi-Fi phone for a context-aware reply.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(
                                onClick = { showHistorySheet = true },
                                modifier = Modifier.testTag("quick_open_history_sheet")
                            ) {
                                Text("HISTORY", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onSendLastNToDevice,
                            enabled = !state.contextRecommend.isGenerating,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("quick_send_last_n_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_send_last_n, effectiveN),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(8.dp)) }
        }

        // Bottom Capture Dock
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.isListening) {
                    LiveWaveformCanvas(
                        amplitude = state.amplitude,
                        isListening = true
                    )
                    if (state.partialTranscript.isNotBlank()) {
                        Text(
                            text = state.partialTranscript,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Language selector button
                    OutlinedButton(
                        onClick = { languageSheetPurpose = LanguageSheetPurpose.SPOKEN_HINT },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("language_selector_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = stringResource(R.string.cd_language_selector),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = selectedLang.displayName,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    // ASR source quick toggle (MIC vs ONNX vs WAV)
                    OutlinedButton(
                        onClick = onToggleAsrMode,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("asr_mode_quick_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = state.settings.asrMode.shortBadge,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // Primary Listen / Stop / Cancel Button
                    Button(
                        onClick = {
                            if (isBusy) {
                                onCancelPipeline()
                            } else if (state.isListening) {
                                onToggleListen()
                            } else {
                                requestMicOrRun(PendingMicRequest.MAIN_LISTEN, onToggleListen)
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isListening) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            contentColor = if (state.isListening) {
                                MaterialTheme.colorScheme.onError
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            }
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("listen_action_button")
                    ) {
                        Icon(
                            imageVector = if (state.isListening || isBusy) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = stringResource(R.string.cd_mic_button),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                state.isListening -> stringResource(R.string.action_stop_listening)
                                isBusy -> "CANCEL"
                                else -> stringResource(R.string.action_listen)
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }

    languageSheetPurpose?.let { purpose ->
        val options = remember(purpose) {
            if (purpose == LanguageSheetPurpose.REPLY_TARGET) {
                LanguageOption.CommonLanguages.filterNot { it.code == "auto" }
            } else {
                LanguageOption.CommonLanguages
            }
        }
        val currentCode = if (purpose == LanguageSheetPurpose.REPLY_TARGET) {
            state.resolvedReplyTargetLanguage.code
        } else {
            state.settings.selectedLanguageCode
        }

        ModalBottomSheet(
            onDismissRequest = { languageSheetPurpose = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = if (purpose == LanguageSheetPurpose.REPLY_TARGET) {
                        "MY REPLY DESTINATION LANGUAGE"
                    } else {
                        "SPOKEN LANGUAGE HINT"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (purpose == LanguageSheetPurpose.REPLY_TARGET) {
                        "Romanize My Reply Into"
                    } else {
                        "Select Language"
                    },
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(options) { option ->
                        val isSelected = option.code.equals(currentCode, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable {
                                    if (purpose == LanguageSheetPurpose.REPLY_TARGET) {
                                        onSelectCustomReplyTargetLanguage(option.code)
                                    } else {
                                        onSelectLanguage(option.code)
                                    }
                                    languageSheetPurpose = null
                                }
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = option.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = option.nativeHint,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showHistorySheet) {
        ChatHistoryBottomSheet(
            history = state.chatHistory,
            saveChatHistory = state.settings.saveChatHistory,
            includeHistoryInStage3 = state.settings.includeHistoryInStage3,
            contextWindowN = state.settings.contextHistoryCount,
            peers = state.peers,
            selectedDeviceId = state.contextRecommend.selectedDeviceId,
            onDismiss = { showHistorySheet = false },
            onToggleSaveHistory = onToggleSaveChatHistory,
            onToggleIncludeInStage3 = onToggleIncludeHistoryInStage3,
            onSelectContextWindowN = onSelectContextWindowN,
            onSelectTargetDevice = onSelectContextTargetDevice,
            onSendLastNToDevice = onSendLastNToDevice,
            onDeleteMessage = onDeleteChatMessage,
            onClearAllHistory = onClearAllHistory
        )
    }
}

@Composable
private fun EmptyInterpretCard(
    outputMode: OutputFormatMode,
    onNavigateToModels: () -> Unit,
    onNavigateToMesh: () -> Unit,
    onNavigateToPrompts: () -> Unit
) {
    MonoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MonoTag(text = "3-STAGE LOCAL PIPELINE", inverted = true)
            MonoTag(text = outputMode.shortBadge)
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.empty_interpret_title),
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.empty_interpret_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onNavigateToModels,
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Outlined.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("MODELS", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onNavigateToMesh,
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Outlined.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("MESH", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onNavigateToPrompts,
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("PROMPTS", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun HeardStageCard(transcript: TranscriptResult) {
    MonoCard(modifier = Modifier.testTag("stage_heard_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoTag(text = stringResource(R.string.stage_heard), inverted = true)
                MonoTag(text = transcript.detectedLanguage)
            }
            Text(
                text = "${transcript.executedBy} · ${transcript.latencyMs}ms",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = transcript.nativeText,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun MeaningStageCard(
    translation: TranslationResult,
    isSavedToHistory: Boolean,
    onSaveToHistory: () -> Unit
) {
    var showRawOverride by rememberSaveable(translation.rawOutput) {
        mutableStateOf(translation.isRawFallback)
    }

    MonoCard(
        emphasized = true,
        modifier = Modifier
            .animateContentSize()
            .testTag("stage_meaning_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoTag(text = stringResource(R.string.stage_meaning), inverted = true)
                if (translation.isRawFallback) {
                    MonoTag(text = stringResource(R.string.badge_raw_output))
                }
                if (isSavedToHistory) {
                    MonoTag(text = "SAVED")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${translation.executedBy} · ${translation.latencyMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!isSavedToHistory) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                            .clickable(onClick = onSaveToHistory)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .testTag("meaning_save_history_button")
                    ) {
                        Text(text = "SAVE", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (!translation.isRawFallback && translation.rawOutput.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                            .clickable { showRawOverride = !showRawOverride }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .testTag("meaning_raw_toggle")
                    ) {
                        Text(
                            text = if (showRawOverride) stringResource(R.string.action_parsed_toggle) else stringResource(R.string.action_raw_toggle),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (showRawOverride || translation.isRawFallback) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(12.dp)
            ) {
                Text(
                    text = translation.rawOutput.ifBlank { translation.englishTranslation },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        } else {
            if (translation.romanizedText.isNotBlank() &&
                !translation.romanizedText.equals(translation.englishTranslation, ignoreCase = true)
            ) {
                Text(
                    text = "ROMANIZED (${translation.detectedLanguage.uppercase()})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = translation.romanizedText,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                text = "ENGLISH MEANING",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = translation.englishTranslation,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun RepliesStageSection(
    repliesResult: RepliesResult,
    languageName: String,
    languageTag: String,
    speakingReplyIndex: Int?,
    onToggleSpeak: (index: Int, text: String, languageTag: String) -> Unit,
    onSaveReply: (ReplyOption, String, String) -> Unit
) {
    var showRawOverride by rememberSaveable(repliesResult.rawOutput) {
        mutableStateOf(repliesResult.replies.isEmpty())
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("stage_replies_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoTag(text = stringResource(R.string.stage_replies), inverted = true)
                if (repliesResult.isRawFallback) {
                    MonoTag(text = stringResource(R.string.badge_raw_output))
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            .clickable { showRawOverride = !showRawOverride }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .testTag("replies_raw_toggle")
                    ) {
                        Text(
                            text = if (showRawOverride) stringResource(R.string.action_parsed_toggle) else stringResource(R.string.action_raw_toggle),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        if (showRawOverride || repliesResult.replies.isEmpty()) {
            val isSpeakingRaw = speakingReplyIndex == 99
            MonoCard(
                emphasized = isSpeakingRaw,
                onClick = { onToggleSpeak(99, repliesResult.rawOutput, languageTag) },
                modifier = Modifier.testTag("replies_raw_output_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LLM OUTPUT · TAP TO SPEAK",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = if (isSpeakingRaw) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = stringResource(
                            if (isSpeakingRaw) R.string.cd_stop_speaking else R.string.cd_speak_reply
                        ),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = repliesResult.rawOutput,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        } else {
            repliesResult.replies.forEachIndexed { index, reply ->
                ReplyOptionCard(
                    index = index,
                    reply = reply,
                    isSpeaking = speakingReplyIndex == index,
                    onTapSpeak = {
                        val speakText = reply.native.ifBlank { reply.romanized }
                        onToggleSpeak(index, speakText, languageTag)
                    },
                    onSaveToHistory = {
                        onSaveReply(reply, languageName, languageTag)
                    }
                )
            }
        }
    }
}

@Composable
private fun ReplyOptionCard(
    index: Int,
    reply: ReplyOption,
    isSpeaking: Boolean,
    onTapSpeak: () -> Unit,
    onSaveToHistory: () -> Unit
) {
    MonoCard(
        emphasized = isSpeaking,
        containerColor = if (isSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        onClick = onTapSpeak,
        modifier = Modifier.testTag("reply_option_card_$index")
    ) {
        val fg = if (isSpeaking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        val fgMuted = if (isSpeaking) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "0${index + 1} · ${reply.tone.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = fgMuted
                )
                Spacer(modifier = Modifier.height(6.dp))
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
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = reply.english,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = fg
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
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
                    onClick = onSaveToHistory,
                    modifier = Modifier.testTag("save_reply_history_$index")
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
