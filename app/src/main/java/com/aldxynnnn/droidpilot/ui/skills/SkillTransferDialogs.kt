package com.aldxynnnn.droidpilot.ui.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.components.formatSkillDisplayTitle
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoCaption

@Composable
internal fun ExportSkillJsonDialog(
    skillName: String,
    jsonText: String,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceOpaque,
        titleContentColor = colors.inkPrimary,
        textContentColor = colors.inkPrimary,
        title = { Text(strings.exportSkillJsonTitle, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.exportSkillJsonDesc(formatSkillDisplayTitle(skillName)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.deepSurface,
                    border = spatialSpecularBorder(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                ) {
                    Text(
                        text = jsonText,
                        style = MonoCaption,
                        color = colors.inkPrimary,
                        modifier = Modifier
                            .padding(12.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onCopy,
                    shape = RoundedCornerShape(12.dp),
                    border = spatialSpecularBorder(),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.inkPrimary)
                    Spacer(Modifier.width(4.dp))
                    Text(strings.copy, color = colors.inkPrimary)
                }
                Button(
                    onClick = onShare,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.share)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.close, color = colors.inkSecondary) }
        },
    )
}

@Composable
internal fun ImportSkillJsonDialog(
    onReadClipboard: () -> String?,
    onImport: (String, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    var rawJson by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceOpaque,
        titleContentColor = colors.inkPrimary,
        textContentColor = colors.inkPrimary,
        title = { Text(strings.importSkillJsonTitle, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = strings.importSkillJsonDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val clip = onReadClipboard()
                            if (!clip.isNullOrBlank()) {
                                rawJson = clip
                                errorMessage = null
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(15.dp), tint = colors.accent)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.paste, style = MaterialTheme.typography.labelMedium, color = colors.accent)
                    }
                }
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = {
                        rawJson = it
                        errorMessage = null
                    },
                    minLines = 5,
                    maxLines = 9,
                    placeholder = { Text("{\"schemaVersion\":1, \"name\":\"...\", \"steps\":[...]}") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.deepSurface,
                        unfocusedContainerColor = colors.deepSurface,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.hairline,
                    ),
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MonoCaption,
                        color = colors.danger,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(rawJson) { err -> errorMessage = err } },
                enabled = rawJson.trim().isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel, color = colors.inkSecondary) }
        },
    )
}
