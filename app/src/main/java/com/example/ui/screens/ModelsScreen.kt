package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AsrMode
import com.example.data.CatalogModel
import com.example.data.DownloadState
import com.example.data.EngineLoadState
import com.example.data.HardwareBackend
import com.example.data.ModelCatalog
import com.example.data.ModelSlot
import com.example.data.ModelSlotConfig
import com.example.ui.MainUiState
import com.example.ui.components.MonoCard
import com.example.ui.components.MonoTag
import com.example.ui.components.ScreenHeader
import com.example.ui.components.formatByteSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    state: MainUiState,
    onSelectBackend: (HardwareBackend) -> Unit,
    onSelectAsrMode: (AsrMode) -> Unit,
    onToggleSharedModel: (Boolean) -> Unit,
    onToggleDisableThinking: (Boolean) -> Unit,
    onToggleLanStreaming: (Boolean) -> Unit,
    onSetTranslateMaxTokens: (Int) -> Unit,
    onSetRepliesMaxTokens: (Int) -> Unit,
    onImportFile: (ModelSlot, Uri) -> Unit,
    onDownloadUrl: (ModelSlot, url: String, bearerToken: String) -> Unit,
    onDownloadCatalogModel: (CatalogModel, bearerToken: String) -> Unit,
    onCancelDownload: (ModelSlot) -> Unit,
    onLoadSlot: (ModelSlot) -> Unit,
    onUnloadSlot: (ModelSlot) -> Unit,
    onRemoveSlot: (ModelSlot) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingImportSlot by remember { mutableStateOf<ModelSlot?>(null) }
    var downloadDialogSlot by remember { mutableStateOf<ModelSlot?>(null) }
    var catalogSheetSlot by remember { mutableStateOf<ModelSlot?>(null) }
    var gatedCatalogModel by remember { mutableStateOf<CatalogModel?>(null) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetSlot = pendingImportSlot
        pendingImportSlot = null
        if (uri != null && targetSlot != null) {
            onImportFile(targetSlot, uri)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.models_title),
            subtitle = stringResource(R.string.models_subtitle),
            trailing = {
                MonoTag(text = state.settings.hardwareBackend.label, inverted = true)
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Runtime Hardware & Stage 1 Speech Engine Selector
            item(key = "runtime_config") {
                MonoCard {
                    Text(
                        text = "ACCELERATION BACKEND",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HardwareBackend.entries.forEach { backend ->
                            val selected = state.settings.hardwareBackend == backend
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable { onSelectBackend(backend) }
                                    .testTag("backend_${backend.label.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${backend.label} BACKEND",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "GPU automatically falls back to CPU if OpenCL is unsupported on the device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "STAGE 1 SPEECH ENGINE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AsrMode.entries.forEach { mode ->
                            val selected = state.settings.asrMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable { onSelectAsrMode(mode) }
                                    .padding(horizontal = 6.dp)
                                    .testTag("asr_mode_${mode.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.settings.asrMode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Single-Phone Shared LLM",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Reuse Stage 2 model for Stage 3 Replies to save RAM on 1 phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = state.settings.useSharedLocalModel,
                            onCheckedChange = onToggleSharedModel,
                            modifier = Modifier.testTag("shared_llm_switch")
                        )
                    }
                }
            }

            // Low-Latency Engine Tuning Card (Thinking suppression, SSE Streaming, Token Caps)
            item(key = "latency_tuning") {
                MonoCard {
                    Text(
                        text = "LOW-LATENCY INFERENCE TUNING",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Disable Thinking / Reasoning",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Prevents hidden <thought> tokens on Gemma 4 & Qwen 3 so answers start immediately.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = state.settings.disableThinkingMode,
                            onCheckedChange = onToggleDisableThinking,
                            modifier = Modifier.testTag("disable_thinking_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Wi-Fi Token Streaming (SSE)",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Stream partial tokens from Worker phones live (<500ms first word).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = state.settings.enableLanStreaming,
                            onCheckedChange = onToggleLanStreaming,
                            modifier = Modifier.testTag("lan_streaming_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(12.dp))

                    TokenBudgetRow(
                        label = "02 TRN MAX TOKENS",
                        selectedValue = state.settings.translateMaxTokens,
                        options = listOf(64, 96, 128, 256),
                        onSelect = onSetTranslateMaxTokens,
                        testTagPrefix = "trn_tokens"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    TokenBudgetRow(
                        label = "03 RPL MAX TOKENS",
                        selectedValue = state.settings.repliesMaxTokens,
                        options = listOf(96, 128, 160, 256),
                        onSelect = onSetRepliesMaxTokens,
                        testTagPrefix = "rpl_tokens"
                    )
                }
            }

            // 3 Model Slot Cards
            items(ModelSlot.entries, key = { it.key }) { slot ->
                val isSherpaSlot = slot == ModelSlot.TRANSCRIBE && state.settings.asrMode == AsrMode.SHERPA_ONNX
                val slotConfig = if (isSherpaSlot) {
                    ModelSlotConfig(
                        slot = ModelSlot.TRANSCRIBE,
                        filePath = state.settings.sherpaModelDir,
                        displayName = state.settings.sherpaModelName,
                        fileSizeBytes = state.settings.sherpaModelSizeBytes
                    )
                } else {
                    state.settings.slotConfig(slot)
                }
                val engineState = if (isSherpaSlot) {
                    state.sherpaLoadState
                } else {
                    state.engineStates[slot] ?: EngineLoadState()
                }
                val downloadState = state.downloads[slot] ?: DownloadState(slot)
                val isSharingStage2 = slot == ModelSlot.REPLY &&
                    state.settings.useSharedLocalModel &&
                    state.settings.translateModel.isAssigned

                ModelSlotCard(
                    slotConfig = slotConfig,
                    isSherpaSlot = isSherpaSlot,
                    sherpaTypeLabel = state.settings.sherpaModelType.label,
                    engineState = engineState,
                    downloadState = downloadState,
                    isSharingStage2 = isSharingStage2,
                    sharedModelName = state.settings.translateModel.displayName,
                    onCatalogClick = { catalogSheetSlot = slot },
                    onImportClick = {
                        pendingImportSlot = slot
                        openDocumentLauncher.launch(arrayOf("*/*"))
                    },
                    onDownloadClick = { downloadDialogSlot = slot },
                    onCancelDownload = { onCancelDownload(slot) },
                    onLoad = { onLoadSlot(slot) },
                    onUnload = { onUnloadSlot(slot) },
                    onRemove = { onRemoveSlot(slot) }
                )
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    catalogSheetSlot?.let { targetSlot ->
        ModelCatalogSheet(
            slot = targetSlot,
            onDismiss = { catalogSheetSlot = null },
            onSelectModel = { model ->
                catalogSheetSlot = null
                if (model.requiresAuthToken && state.settings.downloadAuthToken.isBlank()) {
                    gatedCatalogModel = model
                } else {
                    onDownloadCatalogModel(model, state.settings.downloadAuthToken)
                }
            }
        )
    }

    gatedCatalogModel?.let { model ->
        BearerTokenDialog(
            model = model,
            savedToken = state.settings.downloadAuthToken,
            onDismiss = { gatedCatalogModel = null },
            onConfirm = { token ->
                onDownloadCatalogModel(model, token)
                gatedCatalogModel = null
            }
        )
    }

    downloadDialogSlot?.let { targetSlot ->
        DownloadModelDialog(
            slot = targetSlot,
            isSherpa = targetSlot == ModelSlot.TRANSCRIBE && state.settings.asrMode == AsrMode.SHERPA_ONNX,
            savedToken = state.settings.downloadAuthToken,
            onDismiss = { downloadDialogSlot = null },
            onStartDownload = { url, token ->
                onDownloadUrl(targetSlot, url, token)
                downloadDialogSlot = null
            }
        )
    }
}

@Composable
private fun TokenBudgetRow(
    label: String,
    selectedValue: Int,
    options: List<Int>,
    onSelect: (Int) -> Unit,
    testTagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { count ->
                val active = selectedValue == count
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .clickable { onSelect(count) }
                        .testTag("${testTagPrefix}_$count"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$count",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelSlotCard(
    slotConfig: ModelSlotConfig,
    isSherpaSlot: Boolean,
    sherpaTypeLabel: String,
    engineState: EngineLoadState,
    downloadState: DownloadState,
    isSharingStage2: Boolean,
    sharedModelName: String,
    onCatalogClick: () -> Unit,
    onImportClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onCancelDownload: () -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onRemove: () -> Unit
) {
    val slot = slotConfig.slot

    MonoCard(
        emphasized = engineState.isLoaded,
        modifier = Modifier.testTag("model_slot_card_${slot.key}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoTag(text = slot.stageCode, inverted = engineState.isLoaded)
                if (isSherpaSlot) {
                    MonoTag(text = "SHERPA · $sherpaTypeLabel")
                }
            }
            val statusLabel = when {
                downloadState.isDownloading -> downloadState.statusText.ifBlank { "TRANSFERRING" }
                engineState.isLoading -> "LOADING..."
                engineState.isLoaded -> {
                    val detail = engineState.detailLabel.ifBlank { engineState.activeBackend?.label.orEmpty() }
                    "LOADED · $detail"
                }
                isSharingStage2 -> "SHARED · 02 TRN"
                slotConfig.isAssigned -> "ON DISK"
                else -> "EMPTY"
            }
            MonoTag(text = statusLabel, inverted = engineState.isLoaded)
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = if (isSherpaSlot) "Sherpa-ONNX Speech Model" else slot.title,
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = if (isSherpaSlot) {
                "Dedicated Whisper, Moonshine, or SenseVoice ONNX archive (.tar.bz2 / .zip)."
            } else {
                slot.roleHint
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(10.dp))

        if (slotConfig.isAssigned) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(10.dp)
            ) {
                Column {
                    Text(
                        text = slotConfig.displayName,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = formatByteSize(slotConfig.fileSizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (isSharingStage2) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(10.dp)
            ) {
                Text(
                    text = "Using shared Stage 2 model: $sharedModelName",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (downloadState.isDownloading) {
            Spacer(modifier = Modifier.height(12.dp))
            val fraction = downloadState.progressFraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        downloadState.statusText.contains("EXTRACT", ignoreCase = true) ->
                            "Unpacking ONNX files..."
                        downloadState.totalBytes > 0 ->
                            "${formatByteSize(downloadState.bytesDownloaded)} / ${formatByteSize(downloadState.totalBytes)}"
                        else ->
                            "Transferred ${formatByteSize(downloadState.bytesDownloaded)}"
                    },
                    style = MaterialTheme.typography.labelSmall
                )
                TextButton(onClick = onCancelDownload) {
                    Text(stringResource(R.string.action_cancel_download), style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        val err = downloadState.error ?: engineState.error
        if (!err.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Curated One-Tap Catalog button
        Button(
            onClick = onCatalogClick,
            enabled = !downloadState.isDownloading,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("catalog_model_${slot.key}")
        ) {
            Icon(Icons.Default.LibraryBooks, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.action_open_catalog), style = MaterialTheme.typography.labelMedium)
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Import & Paste URL row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onImportClick,
                enabled = !downloadState.isDownloading,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("import_model_${slot.key}")
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_import_file), style = MaterialTheme.typography.labelSmall)
            }

            OutlinedButton(
                onClick = onDownloadClick,
                enabled = !downloadState.isDownloading,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("download_model_${slot.key}")
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_download_url), style = MaterialTheme.typography.labelSmall)
            }
        }

        // Load / Unload / Remove controls
        if (slotConfig.isAssigned || isSharingStage2) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { if (engineState.isLoaded) onUnload() else onLoad() },
                    enabled = !engineState.isLoading && !downloadState.isDownloading,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("load_unload_${slot.key}")
                ) {
                    Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            engineState.isLoading -> "LOADING..."
                            engineState.isLoaded -> stringResource(R.string.action_unload_model)
                            else -> stringResource(R.string.action_load_model)
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                if (slotConfig.isAssigned) {
                    OutlinedButton(
                        onClick = onRemove,
                        enabled = !downloadState.isDownloading && !engineState.isLoading,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.action_remove_model),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelCatalogSheet(
    slot: ModelSlot,
    onDismiss: () -> Unit,
    onSelectModel: (CatalogModel) -> Unit
) {
    val models = remember(slot) { ModelCatalog.forSlot(slot) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "${slot.stageCode} · ONE-TAP CURATED CATALOG",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = slot.title,
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(models, key = { it.id }) { model ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                if (model.recommended) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(8.dp)
                            )
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .clickable { onSelectModel(model) }
                            .padding(12.dp)
                            .testTag("catalog_item_${model.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MonoTag(text = model.engineKind.badge, inverted = model.recommended)
                                MonoTag(text = model.expectedLatency)
                            }
                            MonoTag(text = if (model.requiresAuthToken) "HF TOKEN" else "OPEN")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = model.name,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = model.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SIZE: ${model.sizeLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "TAP TO DOWNLOAD →",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BearerTokenDialog(
    model: CatalogModel,
    savedToken: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var token by remember { mutableStateOf(savedToken) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Hugging Face Token Required", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${model.name} is hosted in a gated Hugging Face repository. Enter your read token once (saved locally) or choose an OPEN model like Qwen 2.5 1.5B.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("HF Bearer Token (hf_...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(token) },
                enabled = token.isNotBlank()
            ) {
                Text("DOWNLOAD")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL")
            }
        }
    )
}

@Composable
private fun DownloadModelDialog(
    slot: ModelSlot,
    isSherpa: Boolean,
    savedToken: String,
    onDismiss: () -> Unit,
    onStartDownload: (url: String, token: String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var bearerToken by remember { mutableStateOf(savedToken) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = if (isSherpa) "Download Sherpa-ONNX Archive" else "Download ${slot.stageCode} Model",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isSherpa) {
                        "Paste a direct link to a Sherpa-ONNX .tar.bz2 or .zip archive (Whisper, Moonshine, or SenseVoice). Archives unpack automatically into app-private storage."
                    } else {
                        "Paste a direct HTTPS link to a .litertlm or .task model file (Gemma 3 1B, Qwen 2.5 1.5B, Gemma 3n E2B/E4B)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(if (isSherpa) "Direct .tar.bz2 / .zip URL" else "Direct .litertlm / .task URL") },
                    placeholder = { Text(if (isSherpa) "https://.../sherpa-onnx-whisper-base.tar.bz2" else "https://.../model.litertlm") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bearerToken,
                    onValueChange = { bearerToken = it },
                    label = { Text("Bearer Token (optional, for gated repos)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onStartDownload(url, bearerToken) },
                enabled = url.trim().startsWith("http")
            ) {
                Text("DOWNLOAD")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL")
            }
        }
    )
}
