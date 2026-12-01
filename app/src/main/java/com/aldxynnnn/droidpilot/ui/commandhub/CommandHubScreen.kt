package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.ui.inspector.LiveUiTreeInspectorDialog
import com.aldxynnnn.droidpilot.ui.theme.StatusSuccess
import com.aldxynnnn.droidpilot.ui.theme.StatusSuccessContainer
import com.aldxynnnn.droidpilot.ui.theme.StatusWarning
import com.aldxynnnn.droidpilot.ui.theme.StatusWarningContainer
import com.aldxynnnn.droidpilot.util.PermissionChecker
import java.text.DateFormat
import java.util.Date

@Composable
fun CommandHubScreen(
    viewModel: CommandHubViewModel,
    onShowMessage: (String) -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showInspectorDialog by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    if (showInspectorDialog) {
        LiveUiTreeInspectorDialog(
            onDismiss = { showInspectorDialog = false },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            CommandHubHeader(
                mode = state.settings.llmConfig.mode,
                modelName = state.settings.llmConfig.modelName,
                remainingDailyQuota = state.settings.remainingDailyQuota,
                onBadgeClick = onNavigateToSettings,
            )
        }

        item {
            PermissionsStatusCard(
                accessibilityEnabled = state.permissions.accessibilityEnabled,
                overlayGranted = state.permissions.overlayGranted,
                onOpenAccessibility = { PermissionChecker.openAccessibilitySettings(context) },
                onOpenOverlay = { PermissionChecker.openOverlaySettings(context) },
                onOpenInspector = { showInspectorDialog = true },
            )
        }

        item {
            CommandInputCard(
                commandText = state.commandText,
                onCommandChanged = viewModel::onCommandTextChanged,
                onRunClick = {
                    when {
                        state.commandText.isBlank() -> {
                            onShowMessage("Masukkan perintah terlebih dahulu.")
                        }
                        !state.permissions.accessibilityEnabled -> {
                            onShowMessage("Aktifkan izin AccessibilityService terlebih dahulu.")
                        }
                        !state.permissions.overlayGranted -> {
                            onShowMessage("Aktifkan izin Display Over Other Apps (Overlay) terlebih dahulu.")
                        }
                        state.settings.llmConfig.mode.isByok &&
                            state.settings.llmConfig.apiKey.isBlank() -> {
                            onShowMessage("Mode BYOK aktif tetapi API Key belum diisi di Settings.")
                        }
                        else -> {
                            onShowMessage(
                                "Izin & konfigurasi siap! Mesin eksekusi otonom akan diaktifkan pada Tahap 2–4.",
                            )
                        }
                    }
                },
            )
        }

        item {
            Text(
                text = "Quick Routines",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        items(state.routines, key = { it.id }) { routine ->
            RoutineCard(
                routine = routine,
                onClick = { viewModel.applyRoutine(routine) },
            )
        }

        item {
            Text(
                text = "Tugas Terakhir",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            LatestTaskCard(latestTask = state.latestTaskRun)
        }
    }
}

@Composable
private fun CommandHubHeader(
    mode: LlmMode,
    modelName: String,
    remainingDailyQuota: Int?,
    onBadgeClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "DroidPilot",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Asisten Agen UI Otonom Android",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val badgeText = when (mode) {
            LlmMode.MANAGED_PROXY -> {
                val quotaPart = remainingDailyQuota?.let { "sisa kuota $it/hari" } ?: "siap pakai"
                "Mode Gratis Siap Pakai • $quotaPart"
            }
            LlmMode.BYOK_GEMINI -> "Mode BYOK • Gemini ($modelName)"
            LlmMode.BYOK_OPENAI_COMPATIBLE -> "Mode BYOK • OpenAI-Compatible ($modelName)"
        }
        AssistChip(
            onClick = onBadgeClick,
            label = { Text(text = badgeText, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
        )
    }
}

@Composable
private fun PermissionsStatusCard(
    accessibilityEnabled: Boolean,
    overlayGranted: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenInspector: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Status Izin Sistem",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            PermissionRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility Service",
                subtitle = "Diperlukan untuk membaca UI tree & menjalankan gestur",
                granted = accessibilityEnabled,
                onActionClick = onOpenAccessibility,
            )
            HorizontalDivider()
            PermissionRow(
                icon = Icons.Rounded.Layers,
                title = "Display Over Other Apps",
                subtitle = "Diperlukan untuk Floating Live HUD & tombol STOP darurat",
                granted = overlayGranted,
                onActionClick = onOpenOverlay,
            )
            HorizontalDivider()
            OutlinedButton(
                onClick = onOpenInspector,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BugReport,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Live UI Tree Inspector (Debug)")
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onActionClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                PermissionStatusPill(granted = granted)
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = onActionClick) {
            Text(text = if (granted) "Atur" else "Aktifkan")
        }
    }
}

@Composable
private fun PermissionStatusPill(granted: Boolean) {
    val containerColor = if (granted) StatusSuccessContainer else StatusWarningContainer
    val contentColor = if (granted) StatusSuccess else StatusWarning
    val label = if (granted) "Aktif" else "Belum Aktif"
    val icon = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun CommandInputCard(
    commandText: String,
    onCommandChanged: (String) -> Unit,
    onRunClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Perintah Agen",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = commandText,
                onValueChange = onCommandChanged,
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
                placeholder = {
                    Text("Contoh: Buka Settings, cek sisa penyimpanan internal, lalu laporkan hasilnya.")
                },
            )
            Button(
                onClick = onRunClick,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Jalankan")
            }
        }
    }
}

@Composable
private fun RoutineCard(
    routine: RoutineEntity,
    onClick: () -> Unit,
) {
    val icon = when (routine.iconName) {
        "storage" -> Icons.Rounded.Storage
        "search" -> Icons.Rounded.Search
        "battery" -> Icons.Rounded.BatteryChargingFull
        else -> Icons.Rounded.Bolt
    }
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = routine.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = routine.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LatestTaskCard(latestTask: TaskRunEntity?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        if (latestTask == null) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Belum ada tugas yang dijalankan. Pilih Quick Routine atau tulis perintah di atas.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val formattedTime = DateFormat.getDateTimeInstance(
                DateFormat.SHORT,
                DateFormat.SHORT,
            ).format(Date(latestTask.startedAt))
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = latestTask.goal,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${latestTask.status.name} • ${latestTask.stepCount}/${latestTask.maxSteps} langkah • $formattedTime",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                latestTask.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
