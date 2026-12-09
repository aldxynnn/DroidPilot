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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.DroidPilotApplication
import com.aldxynnnn.droidpilot.assist.AssistOverlayActivity
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.PulsingStatusOrb
import com.aldxynnnn.droidpilot.ui.components.StatusPill
import com.aldxynnnn.droidpilot.ui.components.TaskStatusBadge
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.components.VoiceWaveformVisualizer
import com.aldxynnnn.droidpilot.ui.inspector.LiveUiTreeInspectorDialog
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.EmergencyStopRed
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceInputState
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
    val haptic = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showInspectorDialog by rememberSaveable { mutableStateOf(false) }
    var showAddRoutineDialog by rememberSaveable { mutableStateOf(false) }
    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }

    val voiceController = remember(context) {
        VoiceInputController(
            context = context,
            onBeforeStartListening = {
                (context.applicationContext as? DroidPilotApplication)
                    ?.container
                    ?.voiceSummarySpeaker
                    ?.stop()
            },
        )
    }
    val voiceState by voiceController.state.collectAsStateWithLifecycle()

    DisposableEffect(voiceController) {
        onDispose { voiceController.destroy() }
    }

    LaunchedEffect(voiceState.finalText) {
        val recognized = voiceState.finalText
        if (!recognized.isNullOrBlank()) {
            viewModel.onCommandTextChanged(recognized)
            voiceController.consumeFinalText()
        }
    }

    LaunchedEffect(voiceState.errorMessage) {
        val voiceErr = voiceState.errorMessage
        if (!voiceErr.isNullOrBlank()) {
            onShowMessage(voiceErr)
            voiceController.clearError()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) {
            voiceController.startListening()
        } else {
            onShowMessage("Izin mikrofon diperlukan untuk perintah suara.")
        }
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
        state.agentRunState.status == AgentState.GUIDING ||
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION

    val hubStatusMode = when {
        voiceState.isListening -> HubStatusMode.LISTENING
        isAgentActive -> HubStatusMode.RUNNING
        state.agentRunState.status == AgentState.COMPLETED -> HubStatusMode.DONE
        else -> HubStatusMode.IDLE
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            CommandHubHeader(
                mode = state.settings.llmConfig.mode,
                modelName = state.settings.llmConfig.modelName,
                useMockAiInDebug = BuildConfig.DEBUG && state.settings.useMockAiInDebug,
                remainingDailyQuota = state.effectiveRemainingQuota,
                accessibilityEnabled = state.permissions.accessibilityEnabled,
                overlayGranted = state.permissions.overlayGranted,
                screenGuardianEnabled = state.settings.screenGuardianEnabled,
                guardianAlertsCount = state.guardianStatus.alertsDetectedCount,
                onBadgeClick = onNavigateToSettings,
                onGuardianClick = onNavigateToSettings,
                onOpenAccessibility = { PermissionChecker.openAccessibilitySettings(context) },
                onOpenOverlay = { PermissionChecker.openOverlaySettings(context) },
                onOpenInspector = { showInspectorDialog = true },
            )
        }

        item {
            HubDynamicStatusPanel(
                mode = hubStatusMode,
                voiceState = voiceState,
                agentState = state.agentRunState,
                liveVoiceBargeInEnabled = state.settings.liveVoiceBargeInEnabled,
                onStopListening = { voiceController.stopListening() },
                onVoiceInterrupt = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (!state.settings.liveVoiceBargeInEnabled) {
                        onShowMessage("Live Voice Barge-In dinonaktifkan di Settings.")
                        return@HubDynamicStatusPanel
                    }
                    if (!PermissionChecker.isRecordAudioGranted(context)) {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        return@HubDynamicStatusPanel
                    }
                    val mockFallback = if (BuildConfig.DEBUG && state.settings.useMockAiInDebug) {
                        "Tunggu, jangan yang itu, pilih yang warna hitam"
                    } else {
                        null
                    }
                    val triggered = viewModel.triggerVoiceBargeInCorrection(mockFallback)
                    if (triggered) {
                        onShowMessage("Potong & Koreksi aktif — ucapkan arah baru.")
                    } else {
                        onShowMessage("Aktifkan izin mikrofon atau gunakan Dynamic Pill HUD untuk memotong misi.")
                    }
                },
                onStopAgent = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.stopActiveTask()
                    onShowMessage("Agen dihentikan.")
                },
                onDismissDone = viewModel::dismissCompletedBanner,
            )
        }

        item {
            CommandComposerCard(
                commandText = state.commandText,
                selectedRunMode = state.selectedRunMode,
                isAgentActive = isAgentActive,
                voiceState = voiceState,
                onCommandChanged = viewModel::onCommandTextChanged,
                onRunModeSelected = viewModel::onRunModeSelected,
                onToggleVoice = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (voiceState.isListening) {
                        voiceController.stopListening()
                    } else if (PermissionChecker.isRecordAudioGranted(context)) {
                        voiceController.startListening()
                    } else {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onToggleLanguage = {
                    val nextLang = if (voiceState.languageTag == VoiceInputController.DEFAULT_LANGUAGE_TAG) {
                        VoiceInputController.ENGLISH_LANGUAGE_TAG
                    } else {
                        VoiceInputController.DEFAULT_LANGUAGE_TAG
                    }
                    voiceController.setLanguage(nextLang)
                    if (voiceState.isListening) {
                        voiceController.startListening(nextLang)
                    }
                },
                onRunClick = {
                    val trimmedGoal = state.commandText.trim()
                        .ifEmpty { voiceState.partialText.trim() }
                    val freshPermissions = PermissionChecker.readState(context)
                    viewModel.refreshPermissions()
                    val isMockMode = BuildConfig.DEBUG && state.settings.useMockAiInDebug
                    val isLocalOllama = state.settings.llmConfig.mode == LlmMode.BYOK_OPENAI_COMPATIBLE &&
                        LlmProviderConfig.isLocalEmulatorEndpoint(state.settings.llmConfig.baseUrl)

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
                        !isMockMode &&
                            state.settings.llmConfig.mode.isByok &&
                            !isLocalOllama &&
                            state.settings.llmConfig.apiKey.isBlank() -> {
                            onShowMessage("Mode BYOK aktif tetapi API Key belum diisi di Settings.")
                        }
                        !isMockMode &&
                            state.settings.llmConfig.mode == LlmMode.MANAGED_PROXY &&
                            state.effectiveRemainingQuota == 0 -> {
                            onShowMessage(
                                "Kuota demo harian habis (0/50). Tunggu besok atau beralih ke mode BYOK di Settings.",
                            )
                        }
                        else -> {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            voiceController.cancel()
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
                            AgentForegroundService.startTask(
                                context = context,
                                goal = trimmedGoal,
                                mode = state.selectedRunMode,
                            ).onSuccess {
                                minimizeAppToBackground(context)
                            }.onFailure { err ->
                                onShowMessage("Gagal memulai layanan agen: ${err.message ?: err.javaClass.simpleName}")
                            }
                        }
                    }
                },
            )
        }

        item {
            DefaultAssistantQuickSetupCard(
                isDefaultAssistant = state.permissions.isDefaultAssistant,
                onOpenAssistantSettings = {
                    PermissionChecker.openDefaultAssistantSettings(context)
                },
                onTestOverlayClick = {
                    context.startActivity(Intent(context, AssistOverlayActivity::class.java))
                },
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Quick Routines",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Ketuk untuk mengisi perintah otomatis",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    onClick = { showAddRoutineDialog = true },
                    shape = CircleShape,
                    color = DroidPilotTheme.colors.accentCyan.copy(alpha = 0.12f),
                    contentColor = DroidPilotTheme.colors.accentCyan,
                    border = BorderStroke(1.dp, DroidPilotTheme.colors.accentCyan.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Tambah",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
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
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tugas Terakhir",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(10.dp))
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
    useMockAiInDebug: Boolean,
    remainingDailyQuota: Int?,
    accessibilityEnabled: Boolean,
    overlayGranted: Boolean,
    screenGuardianEnabled: Boolean,
    guardianAlertsCount: Int,
    onBadgeClick: () -> Unit,
    onGuardianClick: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenInspector: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val allPermissionsReady = accessibilityEnabled && overlayGranted
    var expandPermissions by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            brush = Brush.linearGradient(
                                colors = listOf(colors.accentCyan, colors.accentIndigo),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column {
                    Text(
                        text = "DroidPilot",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Asisten AI Otonom Lintas Aplikasi Android",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                onClick = onOpenInspector,
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.cardSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = "Live UI Tree Inspector",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val quotaLabel = when {
                useMockAiInDebug -> "Mock AI • Offline Debug"
                mode == LlmMode.MANAGED_PROXY -> {
                    val q = remainingDailyQuota?.let { "$it/${maxOf(50, it)}" } ?: "50/hari"
                    "Gratis • Sisa $q"
                }
                mode == LlmMode.BYOK_GEMINI -> "BYOK • $modelName"
                else -> "BYOK • $modelName"
            }

            Surface(
                onClick = onBadgeClick,
                shape = CircleShape,
                color = colors.cardSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accentCyan),
                    )
                    Text(
                        text = quotaLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (allPermissionsReady) {
                Surface(
                    onClick = { expandPermissions = !expandPermissions },
                    shape = CircleShape,
                    color = colors.successContainer,
                    contentColor = colors.success,
                    border = BorderStroke(1.dp, colors.success.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Sistem Siap",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            imageVector = if (expandPermissions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            Surface(
                onClick = onGuardianClick,
                shape = CircleShape,
                color = if (screenGuardianEnabled) colors.successContainer else colors.cardSurface,
                contentColor = if (screenGuardianEnabled) colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (screenGuardianEnabled) colors.success.copy(alpha = 0.35f) else colors.cardBorder,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (screenGuardianEnabled) {
                            if (guardianAlertsCount > 0) {
                                "Guardian 0-Token • $guardianAlertsCount blokir"
                            } else {
                                "Guardian Aktif • 0-Token"
                            }
                        } else {
                            "Guardian Nonaktif"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        AnimatedVisibility(visible = !allPermissionsReady || expandPermissions) {
            PermissionsActionCard(
                accessibilityEnabled = accessibilityEnabled,
                overlayGranted = overlayGranted,
                onOpenAccessibility = onOpenAccessibility,
                onOpenOverlay = onOpenOverlay,
            )
        }
    }
}

@Composable
private fun PermissionsActionCard(
    accessibilityEnabled: Boolean,
    overlayGranted: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val allReady = accessibilityEnabled && overlayGranted
    val borderColor = if (allReady) colors.cardBorder else colors.warning.copy(alpha = 0.55f)

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = borderColor,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!allReady) {
                Row(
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
                        text = "Aktifkan izin sistem agar DroidPilot dapat berjalan",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.warning,
                    )
                }
            }

            CompactPermissionRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility Service",
                granted = accessibilityEnabled,
                onActionClick = onOpenAccessibility,
            )
            HorizontalDivider(color = colors.cardBorder)
            CompactPermissionRow(
                icon = Icons.Rounded.Layers,
                title = "Display Over Other Apps",
                granted = overlayGranted,
                onActionClick = onOpenOverlay,
            )
        }
    }
}

@Composable
private fun CompactPermissionRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    onActionClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) colors.success else colors.warning,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        StatusPill(
            label = if (granted) "Aktif" else "Belum Aktif",
            containerColor = if (granted) colors.successContainer else colors.warningContainer,
            contentColor = if (granted) colors.success else colors.warning,
        )
        Surface(
            onClick = onActionClick,
            shape = RoundedCornerShape(10.dp),
            color = if (granted) colors.elevatedSurface else colors.accentCyan.copy(alpha = 0.15f),
            border = BorderStroke(
                1.dp,
                if (granted) colors.cardBorder else colors.accentCyan.copy(alpha = 0.4f),
            ),
        ) {
            Text(
                text = if (granted) "Atur" else "Aktifkan",
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else colors.accentCyan,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

private enum class HubStatusMode {
    IDLE,
    LISTENING,
    RUNNING,
    DONE,
}

@Composable
private fun HubDynamicStatusPanel(
    mode: HubStatusMode,
    voiceState: VoiceInputState,
    agentState: AgentRunUiState,
    liveVoiceBargeInEnabled: Boolean,
    onStopListening: () -> Unit,
    onVoiceInterrupt: () -> Unit,
    onStopAgent: () -> Unit,
    onDismissDone: () -> Unit,
) {
    AnimatedContent(
        targetState = mode,
        transitionSpec = {
            fadeIn(tween(220)) togetherWith fadeOut(tween(180))
        },
        label = "hubStatusMode",
    ) { currentMode ->
        when (currentMode) {
            HubStatusMode.IDLE -> Spacer(modifier = Modifier.height(0.dp))
            HubStatusMode.LISTENING -> ListeningStatusCard(
                voiceState = voiceState,
                onStopListening = onStopListening,
            )
            HubStatusMode.RUNNING -> ActiveAgentStatusCard(
                agentState = agentState,
                liveVoiceBargeInEnabled = liveVoiceBargeInEnabled,
                onVoiceInterrupt = onVoiceInterrupt,
                onStopClick = onStopAgent,
            )
            HubStatusMode.DONE -> CompletedAgentStatusCard(
                agentState = agentState,
                onDismiss = onDismissDone,
            )
        }
    }
}

@Composable
private fun ListeningStatusCard(
    voiceState: VoiceInputState,
    onStopListening: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.elevatedSurface,
        borderColor = colors.accentCyan.copy(alpha = 0.6f),
        borderWidth = 1.5.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PulsingStatusOrb(color = colors.accentCyan, isPulsing = true, dotSize = 9.dp)
                    Text(
                        text = "Mendengarkan (${if (voiceState.languageTag == VoiceInputController.DEFAULT_LANGUAGE_TAG) "ID" else "EN"})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                OutlinedButton(
                    onClick = onStopListening,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("Selesai", style = MaterialTheme.typography.labelMedium)
                }
            }
            VoiceWaveformVisualizer(
                amplitude = voiceState.amplitude,
                isListening = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = voiceState.partialText.ifBlank { "Ucapkan perintah Anda sekarang..." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompletedAgentStatusCard(
    agentState: AgentRunUiState,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.successContainer.copy(alpha = 0.45f),
        borderColor = colors.success.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = colors.success,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Tugas Selesai (${agentState.currentStep} langkah)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.success,
                )
                Text(
                    text = agentState.finalSummary?.takeIf { it.isNotBlank() }
                        ?: "Eksekusi selesai dengan sukses.",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tutup ringkasan",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DefaultAssistantQuickSetupCard(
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
                tint = if (isDefaultAssistant) colors.success else colors.accentIndigo,
                containerColor = if (isDefaultAssistant) {
                    colors.successContainer
                } else {
                    colors.accentIndigo.copy(alpha = 0.16f)
                },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (isDefaultAssistant) {
                        "Asisten Default Aktif"
                    } else {
                        "Panggil via Tahan Home / Power"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (isDefaultAssistant) {
                        "Tahan Home/Power atau ketuk Quick Settings Tile untuk perintah suara instan."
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

@Composable
private fun ActiveAgentStatusCard(
    agentState: AgentRunUiState,
    liveVoiceBargeInEnabled: Boolean,
    onVoiceInterrupt: () -> Unit,
    onStopClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val progress = if (agentState.maxSteps > 0) {
        (agentState.currentStep.toFloat() / agentState.maxSteps.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.elevatedSurface,
        borderColor = colors.accentCyan.copy(alpha = 0.55f),
        borderWidth = 1.5.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PulsingStatusOrb(
                        color = if (agentState.status == AgentState.RUNNING) colors.success else colors.warning,
                        isPulsing = agentState.status == AgentState.RUNNING,
                        dotSize = 9.dp,
                    )
                    Text(
                        text = when {
                            agentState.activeSkillName != null -> "Skill • ${agentState.phase.hudLabel} (${agentState.currentStep}/${agentState.maxSteps})"
                            agentState.runMode == AgentRunMode.COPILOT_GUIDE -> "Co-Pilot AR • ${agentState.phase.hudLabel}"
                            agentState.runMode == AgentRunMode.RESEARCH_COMPARE -> "Research • Langkah ${agentState.currentStep}/${agentState.maxSteps}"
                            else -> "${agentState.phase.hudLabel} • Langkah ${agentState.currentStep}/${agentState.maxSteps}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Button(
                    onClick = onStopClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmergencyStopRed,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "STOP",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = colors.accentCyan,
                trackColor = colors.cardBorder,
                strokeCap = StrokeCap.Round,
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
            if (liveVoiceBargeInEnabled && agentState.status != AgentState.GUIDING) {
                OutlinedButton(
                    onClick = onVoiceInterrupt,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.5f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = colors.accentCyan,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Potong & Koreksi Suara (Barge-In)",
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
private fun CommandComposerCard(
    commandText: String,
    selectedRunMode: AgentRunMode,
    isAgentActive: Boolean,
    voiceState: VoiceInputState,
    onCommandChanged: (String) -> Unit,
    onRunModeSelected: (AgentRunMode) -> Unit,
    onToggleVoice: () -> Unit,
    onToggleLanguage: () -> Unit,
    onRunClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    var isFocused by rememberSaveable { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = when {
            voiceState.isListening -> colors.accentCyan
            isFocused -> colors.accentCyan
            else -> colors.cardBorder
        },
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
        shape = RoundedCornerShape(22.dp),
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

            // Pemilih Mode Eksekusi: Auto-Act, Co-Pilot AR, & Research Compare v1.5
            Surface(
                color = colors.deepSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val modes = listOf(
                        AgentRunMode.AUTO_ACT to "Auto-Act",
                        AgentRunMode.COPILOT_GUIDE to "Co-Pilot AR",
                        AgentRunMode.RESEARCH_COMPARE to "Research",
                    )
                    modes.forEach { (mode, label) ->
                        val isSelected = selectedRunMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) colors.elevatedSurface else Color.Transparent)
                                .clickable(enabled = !isAgentActive) { onRunModeSelected(mode) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) colors.accentCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.deepSurface,
                    unfocusedContainerColor = colors.deepSurface,
                    focusedBorderColor = colors.accentCyan.copy(alpha = 0.65f),
                    unfocusedBorderColor = colors.cardBorder,
                ),
                placeholder = {
                    Text(
                        text = when (selectedRunMode) {
                            AgentRunMode.COPILOT_GUIDE ->
                                "Contoh: Di mana menu baterai atau penyimpanan di layar ini?"
                            AgentRunMode.RESEARCH_COMPARE ->
                                "Contoh: Bandingkan TWS ANC terbaik di bawah 1,5 juta lintas aplikasi."
                            AgentRunMode.AUTO_ACT ->
                                "Contoh: Buka Settings, cek sisa penyimpanan internal, lalu laporkan hasilnya."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                },
            )

            val ctaBrush = if (!isAgentActive) {
                Brush.horizontalGradient(listOf(colors.accentCyan, colors.accentIndigo))
            } else {
                Brush.horizontalGradient(listOf(colors.elevatedSurface, colors.elevatedSurface))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onToggleVoice,
                    enabled = !isAgentActive,
                    modifier = Modifier.size(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = if (voiceState.isListening) EmergencyStopRed else colors.elevatedSurface,
                    border = BorderStroke(
                        1.5.dp,
                        if (voiceState.isListening) {
                            EmergencyStopRed
                        } else {
                            colors.accentCyan.copy(alpha = 0.45f)
                        },
                    ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = voiceState.isListening,
                            label = "composerMicIcon",
                        ) { listening ->
                            Icon(
                                imageVector = if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (listening) "Hentikan suara" else "Perintah suara",
                                tint = if (listening) Color.White else colors.accentCyan,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ctaBrush)
                        .clickable(enabled = !isAgentActive, onClick = onRunClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = if (isAgentActive) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = when {
                                isAgentActive -> "Agen Sedang Berjalan..."
                                selectedRunMode == AgentRunMode.COPILOT_GUIDE -> "Pandu Layar (AR)"
                                selectedRunMode == AgentRunMode.RESEARCH_COMPARE -> "Riset & Bandingkan"
                                else -> "Jalankan"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isAgentActive) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                        )
                    }
                }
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
    val colors = DroidPilotTheme.colors
    val (icon, tint, bg) = when (routine.iconName) {
        "storage" -> Triple(Icons.Rounded.Storage, colors.accentCyan, colors.runningContainer)
        "search" -> Triple(Icons.Rounded.Search, colors.accentIndigo, colors.accentIndigo.copy(alpha = 0.16f))
        "compare" -> Triple(Icons.AutoMirrored.Rounded.CompareArrows, colors.warning, colors.warningContainer)
        "battery" -> Triple(Icons.Rounded.BatteryChargingFull, colors.success, colors.successContainer)
        else -> Triple(Icons.Rounded.Bolt, colors.accentCyan, colors.runningContainer)
    }

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TintedIconBox(
                icon = icon,
                tint = tint,
                containerColor = bg,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = routine.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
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
            } else {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
        containerColor = DroidPilotTheme.colors.cardSurface,
        title = {
            Text(
                text = "Tambah Quick Routine",
                fontWeight = FontWeight.Bold,
            )
        },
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
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (latestTask != null) {
            { onClick(latestTask.id) }
        } else {
            null
        },
        shape = RoundedCornerShape(18.dp),
    ) {
        if (latestTask == null) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TintedIconBox(
                    icon = Icons.Rounded.History,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    containerColor = colors.elevatedSurface,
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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TaskStatusBadge(status = latestTask.status)
                        Text(
                            text = "${latestTask.stepCount}/${latestTask.maxSteps} langkah • $formattedTime",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = latestTask.goal,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val detail = latestTask.summary?.takeIf { it.isNotBlank() }
                        ?: latestTask.errorMessage?.takeIf { it.isNotBlank() }
                    if (detail != null) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
