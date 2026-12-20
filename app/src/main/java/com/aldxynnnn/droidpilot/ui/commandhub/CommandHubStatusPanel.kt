package com.aldxynnnn.droidpilot.ui.commandhub

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.ui.components.StatusPill
import com.aldxynnnn.droidpilot.ui.components.SurfaceGroup
import com.aldxynnnn.droidpilot.ui.components.VoiceWaveformVisualizer
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceInputState
import kotlinx.coroutines.delay

@Composable
internal fun HubListeningCanvas(
    voiceState: VoiceInputState,
    onToggleLanguage: () -> Unit,
    onStopListening: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val langLabel = if (voiceState.languageTag == VoiceInputController.INDONESIAN_LANGUAGE_TAG) "ID" else "EN"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SurfaceGroup(
            modifier = Modifier.fillMaxWidth(),
            borderColor = colors.accent.copy(alpha = 0.45f),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        label = "Listening",
                        containerColor = colors.accentSoft,
                        contentColor = colors.accent,
                        dotColor = colors.accent,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = onToggleLanguage,
                            shape = CircleShape,
                            color = colors.elevated,
                            border = BorderStroke(1.dp, colors.hairline),
                        ) {
                            Text(
                                text = langLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        TextButton(
                            onClick = onStopListening,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("Done", color = colors.accent)
                        }
                    }
                }
                VoiceWaveformVisualizer(
                    amplitude = voiceState.amplitude,
                    isListening = true,
                )
                Text(
                    text = voiceState.partialText.ifBlank { "Speak your command clearly..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun HubActiveRunFeed(
    agentState: AgentRunUiState,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val startRealtime = remember(agentState.taskRunId) { SystemClock.elapsedRealtime() }
    var elapsedSec by remember(agentState.taskRunId) { mutableLongStateOf(0L) }

    LaunchedEffect(agentState.taskRunId, agentState.status) {
        while (agentState.status == AgentState.RUNNING) {
            elapsedSec = ((SystemClock.elapsedRealtime() - startRealtime) / 1_000L).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    val progress = if (agentState.maxSteps > 0) {
        (agentState.currentStep.toFloat() / agentState.maxSteps.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (agentState.goal.isNotBlank()) {
            Text(
                text = agentState.goal,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        SurfaceGroup(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val phaseColor = when (agentState.status) {
                        AgentState.PAUSED, AgentState.WAITING_CONFIRMATION -> colors.warning
                        else -> colors.accent
                    }
                    val phaseBg = when (agentState.status) {
                        AgentState.PAUSED, AgentState.WAITING_CONFIRMATION -> colors.warningSoft
                        else -> colors.accentSoft
                    }
                    StatusPill(
                        label = agentState.phase.hudLabel,
                        containerColor = phaseBg,
                        contentColor = phaseColor,
                        dotColor = phaseColor,
                    )
                    Text(
                        text = "Step ${agentState.currentStep}/${agentState.maxSteps} · ${elapsedSec}s",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = colors.accent,
                    trackColor = colors.hairline,
                    strokeCap = StrokeCap.Round,
                )

                Text(
                    text = agentState.lastActionSummary
                        .ifBlank { agentState.lastThought }
                        .ifBlank { "Reading screen..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        val pending = agentState.pendingConfirmation
        if (agentState.status == AgentState.WAITING_CONFIRMATION && pending != null) {
            SurfaceGroup(
                modifier = Modifier.fillMaxWidth(),
                borderColor = colors.warning.copy(alpha = 0.5f),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatusPill(
                        label = "Safety Pause",
                        containerColor = colors.warningSoft,
                        contentColor = colors.warning,
                        dotColor = colors.warning,
                    )
                    Text(
                        text = pending.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onDeny,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.hairline),
                        ) { Text("Deny") }
                        Button(
                            onClick = onApprove,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.success, contentColor = Color.White),
                        ) { Text("Approve") }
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
    val isSuccess = agentState.status == AgentState.COMPLETED
    val toneColor = if (isSuccess) colors.success else colors.danger
    val toneBg = if (isSuccess) colors.successSoft else colors.dangerSoft

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SurfaceGroup(
            modifier = Modifier.fillMaxWidth(),
            borderColor = toneColor.copy(alpha = 0.4f),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        label = when (agentState.status) {
                            AgentState.COMPLETED -> "Completed · ${agentState.currentStep} steps"
                            AgentState.CANCELLED -> "Stopped"
                            AgentState.BLOCKED_BY_SAFETY -> "Blocked by SafetyGuard"
                            else -> "Failed"
                        },
                        containerColor = toneBg,
                        contentColor = toneColor,
                        dotColor = toneColor,
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss summary",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (agentState.goal.isNotBlank()) {
                    Text(
                        text = agentState.goal,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Text(
                    text = agentState.finalSummary?.takeIf { it.isNotBlank() }
                        ?: agentState.errorMessage?.takeIf { it.isNotBlank() }
                        ?: "Task finished.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val runId = agentState.taskRunId
                if (runId != null && onOpenDetails != null) {
                    TextButton(
                        onClick = { onOpenDetails(runId) },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("Inspect full trace", color = colors.accent)
                    }
                }
            }
        }
    }
}
