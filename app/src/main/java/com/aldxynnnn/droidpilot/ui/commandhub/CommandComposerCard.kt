package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.EmergencyStopRed
import com.aldxynnnn.droidpilot.voice.VoiceInputState

/**
 * Thumb-friendly floating pill composer docked at the bottom of the Command Hub.
 */
@Composable
internal fun CommandPillComposer(
    commandText: String,
    isAgentActive: Boolean,
    voiceState: VoiceInputState,
    onCommandChanged: (String) -> Unit,
    onToggleVoice: () -> Unit,
    onRunClick: () -> Unit,
    onStopClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    var isFocused by rememberSaveable { mutableStateOf(false) }

    val activeText = if (voiceState.isListening && voiceState.partialText.isNotBlank()) {
        voiceState.partialText
    } else {
        commandText
    }
    val canRun = activeText.trim().isNotEmpty()

    val borderColor by animateColorAsState(
        targetValue = when {
            voiceState.isListening -> colors.accent
            isFocused -> colors.accent.copy(alpha = 0.75f)
            else -> colors.hairline
        },
        label = "pillComposerBorder",
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(28.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (activeText.isEmpty()) {
                    Text(
                        text = "Ask DroidPilot to handle a task...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
                BasicTextField(
                    value = activeText,
                    onValueChange = onCommandChanged,
                    enabled = !isAgentActive,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = { if (!isAgentActive && canRun) onRunClick() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused },
                )
            }

            if (!isAgentActive) {
                IconButton(
                    onClick = onToggleVoice,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (voiceState.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (voiceState.isListening) "Stop listening" else "Voice input",
                        tint = if (voiceState.isListening) colors.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }

            if (isAgentActive) {
                Surface(
                    onClick = onStopClick,
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = EmergencyStopRed,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Stop agent",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                Surface(
                    onClick = onRunClick,
                    enabled = canRun,
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = if (canRun) colors.accent else colors.elevated,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Run task",
                            tint = if (canRun) colors.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
