package com.aldxynnnn.droidpilot.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun DroidPilotCard(
    modifier: Modifier = Modifier,
    containerColor: Color = DroidPilotTheme.colors.cardSurface,
    borderColor: Color = DroidPilotTheme.colors.cardBorder,
    borderWidth: Dp = 1.dp,
    shape: Shape = RoundedCornerShape(20.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = containerColor,
        shape = shape,
        border = BorderStroke(borderWidth, borderColor),
    ) {
        Column(content = content)
    }
}

@Composable
fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    borderColor: Color = contentColor.copy(alpha = 0.25f),
    icon: ImageVector? = null,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = CircleShape,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun TaskStatusBadge(
    status: TaskStatus,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val (bg, fg, icon) = when (status) {
        TaskStatus.DONE -> Triple(colors.successContainer, colors.success, Icons.Rounded.CheckCircle)
        TaskStatus.RUNNING -> Triple(colors.runningContainer, colors.accentCyan, Icons.Rounded.PlayArrow)
        TaskStatus.CANCELLED -> Triple(colors.warningContainer, colors.warning, Icons.Rounded.Cancel)
        TaskStatus.FAILED -> Triple(colors.dangerContainer, colors.danger, Icons.Rounded.ErrorOutline)
        TaskStatus.BLOCKED_BY_SAFETY -> Triple(colors.dangerContainer, colors.danger, Icons.Rounded.Block)
    }
    val label = when (status) {
        TaskStatus.DONE -> "DONE"
        TaskStatus.RUNNING -> "RUNNING"
        TaskStatus.CANCELLED -> "CANCELLED"
        TaskStatus.FAILED -> "FAILED"
        TaskStatus.BLOCKED_BY_SAFETY -> "BLOCKED"
    }

    StatusPill(
        label = label,
        containerColor = bg,
        contentColor = fg,
        icon = icon,
        modifier = modifier,
    )
}

@Composable
fun TintedIconBox(
    icon: ImageVector,
    tint: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    boxSize: Dp = 40.dp,
    iconSize: Dp = 20.dp,
) {
    Surface(
        modifier = modifier.size(boxSize),
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.22f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * Visualizer waveform suara langsung yang bereaksi terhadap amplitudo [amplitude] (0f..1f)
 * dari `SpeechRecognizer.onRmsChanged`.
 */
@Composable
fun VoiceWaveformVisualizer(
    amplitude: Float,
    isListening: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 21,
) {
    val colors = DroidPilotTheme.colors
    val smoothAmp by animateFloatAsState(
        targetValue = if (isListening) amplitude.coerceIn(0.06f, 1f) else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "voiceAmplitude",
    )

    val phase = if (isListening) {
        val transition = rememberInfiniteTransition(label = "voiceWaveformPhase")
        val animatedPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "phaseValue",
        )
        animatedPhase
    } else {
        0f
    }

    val barBrush = Brush.verticalGradient(
        colors = listOf(colors.accentCyan, colors.accentIndigo),
    )

    Row(
        modifier = modifier.height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val centerIndex = (barCount - 1) / 2f
        for (index in 0 until barCount) {
            val distanceNorm = abs(index - centerIndex) / centerIndex.coerceAtLeast(1f)
            val envelope = 1f - (distanceNorm * 0.62f)
            val wave = if (isListening) {
                0.45f + 0.55f * ((sin(phase + index * 0.65f) + 1f) * 0.5f)
            } else {
                0.2f
            }
            val fraction = if (isListening) {
                (0.16f + smoothAmp * envelope * wave * 0.84f).coerceIn(0.14f, 1f)
            } else {
                0.14f
            }

            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight(fraction)
                    .clip(CircleShape)
                    .background(barBrush),
            )
        }
    }
}

/**
 * Titik status berdenyut halus dengan halo luar, aktif hanya saat [isPulsing] bernilai true.
 */
@Composable
fun PulsingStatusOrb(
    color: Color,
    isPulsing: Boolean,
    modifier: Modifier = Modifier,
    dotSize: Dp = 10.dp,
) {
    val haloScale: Float
    val haloAlpha: Float
    if (isPulsing) {
        val transition = rememberInfiniteTransition(label = "statusOrbPulse")
        val animatedScale by transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbScale",
        )
        val animatedAlpha by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbAlpha",
        )
        haloScale = animatedScale
        haloAlpha = animatedAlpha
    } else {
        haloScale = 1.35f
        haloAlpha = 0.25f
    }

    Box(
        modifier = modifier.size(dotSize * 2f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(dotSize)
                .scale(haloScale)
                .alpha(haloAlpha)
                .clip(CircleShape)
                .background(color),
        )
        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(color),
        )
    }
}
