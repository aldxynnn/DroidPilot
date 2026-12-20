package com.aldxynnnn.droidpilot.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.SpatialMonoChip
import com.aldxynnnn.droidpilot.ui.components.TaskStatusBadge
import com.aldxynnnn.droidpilot.ui.components.formatActionTypeLabel
import com.aldxynnnn.droidpilot.ui.components.formatCleanSummary
import com.aldxynnnn.droidpilot.ui.components.formatTaskGoalDisplay
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoCaption
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun TaskSummaryBlock(run: TaskRunEntity) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val formattedStart = DateFormat.getDateTimeInstance(
        DateFormat.SHORT,
        DateFormat.SHORT,
    ).format(Date(run.startedAt))

    val durationText = run.finishedAt?.let { finished ->
        formatDuration((finished - run.startedAt).coerceAtLeast(0L))
    } ?: strings.inProgressLabel

    SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TaskStatusBadge(status = run.status)
                Text(
                    text = formattedStart,
                    style = MonoCaption,
                    color = colors.inkTertiary,
                )
            }
            Text(
                text = formatTaskGoalDisplay(run.goal),
                style = MaterialTheme.typography.titleMedium,
                color = colors.inkPrimary,
            )
            Text(
                text = "${strings.stepProgressShort(run.stepCount, run.maxSteps)} · $durationText · ${formatMode(run.modeUsed, strings.language)}",
                style = MonoCaption,
                color = colors.inkSecondary,
            )
        }
    }
}

@Composable
internal fun TaskOutcomeBlock(
    isError: Boolean,
    text: String,
    onCopyClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val tone = if (isError) colors.danger else colors.success

    SpatialGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        borderTint = tone,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isError) strings.errorDetailsLabel else strings.resultLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = tone,
                )
                TextButton(onClick = onCopyClick) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = colors.accent,
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(strings.copy, color = colors.accent, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(
                text = formatCleanSummary(text),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkPrimary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StepTimelineRow(
    step: ActionStepEntity,
    isLast: Boolean,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val dotBg = if (step.succeeded) colors.elevated else colors.dangerSoft
    val dotFg = if (step.succeeded) colors.inkPrimary else colors.danger
    val dotBorder = if (step.succeeded) colors.hairline else colors.dangerBorder

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxHeight(),
        ) {
            Surface(
                modifier = Modifier.size(26.dp),
                shape = CircleShape,
                color = dotBg,
                border = BorderStroke(1.dp, dotBorder),
                tonalElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "${step.stepNumber}",
                        style = MonoLabelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = dotFg,
                    )
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        .clip(CircleShape)
                        .background(colors.hairline),
                )
            }
        }

        SpatialGlassSurface(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 0.dp else 6.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SpatialMonoChip(text = formatActionTypeLabel(step.actionType, strings.language), accent = true)
                    SpatialMonoChip(text = "${step.durationMs}ms")
                    if (step.safetyStatus != "ALLOWED") {
                        val isInfoTag = step.safetyStatus == "SKILL_FAST_LOCAL" ||
                            step.safetyStatus == "FAST_LOCAL_NORMALIZER" ||
                            step.safetyStatus == "FAST_LOCAL_POPUP"
                        Surface(
                            color = if (isInfoTag) colors.elevated else colors.warningSoft,
                            contentColor = if (isInfoTag) colors.inkSecondary else colors.warning,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = formatSafetyLabel(step.safetyStatus, strings.language),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MonoCaption,
                            )
                        }
                    }
                }

                if (step.thought.isNotBlank()) {
                    Text(
                        text = formatCleanSummary(step.thought),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkPrimary,
                    )
                }

                val targetInfo = buildString {
                    step.targetLabel?.takeIf { it.isNotBlank() }?.let { append("Target: $it") }
                    step.targetNodeId?.let {
                        if (isNotEmpty()) append(" ")
                        append("(#$it)")
                    }
                }
                if (targetInfo.isNotEmpty()) {
                    Text(
                        text = targetInfo,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                    )
                }

                step.inputText?.takeIf { it.isNotBlank() }?.let { input ->
                    Text(
                        text = "Input: $input",
                        style = MonoCaption,
                        color = colors.accent,
                    )
                }

                Text(
                    text = step.packageName,
                    style = MonoCaption,
                    color = colors.inkTertiary,
                )

                step.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.danger,
                    )
                }
            }
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    return if (durationMs < 1_000L) {
        "${durationMs}ms"
    } else {
        String.format(Locale.US, "%.1fs", durationMs / 1_000.0)
    }
}

private fun formatMode(mode: LlmMode, language: AppLanguage): String = when (mode) {
    LlmMode.MANAGED_PROXY -> if (language == AppLanguage.INDONESIAN) "Terkelola" else "Managed"
    LlmMode.BYOK_GEMINI -> "Gemini"
    LlmMode.BYOK_OPENAI_COMPATIBLE -> if (language == AppLanguage.INDONESIAN) "API Kustom" else "Custom API"
}

private fun formatSafetyLabel(status: String, language: AppLanguage): String {
    val isIndo = language == AppLanguage.INDONESIAN
    return when (status) {
        "CONFIRMED_BY_USER" -> if (isIndo) "Disetujui" else "Approved"
        "CONFIRMED_KEYWORD_GATE" -> if (isIndo) "Terkonfirmasi" else "Confirmed"
        "SKILL_FAST_LOCAL" -> if (isIndo) "Putar cepat" else "Fast replay"
        "SKILL_HEALED" -> if (isIndo) "Dipulihkan AI" else "AI recovered"
        "FAST_LOCAL_NORMALIZER" -> if (isIndo) "Buka cepat" else "Fast launch"
        "FAST_LOCAL_POPUP" -> if (isIndo) "Tutup pop-up" else "Dismissed pop-up"
        "BLOCKED", "BLOCKED_APP", "BLOCKED_BY_SAFETY" -> if (isIndo) "Diblokir" else "Blocked"
        "BLOCKED_STUCK" -> if (isIndo) "Cegah macet" else "Loop guard"
        "NEEDS_CONFIRMATION" -> if (isIndo) "Perlu izin" else "Approval needed"
        else -> status.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }
}
