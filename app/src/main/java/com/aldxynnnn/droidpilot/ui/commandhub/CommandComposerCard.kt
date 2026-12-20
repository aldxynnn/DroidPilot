package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.EmergencyStopRed
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceInputState

@Composable
internal fun CommandComposerCard(
    commandText: String,
    isAgentActive: Boolean,
    voiceState: VoiceInputState,
    onCommandChanged: (String) -> Unit,
    onToggleVoice: () -> Unit,
    onToggleLanguage: () -> Unit,
    onRunClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    var isFocused by rememberSaveable { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (voiceState.isListening || isFocused) colors.accentCyan else colors.cardBorder,
        label = "composerBorderColor",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused || voiceState.isListening) 1.5.dp else 1.dp,
        label = "composerBorderWidth",
    )

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = borderColor,
        borderWidth = borderWidth,
        shape = RoundedCornerShape(20.dp),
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = colors.accentCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Perintah Agen",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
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
                            text = if (voiceState.languageTag == VoiceInputController.DEFAULT_LANGUAGE_TAG) "ID" else "EN",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.accentCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (commandText.isNotEmpty()) {
                        Surface(
                            onClick = { onCommandChanged("") },
                            shape = CircleShape,
                            color = colors.elevatedSurface,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Bersihkan",
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "Hapus",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = if (voiceState.isListening && voiceState.partialText.isNotBlank()) {
                    voiceState.partialText
                } else {
                    commandText
                },
                onValueChange = onCommandChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isFocused = it.isFocused },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.deepSurface,
                    unfocusedContainerColor = colors.deepSurface,
                    focusedBorderColor = colors.accentCyan.copy(alpha = 0.7f),
                    unfocusedBorderColor = colors.cardBorder,
                ),
                placeholder = {
                    Text(
                        text = "Contoh: Buka Settings, cek sisa penyimpanan internal, lalu laporkan hasilnya.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onToggleVoice,
                    enabled = !isAgentActive,
                    modifier = Modifier.size(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = if (voiceState.isListening) EmergencyStopRed else colors.elevatedSurface,
                    border = BorderStroke(
                        1.5.dp,
                        if (voiceState.isListening) EmergencyStopRed else colors.accentCyan.copy(alpha = 0.45f),
                    ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(targetState = voiceState.isListening, label = "composerMicIcon") { listening ->
                            Icon(
                                imageVector = if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (listening) "Hentikan input suara" else "Input suara",
                                tint = if (listening) Color.White else colors.accentCyan,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                Button(
                    onClick = onRunClick,
                    enabled = !isAgentActive,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentCyan,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = colors.elevatedSurface,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isAgentActive) "Agen Sedang Berjalan..." else "Jalankan",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DefaultAssistantQuickSetupCard(
    isDefaultAssistant: Boolean,
    onOpenAssistantSettings: () -> Unit,
    onTestOverlayClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TintedIconBox(
                icon = Icons.Rounded.Assistant,
                tint = if (isDefaultAssistant) colors.success else colors.accentSecondary,
                containerColor = if (isDefaultAssistant) colors.successContainer else colors.runningContainer,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (isDefaultAssistant) "Asisten Default Aktif" else "Panggil via Tahan Home / Power",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (isDefaultAssistant) {
                        "Tahan Home/Power atau ketuk Quick Settings Tile untuk membuka kolom perintah."
                    } else {
                        "Jadikan DroidPilot sebagai Digital Assistant bawaan atau gunakan Quick Tile."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    onClick = onOpenAssistantSettings,
                    shape = RoundedCornerShape(10.dp),
                    color = colors.accentCyan.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.4f)),
                ) {
                    Text(
                        text = if (isDefaultAssistant) "Atur" else "Pilih Default",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.accentCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Surface(
                    onClick = onTestOverlayClick,
                    shape = RoundedCornerShape(10.dp),
                    color = colors.elevatedSurface,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Text(
                        text = "Coba Overlay",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
