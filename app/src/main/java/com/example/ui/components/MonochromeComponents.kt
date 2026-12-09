package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppSettings
import com.example.data.AsrMode
import com.example.data.ClusterPeer
import com.example.data.EngineLoadState
import com.example.data.ModelSlot
import com.example.data.NodeRole
import com.example.data.StageExecutionTarget
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun MonoCard(
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    borderColor: Color? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val strokeColor = borderColor ?: if (emphasized) {
        MaterialTheme.colorScheme.outline
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val strokeWidth = if (emphasized) 1.5.dp else 1.dp

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(strokeWidth, strokeColor)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun MonoTag(
    text: String,
    modifier: Modifier = Modifier,
    inverted: Boolean = false,
    isSignal: Boolean = false
) {
    val bg = when {
        isSignal -> MaterialTheme.colorScheme.error
        inverted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        isSignal -> MaterialTheme.colorScheme.onError
        inverted -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = subtitle.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            if (trailing != null) {
                Spacer(modifier = Modifier.width(12.dp))
                trailing()
            }
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
fun ClusterTopologyStrip(
    settings: AppSettings,
    peers: List<ClusterPeer>,
    engineStates: Map<ModelSlot, EngineLoadState>,
    sherpaLoadState: EngineLoadState,
    isParallelReady: Boolean,
    onNodeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val asrPeer = if (settings.asrTarget == StageExecutionTarget.LOCAL_ONLY) null
        else peers.firstOrNull { it.role == NodeRole.WORKER_TRANSCRIBE && it.isHealthy }
    val trnPeer = if (settings.translateTarget == StageExecutionTarget.LOCAL_ONLY) null
        else peers.firstOrNull { it.role == NodeRole.WORKER_TRANSLATE && it.isHealthy }
    val rplPeer = if (settings.replyTarget == StageExecutionTarget.LOCAL_ONLY) null
        else peers.firstOrNull { it.role == NodeRole.WORKER_REPLY && it.isHealthy }

    val asrLabel = when {
        settings.asrMode == AsrMode.SPEECH_RECOGNIZER -> "MIC"
        settings.asrTarget == StageExecutionTarget.LAN_ONLY ->
            asrPeer?.let { "LAN·${it.deviceName.take(8)}" } ?: "NO LAN"
        asrPeer != null -> "LAN·${asrPeer.deviceName.take(8)}"
        settings.asrMode == AsrMode.SHERPA_ONNX -> when {
            sherpaLoadState.isLoaded -> "ONNX·HOT"
            settings.isSherpaAssigned -> "ONNX"
            else -> "UNSET"
        }
        settings.transcribeModel.filePath.isNotBlank() ->
            if (engineStates[ModelSlot.TRANSCRIBE]?.isLoaded == true) "LOCAL·HOT" else "LOCAL"
        else -> "UNSET"
    }
    val trnLabel = when {
        settings.translateTarget == StageExecutionTarget.LAN_ONLY ->
            trnPeer?.let { "LAN·${it.deviceName.take(8)}" } ?: "NO LAN"
        trnPeer != null -> "LAN·${trnPeer.deviceName.take(8)}"
        settings.effectiveModelPath(ModelSlot.TRANSLATE).isNotBlank() ->
            if (engineStates[ModelSlot.TRANSLATE]?.isLoaded == true) "LOCAL·HOT" else "LOCAL"
        else -> "UNSET"
    }
    val rplLabel = when {
        settings.replyTarget == StageExecutionTarget.LAN_ONLY ->
            rplPeer?.let { "LAN·${it.deviceName.take(8)}" } ?: "NO LAN"
        rplPeer != null -> "LAN·${rplPeer.deviceName.take(8)}"
        settings.effectiveModelPath(ModelSlot.REPLY).isNotBlank() ->
            if (engineStates[ModelSlot.REPLY]?.isLoaded == true) "LOCAL·HOT" else "LOCAL"
        else -> "UNSET"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onNodeClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NodeBadgePill(
                stage = if (settings.asrTarget == StageExecutionTarget.LOCAL_ONLY) "01 ASR · PIN" else "01 ASR",
                target = asrLabel,
                ready = asrLabel != "UNSET" && asrLabel != "NO LAN",
                isLan = asrLabel.startsWith("LAN"),
                modifier = Modifier.weight(1f)
            )
            NodeBadgePill(
                stage = if (settings.translateTarget == StageExecutionTarget.LOCAL_ONLY) "02 TRN · PIN" else "02 TRN",
                target = trnLabel,
                ready = trnLabel != "UNSET" && trnLabel != "NO LAN",
                isLan = trnLabel.startsWith("LAN"),
                modifier = Modifier.weight(1f)
            )
            NodeBadgePill(
                stage = if (settings.replyTarget == StageExecutionTarget.LOCAL_ONLY) "03 RPL · PIN" else "03 RPL",
                target = rplLabel,
                ready = rplLabel != "UNSET" && rplLabel != "NO LAN",
                isLan = rplLabel.startsWith("LAN"),
                modifier = Modifier.weight(1f)
            )
        }
        if (isParallelReady) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MonoTag(text = "PARALLEL · 02 + 03 CONCURRENT", inverted = true)
                Text(
                    text = if (settings.enableLanStreaming) "SSE STREAMING ON" else "SYNC HTTP",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun NodeBadgePill(
    stage: String,
    target: String,
    ready: Boolean,
    isLan: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (isLan) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val fg = if (isLan) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val borderColor = if (ready) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isLan -> MaterialTheme.colorScheme.onPrimary
                            ready -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                    )
            )
            Text(
                text = stage,
                style = MaterialTheme.typography.labelSmall,
                color = if (isLan) fg.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = target,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun LiveWaveformCanvas(
    amplitude: Float,
    isListening: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "waveform")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val activeColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        val barCount = 28
        val gap = size.width / (barCount * 2f)
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        val centerY = size.height / 2f

        for (i in 0 until barCount) {
            val normalizedPos = i.toFloat() / (barCount - 1)
            val envelope = 1f - abs(normalizedPos - 0.5f) * 1.4f
            val heightRatio = if (isListening) {
                val wave = (sin(phase + i * 0.55f) * 0.5f + 0.5f)
                (0.18f + amplitude.coerceIn(0.1f, 1f) * wave * envelope.coerceAtLeast(0.25f)).coerceIn(0.14f, 0.96f)
            } else {
                0.14f
            }
            val barH = size.height * heightRatio
            val left = i * (barWidth + gap)
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(left, centerY - barH / 2f),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun StageSkeletonBars(
    label: String,
    trailingBadge: String? = null,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    MonoCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MonoTag(text = label, inverted = true)
            if (!trailingBadge.isNullOrBlank()) {
                MonoTag(text = trailingBadge)
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .height(18.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * 0.35f))
        )
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.62f)
                .height(14.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * 0.22f))
        )
    }
}

@Composable
fun StreamingStageCard(
    stageLabel: String,
    streamingText: String,
    isParallel: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "streamCursor")
    val pulse by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "streamPulse"
    )
    MonoCard(emphasized = true, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoTag(text = stageLabel, inverted = true)
                if (isParallel) {
                    MonoTag(text = "PARALLEL")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = pulse))
                )
                Text(
                    text = "STREAMING",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(12.dp)
        ) {
            Text(
                text = streamingText.trimStart() + "▌",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format("%.2f GB", bytes / gb)
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
