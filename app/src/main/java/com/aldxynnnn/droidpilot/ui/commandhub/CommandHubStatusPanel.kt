package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.ui.components.InlineStatusText
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.SpatialProgressTrack
import com.aldxynnnn.droidpilot.ui.components.formatCleanSummary
import com.aldxynnnn.droidpilot.ui.components.formatTaskGoalDisplay
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceInputState

@Composable
internal fun HubListeningCanvas(
    voiceState: VoiceInputState,
    onToggleLanguage: () -> Unit,
    onStopListening: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val langLabel = if (voiceState.languageTag == VoiceInputController.INDONESIAN_LANGUAGE_TAG) "ID" else "EN"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SpatialGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            borderTint = colors.accent,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InlineStatusText(
                        label = strings.coreListening,
                        toneColor = colors.accent,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = onToggleLanguage,
                            shape = RoundedCornerShape(8.dp),
                            color = colors.elevated,
                            tonalElevation = 0.dp,
                        ) {
                            Text(
                                text = langLabel,
                                style = MonoLabelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.inkPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        TextButton(
                            onClick = onStopListening,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(strings.done, color = colors.accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Text(
                    text = voiceState.partialText.ifBlank { strings.listeningHint },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (voiceState.partialText.isBlank()) colors.inkSecondary else colors.inkPrimary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun HubActiveRunFeed(
    agentState: AgentRunUiState,
    elapsedSec: Long,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val secUnit = if (strings.language == AppLanguage.INDONESIAN) "dtk" else "s"
    val progress = if (agentState.maxSteps > 0) {
        (agentState.currentStep.toFloat() / agentState.maxSteps.toFloat()).coerceIn(0.06f, 1f)
    } else {
        0.1f
    }

    val phaseColor = when (agentState.status) {
        AgentState.PAUSED, AgentState.WAITING_CONFIRMATION -> colors.warning
        else -> colors.accent
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InlineStatusText(
                        label = agentState.phase.hudLabel,
                        toneColor = phaseColor,
                    )
                    Text(
                        text = "${strings.stepOfSteps(agentState.currentStep, agentState.maxSteps)} · ${elapsedSec}$secUnit",
                        style = MonoLabelMedium,
                        color = colors.inkSecondary,
                    )
                }

                if (agentState.goal.isNotBlank()) {
                    Text(
                        text = formatTaskGoalDisplay(agentState.goal),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                SpatialProgressTrack(
                    progress = progress,
                    activeColor = phaseColor,
                )

                Text(
                    text = agentState.lastActionSummary
                        .ifBlank { agentState.lastThought }
                        .ifBlank { strings.readingScreen },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val pending = agentState.pendingConfirmation
        if (agentState.status == AgentState.WAITING_CONFIRMATION && pending != null) {
            SpatialGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                borderTint = colors.warning,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    InlineStatusText(
                        label = strings.approvalRequired,
                        toneColor = colors.warning,
                    )
                    Text(
                        text = pending.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onDeny,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = spatialSpecularBorder(),
                        ) {
                            Text(strings.deny, color = colors.inkPrimary)
                        }
                        Button(
                            onClick = onApprove,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text(strings.approve, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HubResultBanner(
    agentState: AgentRunUiState,
    onOpenDetails: ((Long) -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val isSuccess = agentState.status == AgentState.COMPLETED
    val isCancelled = agentState.status == AgentState.CANCELLED
    val toneColor = when {
        isSuccess -> colors.success
        isCancelled -> colors.warning
        else -> colors.danger
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SpatialGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            borderTint = toneColor,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InlineStatusText(
                        label = when (agentState.status) {
                            AgentState.COMPLETED -> "${strings.statusCompleted} · ${strings.stepsCount(agentState.currentStep)}"
                            AgentState.CANCELLED -> strings.statusStopped
                            AgentState.BLOCKED_BY_SAFETY -> strings.coreBlocked
                            else -> strings.statusFailed
                        },
                        toneColor = toneColor,
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.close,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (agentState.goal.isNotBlank()) {
                    Text(
                        text = formatTaskGoalDisplay(agentState.goal),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.inkPrimary,
                    )
                }

                val summaryText = agentState.finalSummary?.takeIf { it.isNotBlank() }?.let(::formatCleanSummary)
                    ?: agentState.errorMessage?.takeIf { it.isNotBlank() }
                    ?: strings.taskFinished

                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkSecondary,
                )

                val runId = agentState.taskRunId
                if (runId != null && onOpenDetails != null) {
                    TextButton(
                        onClick = { onOpenDetails(runId) },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(strings.viewTaskDetails, color = colors.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
