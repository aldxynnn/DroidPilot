package com.aldxynnnn.droidpilot.assist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.components.VoiceWaveformVisualizer
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceInputState

@Composable
internal fun AssistSheetHeader(
    voiceState: VoiceInputState,
    onToggleLanguage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val isIndo = voiceState.languageTag == VoiceInputController.DEFAULT_LANGUAGE_TAG

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.runningContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colors.accentCyan,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column {
                Text(
                    text = "DroidPilot Assistant",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (voiceState.isListening) "Mendengarkan suara..." else "Ucapkan atau ketik perintah",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (voiceState.isListening) colors.accentCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = onToggleLanguage,
                shape = CircleShape,
                color = colors.elevatedSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Text(
                    text = if (isIndo) "ID" else "EN",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.accentCyan,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tutup",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun AssistCommandInputArea(
    commandText: String,
    voiceState: VoiceInputState,
    onCommandChanged: (String) -> Unit,
    onStopListening: () -> Unit,
    onSubmit: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    AnimatedContent(
        targetState = voiceState.isListening,
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
        label = "assistInputMode",
    ) { listening ->
        if (listening) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.deepSurface,
                border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VoiceWaveformVisualizer(
                        amplitude = voiceState.amplitude,
                        isListening = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = voiceState.partialText.ifBlank {
                            "Silakan bicara, misalnya \"Buka Settings dan cek baterai\""
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (voiceState.partialText.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = onStopListening,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp), tint = colors.accentCyan)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Beralih ke Ketik Teks", style = MaterialTheme.typography.labelMedium, color = colors.accentCyan)
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = commandText,
                onValueChange = onCommandChanged,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.deepSurface,
                    unfocusedContainerColor = colors.deepSurface,
                    focusedBorderColor = colors.accentCyan,
                    unfocusedBorderColor = colors.cardBorder,
                ),
                placeholder = { Text("Tulis perintah untuk DroidPilot...") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
            )
        }
    }
}

@Composable
internal fun AssistWarningBanner(issue: AssistBannerIssue) {
    val colors = DroidPilotTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.warningContainer,
        border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = colors.warning, modifier = Modifier.size(18.dp))
            Text(
                text = issue.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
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
                        fontWeight = FontWeight.Bold,
                        color = colors.accentCyan,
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
                shape = CircleShape,
                color = colors.elevatedSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Text(
                    text = chip.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
internal fun AssistBottomActionBar(
    isListening: Boolean,
    canSend: Boolean,
    onCancel: () -> Unit,
    onMicClick: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(
            onClick = onCancel,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, colors.cardBorder),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.height(48.dp),
        ) {
            Text("Batal", fontWeight = FontWeight.SemiBold)
        }

        Surface(
            onClick = onMicClick,
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            color = if (isListening) colors.danger else colors.elevatedSurface,
            border = BorderStroke(
                1.5.dp,
                if (isListening) colors.danger else colors.accentCyan.copy(alpha = 0.6f),
            ),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (isListening) "Hentikan suara" else "Mulai bicara",
                    tint = if (isListening) MaterialTheme.colorScheme.onError else colors.accentCyan,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Button(
            onClick = onSend,
            enabled = canSend,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accentCyan,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                disabledContainerColor = colors.elevatedSurface,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier
                .weight(1f)
                .height(48.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Kirim", fontWeight = FontWeight.Bold)
        }
    }
}
