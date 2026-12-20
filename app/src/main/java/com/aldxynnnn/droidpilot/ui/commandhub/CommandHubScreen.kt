package com.aldxynnnn.droidpilot.ui.commandhub

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.assist.AssistOverlayActivity
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.inspector.LiveUiTreeInspectorDialog
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.util.minimizeAppToBackground
import com.aldxynnnn.droidpilot.voice.VoiceInputController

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

    val voiceController = remember(context) { VoiceInputController(context) }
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
            onShowMessage("Izin mikrofon diperlukan untuk input suara.")
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    if (showInspectorDialog) {
        LiveUiTreeInspectorDialog(onDismiss = { showInspectorDialog = false })
    }

    if (showAddRoutineDialog) {
        AddRoutineDialog(
            onDismiss = { showAddRoutineDialog = false },
            onSave = { title, description, prompt, iconName ->
                viewModel.addCustomRoutine(title, description, prompt, iconName)
                showAddRoutineDialog = false
                onShowMessage("Rutinitas '$title' ditambahkan.")
            },
        )
    }

    val isAgentActive = state.agentRunState.status == AgentState.RUNNING ||
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION

    val hubStatusMode = when {
        voiceState.isListening -> HubStatusMode.LISTENING
        isAgentActive -> HubStatusMode.RUNNING
        state.agentRunState.status == AgentState.COMPLETED -> HubStatusMode.DONE
        else -> HubStatusMode.IDLE
    }

    fun launchCommand() {
        val trimmedGoal = state.commandText.trim().ifEmpty { voiceState.partialText.trim() }
        val freshPermissions = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        val isMockMode = BuildConfig.DEBUG && state.settings.useMockAiInDebug
        val isLocalOllama = state.settings.llmConfig.mode == LlmMode.BYOK_OPENAI_COMPATIBLE &&
            LlmProviderConfig.isLocalEmulatorEndpoint(state.settings.llmConfig.baseUrl)

        when {
            trimmedGoal.isEmpty() -> onShowMessage("Masukkan perintah terlebih dahulu.")
            !freshPermissions.accessibilityEnabled -> onShowMessage("Aktifkan izin AccessibilityService terlebih dahulu.")
            !freshPermissions.overlayGranted -> onShowMessage("Aktifkan izin Display Over Other Apps (Overlay) terlebih dahulu.")
            !isMockMode && state.settings.llmConfig.mode.isByok && !isLocalOllama && state.settings.llmConfig.apiKey.isBlank() ->
                onShowMessage("Mode BYOK aktif tetapi API Key belum diisi di Settings.")
            !isMockMode && state.settings.llmConfig.mode == LlmMode.MANAGED_PROXY && state.effectiveRemainingQuota == 0 ->
                onShowMessage("Kuota demo harian habis (0/50). Tunggu besok atau beralih ke mode BYOK di Settings.")
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                voiceController.cancel()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !askedNotificationPermission &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    askedNotificationPermission = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                AgentForegroundService.startTask(context, trimmedGoal)
                    .onSuccess { context.minimizeAppToBackground() }
                    .onFailure { err ->
                        onShowMessage("Gagal memulai layanan agen: ${err.message ?: err.javaClass.simpleName}")
                    }
            }
        }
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
                onBadgeClick = onNavigateToSettings,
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
                onStopListening = { voiceController.stopListening() },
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
                isAgentActive = isAgentActive,
                voiceState = voiceState,
                onCommandChanged = viewModel::onCommandTextChanged,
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
                    if (voiceState.isListening) voiceController.startListening(nextLang)
                },
                onRunClick = ::launchCommand,
            )
        }

        item {
            DefaultAssistantQuickSetupCard(
                isDefaultAssistant = state.permissions.isDefaultAssistant,
                onOpenAssistantSettings = { PermissionChecker.openDefaultAssistantSettings(context) },
                onTestOverlayClick = { context.startActivity(Intent(context, AssistOverlayActivity::class.java)) },
            )
        }

        item {
            QuickRoutinesHeader(onAddClick = { showAddRoutineDialog = true })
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
                onClick = onOpenTaskDetail,
            )
        }
    }
}

@Composable
private fun QuickRoutinesHeader(onAddClick: () -> Unit) {
    val colors = DroidPilotTheme.colors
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
            onClick = onAddClick,
            shape = CircleShape,
            color = colors.accentCyan.copy(alpha = 0.12f),
            contentColor = colors.accentCyan,
            border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.3f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(imageVector = Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(text = "Tambah", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
