package com.aldxynnnn.droidpilot.assist

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal data class QuickAssistChip(
    val label: String,
    val command: String,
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
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings

    val voiceController = remember(context) { VoiceInputController(context = context) }
    val voiceState by voiceController.state.collectAsStateWithLifecycle()

    LaunchedEffect(settings.language) {
        val desiredTag = if (settings.language == AppLanguage.INDONESIAN) {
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

    var commandText by rememberSaveable { mutableStateOf("") }
    var isTypingMode by rememberSaveable { mutableStateOf(false) }
    var permissions by remember { mutableStateOf(DevicePermissionsState()) }
    var localWarning by remember { mutableStateOf<String?>(null) }
    var requestedAudioThisLaunch by rememberSaveable { mutableStateOf(false) }
    var sheetVisible by remember { mutableStateOf(false) }
    val dragOffsetPx = remember { Animatable(0f) }

    val entranceProgress by animateFloatAsState(
        targetValue = if (sheetVisible) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "assistSheetEntrance",
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (sheetVisible) 0.56f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "assistScrimAlpha",
    )

    fun dismissSmoothly() {
        voiceController.cancel()
        sheetVisible = false
        onDismiss()
    }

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
            isTypingMode = false
            voiceController.startListening()
        } else {
            isTypingMode = true
            localWarning = strings.assistMicDenied
        }
    }

    LaunchedEffect(launchTrigger) {
        sheetVisible = true
        dragOffsetPx.snapTo(0f)
        val loadedPerms = withContext(Dispatchers.IO) { PermissionChecker.readState(context) }
        permissions = loadedPerms
        localWarning = null
        if (loadedPerms.recordAudioGranted) {
            isTypingMode = false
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
            candidate.isEmpty() -> localWarning = strings.assistSpeakOrTypeFirst
            !freshPerms.accessibilityEnabled -> localWarning = strings.enableAccessibilityFirstToast
            !freshPerms.overlayGranted -> localWarning = strings.enableOverlayFirstToast
            !isMockMode && settings.llmConfig.mode.isByok && !isLocalOllama && settings.llmConfig.apiKey.isBlank() ->
                localWarning = strings.addByokKeyToast
            !isMockMode && settings.llmConfig.mode == LlmMode.MANAGED_PROXY && settings.remainingDailyQuota == 0 ->
                localWarning = strings.dailyQuotaReachedToast
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                voiceController.cancel()
                onSubmitCommand(candidate).onFailure { err ->
                    localWarning = strings.couldNotStartTask(err.message ?: err.javaClass.simpleName)
                }
            }
        }
    }

    val toggleVoice: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        voiceController.clearError()
        localWarning = null
        if (voiceState.isListening) {
            voiceController.stopListening()
        } else if (PermissionChecker.isRecordAudioGranted(context)) {
            isTypingMode = false
            voiceController.startListening()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    val entranceOffsetPx = with(density) { 140.dp.toPx() } * (1f - entranceProgress)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = ::dismissSmoothly,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val sheetBg = if (colors.isDark) {
            Brush.verticalGradient(
                colors = listOf(Color(0xF7101726), Color(0xFA080C15)),
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(Color(0xFAFFFFFF), Color(0xF7F3F7FC)),
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .offset { IntOffset(0, (entranceOffsetPx + dragOffsetPx.value).roundToInt()) }
                .graphicsLayer { alpha = entranceProgress.coerceIn(0f, 1f) }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            coroutineScope.launch {
                                if (dragOffsetPx.value > dismissThresholdPx) {
                                    dismissSmoothly()
                                } else {
                                    dragOffsetPx.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            coroutineScope.launch {
                                dragOffsetPx.animateTo(0f, spring())
                            }
                        },
                        onVerticalDrag = { _, dragAmount ->
                            coroutineScope.launch {
                                val next = (dragOffsetPx.value + dragAmount).coerceAtLeast(0f)
                                dragOffsetPx.snapTo(next)
                            }
                        },
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
            color = Color.Transparent,
            border = spatialSpecularBorder(if (voiceState.isListening) colors.accent else null),
            shadowElevation = if (colors.isDark) 0.dp else 16.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(sheetBg)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Swipe handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(42.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.borderStrong),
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
                    onDismiss = ::dismissSmoothly,
                )

                AssistSpatialInputStage(
                    commandText = commandText,
                    isTypingMode = isTypingMode,
                    voiceState = voiceState,
                    onCommandChanged = {
                        commandText = it
                        localWarning = null
                    },
                    onOrbTap = toggleVoice,
                    onSubmit = submitCommand,
                )

                val bannerIssue = resolveAssistIssue(
                    permissions = permissions,
                    localWarning = localWarning,
                    voiceError = voiceState.errorMessage,
                )
                AnimatedVisibility(
                    visible = bannerIssue != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    if (bannerIssue != null) {
                        AssistWarningBanner(issue = bannerIssue)
                    }
                }

                val localizedChips = listOf(
                    QuickAssistChip(strings.suggestionBatteryLabel, strings.suggestionBatteryPrompt),
                    QuickAssistChip(strings.suggestionDndLabel, strings.suggestionDndPrompt),
                    QuickAssistChip(strings.suggestionStorageLabel, strings.suggestionStoragePrompt),
                    QuickAssistChip(strings.suggestionUsdLabel, strings.suggestionUsdPrompt),
                )
                AssistQuickChipsRow(
                    chips = localizedChips,
                    onChipSelected = { chip ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        voiceController.cancel()
                        commandText = chip.command
                        isTypingMode = true
                        localWarning = null
                    },
                )

                AssistBottomActionBar(
                    isListening = voiceState.isListening,
                    isTypingMode = isTypingMode,
                    canSend = commandText.trim().isNotEmpty() || voiceState.partialText.trim().isNotEmpty(),
                    onToggleInputMode = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (isTypingMode) {
                            isTypingMode = false
                            if (PermissionChecker.isRecordAudioGranted(context)) {
                                voiceController.startListening()
                            } else {
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        } else {
                            voiceController.stopListening()
                            isTypingMode = true
                        }
                    },
                    onMicClick = toggleVoice,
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
    val strings = DroidPilotTheme.strings
    return when {
        !permissions.accessibilityEnabled -> AssistBannerIssue(
            message = strings.assistAccessibilityDisabled,
            actionLabel = strings.enable,
            onAction = { PermissionChecker.openAccessibilitySettings(context) },
        )
        !permissions.overlayGranted -> AssistBannerIssue(
            message = strings.assistOverlayDisabled,
            actionLabel = strings.enable,
            onAction = { PermissionChecker.openOverlaySettings(context) },
        )
        localWarning != null -> AssistBannerIssue(message = localWarning)
        voiceError != null -> AssistBannerIssue(message = voiceError)
        else -> null
    }
}
