package com.aldxynnnn.droidpilot.assist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.components.LivingCoreMode
import com.aldxynnnn.droidpilot.ui.components.LivingGlassCore
import com.aldxynnnn.droidpilot.ui.components.SpatialCircleButton
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceInputState

@Composable
internal fun AssistSheetHeader(
    voiceState: VoiceInputState,
    onToggleLanguage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val isIndo = voiceState.languageTag == VoiceInputController.INDONESIAN_LANGUAGE_TAG

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = "DroidPilot",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.inkPrimary,
            )
            Text(
                text = if (voiceState.isListening) strings.assistListening else strings.assistSpeakOrType,
                style = MaterialTheme.typography.bodySmall,
                color = if (voiceState.isListening) colors.accent else colors.inkSecondary,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = onToggleLanguage,
                shape = CircleShape,
                color = colors.elevated,
                border = spatialSpecularBorder(),
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = if (isIndo) "ID" else "EN",
                    style = MonoLabelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.inkPrimary,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                )
            }
            SpatialCircleButton(
                onClick = onDismiss,
                size = 34.dp,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = strings.close,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun AssistSpatialInputStage(
    commandText: String,
    isTypingMode: Boolean,
    voiceState: VoiceInputState,
    onCommandChanged: (String) -> Unit,
    onOrbTap: () -> Unit,
    onSubmit: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings

    AnimatedContent(
        targetState = isTypingMode,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
        label = "assistStageTransition",
    ) { typing ->
        if (!typing) {
            // Sculptural Spatial Voice Stage — LivingGlassCore + real-time transcript
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LivingGlassCore(
                    mode = if (voiceState.isListening) LivingCoreMode.LISTENING else LivingCoreMode.STANDBY,
                    amplitude = voiceState.amplitude,
                    onTap = onOrbTap,
                    height = 138.dp,
                )

                val displayTranscript = voiceState.partialText.ifBlank { commandText }
                Text(
                    text = displayTranscript.ifBlank { strings.assistTrySaying },
                    style = if (displayTranscript.isBlank()) {
                        MaterialTheme.typography.bodyMedium
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    color = if (displayTranscript.isBlank()) colors.inkSecondary else colors.inkPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                )
            }
        } else {
            // Crisp Frosted Typing Capsule with auto-focus
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                runCatching { focusRequester.requestFocus() }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = colors.deepSurface,
                border = spatialSpecularBorder(colors.accent),
                tonalElevation = 0.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (commandText.isEmpty()) {
                        Text(
                            text = strings.composerPlaceholderIdle,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.inkTertiary,
                        )
                    }
                    BasicTextField(
                        value = commandText,
                        onValueChange = onCommandChanged,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkPrimary),
                        cursorBrush = SolidColor(colors.accent),
                        minLines = 2,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AssistWarningBanner(issue: AssistBannerIssue) {
    val colors = DroidPilotTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.warningSoft,
        border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colors.warning,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = issue.message,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkPrimary,
                modifier = Modifier.weight(1f),
            )
            if (issue.actionLabel != null && issue.onAction != null) {
                TextButton(
                    onClick = issue.onAction,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = issue.actionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AssistQuickChipsRow(
    chips: List<QuickAssistChip>,
    onChipSelected: (QuickAssistChip) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(chips) { chip ->
            Surface(
                onClick = { onChipSelected(chip) },
                shape = RoundedCornerShape(14.dp),
                color = colors.elevated,
                border = spatialSpecularBorder(),
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = chip.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.inkPrimary,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun AssistBottomActionBar(
    isListening: Boolean,
    isTypingMode: Boolean,
    canSend: Boolean,
    onToggleInputMode: () -> Unit,
    onMicClick: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings

    val primaryBg by animateColorAsState(
        targetValue = if (canSend) colors.accent else colors.elevated,
        animationSpec = tween(180),
        label = "assistRunBg",
    )
    val primaryFg by animateColorAsState(
        targetValue = if (canSend) colors.onAccent else colors.inkTertiary,
        animationSpec = tween(180),
        label = "assistRunFg",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Switch between Voice stage and Keyboard mode
        SpatialCircleButton(
            onClick = onToggleInputMode,
            size = 46.dp,
        ) {
            Icon(
                imageVector = if (isTypingMode) Icons.Rounded.Mic else Icons.Rounded.Keyboard,
                contentDescription = strings.assistSwitchToTyping,
                tint = colors.inkPrimary,
                modifier = Modifier.size(20.dp),
            )
        }

        // Dedicated Stop/Mic control while in Voice mode
        if (!isTypingMode) {
            Surface(
                onClick = onMicClick,
                modifier = Modifier.size(46.dp),
                shape = CircleShape,
                color = if (isListening) colors.dangerSoft else colors.accentSoft,
                border = if (isListening) {
                    BorderStroke(1.dp, colors.dangerBorder)
                } else {
                    spatialSpecularBorder(colors.accent)
                },
                tonalElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isListening) strings.stop else strings.coreListening,
                        tint = if (isListening) colors.danger else colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Primary Pilot Cobalt Run action
        Button(
            onClick = onSend,
            enabled = canSend,
            shape = RoundedCornerShape(23.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = primaryBg,
                contentColor = primaryFg,
                disabledContainerColor = colors.elevated,
                disabledContentColor = colors.inkTertiary,
            ),
            modifier = Modifier
                .weight(1f)
                .height(46.dp),
        ) {
            Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(strings.run, fontWeight = FontWeight.SemiBold)
        }
    }
}
