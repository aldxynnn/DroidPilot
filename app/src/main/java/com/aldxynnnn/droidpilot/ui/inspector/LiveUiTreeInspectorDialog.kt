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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.accessibility.observer.CompactScreenSerializer
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.UiSnapshotExporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LiveUiTreeInspectorDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isServiceConnected by AgentAccessibilityService.isConnected.collectAsStateWithLifecycle()

    var capturedScreen by remember { mutableStateOf<CompressedScreen?>(null) }
    var formattedJson by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember {
        mutableStateOf("Tekan \"Tangkap Sekarang\" atau \"Tunda 3 Detik\" lalu buka aplikasi lain untuk menguji.")
    }
    var countdownSeconds by remember { mutableIntStateOf(0) }

    fun captureNow() {
        val service = AgentAccessibilityService.getInstance()
        if (service == null) {
            statusMessage = "AgentAccessibilityService belum aktif atau belum terhubung. Aktifkan di Android Settings."
            return
        }
        val screen = service.captureScreenReadOnly()
        if (screen == null) {
            statusMessage = "Gagal membaca rootInActiveWindow. Pastikan layar target aktif dan dapat diakses."
            return
        }
        capturedScreen = screen
        formattedJson = CompactScreenSerializer.toPrettySnapshotJson(screen)
        statusMessage = "Berhasil menangkap ${screen.nodes.size} node dari ${screen.packageName}."
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = DroidPilotTheme.colors.cardSurface,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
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
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Live UI Tree Inspector",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup",
                        )
                    }
                }

                val colors = DroidPilotTheme.colors
                val badgeBg = if (isServiceConnected) colors.successContainer else colors.warningContainer
                val badgeFg = if (isServiceConnected) colors.success else colors.warning
                Surface(
                    color = badgeBg,
                    contentColor = badgeFg,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (isServiceConnected) {
                            "Service Terhubung (Siap menangkap UI tree)"
                        } else {
                            "Service Belum Terhubung — Aktifkan DroidPilot Accessibility di Settings"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { captureNow() },
                        enabled = countdownSeconds == 0,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tangkap Sekarang")
                    }
                    OutlinedButton(
                        onClick = {
                            if (countdownSeconds > 0) return@OutlinedButton
                            coroutineScope.launch {
                                for (sec in 3 downTo 1) {
                                    countdownSeconds = sec
                                    statusMessage = "Beralih ke aplikasi lain dalam $sec detik..."
                                    delay(1_000L)
                                }
                                countdownSeconds = 0
                                captureNow()
                            }
                        },
                        enabled = countdownSeconds == 0,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (countdownSeconds > 0) "Menunggu (${countdownSeconds}s)" else "Tunda 3 Detik",
                        )
                    }
                }

                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                capturedScreen?.let { screen ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Package: ${screen.packageName}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                            )
                            Text(
                                text = "screenHash: ${screen.screenHash} • Nodes: ${screen.nodes.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }

                HorizontalDivider()

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.medium,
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
                                text = formattedJson ?: "{\n  \"info\": \"Belum ada snapshot UI tree yang ditangkap.\"\n}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                ),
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
                                UiSnapshotExporter.saveSnapshot(context, screen)
                                    .onSuccess { file ->
                                        statusMessage = "UI Snapshot tersimpan: ${file.absolutePath}"
                                    }
                                    .onFailure { err ->
                                        statusMessage = "Gagal menyimpan snapshot: ${err.message}"
                                    }
                            },
                            enabled = capturedScreen != null,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SaveAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save UI Snapshot (JSON)", style = MaterialTheme.typography.labelMedium)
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
                            statusMessage = if (copied) {
                                "JSON CompressedScreen disalin ke clipboard."
                            } else {
                                "Clipboard tidak tersedia."
                            }
                        },
                        enabled = formattedJson != null,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Salin", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(onClick = onDismiss) {
                        Text("Tutup")
                    }
                }
            }
        }
    }
}
