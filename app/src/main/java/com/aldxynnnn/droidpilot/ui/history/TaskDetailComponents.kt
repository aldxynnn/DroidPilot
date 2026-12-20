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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.ui.components.SurfaceGroup
import com.aldxynnnn.droidpilot.ui.components.TaskStatusBadge
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun TaskSummaryBlock(run: TaskRunEntity) {
    val formattedStart = DateFormat.getDateTimeInstance(
        DateFormat.SHORT,
        DateFormat.SHORT,
    ).format(Date(run.startedAt))

    val durationText = run.finishedAt?.let { finished ->
        formatDuration((finished - run.startedAt).coerceAtLeast(0L))
    } ?: "Running"

    SurfaceGroup(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TaskStatusBadge(status = run.status)
                Text(
                    text = formattedStart,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = run.goal,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${run.stepCount}/${run.maxSteps} steps · $durationText · ${formatMode(run.modeUsed)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val tone = if (isError) colors.danger else colors.success

    SurfaceGroup(
        modifier = Modifier.fillMaxWidth(),
        borderColor = tone.copy(alpha = 0.4f),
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
                    text = if (isError) "Failure reason" else "Final output",
                    style = MaterialTheme.typography.titleSmall,
                    color = tone,
                )
                TextButton(onClick = onCopyClick) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = tone,
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Copy", color = tone, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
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
    val dotBg = if (step.succeeded) colors.successSoft else colors.dangerSoft
    val dotFg = if (step.succeeded) colors.success else colors.danger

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
                modifier = Modifier.size(28.dp),
                shape = CircleShape,
                color = dotBg,
                border = BorderStroke(1.dp, dotFg.copy(alpha = 0.4f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "${step.stepNumber}",
                        style = MaterialTheme.typography.labelMedium,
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

        SurfaceGroup(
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
                    Surface(
                        color = colors.accentSoft,
                        contentColor = colors.accent,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = step.actionType.name,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Surface(
                        color = colors.elevated,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "${step.durationMs}ms",
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (step.safetyStatus != "ALLOWED") {
                        Surface(
                            color = colors.warningSoft,
                            contentColor = colors.warning,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = formatSafetyLabel(step.safetyStatus),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }

                if (step.thought.isNotBlank()) {
                    Text(
                        text = step.thought,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                step.inputText?.takeIf { it.isNotBlank() }?.let { input ->
                    Text(
                        text = "Input: $input",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.accent,
                    )
                }

                Text(
                    text = step.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

private fun formatMode(mode: LlmMode): String = when (mode) {
    LlmMode.MANAGED_PROXY -> "Managed Proxy"
    LlmMode.BYOK_GEMINI -> "BYOK Gemini"
    LlmMode.BYOK_OPENAI_COMPATIBLE -> "BYOK OpenAI"
}

private fun formatSafetyLabel(status: String): String = when (status) {
    "CONFIRMED_BY_USER" -> "Approved"
    "CONFIRMED_KEYWORD_GATE" -> "Safety Gate OK"
    "FAST_LOCAL_NORMALIZER" -> "Local · Launch"
    "FAST_LOCAL_POPUP" -> "Local · Pop-up"
    "BLOCKED", "BLOCKED_APP", "BLOCKED_BY_SAFETY" -> "Blocked"
    "BLOCKED_STUCK" -> "Stuck Guard"
    "NEEDS_CONFIRMATION" -> "Needs Approval"
    else -> status
}
