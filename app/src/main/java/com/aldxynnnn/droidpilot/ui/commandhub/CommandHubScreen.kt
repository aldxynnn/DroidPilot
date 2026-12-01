package com.aldxynnnn.droidpilot.ui.commandhub

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.inspector.LiveUiTreeInspectorDialog
import com.aldxynnnn.droidpilot.ui.theme.StatusDanger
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
    onOpenTaskDetail: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showInspectorDialog by rememberSaveable { mutableStateOf(false) }
    var showAddRoutineDialog by rememberSaveable { mutableStateOf(false) }
    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Izin notifikasi opsional; eksekusi tetap berjalan via Overlay HUD.
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    if (showInspectorDialog) {
        LiveUiTreeInspectorDialog(
            onDismiss = { showInspectorDialog = false },
        )
    }

    if (showAddRoutineDialog) {
        AddRoutineDialog(
            onDismiss = { showAddRoutineDialog = false },
            onSave = { title, description, prompt, iconName ->
                viewModel.addCustomRoutine(
                    title = title,
                    description = description,
                    prompt = prompt,
                    iconName = iconName,
                )
                showAddRoutineDialog = false
                onShowMessage("Rutinitas '$title' ditambahkan.")
            },
        )
    }

    val isAgentActive = state.agentRunState.status == AgentState.RUNNING ||
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            CommandHubHeader(
                mode = state.settings.llmConfig.mode,
                modelName = state.settings.llmConfig.modelName,
                remainingDailyQuota = state.effectiveRemainingQuota,
                onBadgeClick = onNavigateToSettings,
            )
        }

        if (isAgentActive) {
            item {
                ActiveAgentStatusCard(
                    agentState = state.agentRunState,
                    onStopClick = {
                        viewModel.stopActiveTask()
                        onShowMessage("Agen dihentikan.")
                    },
                )
            }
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
                isAgentActive = isAgentActive,
                onCommandChanged = viewModel::onCommandTextChanged,
                onRunClick = {
                    val trimmedGoal = state.commandText.trim()
                    val freshPermissions = PermissionChecker.readState(context)
                    viewModel.refreshPermissions()

                    when {
                        trimmedGoal.isEmpty() -> {
                            onShowMessage("Masukkan perintah terlebih dahulu.")
                        }
                        !freshPermissions.accessibilityEnabled -> {
                            onShowMessage("Aktifkan izin AccessibilityService terlebih dahulu.")
                        }
                        !freshPermissions.overlayGranted -> {
                            onShowMessage("Aktifkan izin Display Over Other Apps (Overlay) terlebih dahulu.")
                        }
                        state.settings.llmConfig.mode.isByok &&
                            state.settings.llmConfig.apiKey.isBlank() -> {
                            onShowMessage("Mode BYOK aktif tetapi API Key belum diisi di Settings.")
                        }
                        state.settings.llmConfig.mode == LlmMode.MANAGED_PROXY &&
                            state.effectiveRemainingQuota == 0 -> {
                            onShowMessage(
                                "Kuota demo harian habis (0/20). Tunggu besok atau beralih ke mode BYOK di Settings.",
                            )
                        }
                        else -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !askedNotificationPermission &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                askedNotificationPermission = true
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            AgentForegroundService.startTask(context, trimmedGoal)
                            minimizeAppToBackground(context)
                        }
                    }
                },
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Quick Routines",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { showAddRoutineDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tambah")
                }
            }
        }

        items(state.routines, key = { it.id }) { routine ->
            RoutineCard(
                routine = routine,
                onClick = { viewModel.applyRoutine(routine) },
                onDeleteClick = if (!routine.isBuiltIn) {
                    {
                        viewModel.deleteRoutine(routine.id)
                        onShowMessage("Rutinitas '${routine.title}' dihapus.")
                    }
                } else {
                    null
                },
            )
        }

        item {
            Text(
                text = "Tugas Terakhir",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            LatestTaskCard(
                latestTask = state.latestTaskRun,
                onClick = { taskId -> onOpenTaskDetail(taskId) },
            )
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
                val quotaPart = remainingDailyQuota?.let { "Sisa kuota $it/20 hari ini" }
                    ?: "20 langkah/hari"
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
private fun ActiveAgentStatusCard(
    agentState: AgentRunUiState,
    onStopClick: () -> Unit,
) {
    val progress = if (agentState.maxSteps > 0) {
        (agentState.currentStep.toFloat() / agentState.maxSteps.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Agen Sedang Berjalan • Step ${agentState.currentStep}/${agentState.maxSteps}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Button(
                    onClick = onStopClick,
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("STOP")
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
            )
            val detail = agentState.lastActionSummary
                .ifBlank { agentState.lastThought }
                .ifBlank { "Mengamati layar..." }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
    isAgentActive: Boolean,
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
                enabled = !isAgentActive,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = if (isAgentActive) "Agen Sedang Berjalan..." else "Jalankan")
            }
        }
    }
}

@Composable
private fun RoutineCard(
    routine: RoutineEntity,
    onClick: () -> Unit,
    onDeleteClick: (() -> Unit)?,
) {
    val icon = when (routine.iconName) {
        "storage" -> Icons.Rounded.Storage
        "search" -> Icons.Rounded.Search
        "compare" -> Icons.Rounded.CompareArrows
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
            if (onDeleteClick != null) {
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus rutinitas",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRoutineDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, description: String, prompt: String, iconName: String) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var prompt by rememberSaveable { mutableStateOf("") }
    var selectedIcon by rememberSaveable { mutableStateOf("bolt") }

    val iconOptions = listOf(
        "bolt" to "Umum",
        "storage" to "Storage",
        "search" to "Cari",
        "compare" to "Bandingkan",
        "battery" to "Baterai",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tambah Quick Routine") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Judul Rutinitas *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Deskripsi Singkat") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("Perintah Agen *") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Ikon",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    iconOptions.forEach { (key, label) ->
                        FilterChip(
                            selected = selectedIcon == key,
                            onClick = { selectedIcon = key },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, description, prompt, selectedIcon) },
                enabled = title.trim().isNotEmpty() && prompt.trim().isNotEmpty(),
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}

@Composable
private fun LatestTaskCard(
    latestTask: TaskRunEntity?,
    onClick: (Long) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (latestTask != null) {
                    Modifier.clickable { onClick(latestTask.id) }
                } else {
                    Modifier
                },
            ),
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
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Lihat detail",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun minimizeAppToBackground(context: Context) {
    val activity = context.findActivity()
    if (activity != null) {
        activity.moveTaskToBack(true)
    } else {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(homeIntent) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
