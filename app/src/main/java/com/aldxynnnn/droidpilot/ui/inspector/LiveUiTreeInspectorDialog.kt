package com.aldxynnnn.droidpilot.ui.inspector

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.accessibility.observer.CompactScreenSerializer
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.ui.components.InlineStatusText
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.JetBrainsMonoFamily
import com.aldxynnnn.droidpilot.ui.theme.MonoCaption
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium
import com.aldxynnnn.droidpilot.util.UiSnapshotExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LiveUiTreeInspectorDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val isServiceConnected by AgentAccessibilityService.isConnected.collectAsStateWithLifecycle()

    var capturedScreen by remember { mutableStateOf<CompressedScreen?>(null) }
    var formattedJson by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember(strings) {
        mutableStateOf(strings.inspectorDefaultHint)
    }
    var countdownSeconds by remember { mutableIntStateOf(0) }
    var isCapturing by remember { mutableStateOf(false) }

    fun captureNow() {
        if (isCapturing) return
        isCapturing = true
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                val service = AgentAccessibilityService.getInstance()
                    ?: return@withContext Triple<CompressedScreen?, String?, String>(
                        null,
                        null,
                        "Accessibility Service is not connected. Enable DroidPilot in Android Settings.",
                    )
                val screen = service.captureScreenReadOnly()
                    ?: return@withContext Triple<CompressedScreen?, String?, String>(
                        null,
                        null,
                        "Unable to read active window hierarchy.",
                    )
                val pretty = CompactScreenSerializer.toPrettySnapshotJson(screen)
                Triple(screen, pretty, "Captured ${screen.nodes.size} nodes from ${screen.packageName}.")
            }
            if (result.first != null) {
                capturedScreen = result.first
                formattedJson = result.second
            }
            statusMessage = result.third
            isCapturing = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceOpaque,
            border = spatialSpecularBorder(),
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Code,
                            contentDescription = null,
                            tint = colors.accent,
                        )
                        Text(
                            text = strings.uiInspectorTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.inkPrimary,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Rounded.Close, contentDescription = strings.close, tint = colors.inkSecondary)
                    }
                }

                InlineStatusText(
                    label = if (isServiceConnected) strings.accessibilityConnected else strings.accessibilityDisconnected,
                    toneColor = if (isServiceConnected) colors.success else colors.warning,
                    textColor = colors.inkSecondary,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { captureNow() },
                        enabled = countdownSeconds == 0 && !isCapturing,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.captureLabel)
                    }
                    OutlinedButton(
                        onClick = {
                            if (countdownSeconds > 0 || isCapturing) return@OutlinedButton
                            coroutineScope.launch {
                                for (sec in 3 downTo 1) {
                                    countdownSeconds = sec
                                    statusMessage = "Switch to target app — capturing in ${sec}s..."
                                    delay(1_000L)
                                }
                                countdownSeconds = 0
                                captureNow()
                            }
                        },
                        enabled = countdownSeconds == 0 && !isCapturing,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        border = spatialSpecularBorder(),
                    ) {
                        Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(17.dp), tint = colors.inkPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (countdownSeconds > 0) "${countdownSeconds}s..." else strings.delay3sLabel, color = colors.inkPrimary)
                    }
                }

                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )

                capturedScreen?.let { screen ->
                    Surface(
                        color = colors.deepSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = spatialSpecularBorder(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = screen.packageName,
                                style = MonoLabelMedium,
                                color = colors.inkPrimary,
                            )
                            Text(
                                text = "hash ${screen.screenHash} · ${screen.nodes.size}/60 nodes",
                                style = MonoCaption,
                                color = colors.inkSecondary,
                            )
                        }
                    }
                }

                HorizontalDivider(color = colors.hairline)

                Surface(
                    color = colors.deepSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = spatialSpecularBorder(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    val vScroll = rememberScrollState()
                    val hScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(vScroll)
                            .horizontalScroll(hScroll)
                            .padding(12.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = formattedJson ?: "{\n  \"info\": \"No UI tree snapshot captured yet.\"\n}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.5.sp,
                                    lineHeight = 17.sp,
                                ),
                                color = colors.inkPrimary,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (BuildConfig.DEBUG) {
                        OutlinedButton(
                            onClick = {
                                val screen = capturedScreen ?: return@OutlinedButton
                                coroutineScope.launch {
                                    statusMessage = withContext(Dispatchers.IO) {
                                        UiSnapshotExporter.saveSnapshot(context, screen).fold(
                                            onSuccess = { file -> "Saved JSON: ${file.name}" },
                                            onFailure = { err -> "Save failed: ${err.message}" },
                                        )
                                    }
                                }
                            },
                            enabled = capturedScreen != null,
                            shape = RoundedCornerShape(12.dp),
                            border = spatialSpecularBorder(),
                        ) {
                            Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.inkPrimary)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save", style = MaterialTheme.typography.labelMedium, color = colors.inkPrimary)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val jsonText = formattedJson ?: return@OutlinedButton
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val copied = runCatching {
                                clipboard?.setPrimaryClip(ClipData.newPlainText("CompressedScreen JSON", jsonText))
                                clipboard != null
                            }.getOrDefault(false)
                            statusMessage = if (copied) "Snapshot JSON copied to clipboard." else "Clipboard unavailable."
                        },
                        enabled = formattedJson != null,
                        shape = RoundedCornerShape(12.dp),
                        border = spatialSpecularBorder(),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.inkPrimary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy", style = MaterialTheme.typography.labelMedium, color = colors.inkPrimary)
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) {
                        Text(strings.done)
                    }
                }
            }
        }
    }
}
