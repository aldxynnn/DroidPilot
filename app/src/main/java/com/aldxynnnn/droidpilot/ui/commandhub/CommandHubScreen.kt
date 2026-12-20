package com.aldxynnnn.droidpilot.ui.commandhub

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.components.LivingCoreMode
import com.aldxynnnn.droidpilot.ui.components.LivingGlassCore
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.skills.SkillParameterInputDialog
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.util.minimizeAppToBackground
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import kotlinx.coroutines.delay

@Composable
fun CommandHubScreen(
    viewModel: CommandHubViewModel,
    onShowMessage: (String) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToSkills: () -> Unit,
    onOpenTaskDetail: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showPermissionsSheet by rememberSaveable { mutableStateOf(false) }
    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    var skillAwaitingParams by remember { mutableStateOf<SkillWithSteps?>(null) }

    val voiceController = remember(context) { VoiceInputController(context) }
    val voiceState by voiceController.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.settings.language) {
        val desiredTag = if (state.settings.language == AppLanguage.INDONESIAN) {
            VoiceInputController.INDONESIAN_LANGUAGE_TAG
        } else {
            VoiceInputController.ENGLISH_LANGUAGE_TAG
        }
        if (!voiceState.isListening) {
            voiceController.setLanguage(desiredTag)
        }
    }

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
            onShowMessage(strings.micPermissionRequiredToast)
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

    val isAgentActive = state.agentRunState.status == AgentState.RUNNING ||
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION

    val hasTerminalBanner = state.agentRunState.status == AgentState.COMPLETED ||
        state.agentRunState.status == AgentState.FAILED ||
        state.agentRunState.status == AgentState.CANCELLED ||
        state.agentRunState.status == AgentState.BLOCKED_BY_SAFETY

    val startRealtime = remember(state.agentRunState.taskRunId) { SystemClock.elapsedRealtime() }
    var elapsedSec by remember(state.agentRunState.taskRunId) { mutableLongStateOf(0L) }
    LaunchedEffect(state.agentRunState.taskRunId, state.agentRunState.status) {
        if (state.agentRunState.status == AgentState.RUNNING) {
            while (state.agentRunState.status == AgentState.RUNNING) {
                elapsedSec = ((SystemClock.elapsedRealtime() - startRealtime) / 1_000L).coerceAtLeast(0L)
                delay(1_000L)
            }
        }
    }

    fun toggleVoiceInput() {
        if (voiceState.isListening) {
            voiceController.stopListening()
        } else if (PermissionChecker.isRecordAudioGranted(context)) {
            voiceController.startListening()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !askedNotificationPermission &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun launchCommand() {
        val trimmedGoal = state.commandText.trim().ifEmpty { voiceState.partialText.trim() }
        val freshPermissions = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        val isMockMode = BuildConfig.DEBUG && state.settings.useMockAiInDebug
        val isLocalOllama = state.settings.llmConfig.mode == LlmMode.BYOK_OPENAI_COMPATIBLE &&
            LlmProviderConfig.isLocalEmulatorEndpoint(state.settings.llmConfig.baseUrl)

        when {
            trimmedGoal.isEmpty() -> onShowMessage(strings.enterTaskFirstToast)
            !freshPermissions.accessibilityEnabled || !freshPermissions.overlayGranted -> {
                showPermissionsSheet = true
            }
            !isMockMode && state.settings.llmConfig.mode.isByok && !isLocalOllama && state.settings.llmConfig.apiKey.isBlank() ->
                onShowMessage(strings.addByokKeyToast)
            !isMockMode && state.settings.llmConfig.mode == LlmMode.MANAGED_PROXY && state.effectiveRemainingQuota == 0 ->
                onShowMessage(strings.dailyQuotaReachedToast)
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                voiceController.cancel()
                requestNotificationsIfNeeded()
                AgentForegroundService.startTask(context, trimmedGoal)
                    .onSuccess { context.minimizeAppToBackground() }
                    .onFailure { err ->
                        onShowMessage(strings.couldNotStartTask(err.message ?: err.javaClass.simpleName))
                    }
            }
        }
    }

    fun launchSkillReplay(skillWithSteps: SkillWithSteps, params: Map<String, String>) {
        val freshPermissions = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        if (!freshPermissions.accessibilityEnabled || !freshPermissions.overlayGranted) {
            showPermissionsSheet = true
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        requestNotificationsIfNeeded()
        AgentForegroundService.startSkillReplay(
            context = context,
            skillId = skillWithSteps.skill.id,
            parameters = params,
        ).onSuccess {
            context.minimizeAppToBackground()
        }.onFailure { err ->
            onShowMessage(strings.couldNotRunSkill(err.message ?: err.javaClass.simpleName))
        }
    }

    fun triggerSkill(skillWithSteps: SkillWithSteps) {
        if (skillWithSteps.parameterKeys.isNotEmpty()) {
            skillAwaitingParams = skillWithSteps
        } else {
            launchSkillReplay(skillWithSteps, emptyMap())
        }
    }

    skillAwaitingParams?.let { targetSkill ->
        SkillParameterInputDialog(
            skillWithSteps = targetSkill,
            onDismiss = { skillAwaitingParams = null },
            onRun = { paramValues ->
                skillAwaitingParams = null
                launchSkillReplay(targetSkill, paramValues)
            },
        )
    }

    val coreMode = when {
        voiceState.isListening -> LivingCoreMode.LISTENING
        isAgentActive -> when (state.agentRunState.status) {
            AgentState.PAUSED, AgentState.WAITING_CONFIRMATION -> LivingCoreMode.WARNING
            else -> if (state.agentRunState.phase == AgentPhase.FAST_LOCAL) {
                LivingCoreMode.RUNNING_LOCAL
            } else {
                LivingCoreMode.RUNNING_AI
            }
        }
        hasTerminalBanner -> when (state.agentRunState.status) {
            AgentState.COMPLETED -> LivingCoreMode.SUCCESS
            AgentState.CANCELLED -> LivingCoreMode.WARNING
            else -> LivingCoreMode.ERROR
        }
        !state.permissions.allGranted -> LivingCoreMode.SETUP_REQUIRED
        else -> LivingCoreMode.STANDBY
    }

    val secUnit = if (strings.language == AppLanguage.INDONESIAN) "dtk" else "s"
    val coreTitle = when {
        voiceState.isListening -> {
            val lang = if (voiceState.languageTag == VoiceInputController.INDONESIAN_LANGUAGE_TAG) "ID" else "EN"
            "${strings.coreListening} · $lang"
        }
        isAgentActive -> when (state.agentRunState.status) {
            AgentState.WAITING_CONFIRMATION -> strings.coreSafetyPause
            AgentState.PAUSED -> strings.corePaused
            else -> "${strings.stepOfSteps(state.agentRunState.currentStep, state.agentRunState.maxSteps)} · ${elapsedSec}$secUnit"
        }
        hasTerminalBanner -> when (state.agentRunState.status) {
            AgentState.COMPLETED -> strings.coreCompleted
            AgentState.CANCELLED -> strings.coreStopped
            AgentState.BLOCKED_BY_SAFETY -> strings.coreBlocked
            else -> strings.coreFailed
        }
        !state.permissions.allGranted -> strings.coreSetupRequired
        else -> strings.coreTapToSpeak
    }

    val engineSubtitle = when {
        BuildConfig.DEBUG && state.settings.useMockAiInDebug -> strings.offlineSimulationMode
        state.settings.llmConfig.mode == LlmMode.MANAGED_PROXY -> {
            state.effectiveRemainingQuota?.let { strings.runsLeftToday(it) } ?: strings.runsPerDayDefault
        }
        state.settings.llmConfig.mode == LlmMode.BYOK_GEMINI -> "Gemini · ${state.settings.llmConfig.modelName}"
        else -> "${strings.modeCustomApi} · ${state.settings.llmConfig.modelName}"
    }

    val titleColor = when (coreMode) {
        LivingCoreMode.SETUP_REQUIRED, LivingCoreMode.WARNING -> colors.warning
        LivingCoreMode.ERROR -> colors.danger
        LivingCoreMode.SUCCESS -> colors.success
        else -> colors.inkPrimary
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        CommandHubTopBar()

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Interactive Sculptural Optical Glass Core centerpiece
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                LivingGlassCore(
                    mode = coreMode,
                    amplitude = voiceState.amplitude,
                    onTap = {
                        when {
                            !state.permissions.allGranted -> showPermissionsSheet = true
                            !isAgentActive -> toggleVoiceInput()
                        }
                    },
                    height = 176.dp,
                )

                if (state.permissions.allGranted || isAgentActive || voiceState.isListening || hasTerminalBanner) {
                    Text(
                        text = coreTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = titleColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clickable {
                                when {
                                    !state.permissions.allGranted -> showPermissionsSheet = true
                                    !isAgentActive && !voiceState.isListening -> toggleVoiceInput()
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 2.dp),
                    )
                }

                if (!isAgentActive && !voiceState.isListening && !hasTerminalBanner && state.permissions.allGranted) {
                    Text(
                        text = engineSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clickable(onClick = onNavigateToSettings)
                            .padding(horizontal = 20.dp, vertical = 2.dp),
                    )
                }
            }

            if (!state.permissions.allGranted) {
                SetupRequiredCard(
                    onEnableClick = { showPermissionsSheet = true },
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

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
                    elapsedSec = elapsedSec,
                    onApprove = viewModel::confirmPendingAction,
                    onDeny = viewModel::denyPendingAction,
                )

                hasTerminalBanner -> HubResultBanner(
                    agentState = state.agentRunState,
                    onOpenDetails = onOpenTaskDetail,
                    onDismiss = viewModel::dismissCompletedBanner,
                )

                else -> HubIdleCanvas(
                    skills = state.skills,
                    latestTask = state.latestTaskRun,
                    onRunSkill = ::triggerSkill,
                    onOpenSkills = onNavigateToSkills,
                    onSelectSuggestion = { prompt -> viewModel.onCommandTextChanged(prompt) },
                    onOpenTaskDetail = onOpenTaskDetail,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
        }

        CommandPillComposer(
            commandText = state.commandText,
            isAgentActive = isAgentActive,
            voiceState = voiceState,
            onCommandChanged = viewModel::onCommandTextChanged,
            onToggleVoice = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                toggleVoiceInput()
            },
            onRunClick = ::launchCommand,
            onStopClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.stopActiveTask()
                onShowMessage(strings.taskStoppedToast)
            },
        )
    }
}

@Composable
private fun SetupRequiredCard(
    onEnableClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    SpatialGlassSurface(
        modifier = modifier.fillMaxWidth(),
        containerColor = colors.warningSoft,
        borderTint = colors.warning,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colors.warning,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = strings.permissionsRequiredTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.inkPrimary,
                )
                Text(
                    text = strings.permissionsRequiredBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            Button(
                onClick = onEnableClick,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(strings.enable, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
