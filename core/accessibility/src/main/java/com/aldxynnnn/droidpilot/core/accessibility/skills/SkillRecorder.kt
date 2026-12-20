package com.aldxynnnn.droidpilot.core.accessibility.skills

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import com.aldxynnnn.droidpilot.core.accessibility.UiTreeCompressor
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.SkillParameterUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.hypot

/**
 * Representasi satu langkah yang baru saja direkam oleh [SkillRecorder] sebelum disimpan ke Room DB.
 */
data class RecordedSkillStep(
    val orderIndex: Int,
    val actionType: AgentActionType,
    val selector: SemanticSelector,
    val rawInputText: String? = null,
    val inputText: String? = null,
    val parameterKey: String? = null,
    val isParameterized: Boolean = false,
    val isSensitive: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    fun summaryLabel(): String = when (actionType) {
        AgentActionType.OPEN_APP -> "Buka ${inputText.orEmpty()}"
        AgentActionType.CLICK -> "Ketuk '${selector.humanLabel()}'"
        AgentActionType.TYPE -> {
            val displayVal = if (isParameterized && !parameterKey.isNullOrBlank()) {
                SkillParameterUtils.formatPlaceholder(parameterKey)
            } else {
                inputText.orEmpty()
            }
            "Ketik '$displayVal' di ${selector.humanLabel()}"
        }
        AgentActionType.SCROLL_DOWN -> "Scroll Bawah"
        AgentActionType.SCROLL_UP -> "Scroll Atas"
        else -> actionType.name
    }
}

/**
 * Representasi event interaksi mentah bebas-Android untuk perekaman & unit test JVM.
 */
data class RecordedInteractionEvent(
    val eventType: Int,
    val packageName: String,
    val resourceId: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val className: String? = null,
    val bounds: List<Int> = emptyList(),
    val screenWidth: Int = SemanticMatcher.DEFAULT_SCREEN_WIDTH,
    val screenHeight: Int = SemanticMatcher.DEFAULT_SCREEN_HEIGHT,
    val typedText: String? = null,
    val scrollDeltaY: Int = 1,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * State live dari [SkillRecorder] untuk ditampilkan pada Floating Dynamic Pill HUD & layar Skills.
 */
data class SkillRecordingState(
    val isRecording: Boolean = false,
    val targetPackage: String = "",
    val steps: List<RecordedSkillStep> = emptyList(),
    val lastEventSummary: String = "",
    val startedAtMs: Long = 0L,
)

/**
 * Draf rekaman yang baru dihentikan dari Dynamic Pill HUD dan siap ditinjau/disimpan pengguna di UI Skills.
 */
data class PendingRecordedSkill(
    val suggestedName: String,
    val suggestedDescription: String,
    val targetPackage: String,
    val steps: List<RecordedSkillStep>,
    val recordedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Perekam Teach-by-Showing Semantic Skill.
 *
 * Merekam event `TYPE_VIEW_CLICKED`, `TYPE_VIEW_TEXT_CHANGED`, dan `TYPE_VIEW_SCROLLED`
 * dari [com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService] saat mode rekam aktif:
 * - Mengabaikan interaksi pada aplikasi DroidPilot sendiri (Dynamic Pill HUD).
 * - Menggabungkan (coalesce) pengetikan karakter beruntun pada field yang sama menjadi satu langkah `TYPE`.
 * - Men-throttle event scroll bertubi-tubi agar satu gestur scroll menghasilkan satu langkah bersih.
 * - Secara otomatis mendeteksi kandidat **Auto-Parameterization** (`{{query}}`, `{{penerima}}`, `{{pesan}}`) pada langkah `TYPE`.
 */
class SkillRecorder(
    private val hostPackageName: String = DEFAULT_HOST_PACKAGE,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val scrollThrottleMs: Long = DEFAULT_SCROLL_THROTTLE_MS,
) {
    private val lock = Any()

    private val _state = MutableStateFlow(SkillRecordingState())
    val state: StateFlow<SkillRecordingState> = _state.asStateFlow()

    private val _pendingRecordedSkill = MutableStateFlow<PendingRecordedSkill?>(null)
    val pendingRecordedSkill: StateFlow<PendingRecordedSkill?> = _pendingRecordedSkill.asStateFlow()

    private val recordedSteps = mutableListOf<RecordedSkillStep>()
    private val usedParameterKeys = mutableSetOf<String>()
    private var lastScrollTimestampMs: Long = 0L
    private var lastScrollDirection: AgentActionType? = null

    fun startRecording() {
        synchronized(lock) {
            recordedSteps.clear()
            usedParameterKeys.clear()
            lastScrollTimestampMs = 0L
            lastScrollDirection = null
            _pendingRecordedSkill.value = null
            _state.value = SkillRecordingState(
                isRecording = true,
                targetPackage = "",
                steps = emptyList(),
                lastEventSummary = "Silakan demonstrasikan langkah di aplikasi target...",
                startedAtMs = clock(),
            )
        }
    }

    /**
     * Menghentikan perekaman dan menyusun draf [PendingRecordedSkill] (otomatis menambahkan langkah
     * `OPEN_APP` di awal jika target package terekam dan belum ada langkah peluncuran).
     */
    fun stopRecordingAndPrepareDraft(): PendingRecordedSkill? {
        synchronized(lock) {
            if (!_state.value.isRecording) return _pendingRecordedSkill.value

            val targetPkg = _state.value.targetPackage.trim()
            val finalizedSteps = buildList {
                if (targetPkg.isNotEmpty() && recordedSteps.firstOrNull()?.actionType != AgentActionType.OPEN_APP) {
                    add(
                        RecordedSkillStep(
                            orderIndex = 0,
                            actionType = AgentActionType.OPEN_APP,
                            selector = SemanticSelector(packageName = targetPkg),
                            inputText = targetPkg,
                            timestampMs = _state.value.startedAtMs,
                        ),
                    )
                }
                recordedSteps.forEach { step ->
                    add(step.copy(orderIndex = size))
                }
            }

            _state.value = SkillRecordingState(isRecording = false)
            if (finalizedSteps.isEmpty()) {
                _pendingRecordedSkill.value = null
                return null
            }

            val friendlyApp = targetPkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                .ifBlank { "Aplikasi" }
            val paramSuffix = finalizedSteps
                .mapNotNull { if (it.isParameterized) it.parameterKey else null }
                .distinct()
                .takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { SkillParameterUtils.formatPlaceholder(it) }
                ?.let { " ($it)" }
                .orEmpty()

            val draft = PendingRecordedSkill(
                suggestedName = "Skill $friendlyApp$paramSuffix",
                suggestedDescription = "Direkam lewat Teach-by-Showing (${finalizedSteps.size} langkah, 0-token replay).",
                targetPackage = targetPkg,
                steps = finalizedSteps,
                recordedAtMs = clock(),
            )
            _pendingRecordedSkill.value = draft
            return draft
        }
    }

    fun cancelRecording() {
        synchronized(lock) {
            recordedSteps.clear()
            usedParameterKeys.clear()
            _state.value = SkillRecordingState(isRecording = false)
            _pendingRecordedSkill.value = null
        }
    }

    fun clearPendingDraft() {
        _pendingRecordedSkill.value = null
    }

    /**
     * Dipanggil langsung oleh [com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService].
     */
    fun onAccessibilityEvent(
        event: AccessibilityEvent,
        screenWidth: Int,
        screenHeight: Int,
    ) {
        if (!_state.value.isRecording) return

        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            type != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            type != AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            return
        }

        val packageName = event.packageName?.toString()?.trim().orEmpty()
        if (packageName.isEmpty() || packageName.equals(hostPackageName, ignoreCase = true)) {
            return
        }
        if (isSystemOrLauncherPackage(packageName)) return

        val source = event.source
        try {
            val rect = Rect()
            val bounds = if (source != null) {
                source.getBoundsInScreen(rect)
                if (rect.right > rect.left && rect.bottom > rect.top) {
                    listOf(rect.left, rect.top, rect.right, rect.bottom)
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }

            val eventText = event.text
                ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
                ?.joinToString(" ")
                ?.takeIf { it.isNotEmpty() }
            val nodeText = source?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val nodeDesc = source?.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: event.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val resourceId = source?.viewIdResourceName?.trim()?.takeIf { it.isNotEmpty() }
            val className = source?.className?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: event.className?.toString()?.trim()?.takeIf { it.isNotEmpty() }

            val scrollDeltaY = if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                resolveScrollDeltaY(event)
            } else {
                0
            }

            val typedText = if (type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                nodeText ?: eventText
            } else {
                null
            }

            onInteractionEvent(
                RecordedInteractionEvent(
                    eventType = type,
                    packageName = packageName,
                    resourceId = resourceId,
                    text = if (type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                        // Untuk EditText, simpan hint/label jika ada daripada teks yang sedang diketik sebagai selector text
                        source?.hintText?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: nodeDesc
                    } else {
                        nodeText ?: eventText
                    },
                    contentDescription = nodeDesc,
                    className = className,
                    bounds = bounds,
                    screenWidth = screenWidth.coerceAtLeast(1),
                    screenHeight = screenHeight.coerceAtLeast(1),
                    typedText = typedText,
                    scrollDeltaY = scrollDeltaY,
                    timestampMs = clock(),
                ),
            )
        } finally {
            UiTreeCompressor.recycleSafely(source)
        }
    }

    /**
     * Pipeline inti perekaman event (bebas dependensi Android runtime sehingga mudah diuji di JVM).
     */
    fun onInteractionEvent(interaction: RecordedInteractionEvent) {
        synchronized(lock) {
            if (!_state.value.isRecording) return
            val pkg = interaction.packageName.trim()
            if (pkg.isEmpty() || pkg.equals(hostPackageName, ignoreCase = true)) return

            val boundsRatio = if (interaction.bounds.size == 4 &&
                interaction.bounds[2] > interaction.bounds[0] &&
                interaction.bounds[3] > interaction.bounds[1]
            ) {
                SemanticMatcher.computeBoundsRatio(
                    bounds = interaction.bounds,
                    screenWidth = interaction.screenWidth,
                    screenHeight = interaction.screenHeight,
                )
            } else {
                emptyList()
            }

            val selector = SemanticSelector(
                packageName = pkg,
                resourceId = interaction.resourceId?.trim()?.takeIf { it.isNotEmpty() },
                text = interaction.text?.trim()?.takeIf { it.isNotEmpty() },
                contentDescription = interaction.contentDescription?.trim()?.takeIf { it.isNotEmpty() },
                className = interaction.className?.trim()?.takeIf { it.isNotEmpty() },
                boundsRatio = boundsRatio,
            )

            val recordedStep: RecordedSkillStep? = when (interaction.eventType) {
                AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                    if (selector.isEmpty) return
                    val sensitive = isSensitiveLabel(selector.text, selector.contentDescription)
                    val step = RecordedSkillStep(
                        orderIndex = recordedSteps.size,
                        actionType = AgentActionType.CLICK,
                        selector = selector,
                        isSensitive = sensitive,
                        timestampMs = interaction.timestampMs,
                    )
                    recordedSteps += step
                    step
                }

                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                    val typed = interaction.typedText?.trim().orEmpty()
                    if (typed.isEmpty()) return

                    val lastStep = recordedSteps.lastOrNull()
                    if (lastStep != null &&
                        lastStep.actionType == AgentActionType.TYPE &&
                        isSameTargetField(lastStep.selector, selector)
                    ) {
                        val updated = lastStep.copy(
                            rawInputText = typed,
                            inputText = if (lastStep.isParameterized && !lastStep.parameterKey.isNullOrBlank()) {
                                SkillParameterUtils.formatPlaceholder(lastStep.parameterKey)
                            } else {
                                typed
                            },
                            timestampMs = interaction.timestampMs,
                        )
                        recordedSteps[recordedSteps.lastIndex] = updated
                        updated
                    } else {
                        val suggestedKey = SkillParameterUtils.suggestParameterKey(
                            selector = selector,
                            usedKeys = usedParameterKeys,
                        )
                        usedParameterKeys += suggestedKey
                        val placeholder = SkillParameterUtils.formatPlaceholder(suggestedKey)
                        val step = RecordedSkillStep(
                            orderIndex = recordedSteps.size,
                            actionType = AgentActionType.TYPE,
                            selector = selector,
                            rawInputText = typed,
                            inputText = placeholder,
                            parameterKey = suggestedKey,
                            isParameterized = true,
                            isSensitive = isSensitiveLabel(selector.text, selector.contentDescription),
                            timestampMs = interaction.timestampMs,
                        )
                        recordedSteps += step
                        step
                    }
                }

                AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                    val direction = if (interaction.scrollDeltaY < 0) {
                        AgentActionType.SCROLL_UP
                    } else {
                        AgentActionType.SCROLL_DOWN
                    }
                    val withinCooldown = (interaction.timestampMs - lastScrollTimestampMs) < scrollThrottleMs &&
                        lastScrollDirection == direction
                    if (withinCooldown) return

                    lastScrollTimestampMs = interaction.timestampMs
                    lastScrollDirection = direction
                    val step = RecordedSkillStep(
                        orderIndex = recordedSteps.size,
                        actionType = direction,
                        selector = selector,
                        timestampMs = interaction.timestampMs,
                    )
                    recordedSteps += step
                    step
                }

                else -> null
            }

            if (recordedStep != null) {
                val resolvedTargetPkg = _state.value.targetPackage.ifBlank { pkg }
                _state.update {
                    it.copy(
                        targetPackage = resolvedTargetPkg,
                        steps = recordedSteps.toList(),
                        lastEventSummary = recordedStep.summaryLabel(),
                    )
                }
            }
        }
    }

    private fun resolveScrollDeltaY(event: AccessibilityEvent): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val deltaY = event.scrollDeltaY
            if (deltaY != 0) return deltaY
        }
        return if (event.fromIndex >= 0 && event.toIndex >= 0) {
            if (event.toIndex >= event.fromIndex) 1 else -1
        } else {
            1
        }
    }

    private fun isSameTargetField(a: SemanticSelector, b: SemanticSelector): Boolean {
        if (!a.packageName.equals(b.packageName, ignoreCase = true)) return false
        if (!a.resourceId.isNullOrBlank() && a.resourceId.equals(b.resourceId, ignoreCase = true)) {
            return true
        }
        if (a.hasValidBoundsRatio && b.hasValidBoundsRatio) {
            val cxA = (a.boundsRatio[0] + a.boundsRatio[2]) / 2.0
            val cyA = (a.boundsRatio[1] + a.boundsRatio[3]) / 2.0
            val cxB = (b.boundsRatio[0] + b.boundsRatio[2]) / 2.0
            val cyB = (b.boundsRatio[1] + b.boundsRatio[3]) / 2.0
            if (hypot(cxA - cxB, cyA - cyB) <= 0.08) return true
        }
        return !a.className.isNullOrBlank() &&
            a.className.equals(b.className, ignoreCase = true) &&
            a.contentDescription.equals(b.contentDescription, ignoreCase = true)
    }

    private fun isSensitiveLabel(text: String?, desc: String?): Boolean {
        val combined = listOfNotNull(text, desc).joinToString(" ").lowercase()
        if (combined.isBlank()) return false
        return DefaultSafetyConfig.DEFAULT_SENSITIVE_KEYWORDS.any { kw ->
            combined.contains(kw.lowercase())
        }
    }

    companion object {
        const val DEFAULT_HOST_PACKAGE = "com.aldxynnnn.droidpilot"
        const val DEFAULT_SCROLL_THROTTLE_MS = 900L

        private val IGNORED_SYSTEM_AND_LAUNCHER_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher",
            "com.android.launcher3",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.oppo.launcher",
            "com.oneplus.launcher",
            "com.huawei.android.launcher",
            "com.nothing.launcher",
            "com.motorola.launcher3",
        )

        internal fun isSystemOrLauncherPackage(packageName: String): Boolean {
            val normalized = packageName.trim().lowercase()
            if (normalized in IGNORED_SYSTEM_AND_LAUNCHER_PACKAGES) return true
            return normalized.contains(".launcher")
        }
    }
}
