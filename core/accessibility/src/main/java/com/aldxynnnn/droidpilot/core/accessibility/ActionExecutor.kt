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
import android.view.accessibility.AccessibilityNodeInfo
import com.aldxynnnn.droidpilot.core.accessibility.executor.SmartClickResolver
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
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
) : UiActionExecutor {

    override suspend fun execute(action: AgentAction): Result<Unit> = runCatching {
        when (action.action) {
            AgentActionType.OPEN_APP -> executeOpenApp(action.text)
            AgentActionType.CLICK -> executeClick(action)
            AgentActionType.TYPE -> executeType(action.targetNodeId, action.text, action.tapX, action.tapY)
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
        val directIntent = pm.getLaunchIntentForPackage(query)
        val resolvedIntent = directIntent ?: findLauncherIntent(pm, query)

        if (resolvedIntent != null) {
            resolvedIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
            )
            service.startActivity(resolvedIntent)
            return
        }

        if (AppLaunchMatcher.isSettingsAlias(query)) {
            val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            service.startActivity(settingsIntent)
            return
        }

        error("Aplikasi '$query' tidak ditemukan.")
    }

    @Suppress("DEPRECATION")
    private fun findLauncherIntent(pm: PackageManager, query: String): Intent? {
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

        val launchableApps = activities.mapNotNull { resolveInfo ->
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

        val matched = AppLaunchMatcher.findBestMatch(launchableApps, query) ?: return null
        return pm.getLaunchIntentForPackage(matched.packageName)
            ?: Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(matched.packageName, matched.activityName)
            }
    }

    private suspend fun executeClick(action: AgentAction) {
        val nodeId = action.targetNodeId
        val target = nodeId?.let { targetLookup(it) }

        if (target != null) {
            val clickedByNode = withContext(Dispatchers.Main) {
                performActionOnTarget(target) { node ->
                    SmartClickResolver.performClickOnClickableOrAncestor(node)
                }
            }
            if (clickedByNode) return

            val fallbackPoint = SmartClickResolver.resolveGestureFallbackPoint(target)
                ?: error("Bounds target node id $nodeId tidak valid untuk tap gesture: ${target.bounds}")
            val gestured = dispatchTapGesture(fallbackPoint.first, fallbackPoint.second)
            check(gestured) { "Gagal mengeksekusi CLICK pada node id $nodeId (gesture fallback gagal)." }
            return
        }

        // Vision Set-of-Mark coordinate fallback (untuk WebView/Canvas tanpa node Accessibility)
        val tapX = action.tapX
        val tapY = action.tapY
        if (tapX != null && tapY != null && tapX >= 0 && tapY >= 0) {
            val gestured = dispatchTapGesture(tapX.toFloat(), tapY.toFloat())
            check(gestured) { "Gagal mengeksekusi CLICK koordinat Vision ($tapX, $tapY)." }
            return
        }

        if (nodeId == null) {
            error("CLICK membutuhkan targetNodeId atau koordinat Vision.")
        } else {
            error("Target node id $nodeId tidak ditemukan pada snapshot layar saat ini.")
        }
    }

    private suspend fun executeType(
        targetNodeId: Int?,
        text: String?,
        tapX: Int? = null,
        tapY: Int? = null,
    ) {
        val inputText = text ?: error("TYPE membutuhkan field text.")
        val target = targetNodeId?.let { targetLookup(it) }

        if (target == null && tapX != null && tapY != null && tapX >= 0 && tapY >= 0) {
            // Fokuskan elemen WebView/Canvas melalui tap koordinat Vision, lalu cari node terfokus.
            val tapped = dispatchTapGesture(tapX.toFloat(), tapY.toFloat())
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
        }

        val nodeId = targetNodeId ?: error("TYPE membutuhkan targetNodeId.")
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
        val centerX = width * 0.5f
        val startY = if (forward) height * 0.75f else height * 0.25f
        val endY = if (forward) height * 0.25f else height * 0.75f
        val gestured = dispatchSwipeGesture(centerX, startY, centerX, endY, SWIPE_DURATION_MS)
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
        val metrics = service.resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(1080)
        val height = metrics.heightPixels.coerceAtLeast(1920)
        return width to height
    }

    private companion object {
        const val WAIT_DURATION_MS = 1_500L
        const val TAP_DURATION_MS = 60L
        const val SWIPE_DURATION_MS = 350L
        const val GESTURE_TIMEOUT_MS = 3_000L
        const val MAX_ANCESTOR_WALK = 6
    }
}
