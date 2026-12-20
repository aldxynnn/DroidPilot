package com.aldxynnnn.droidpilot.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Minimalist geometric mark for DroidPilot — a precision frame with a directional
 * pilot chevron and focus dot, avoiding generic AI sparkle iconography.
 */
@Composable
fun DroidPilotMark(
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
) {
    val colors = DroidPilotTheme.colors
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.085f
        val inset = stroke / 2f
        val corner = w * 0.26f

        drawRoundRect(
            color = colors.accentSoft,
            topLeft = Offset(inset, inset),
            size = Size(w - stroke, h - stroke),
            cornerRadius = CornerRadius(corner, corner),
        )
        drawRoundRect(
            color = colors.accent.copy(alpha = 0.55f),
            topLeft = Offset(inset, inset),
            size = Size(w - stroke, h - stroke),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = stroke),
        )

        val chevron = Path().apply {
            moveTo(w * 0.34f, h * 0.31f)
            lineTo(w * 0.67f, h * 0.50f)
            lineTo(w * 0.34f, h * 0.69f)
        }
        drawPath(
            path = chevron,
            color = colors.accent,
            style = Stroke(
                width = stroke * 1.15f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@Composable
fun SurfaceGroup(
    modifier: Modifier = Modifier,
    containerColor: Color = DroidPilotTheme.colors.surface,
    borderColor: Color = DroidPilotTheme.colors.hairline,
    shape: Shape = RoundedCornerShape(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = containerColor,
        shape = shape,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(content = content)
    }
}

@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

@Composable
fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    borderColor: Color = contentColor.copy(alpha = 0.24f),
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier
            .clip(CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = containerColor,
        contentColor = contentColor,
        shape = CircleShape,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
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
    val (bg, fg, label) = when (status) {
        TaskStatus.DONE -> Triple(colors.successSoft, colors.success, "Done")
        TaskStatus.RUNNING -> Triple(colors.accentSoft, colors.accent, "Running")
        TaskStatus.CANCELLED -> Triple(colors.warningSoft, colors.warning, "Stopped")
        TaskStatus.FAILED -> Triple(colors.dangerSoft, colors.danger, "Failed")
        TaskStatus.BLOCKED_BY_SAFETY -> Triple(colors.dangerSoft, colors.danger, "Blocked")
    }

    StatusPill(
        label = label,
        containerColor = bg,
        contentColor = fg,
        dotColor = fg,
        modifier = modifier,
    )
}

@Composable
fun VoiceWaveformVisualizer(
    amplitude: Float,
    isListening: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 19,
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

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp),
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
                    .width(3.dp)
                    .fillMaxHeight(fraction)
                    .clip(CircleShape)
                    .background(colors.accent),
            )
        }
    }
}
