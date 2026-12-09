package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.AsrMode
import com.example.data.ClusterPeer
import com.example.data.ModelSlot
import com.example.data.NodeRole
import com.example.data.StageExecutionTarget
import com.example.ui.MainUiState
import com.example.ui.components.MonoCard
import com.example.ui.components.MonoTag
import com.example.ui.components.ScreenHeader

@Composable
fun MeshScreen(
    state: MainUiState,
    onSelectRole: (NodeRole) -> Unit,
    onSelectStageTarget: (ModelSlot, StageExecutionTarget) -> Unit,
    onLoadLocalModel: (ModelSlot) -> Unit,
    onNavigateToModels: () -> Unit,
    onUpdatePort: (Int) -> Unit,
    onStartWorker: () -> Unit,
    onStopWorker: () -> Unit,
    onToggleDiscovery: () -> Unit,
    onPingPeers: () -> Unit,
    onAddManualPeer: (name: String, role: NodeRole, host: String, port: Int) -> Unit,
    onRemoveManualPeer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showManualDialog by remember { mutableStateOf(false) }
    var portInput by remember(state.settings.workerPort) {
        mutableStateOf(state.settings.workerPort.toString())
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Foreground service still runs even if notification permission is declined on Android 13+
        onStartWorker()
    }

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.mesh_title),
            subtitle = stringResource(R.string.mesh_subtitle),
            trailing = {
                MonoTag(
                    text = state.settings.nodeRole.shortCode,
                    inverted = true
                )
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Device Role Selector
            item(key = "role_selector") {
                MonoCard {
                    Text(
                        text = stringResource(R.string.mesh_role_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Assign this phone's role on local Wi-Fi",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NodeRole.entries.forEach { role ->
                            val selected = state.settings.nodeRole == role
                            Row(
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
                                    .clickable { onSelectRole(role) }
                                    .padding(12.dp)
                                    .testTag("role_option_${role.wireValue.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = role.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = role.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                MonoTag(
                                    text = role.shortCode,
                                    inverted = !selected
                                )
                            }
                        }
                    }
                }
            }

            // Worker Node Host Console (when phone is a Worker)
            if (state.settings.nodeRole != NodeRole.COORDINATOR) {
                item(key = "worker_console") {
                    val worker = state.workerState
                    MonoCard(emphasized = worker.isRunning) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MonoTag(
                                text = if (worker.isRunning) "WORKER ONLINE" else "WORKER OFFLINE",
                                inverted = worker.isRunning
                            )
                            Text(
                                text = "SERVED: ${worker.requestsServed}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "${state.localWifiIp}:${state.settings.workerPort}",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = worker.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        worker.error?.let { err ->
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }.take(5)
                                    portInput = digits
                                    digits.toIntOrNull()?.let { p ->
                                        if (p in 1024..65535) onUpdatePort(p)
                                    }
                                },
                                label = { Text("PORT") },
                                singleLine = true,
                                enabled = !worker.isRunning,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.width(120.dp)
                            )

                            Button(
                                onClick = {
                                    if (worker.isRunning) {
                                        onStopWorker()
                                    } else {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.POST_NOTIFICATIONS
                                            ) != PackageManager.PERMISSION_GRANTED
                                        ) {
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            onStartWorker()
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (worker.isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .testTag("worker_service_toggle_button")
                            ) {
                                Icon(
                                    imageVector = if (worker.isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        if (worker.isRunning) R.string.mesh_worker_stop else R.string.mesh_worker_start
                                    ),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            } else {
                // Coordinator Per-Stage Compute Routing (Run on This Phone vs Auto vs LAN Worker)
                item(key = "coordinator_stage_routing") {
                    CoordinatorStageRoutingCard(
                        state = state,
                        onSelectStageTarget = onSelectStageTarget,
                        onLoadLocalModel = onLoadLocalModel,
                        onNavigateToModels = onNavigateToModels
                    )
                }

                // Coordinator Peer Discovery & Manual IP Console
                item(key = "coordinator_controls") {
                    MonoCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "LAN PEERS (${state.peers.size})",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = "THIS PHONE: ${state.localWifiIp}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = state.discoveryStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.isParallelClusterReady) {
                            Spacer(modifier = Modifier.height(8.dp))
                            MonoTag(text = "PARALLEL DISPATCH ARMED · 02 TRN + 03 RPL", inverted = true)
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onToggleDiscovery,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("scan_lan_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Radar,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (state.isDiscovering) "STOP SCAN" else stringResource(R.string.mesh_refresh_peers),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            OutlinedButton(
                                onClick = { showManualDialog = true },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("add_manual_peer_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.mesh_add_manual),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        if (state.peers.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onPingPeers,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("ping_peers_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("PING ALL PEERS", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                if (state.peers.isEmpty()) {
                    item(key = "peers_empty") {
                        MonoCard {
                            Text(
                                text = "Single-Phone Mode Active",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "No remote Wi-Fi workers connected yet. To distribute inference across 3 phones, open LangChat on your other phones on the same Wi-Fi, assign each a Worker role, and tap Start Worker Node.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(state.peers, key = { it.id }) { peer ->
                        PeerNodeCard(
                            peer = peer,
                            onRemove = if (peer.isManual) {
                                { onRemoveManualPeer(peer.id) }
                            } else null
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    if (showManualDialog) {
        AddManualPeerDialog(
            onDismiss = { showManualDialog = false },
            onAdd = { name, role, host, port ->
                onAddManualPeer(name, role, host, port)
                showManualDialog = false
            }
        )
    }
}

@Composable
private fun CoordinatorStageRoutingCard(
    state: MainUiState,
    onSelectStageTarget: (ModelSlot, StageExecutionTarget) -> Unit,
    onLoadLocalModel: (ModelSlot) -> Unit,
    onNavigateToModels: () -> Unit
) {
    val settings = state.settings
    MonoCard(
        emphasized = true,
        modifier = Modifier.testTag("coordinator_stage_routing_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "COORDINATOR STAGE ROUTING",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            MonoTag(text = "HYBRID READY", inverted = true)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Run models on this Coordinator phone or offload per stage",
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Pin any stage to THIS PHONE to run local models directly on your Coordinator, even when Wi-Fi Workers are online. Splitting 02 TRN and 03 RPL across This Phone + 1 Worker runs them in parallel.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(14.dp))

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ModelSlot.entries.forEachIndexed { idx, slot ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                val selectedTarget = settings.stageTarget(slot)
                val isAndroidMic = slot == ModelSlot.TRANSCRIBE && settings.asrMode == AsrMode.SPEECH_RECOGNIZER
                val isSherpa = slot == ModelSlot.TRANSCRIBE && settings.asrMode == AsrMode.SHERPA_ONNX
                val localPath = settings.effectiveModelPath(slot)
                val localLoaded = when {
                    isAndroidMic -> true
                    isSherpa -> state.sherpaLoadState.isLoaded
                    else -> state.engineStates[slot]?.isLoaded == true
                }
                val localLoading = when {
                    isSherpa -> state.sherpaLoadState.isLoading
                    else -> state.engineStates[slot]?.isLoading == true
                }
                val localStatusText = when {
                    isAndroidMic -> "ANDROID MIC"
                    localLoading -> "LOADING..."
                    localLoaded -> {
                        val detail = if (isSherpa) {
                            state.sherpaLoadState.detailLabel.ifBlank { "ONNX" }
                        } else {
                            state.engineStates[slot]?.activeBackend?.label ?: "LOCAL"
                        }
                        "LOADED · $detail"
                    }
                    localPath.isNotBlank() -> {
                        val name = settings.effectiveModelDisplayName(slot).take(18)
                        if (name.isNotBlank()) "ON DISK · $name" else "ON DISK"
                    }
                    else -> "NO LOCAL MODEL"
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MonoTag(
                                text = slot.stageCode,
                                inverted = selectedTarget == StageExecutionTarget.LOCAL_ONLY
                            )
                            Text(
                                text = when (slot) {
                                    ModelSlot.TRANSCRIBE -> "Speech"
                                    ModelSlot.TRANSLATE -> "Translate"
                                    ModelSlot.REPLY -> "Replies"
                                },
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Text(
                            text = localStatusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (localLoaded) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StageExecutionTarget.entries.forEach { target ->
                            val active = selectedTarget == target
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(
                                        1.dp,
                                        if (active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .clickable { onSelectStageTarget(slot, target) }
                                    .testTag("stage_route_${slot.key}_${target.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = target.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Inline action when pinned to THIS PHONE so user can load or install immediately
                    if (selectedTarget == StageExecutionTarget.LOCAL_ONLY && !isAndroidMic) {
                        if (localPath.isBlank()) {
                            OutlinedButton(
                                onClick = onNavigateToModels,
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                            ) {
                                Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("DOWNLOAD OR ASSIGN LOCAL ${slot.stageCode} MODEL →", style = MaterialTheme.typography.labelSmall)
                            }
                        } else if (!localLoaded && !localLoading) {
                            OutlinedButton(
                                onClick = { onLoadLocalModel(slot) },
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .testTag("mesh_load_local_${slot.key}")
                            ) {
                                Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("WARM UP ${slot.stageCode} ON THIS PHONE", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeerNodeCard(
    peer: ClusterPeer,
    onRemove: (() -> Unit)?
) {
    MonoCard(emphasized = peer.isHealthy) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (peer.isHealthy) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        )
                )
                MonoTag(text = peer.role.shortCode, inverted = peer.isHealthy)
                if (peer.supportsStreaming && peer.role != NodeRole.WORKER_TRANSCRIBE) {
                    MonoTag(text = "SSE")
                }
                if (peer.asrEngine.isNotBlank()) {
                    MonoTag(text = peer.asrEngine.replace("_", " "))
                }
                if (peer.isManual) {
                    MonoTag(text = "MANUAL")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                peer.lastPingMs?.let { rtt ->
                    Text(
                        text = if (peer.isHealthy) "${rtt}ms" else "OFFLINE",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (peer.isHealthy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                }
                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove manual peer"
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = peer.deviceName,
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "${peer.host}:${peer.port}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (peer.modelName.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "MODEL: ${peer.modelName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AddManualPeerDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, role: NodeRole, host: String, port: Int) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("192.168.1.") }
    var port by remember { mutableStateOf("8766") }
    var selectedRole by remember { mutableStateOf(NodeRole.WORKER_TRANSLATE) }

    val workerRoles = listOf(
        NodeRole.WORKER_TRANSCRIBE,
        NodeRole.WORKER_TRANSLATE,
        NodeRole.WORKER_REPLY
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Add Worker by IP", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Use this if your Wi-Fi router blocks mDNS auto-discovery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Device Label (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Worker IP Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("STAGE ROLE", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    workerRoles.forEach { role ->
                        val active = selectedRole == role
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable { selectedRole = role }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = role.shortCode,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onAdd(name, selectedRole, host, port.toIntOrNull() ?: 8766)
                },
                enabled = host.trim().isNotBlank()
            ) {
                Text("ADD PEER")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL")
            }
        }
    )
}
