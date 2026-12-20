package com.aldxynnnn.droidpilot.core.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import com.aldxynnnn.droidpilot.core.accessibility.executor.SmartClickResolver
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Mengeksekusi [AgentAction] pada perangkat melalui [AccessibilityService] API
 * (aksi node, aksi global, PackageManager launch, dan gestur sentuhan fallback).
 */
class ActionExecutor(
    private val service: AccessibilityService,
    private val targetLookup: (Int) -> NodeTarget?,
    private val isPackageBlocked: (String) -> Boolean = { pkg -> isDefaultBlockedPackage(pkg) },
) : UiActionExecutor {

    override suspend fun execute(action: AgentAction): Result<Unit> = runCatchingCancellable {
        when (action.action) {
            AgentActionType.OPEN_APP -> executeOpenApp(action.text)
            AgentActionType.CLICK -> executeClick(action)
            AgentActionType.TYPE -> executeType(action)
            AgentActionType.SCROLL_DOWN -> executeScroll(action.targetNodeId, forward = true)
            AgentActionType.SCROLL_UP -> executeScroll(action.targetNodeId, forward = false)
            AgentActionType.BACK -> {
                val ok = withContext(Dispatchers.Main) {
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                }
                check(ok) { "Gagal menjalankan GLOBAL_ACTION_BACK." }
            }
            AgentActionType.HOME -> {
                val ok = withContext(Dispatchers.Main) {
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                }
                check(ok) { "Gagal menjalankan GLOBAL_ACTION_HOME." }
            }
            AgentActionType.WAIT -> {
                delay(WAIT_DURATION_MS)
            }
            AgentActionType.ASK_CONFIRMATION,
            AgentActionType.DONE,
            AgentActionType.FAIL,
            -> Unit
        }
    }

    private fun executeOpenApp(appQuery: String?) {
        val query = appQuery?.trim().orEmpty()
        require(query.isNotEmpty()) { "OPEN_APP membutuhkan nama aplikasi atau package name pada field text." }

        val pm = service.packageManager
        var cachedDirectIntent: Intent? = null

        val resolution = AppLaunchMatcher.resolveLaunchTarget(
            rawQuery = query,
            directPackageResolver = { candidate ->
                val intent = pm.getLaunchIntentForPackage(candidate)
                cachedDirectIntent = intent
                intent?.component?.packageName ?: intent?.`package` ?: intent?.let { candidate }
            },
            launchableAppsProvider = { queryLaunchableApps(pm) },
            isPackageBlocked = isPackageBlocked,
            settingsPackageResolver = {
                Intent(Settings.ACTION_SETTINGS).resolveActivity(pm)?.packageName
                    ?: DEFAULT_SETTINGS_PACKAGE
            },
        )

        when (resolution) {
            is OpenAppResolution.Blocked -> {
                throw BlockedPackageLaunchException(
                    packageName = resolution.packageName,
                    message = resolution.reason,
                )
            }

            is OpenAppResolution.LaunchPackage -> {
                val launchIntent = cachedDirectIntent
                    ?.takeIf {
                        (it.component?.packageName ?: it.`package`)
                            .equals(resolution.packageName, ignoreCase = true)
                    }
                    ?: pm.getLaunchIntentForPackage(resolution.packageName)
                    ?: resolution.activityName?.let { activityName ->
                        Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_LAUNCHER)
                            component = ComponentName(resolution.packageName, activityName)
                        }
                    }
                    ?: error("Gagal membangun Intent peluncuran untuk '${resolution.packageName}'.")

                validateIntentTargetNotBlocked(launchIntent, resolution.packageName, query)
                launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                )
                service.startActivity(launchIntent)
            }

            is OpenAppResolution.LaunchSettings -> {
                val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK,
                    )
                }
                val resolvedPkg = settingsIntent.resolveActivity(pm)?.packageName ?: resolution.packageName
                validateIntentTargetNotBlocked(settingsIntent, resolvedPkg, query)
                service.startActivity(settingsIntent)
            }

            OpenAppResolution.NotFound -> {
                error("Aplikasi '$query' tidak ditemukan.")
            }
        }
    }

    private fun validateIntentTargetNotBlocked(
        intent: Intent,
        fallbackPackageName: String,
        originalQuery: String,
    ) {
        val candidatePackages = listOfNotNull(
            intent.component?.packageName,
            intent.`package`,
            fallbackPackageName,
        ).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        for (pkg in candidatePackages) {
            if (isPackageBlocked(pkg)) {
                throw BlockedPackageLaunchException(
                    packageName = pkg,
                    message = "Aplikasi '$originalQuery' ($pkg) berada di App Blocklist SafetyGuard dan dilarang diluncurkan.",
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryLaunchableApps(pm: PackageManager): List<LaunchableApp> {
        val launcherQuery = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                launcherQuery,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
            )
        } else {
            pm.queryIntentActivities(launcherQuery, 0)
        }

        return activities.mapNotNull { resolveInfo ->
            val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
            val activityLabel = resolveInfo.loadLabel(pm)?.toString().orEmpty()
            val appLabel = activityInfo.applicationInfo?.let { appInfo ->
                pm.getApplicationLabel(appInfo)?.toString()
            }.orEmpty().ifBlank { activityLabel }
            LaunchableApp(
                packageName = activityInfo.packageName,
                activityName = activityInfo.name,
                activityLabel = activityLabel,
                appLabel = appLabel,
            )
        }
    }

    private suspend fun executeClick(action: AgentAction) {
        val nodeId = action.targetNodeId
        val target = if (action.isSyntheticMark) null else nodeId?.let { targetLookup(it) }

        when (resolveClickDispatchStrategy(action, hasResolvedNode = target != null)) {
            ClickDispatchStrategy.VISION_COORDINATES -> {
                val tapX = action.tapX!!
                val tapY = action.tapY!!
                val gestured = dispatchTapGesture(tapX.toFloat(), tapY.toFloat())
                check(gestured) { "Gagal mengeksekusi CLICK koordinat Vision ($tapX, $tapY)." }
                return
            }

            ClickDispatchStrategy.ACCESSIBILITY_NODE -> {
                val resolvedTarget = target!!
                val clickedByNode = withContext(Dispatchers.Main) {
                    performActionOnTarget(resolvedTarget) { node ->
                        SmartClickResolver.performClickOnClickableOrAncestor(node)
                    }
                }
                if (clickedByNode) return

                val fallbackPoint = SmartClickResolver.resolveGestureFallbackPoint(resolvedTarget)
                    ?: error("Bounds target node id $nodeId tidak valid untuk tap gesture: ${resolvedTarget.bounds}")
                val gestured = dispatchTapGesture(fallbackPoint.first, fallbackPoint.second)
                check(gestured) { "Gagal mengeksekusi CLICK pada node id $nodeId (gesture fallback gagal)." }
                return
            }

            ClickDispatchStrategy.MISSING_TARGET -> {
                if (nodeId == null) {
                    error("CLICK membutuhkan targetNodeId atau koordinat Vision.")
                } else {
                    error("Target node id $nodeId tidak ditemukan pada snapshot layar saat ini.")
                }
            }
        }
    }

    private suspend fun executeType(action: AgentAction) {
        val targetNodeId = action.targetNodeId
        val inputText = action.text ?: error("TYPE membutuhkan field text.")
        val tapX = action.tapX
        val tapY = action.tapY
        val target = if (action.isSyntheticMark) null else targetNodeId?.let { targetLookup(it) }

        if ((shouldPrioritizeVisionTap(action) || target == null) && hasValidTapCoordinates(tapX, tapY)) {
            // Fokuskan elemen WebView/Canvas melalui tap koordinat Vision, lalu cari node terfokus.
            val tapped = dispatchTapGesture(tapX!!.toFloat(), tapY!!.toFloat())
            if (tapped) {
                delay(220L)
                val typedFocused = withContext(Dispatchers.Main) {
                    val root = service.rootInActiveWindow ?: return@withContext false
                    var focused: AccessibilityNodeInfo? = null
                    try {
                        focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                        if (focused != null) {
                            val args = Bundle().apply {
                                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, inputText)
                            }
                            focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                        } else {
                            false
                        }
                    } finally {
                        if (focused != null && focused !== root) UiTreeCompressor.recycleSafely(focused)
                        UiTreeCompressor.recycleSafely(root)
                    }
                }
                if (typedFocused) return
            }
            if (action.isSyntheticMark || targetNodeId == null) {
                error("Gagal mengetik teks pada koordinat Vision ($tapX, $tapY).")
            }
        }

        val nodeId = targetNodeId ?: error("TYPE membutuhkan targetNodeId atau koordinat Vision.")
        val resolvedTarget = target
            ?: error("Target node id $nodeId tidak ditemukan pada snapshot layar saat ini.")

        val typed = withContext(Dispatchers.Main) {
            performActionOnTarget(resolvedTarget) { node ->
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, inputText)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        }
        if (typed) return

        // Jika fokus awal belum aktif, tap tengah bounds terlebih dahulu lalu coba ACTION_SET_TEXT ulang.
        if (resolvedTarget.centerX > 0 && resolvedTarget.centerY > 0) {
            dispatchTapGesture(resolvedTarget.centerX.toFloat(), resolvedTarget.centerY.toFloat())
            delay(200L)
            val retried = withContext(Dispatchers.Main) {
                performActionOnTarget(resolvedTarget) { node ->
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, inputText)
                    }
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                }
            }
            if (retried) return
        }

        error("Gagal mengetik teks pada node id $nodeId.")
    }

    private suspend fun executeScroll(targetNodeId: Int?, forward: Boolean) {
        if (targetNodeId != null) {
            val target = targetLookup(targetNodeId)
            if (target != null) {
                val scrolledByNode = withContext(Dispatchers.Main) {
                    performActionOnTarget(target) { node ->
                        performScrollOrScrollableAncestor(node, forward)
                    }
                }
                if (scrolledByNode) return
            }
        }

        val (width, height) = readScreenDimensions()
        val swipe = computeSwipeCoordinates(width, height, forward)
        val gestured = dispatchSwipeGesture(
            startX = swipe.startX,
            startY = swipe.startY,
            endX = swipe.endX,
            endY = swipe.endY,
            durationMs = SWIPE_DURATION_MS,
        )
        check(gestured) {
            "Gagal menjalankan ${if (forward) "SCROLL_DOWN" else "SCROLL_UP"}."
        }
    }

    private fun performActionOnTarget(
        target: NodeTarget,
        block: (AccessibilityNodeInfo) -> Boolean,
    ): Boolean {
        val root = service.rootInActiveWindow ?: return false
        var resolvedNode: AccessibilityNodeInfo? = null
        return try {
            resolvedNode = resolveLiveNode(root, target)
            resolvedNode != null && block(resolvedNode)
        } finally {
            if (resolvedNode != null && resolvedNode !== root) {
                UiTreeCompressor.recycleSafely(resolvedNode)
            }
            UiTreeCompressor.recycleSafely(root)
        }
    }

    private fun resolveLiveNode(
        root: AccessibilityNodeInfo,
        target: NodeTarget,
    ): AccessibilityNodeInfo? {
        followChildPath(root, target.childPath)?.let { candidate ->
            if (matchesTarget(candidate, target)) {
                return candidate
            }
            if (candidate !== root) {
                UiTreeCompressor.recycleSafely(candidate)
            }
        }

        val viewId = target.viewIdResourceName
        if (!viewId.isNullOrBlank()) {
            val byId = root.findAccessibilityNodeInfosByViewId(viewId)
            var matched: AccessibilityNodeInfo? = null
            for (item in byId) {
                if (matched == null && matchesBounds(item, target.bounds)) {
                    matched = item
                } else {
                    UiTreeCompressor.recycleSafely(item)
                }
            }
            if (matched != null) return matched
        }

        return findNodeByBoundsAndRole(root, target, depth = 0)
    }

    private fun followChildPath(
        root: AccessibilityNodeInfo,
        childPath: List<Int>,
    ): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo = root
        for (index in childPath) {
            if (index < 0 || index >= current.childCount) {
                if (current !== root) UiTreeCompressor.recycleSafely(current)
                return null
            }
            val next = current.getChild(index)
            if (current !== root) UiTreeCompressor.recycleSafely(current)
            if (next == null) return null
            current = next
        }
        return current
    }

    private fun findNodeByBoundsAndRole(
        node: AccessibilityNodeInfo,
        target: NodeTarget,
        depth: Int,
    ): AccessibilityNodeInfo? {
        if (matchesBounds(node, target.bounds)) {
            return node
        }
        if (depth >= UiTreeCompressor.MAX_DEPTH) return null

        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeByBoundsAndRole(child, target, depth + 1)
            if (found != null) {
                if (found !== child) {
                    UiTreeCompressor.recycleSafely(child)
                }
                return found
            }
            UiTreeCompressor.recycleSafely(child)
        }
        return null
    }

    private fun matchesTarget(node: AccessibilityNodeInfo, target: NodeTarget): Boolean {
        if (!matchesBounds(node, target.bounds)) return false
        val nodeText = node.text?.toString()?.trim()
        val targetText = target.text?.trim()
        return targetText == null || nodeText == null || nodeText.startsWith(targetText.take(20))
    }

    private fun matchesBounds(node: AccessibilityNodeInfo, targetBounds: List<Int>): Boolean {
        if (targetBounds.size != 4) return false
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return rect.left == targetBounds[0] &&
            rect.top == targetBounds[1] &&
            rect.right == targetBounds[2] &&
            rect.bottom == targetBounds[3]
    }

    private fun performScrollOrScrollableAncestor(
        node: AccessibilityNodeInfo,
        forward: Boolean,
    ): Boolean {
        val actionId = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        if (node.isScrollable && node.performAction(actionId)) {
            return true
        }
        var current = node.parent
        var steps = 0
        while (current != null && steps < MAX_ANCESTOR_WALK) {
            val parent = current.parent
            val scrolled = current.isScrollable && current.performAction(actionId)
            UiTreeCompressor.recycleSafely(current)
            if (scrolled) {
                UiTreeCompressor.recycleSafely(parent)
                return true
            }
            current = parent
            steps++
        }
        UiTreeCompressor.recycleSafely(current)
        return false
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchSwipeGesture(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        return withTimeoutOrNull(GESTURE_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { continuation ->
                    val dispatched = service.dispatchGesture(
                        gesture,
                        object : AccessibilityService.GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription?) {
                                if (continuation.isActive) continuation.resume(true)
                            }

                            override fun onCancelled(gestureDescription: GestureDescription?) {
                                if (continuation.isActive) continuation.resume(false)
                            }
                        },
                        null,
                    )
                    if (!dispatched && continuation.isActive) {
                        continuation.resume(false)
                    }
                }
            }
        } ?: false
    }

    private fun readScreenDimensions(): Pair<Int, Int> {
        var width = 0
        var height = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = service.getSystemService(WindowManager::class.java)
            val bounds = wm?.currentWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                width = bounds.width()
                height = bounds.height()
            }
        }
        if (width <= 0 || height <= 0) {
            val metrics = service.resources.displayMetrics
            width = metrics.widthPixels
            height = metrics.heightPixels
        }
        return normalizeScreenDimensions(width, height)
    }

    internal enum class ClickDispatchStrategy {
        VISION_COORDINATES,
        ACCESSIBILITY_NODE,
        MISSING_TARGET,
    }

    internal data class SwipeCoordinates(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
    )

    companion object {
        private const val WAIT_DURATION_MS = 1_500L
        private const val TAP_DURATION_MS = 60L
        private const val SWIPE_DURATION_MS = 350L
        private const val GESTURE_TIMEOUT_MS = 3_000L
        private const val MAX_ANCESTOR_WALK = 6
        private const val DEFAULT_SETTINGS_PACKAGE = "com.android.settings"
        private const val FALLBACK_SCREEN_WIDTH = 720
        private const val FALLBACK_SCREEN_HEIGHT = 1280

        internal fun isDefaultBlockedPackage(packageName: String): Boolean {
            val normalized = packageName.trim().lowercase()
            return normalized.isNotEmpty() && normalized in DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES
        }

        internal inline fun <T> runCatchingCancellable(block: () -> T): Result<T> {
            return try {
                Result.success(block())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                Result.failure(throwable)
            }
        }

        internal fun hasValidTapCoordinates(tapX: Int?, tapY: Int?): Boolean {
            return tapX != null && tapY != null && tapX >= 0 && tapY >= 0
        }

        internal fun shouldPrioritizeVisionTap(action: AgentAction): Boolean {
            return (action.isSyntheticMark || action.targetNodeId == null) &&
                hasValidTapCoordinates(action.tapX, action.tapY)
        }

        internal fun resolveClickDispatchStrategy(
            action: AgentAction,
            hasResolvedNode: Boolean,
        ): ClickDispatchStrategy {
            if (shouldPrioritizeVisionTap(action)) {
                return ClickDispatchStrategy.VISION_COORDINATES
            }
            if (hasResolvedNode) {
                return ClickDispatchStrategy.ACCESSIBILITY_NODE
            }
            if (hasValidTapCoordinates(action.tapX, action.tapY)) {
                return ClickDispatchStrategy.VISION_COORDINATES
            }
            return ClickDispatchStrategy.MISSING_TARGET
        }

        internal fun normalizeScreenDimensions(rawWidth: Int, rawHeight: Int): Pair<Int, Int> {
            val width = if (rawWidth > 0) rawWidth else FALLBACK_SCREEN_WIDTH
            val height = if (rawHeight > 0) rawHeight else FALLBACK_SCREEN_HEIGHT
            return width to height
        }

        internal fun computeSwipeCoordinates(
            screenWidth: Int,
            screenHeight: Int,
            forward: Boolean,
        ): SwipeCoordinates {
            val (width, height) = normalizeScreenDimensions(screenWidth, screenHeight)
            val centerX = width * 0.5f
            val startY = if (forward) height * 0.75f else height * 0.25f
            val endY = if (forward) height * 0.25f else height * 0.75f
            return SwipeCoordinates(
                startX = centerX,
                startY = startY,
                endX = centerX,
                endY = endY,
            )
        }
    }
}
