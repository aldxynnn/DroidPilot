package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.voice.VoiceInputState

/**
 * Thumb-zone command input bar anchored at the bottom of Home.
 * Transitions cleanly into a Stop control while a task is actively running.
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
    val strings = DroidPilotTheme.strings
    var isFocused by rememberSaveable { mutableStateOf(false) }

    val activeText = if (voiceState.isListening && voiceState.partialText.isNotBlank()) {
        voiceState.partialText
    } else {
        commandText
    }
    val canRun = activeText.trim().isNotEmpty()

    val borderTint = when {
        isAgentActive -> colors.danger
        voiceState.isListening || isFocused -> colors.accent
        else -> null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(24.dp),
        color = colors.surface,
        border = spatialSpecularBorder(borderTint),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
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
                        text = if (isAgentActive) strings.composerPlaceholderRunning else strings.composerPlaceholderIdle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.inkTertiary,
                    )
                }
                BasicTextField(
                    value = activeText,
                    onValueChange = onCommandChanged,
                    enabled = !isAgentActive,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = colors.inkPrimary,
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

            AnimatedContent(
                targetState = isAgentActive,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "dockActionTransition",
            ) { running ->
                if (running) {
                    Surface(
                        onClick = onStopClick,
                        shape = CircleShape,
                        color = colors.dangerSoft,
                        border = BorderStroke(1.dp, colors.dangerBorder),
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(colors.danger),
                            )
                            Text(
                                text = strings.stop,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.danger,
                            )
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = onToggleVoice,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = if (voiceState.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (voiceState.isListening) "Stop listening" else "Voice input",
                                tint = if (voiceState.isListening) colors.danger else colors.inkSecondary,
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        if (canRun) {
                            Surface(
                                onClick = onRunClick,
                                modifier = Modifier.size(38.dp),
                                shape = CircleShape,
                                color = colors.accent,
                                tonalElevation = 0.dp,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Run task",
                                        tint = colors.onAccent,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
