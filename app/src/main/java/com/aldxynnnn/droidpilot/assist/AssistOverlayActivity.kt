package com.aldxynnnn.droidpilot.assist

import android.Manifest
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.DroidPilotApplication
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.components.VoiceWaveformVisualizer
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class QuickAssistChip(
    val label: String,
    val command: String,
)

private val QUICK_ASSIST_CHIPS = listOf(
    QuickAssistChip(
        label = "Cek baterai & penyimpanan",
        command = "Buka Settings, cek status baterai dan sisa penyimpanan internal, lalu laporkan ringkasannya.",
    ),
    QuickAssistChip(
        label = "Kurs USD hari ini",
        command = "Buka Chrome, cari kurs USD ke IDR hari ini, lalu rangkum singkat.",
    ),
    QuickAssistChip(
        label = "Buka Kalkulator",
        command = "Buka aplikasi Kalkulator.",
    ),
)

/**
 * Activity overlay transparan yang menerima `ACTION_ASSIST` (tahan tombol Home/Power)
 * dan Quick Settings Tile untuk memanggil DroidPilot di atas aplikasi apa pun.
 */
class AssistOverlayActivity : ComponentActivity() {

    private var launchTrigger by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        val container = (application as DroidPilotApplication).container

        setContent {
            val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            DroidPilotTheme(darkTheme = true) {
                AssistOverlayContent(
                    launchTrigger = launchTrigger,
                    settings = settings,
                    onBeforeListen = { container.voiceSummarySpeaker.stop() },
                    onSubmitCommand = { goal, mode ->
                        AgentForegroundService.startTask(this, goal, mode)
                        finish()
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchTrigger++
    }
}

@Composable
private fun AssistOverlayContent(
    launchTrigger: Int,
    settings: AppSettings,
    onBeforeListen: () -> Unit,
    onSubmitCommand: (String, AgentRunMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = DroidPilotTheme.colors

    val voiceController = remember(context) {
        VoiceInputController(
            context = context,
            onBeforeStartListening = onBeforeListen,
        )
    }
    val voiceState by voiceController.state.collectAsStateWithLifecycle()

    DisposableEffect(voiceController) {
        onDispose { voiceController.destroy() }
    }

    var commandText by rememberSaveable { mutableStateOf("") }
    var selectedRunMode by rememberSaveable { mutableStateOf(AgentRunMode.AUTO_ACT) }
    var permissions by remember { mutableStateOf(PermissionChecker.readState(context)) }
    var localWarning by remember { mutableStateOf<String?>(null) }
    var requestedAudioThisLaunch by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permissions = PermissionChecker.readState(context)
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissions = PermissionChecker.readState(context)
        if (granted) {
            voiceController.startListening()
        } else {
            localWarning = "Izin mikrofon ditolak. Anda tetap bisa mengetik perintah di bawah."
        }
    }

    // Mulai mendengarkan otomatis ketika sheet asisten dipanggil.
    LaunchedEffect(launchTrigger) {
        permissions = PermissionChecker.readState(context)
        localWarning = null
        if (permissions.recordAudioGranted) {
            voiceController.startListening()
        } else if (!requestedAudioThisLaunch) {
            requestedAudioThisLaunch = true
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Salin hasil ucapan ke kolom input agar siap diedit atau langsung dikirim.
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
            candidate.isEmpty() -> {
                localWarning = "Ucapkan atau ketik perintah terlebih dahulu."
            }
            !freshPerms.accessibilityEnabled -> {
                localWarning = "Aktifkan AccessibilityService DroidPilot terlebih dahulu."
            }
            !freshPerms.overlayGranted -> {
                localWarning = "Aktifkan izin Overlay (Display Over Other Apps) terlebih dahulu."
            }
            !isMockMode &&
                settings.llmConfig.mode.isByok &&
                !isLocalOllama &&
                settings.llmConfig.apiKey.isBlank() -> {
                localWarning = "API Key BYOK belum diisi di Settings."
            }
            !isMockMode &&
                settings.llmConfig.mode == LlmMode.MANAGED_PROXY &&
                settings.remainingDailyQuota == 0 -> {
                localWarning = "Kuota demo harian habis. Beralih ke mode BYOK di Settings."
            }
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                voiceController.cancel()
                onSubmitCommand(candidate, selectedRunMode)
            }
        }
    }

    // Animasi glow tepi halus untuk glassmorphic sheet.
    val glowTransition = rememberInfiniteTransition(label = "assistSheetGlow")
    val glowAngle by glowTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "glowAngle",
    )
    val glowStart = Offset(
        x = 180f + 160f * cos(glowAngle),
        y = 40f + 40f * sin(glowAngle),
    )
    val glowEnd = Offset(
        x = 540f + 160f * cos(glowAngle + PI.toFloat()),
        y = 320f + 40f * sin(glowAngle + PI.toFloat()),
    )
    val edgeGlowBrush = Brush.linearGradient(
        colors = listOf(
            colors.accentCyan.copy(alpha = 0.72f),
            colors.accentIndigo.copy(alpha = 0.55f),
            colors.success.copy(alpha = 0.42f),
            colors.accentCyan.copy(alpha = 0.72f),
        ),
        start = glowStart,
        end = glowEnd,
    )

    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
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
            shape = sheetShape,
            color = Color(0xEC0C1322),
            border = BorderStroke(1.5.dp, edgeGlowBrush),
            shadowElevation = 24.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Drag handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(42.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f)),
                )

                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(colors.accentCyan, colors.accentIndigo),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "DroidPilot Assistant",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF8FAFC),
                            )
                            Text(
                                text = if (voiceState.isListening) {
                                    "Mendengarkan suara Anda..."
                                } else {
                                    "Ucapkan atau ketik perintah"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (voiceState.isListening) colors.accentCyan else Color(0xFF94A3B8),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val isIndo = voiceState.languageTag == VoiceInputController.DEFAULT_LANGUAGE_TAG
                        Surface(
                            onClick = {
                                val nextLang = if (isIndo) {
                                    VoiceInputController.ENGLISH_LANGUAGE_TAG
                                } else {
                                    VoiceInputController.DEFAULT_LANGUAGE_TAG
                                }
                                voiceController.setLanguage(nextLang)
                                if (voiceState.isListening) {
                                    voiceController.startListening(nextLang)
                                }
                            },
                            shape = CircleShape,
                            color = Color(0xFF172236),
                            border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = if (isIndo) "ID" else "EN",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.accentCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                voiceController.cancel()
                                onDismiss()
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Tutup",
                                tint = Color(0xFF94A3B8),
                            )
                        }
                    }
                }

                // Toggle Auto-Act vs Co-Pilot Guide langsung di Assist Overlay (cocok untuk panduan layar langsung!)
                Surface(
                    color = Color(0xFF0A101E),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF24324D)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val isAuto = selectedRunMode == AgentRunMode.AUTO_ACT
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isAuto) Color(0xFF172236) else Color.Transparent)
                                .clickable { selectedRunMode = AgentRunMode.AUTO_ACT }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Auto-Act",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isAuto) FontWeight.Bold else FontWeight.Medium,
                                color = if (isAuto) colors.accentCyan else Color(0xFF94A3B8),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (!isAuto) Color(0xFF172236) else Color.Transparent)
                                .clickable { selectedRunMode = AgentRunMode.COPILOT_GUIDE }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Co-Pilot Guide (AR)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (!isAuto) FontWeight.Bold else FontWeight.Medium,
                                color = if (!isAuto) colors.accentCyan else Color(0xFF94A3B8),
                            )
                        }
                    }
                }

                // Area Utama: Transisi halus antara Mode Mendengarkan (Live Waveform) vs Mode Ketik
                AnimatedContent(
                    targetState = voiceState.isListening,
                    transitionSpec = {
                        fadeIn(tween(200)) togetherWith fadeOut(tween(180))
                    },
                    label = "assistInputMode",
                ) { listening ->
                    if (listening) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = Color(0xFF0A101E),
                            border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.35f)),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                VoiceWaveformVisualizer(
                                    amplitude = voiceState.amplitude,
                                    isListening = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = voiceState.partialText.ifBlank {
                                        "Silakan bicara... misalnya \"Buka Settings dan cek baterai\""
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (voiceState.partialText.isBlank()) {
                                        Color(0xFF94A3B8)
                                    } else {
                                        Color(0xFFF1F5F9)
                                    },
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = { voiceController.stopListening() },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = colors.accentCyan,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Beralih ke Ketik Teks",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.accentCyan,
                                    )
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = commandText,
                            onValueChange = {
                                commandText = it
                                localWarning = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(18.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color(0xFF0A101E),
                                unfocusedContainerColor = Color(0xFF0A101E),
                                focusedBorderColor = colors.accentCyan.copy(alpha = 0.7f),
                                unfocusedBorderColor = Color(0xFF24324D),
                                focusedTextColor = Color(0xFFF1F5F9),
                                unfocusedTextColor = Color(0xFFF1F5F9),
                            ),
                            placeholder = {
                                Text(
                                    text = "Tulis perintah untuk DroidPilot...",
                                    color = Color(0xFF64748B),
                                )
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { submitCommand() }),
                        )
                    }
                }

                // Peringatan izin / error suara / kuota jika ada
                val bannerIssue = resolveAssistIssue(
                    permissions = permissions,
                    localWarning = localWarning,
                    voiceError = voiceState.errorMessage,
                )
                AnimatedVisibility(visible = bannerIssue != null) {
                    if (bannerIssue != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.warningContainer.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
                                    text = bannerIssue.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFFEF3C7),
                                    modifier = Modifier.weight(1f),
                                )
                                if (bannerIssue.actionLabel != null && bannerIssue.onAction != null) {
                                    TextButton(
                                        onClick = bannerIssue.onAction,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = bannerIssue.actionLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.accentCyan,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3 Quick Command Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(QUICK_ASSIST_CHIPS) { chip ->
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                voiceController.cancel()
                                commandText = chip.command
                                localWarning = null
                            },
                            shape = CircleShape,
                            color = Color(0xFF152036),
                            border = BorderStroke(1.dp, Color(0xFF28395A)),
                        ) {
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFE2E8F0),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }

                // Baris Kontrol Bawah: Batal, Mic, Kirim
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            voiceController.cancel()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0xFF2B3B59)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = Color(0xFFCBD5E1),
                        ),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("Batal", fontWeight = FontWeight.SemiBold)
                    }

                    // Tombol Mikrofon berdenyut saat aktif
                    val micScale = if (voiceState.isListening) {
                        val pulseTransition = rememberInfiniteTransition(label = "micBtnPulse")
                        val animated by pulseTransition.animateFloat(
                            initialValue = 1.0f,
                            targetValue = 1.08f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(650),
                                repeatMode = RepeatMode.Reverse,
                            ),
                            label = "micScale",
                        )
                        animated
                    } else {
                        1f
                    }

                    Surface(
                        onClick = {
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
                        modifier = Modifier
                            .size(48.dp)
                            .scale(micScale),
                        shape = CircleShape,
                        color = if (voiceState.isListening) Color(0xFFE11D48) else Color(0xFF162238),
                        border = BorderStroke(
                            1.5.dp,
                            if (voiceState.isListening) Color(0xFFFB7185) else colors.accentCyan.copy(alpha = 0.6f),
                        ),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (voiceState.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (voiceState.isListening) "Hentikan suara" else "Mulai bicara",
                                tint = if (voiceState.isListening) Color.White else colors.accentCyan,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    val canSend = commandText.trim().isNotEmpty() || voiceState.partialText.trim().isNotEmpty()
                    Button(
                        onClick = submitCommand,
                        enabled = canSend,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentCyan,
                            contentColor = Color(0xFF042F49),
                            disabledContainerColor = Color(0xFF1E293B),
                            disabledContentColor = Color(0xFF64748B),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Kirim", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private data class AssistBannerIssue(
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

@Composable
private fun resolveAssistIssue(
    permissions: DevicePermissionsState,
    localWarning: String?,
    voiceError: String?,
): AssistBannerIssue? {
    val context = androidx.compose.ui.platform.LocalContext.current
    return when {
        !permissions.accessibilityEnabled -> AssistBannerIssue(
            message = "AccessibilityService DroidPilot belum aktif.",
            actionLabel = "Aktifkan",
            onAction = { PermissionChecker.openAccessibilitySettings(context) },
        )
        !permissions.overlayGranted -> AssistBannerIssue(
            message = "Izin Overlay (Display Over Other Apps) belum aktif.",
            actionLabel = "Aktifkan",
            onAction = { PermissionChecker.openOverlaySettings(context) },
        )
        localWarning != null -> AssistBannerIssue(message = localWarning)
        voiceError != null -> AssistBannerIssue(message = voiceError)
        else -> null
    }
}
