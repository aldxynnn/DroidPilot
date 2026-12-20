package com.aldxynnnn.droidpilot.assist

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class QuickAssistChip(
    val label: String,
    val command: String,
)

internal val QUICK_ASSIST_CHIPS = listOf(
    QuickAssistChip(
        label = "Check battery usage",
        command = "Open Settings, check battery level and usage, and report a short summary.",
    ),
    QuickAssistChip(
        label = "Turn on Do Not Disturb",
        command = "Open Settings and turn on Do Not Disturb mode.",
    ),
    QuickAssistChip(
        label = "Check storage",
        command = "Open Settings, check available internal storage, and report the summary.",
    ),
)

internal data class AssistBannerIssue(
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

@Composable
internal fun AssistOverlaySheet(
    launchTrigger: Int,
    settings: AppSettings,
    onSubmitCommand: (String) -> Result<Unit>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val colors = DroidPilotTheme.colors

    val voiceController = remember(context) { VoiceInputController(context = context) }
    val voiceState by voiceController.state.collectAsStateWithLifecycle()

    DisposableEffect(voiceController) {
        onDispose { voiceController.destroy() }
    }

    var commandText by rememberSaveable { mutableStateOf("") }
    var permissions by remember { mutableStateOf(DevicePermissionsState()) }
    var localWarning by remember { mutableStateOf<String?>(null) }
    var requestedAudioThisLaunch by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        coroutineScope.launch {
            permissions = withContext(Dispatchers.IO) { PermissionChecker.readState(context) }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        coroutineScope.launch {
            permissions = withContext(Dispatchers.IO) { PermissionChecker.readState(context) }
        }
        if (granted) {
            voiceController.startListening()
        } else {
            localWarning = "Microphone permission denied. You can still type a command below."
        }
    }

    LaunchedEffect(launchTrigger) {
        val loadedPerms = withContext(Dispatchers.IO) { PermissionChecker.readState(context) }
        permissions = loadedPerms
        localWarning = null
        if (loadedPerms.recordAudioGranted) {
            voiceController.startListening()
        } else if (!requestedAudioThisLaunch) {
            requestedAudioThisLaunch = true
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(voiceState.finalText) {
        val finalTranscript = voiceState.finalText
        if (!finalTranscript.isNullOrBlank()) {
            commandText = finalTranscript
            voiceController.consumeFinalText()
        }
    }

    val submitCommand: () -> Unit = {
        val candidate = commandText.trim().ifEmpty { voiceState.partialText.trim() }
        val freshPerms = PermissionChecker.readState(context)
        permissions = freshPerms
        val isMockMode = BuildConfig.DEBUG && settings.useMockAiInDebug
        val isLocalOllama = settings.llmConfig.mode == LlmMode.BYOK_OPENAI_COMPATIBLE &&
            LlmProviderConfig.isLocalEmulatorEndpoint(settings.llmConfig.baseUrl)

        when {
            candidate.isEmpty() -> localWarning = "Speak or type a command first."
            !freshPerms.accessibilityEnabled -> localWarning = "Enable DroidPilot Accessibility Service first."
            !freshPerms.overlayGranted -> localWarning = "Enable Display Over Other Apps permission first."
            !isMockMode && settings.llmConfig.mode.isByok && !isLocalOllama && settings.llmConfig.apiKey.isBlank() ->
                localWarning = "Add your BYOK API key in Settings."
            !isMockMode && settings.llmConfig.mode == LlmMode.MANAGED_PROXY && settings.remainingDailyQuota == 0 ->
                localWarning = "Daily proxy quota reached. Switch to BYOK in Settings."
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                voiceController.cancel()
                onSubmitCommand(candidate).onFailure { err ->
                    localWarning = "Could not start agent service: ${err.message ?: err.javaClass.simpleName}"
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    voiceController.cancel()
                    onDismiss()
                },
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.hairline),
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.hairline),
                )

                AssistSheetHeader(
                    voiceState = voiceState,
                    onToggleLanguage = {
                        val nextLang = if (voiceState.languageTag == VoiceInputController.INDONESIAN_LANGUAGE_TAG) {
                            VoiceInputController.ENGLISH_LANGUAGE_TAG
                        } else {
                            VoiceInputController.INDONESIAN_LANGUAGE_TAG
                        }
                        voiceController.setLanguage(nextLang)
                        if (voiceState.isListening) {
                            voiceController.startListening(nextLang)
                        }
                    },
                    onDismiss = {
                        voiceController.cancel()
                        onDismiss()
                    },
                )

                AssistCommandInputArea(
                    commandText = commandText,
                    voiceState = voiceState,
                    onCommandChanged = {
                        commandText = it
                        localWarning = null
                    },
                    onStopListening = { voiceController.stopListening() },
                    onSubmit = submitCommand,
                )

                val bannerIssue = resolveAssistIssue(
                    permissions = permissions,
                    localWarning = localWarning,
                    voiceError = voiceState.errorMessage,
                )
                AnimatedVisibility(visible = bannerIssue != null) {
                    if (bannerIssue != null) {
                        AssistWarningBanner(issue = bannerIssue)
                    }
                }

                AssistQuickChipsRow(
                    chips = QUICK_ASSIST_CHIPS,
                    onChipSelected = { chip ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        voiceController.cancel()
                        commandText = chip.command
                        localWarning = null
                    },
                )

                AssistBottomActionBar(
                    isListening = voiceState.isListening,
                    canSend = commandText.trim().isNotEmpty() || voiceState.partialText.trim().isNotEmpty(),
                    onCancel = {
                        voiceController.cancel()
                        onDismiss()
                    },
                    onMicClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        voiceController.clearError()
                        localWarning = null
                        if (voiceState.isListening) {
                            voiceController.stopListening()
                        } else if (PermissionChecker.isRecordAudioGranted(context)) {
                            voiceController.startListening()
                        } else {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onSend = submitCommand,
                )
            }
        }
    }
}

@Composable
private fun resolveAssistIssue(
    permissions: DevicePermissionsState,
    localWarning: String?,
    voiceError: String?,
): AssistBannerIssue? {
    val context = LocalContext.current
    return when {
        !permissions.accessibilityEnabled -> AssistBannerIssue(
            message = "Accessibility Service is disabled.",
            actionLabel = "Enable",
            onAction = { PermissionChecker.openAccessibilitySettings(context) },
        )
        !permissions.overlayGranted -> AssistBannerIssue(
            message = "Display Over Other Apps is disabled.",
            actionLabel = "Enable",
            onAction = { PermissionChecker.openOverlaySettings(context) },
        )
        localWarning != null -> AssistBannerIssue(message = localWarning)
        voiceError != null -> AssistBannerIssue(message = voiceError)
        else -> null
    }
}
