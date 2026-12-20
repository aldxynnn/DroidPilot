package com.aldxynnnn.droidpilot.ui.commandhub

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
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
    val colors = DroidPilotTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showPermissionsSheet by rememberSaveable { mutableStateOf(false) }
    var showInspectorDialog by rememberSaveable { mutableStateOf(false) }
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
            onShowMessage("Microphone permission is required for voice input.")
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    if (showPermissionsSheet) {
        PermissionsBottomSheet(
            accessibilityEnabled = state.permissions.accessibilityEnabled,
            overlayGranted = state.permissions.overlayGranted,
            onOpenAccessibility = { PermissionChecker.openAccessibilitySettings(context) },
            onOpenOverlay = { PermissionChecker.openOverlaySettings(context) },
            onDismiss = { showPermissionsSheet = false },
        )
    }

    if (showInspectorDialog) {
        LiveUiTreeInspectorDialog(onDismiss = { showInspectorDialog = false })
    }

    val isAgentActive = state.agentRunState.status == AgentState.RUNNING ||
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION

    val hasTerminalBanner = state.agentRunState.status == AgentState.COMPLETED ||
        state.agentRunState.status == AgentState.FAILED ||
        state.agentRunState.status == AgentState.CANCELLED ||
        state.agentRunState.status == AgentState.BLOCKED_BY_SAFETY

    fun launchCommand() {
        val trimmedGoal = state.commandText.trim().ifEmpty { voiceState.partialText.trim() }
        val freshPermissions = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        val isMockMode = BuildConfig.DEBUG && state.settings.useMockAiInDebug
        val isLocalOllama = state.settings.llmConfig.mode == LlmMode.BYOK_OPENAI_COMPATIBLE &&
            LlmProviderConfig.isLocalEmulatorEndpoint(state.settings.llmConfig.baseUrl)

        when {
            trimmedGoal.isEmpty() -> onShowMessage("Enter a command first.")
            !freshPermissions.accessibilityEnabled || !freshPermissions.overlayGranted -> {
                showPermissionsSheet = true
            }
            !isMockMode && state.settings.llmConfig.mode.isByok && !isLocalOllama && state.settings.llmConfig.apiKey.isBlank() ->
                onShowMessage("Add your API key in Settings before running in BYOK mode.")
            !isMockMode && state.settings.llmConfig.mode == LlmMode.MANAGED_PROXY && state.effectiveRemainingQuota == 0 ->
                onShowMessage("Daily proxy quota reached. Switch to BYOK in Settings or try again tomorrow.")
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
                        onShowMessage("Could not start agent service: ${err.message ?: err.javaClass.simpleName}")
                    }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        CommandHubTopBar(
            allPermissionsReady = state.permissions.allGranted,
            onStatusPillClick = { showPermissionsSheet = true },
            onOpenInspector = { showInspectorDialog = true },
        )
        HorizontalDivider(color = colors.hairline)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            when {
                voiceState.isListening -> HubListeningCanvas(
                    voiceState = voiceState,
                    onToggleLanguage = {
                        val nextLang = if (voiceState.languageTag == VoiceInputController.INDONESIAN_LANGUAGE_TAG) {
                            VoiceInputController.ENGLISH_LANGUAGE_TAG
                        } else {
                            VoiceInputController.INDONESIAN_LANGUAGE_TAG
                        }
                        voiceController.setLanguage(nextLang)
                        voiceController.startListening(nextLang)
                    },
                    onStopListening = { voiceController.stopListening() },
                )

                isAgentActive -> HubActiveRunFeed(
                    agentState = state.agentRunState,
                    onApprove = viewModel::confirmPendingAction,
                    onDeny = viewModel::denyPendingAction,
                )

                hasTerminalBanner -> HubResultBanner(
                    agentState = state.agentRunState,
                    onOpenDetails = onOpenTaskDetail,
                    onDismiss = viewModel::dismissCompletedBanner,
                )

                else -> HubIdleCanvas(
                    mode = state.settings.llmConfig.mode,
                    modelName = state.settings.llmConfig.modelName,
                    useMockAiInDebug = BuildConfig.DEBUG && state.settings.useMockAiInDebug,
                    remainingDailyQuota = state.effectiveRemainingQuota,
                    latestTask = state.latestTaskRun,
                    onSelectSuggestion = { prompt -> viewModel.onCommandTextChanged(prompt) },
                    onEngineClick = onNavigateToSettings,
                    onOpenTaskDetail = onOpenTaskDetail,
                )
            }
        }

        CommandPillComposer(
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
            onRunClick = ::launchCommand,
            onStopClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.stopActiveTask()
                onShowMessage("Agent stopped.")
            },
        )
    }
}
