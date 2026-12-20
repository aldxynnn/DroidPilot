package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.PulsingStatusOrb
import com.aldxynnnn.droidpilot.ui.components.VoiceWaveformVisualizer
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.EmergencyStopRed
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceInputState

internal enum class HubStatusMode {
    IDLE,
    LISTENING,
    RUNNING,
    DONE,
}

@Composable
internal fun HubDynamicStatusPanel(
    mode: HubStatusMode,
    voiceState: VoiceInputState,
    agentState: AgentRunUiState,
    onStopListening: () -> Unit,
    onStopAgent: () -> Unit,
    onDismissDone: () -> Unit,
) {
    AnimatedContent(
        targetState = mode,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
        label = "hubStatusMode",
    ) { currentMode ->
        when (currentMode) {
            HubStatusMode.IDLE -> Spacer(modifier = Modifier.height(0.dp))
            HubStatusMode.LISTENING -> ListeningStatusCard(voiceState, onStopListening)
            HubStatusMode.RUNNING -> ActiveAgentStatusCard(agentState, onStopAgent)
            HubStatusMode.DONE -> CompletedAgentStatusCard(agentState, onDismissDone)
        }
    }
}

@Composable
private fun ListeningStatusCard(
    voiceState: VoiceInputState,
    onStopListening: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.elevatedSurface,
        borderColor = colors.accentCyan.copy(alpha = 0.6f),
        borderWidth = 1.5.dp,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PulsingStatusOrb(color = colors.accentCyan, isPulsing = true, dotSize = 9.dp)
                    Text(
                        text = "Mendengarkan (${if (voiceState.languageTag == VoiceInputController.DEFAULT_LANGUAGE_TAG) "ID" else "EN"})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                OutlinedButton(
                    onClick = onStopListening,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("Selesai", style = MaterialTheme.typography.labelMedium)
                }
            }
            VoiceWaveformVisualizer(
                amplitude = voiceState.amplitude,
                isListening = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = voiceState.partialText.ifBlank { "Ucapkan perintah Anda sekarang..." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActiveAgentStatusCard(
    agentState: AgentRunUiState,
    onStopClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val progress = if (agentState.maxSteps > 0) {
        (agentState.currentStep.toFloat() / agentState.maxSteps.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.elevatedSurface,
        borderColor = colors.accentCyan.copy(alpha = 0.55f),
        borderWidth = 1.5.dp,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PulsingStatusOrb(
                        color = if (agentState.status == AgentState.RUNNING) colors.success else colors.warning,
                        isPulsing = agentState.status == AgentState.RUNNING,
                        dotSize = 9.dp,
                    )
                    Text(
                        text = if (agentState.activeSkillName != null) {
                            "Skill • ${agentState.phase.hudLabel} (${agentState.currentStep}/${agentState.maxSteps})"
                        } else {
                            "${agentState.phase.hudLabel} • Langkah ${agentState.currentStep}/${agentState.maxSteps}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Button(
                    onClick = onStopClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmergencyStopRed,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "STOP", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = colors.accentCyan,
                trackColor = colors.cardBorder,
                strokeCap = StrokeCap.Round,
            )
            Text(
                text = agentState.lastActionSummary
                    .ifBlank { agentState.lastThought }
                    .ifBlank { "Mengamati layar..." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompletedAgentStatusCard(
    agentState: AgentRunUiState,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.successContainer.copy(alpha = 0.45f),
        borderColor = colors.success.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = colors.success,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Tugas Selesai (${agentState.currentStep} langkah)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.success,
                )
                Text(
                    text = agentState.finalSummary?.takeIf { it.isNotBlank() }
                        ?: "Eksekusi selesai dengan sukses.",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tutup ringkasan",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
