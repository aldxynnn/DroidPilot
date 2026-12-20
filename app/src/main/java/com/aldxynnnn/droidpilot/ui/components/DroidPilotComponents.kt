package com.aldxynnnn.droidpilot.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun SurfaceGroup(
    modifier: Modifier = Modifier,
    containerColor: Color = DroidPilotTheme.colors.surface,
    borderColor: Color? = null,
    shape: Shape = RoundedCornerShape(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    SpatialGlassSurface(
        modifier = modifier,
        shape = shape,
        containerColor = containerColor,
        borderTint = borderColor,
        onClick = onClick,
        content = content,
    )
}

/**
 * Quiet, native section heading — calm sentence case instead of shouty all-caps monospace.
 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = DroidPilotTheme.colors.inkSecondary,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

/**
 * Clean native inline status indicator (subtle 7dp dot + calm text, zero bordered pill clutter).
 */
@Composable
fun InlineStatusText(
    label: String,
    toneColor: Color,
    modifier: Modifier = Modifier,
    textColor: Color = toneColor,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(toneColor),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
fun TaskStatusBadge(
    status: TaskStatus,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val (tone, label) = when (status) {
        TaskStatus.DONE -> colors.success to strings.statusCompleted
        TaskStatus.RUNNING -> colors.accent to strings.statusRunning
        TaskStatus.CANCELLED -> colors.warning to strings.statusStopped
        TaskStatus.FAILED -> colors.danger to strings.statusFailed
        TaskStatus.BLOCKED_BY_SAFETY -> colors.danger to strings.statusBlocked
    }

    InlineStatusText(
        label = label,
        toneColor = tone,
        modifier = modifier,
    )
}

/**
 * Clean native audio-level equalizer bars used only while voice dictation is actively listening.
 */
@Composable
fun VoiceWaveformVisualizer(
    amplitude: Float,
    isListening: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val smoothAmp by animateFloatAsState(
        targetValue = if (isListening) amplitude.coerceIn(0.22f, 1f) else 0.08f,
        animationSpec = tween(durationMillis = 120),
        label = "voiceBarAmplitude",
    )

    val phase = if (isListening) {
        val transition = rememberInfiniteTransition(label = "voiceBarPhase")
        val animatedPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "phaseValue",
        )
        animatedPhase
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp),
    ) {
        val barCount = 21
        val barWidth = 3.5.dp.toPx()
        val gap = (size.width - barCount * barWidth) / (barCount - 1).coerceAtLeast(1)
        val cy = size.height * 0.5f

        for (i in 0 until barCount) {
            val normalizedPos = (i.toFloat() / (barCount - 1).toFloat()) * 2f - 1f // -1..1
            val centerWeight = (1f - normalizedPos * normalizedPos * 0.72f).coerceIn(0.2f, 1f)
            val wave = if (isListening) {
                0.35f + 0.65f * abs(sin(phase + i * 0.52f).toFloat())
            } else {
                0.22f
            }
            val barH = (size.height * 0.85f * smoothAmp * centerWeight * wave).coerceAtLeast(4.dp.toPx())
            val x = i * (barWidth + gap)
            drawRoundRect(
                color = colors.accent.copy(alpha = 0.45f + 0.55f * centerWeight),
                topLeft = Offset(x, cy - barH * 0.5f),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f),
            )
        }
    }
}

/**
 * Formats recorded task goals cleanly for human reading — strips raw `[Skill]` tags,
 * raw `({{param}})` placeholders, and formats trailing `(key=value)` concisely.
 */
fun formatTaskGoalDisplay(rawGoal: String): String {
    var text = rawGoal.trim()
    text = text.removePrefix("[Skill]").trim()
    text = text.replace(Regex("""\s*\(\s*\{\{[^}]+\}\}\s*\)"""), "")
    text = text.replace(Regex("""\s*\{\{[^}]+\}\}"""), "")
    // Convert trailing "(query=baterai)" into "· baterai"
    val paramMatch = Regex("""\s*\(([^()=]+)=([^()]+)\)\s*$""").find(text)
    if (paramMatch != null) {
        val paramVal = paramMatch.groupValues[2].trim()
        val base = text.removeRange(paramMatch.range).trim()
        if (base.isNotEmpty() && paramVal.isNotEmpty()) {
            return "$base · $paramVal"
        }
    }
    return text.ifEmpty { rawGoal.trim() }
}

/**
 * Cleans internal debug prefixes like `[MockAI]` from user-facing outcome summaries.
 */
fun formatCleanSummary(rawSummary: String): String {
    return rawSummary
        .trim()
        .replace(Regex("""^\[MockAI\]\s*""", RegexOption.IGNORE_CASE), "")
        .trim()
}

/**
 * Converts internal [AgentActionType] enum values into readable localized labels.
 */
fun formatActionTypeLabel(
    actionType: AgentActionType,
    language: AppLanguage = AppLanguage.INDONESIAN,
): String = if (language == AppLanguage.INDONESIAN) {
    when (actionType) {
        AgentActionType.CLICK -> "Ketuk"
        AgentActionType.TYPE -> "Ketik"
        AgentActionType.SCROLL_DOWN -> "Gulir bawah"
        AgentActionType.SCROLL_UP -> "Gulir atas"
        AgentActionType.OPEN_APP -> "Buka aplikasi"
        AgentActionType.BACK -> "Kembali"
        AgentActionType.HOME -> "Beranda"
        AgentActionType.WAIT -> "Tunggu"
        AgentActionType.ASK_CONFIRMATION -> "Konfirmasi"
        AgentActionType.DONE -> "Selesai"
        AgentActionType.FAIL -> "Gagal"
    }
} else {
    when (actionType) {
        AgentActionType.CLICK -> "Tap"
        AgentActionType.TYPE -> "Type"
        AgentActionType.SCROLL_DOWN -> "Scroll down"
        AgentActionType.SCROLL_UP -> "Scroll up"
        AgentActionType.OPEN_APP -> "Open app"
        AgentActionType.BACK -> "Back"
        AgentActionType.HOME -> "Home"
        AgentActionType.WAIT -> "Wait"
        AgentActionType.ASK_CONFIRMATION -> "Confirm"
        AgentActionType.DONE -> "Done"
        AgentActionType.FAIL -> "Failed"
    }
}
