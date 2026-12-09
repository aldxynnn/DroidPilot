package com.aldxynnnn.droidpilot.core.accessibility.vision

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Kontrak tangkapan layar multimodal Set-of-Mark untuk [AgentOrchestrator] dan [SkillReplayEngine].
 */
interface VisionScreenCapturer {
    suspend fun captureAnnotatedScreen(
        screen: CompressedScreen,
        reason: String = "",
    ): VisionCapturePayload?
}

/**
 * Implementasi tangkapan layar berbasis `AccessibilityService.takeScreenshot(...)` (API 30+ / Android 11+)
 * dengan fallback aman (`null`) untuk API < 30, layar `FLAG_SECURE`, atau rate-limit sistem.
 */
class ScreenVisionCapture(
    private val serviceProvider: () -> AccessibilityService?,
    private val imageFormat: VisionImageFormat = VisionImageFormat.JPEG,
    private val compressionQuality: Int = SetOfMarkAnnotator.DEFAULT_COMPRESSION_QUALITY,
    private val maxImageDimension: Int = SetOfMarkAnnotator.DEFAULT_MAX_IMAGE_DIMENSION,
    private val captureTimeoutMs: Long = DEFAULT_CAPTURE_TIMEOUT_MS,
) : VisionScreenCapturer {

    private val callbackExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "droidpilot-vision-capture").apply { isDaemon = true }
    }

    override suspend fun captureAnnotatedScreen(
        screen: CompressedScreen,
        reason: String,
    ): VisionCapturePayload? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            // Fallback aman untuk Android 10 (API 29): tidak crash, lanjutkan perencanaan teks.
            return null
        }

        val service = serviceProvider() ?: return null
        val rawSoftwareBitmap = captureSoftwareBitmapApi30(service) ?: return null

        return withContext(Dispatchers.Default) {
            var annotated: Bitmap? = null
            try {
                val metrics = service.resources.displayMetrics
                val screenW = metrics.widthPixels.coerceAtLeast(rawSoftwareBitmap.width)
                val screenH = metrics.heightPixels.coerceAtLeast(rawSoftwareBitmap.height)

                val marks = SetOfMarkAnnotator.computeMarks(
                    screen = screen,
                    screenWidth = screenW,
                    screenHeight = screenH,
                )

                annotated = SetOfMarkAnnotator.annotateBitmap(
                    source = rawSoftwareBitmap,
                    marks = marks,
                    sourceScreenWidth = screenW,
                    sourceScreenHeight = screenH,
                    maxDimension = maxImageDimension,
                )

                val (base64, mimeType) = SetOfMarkAnnotator.compressToBase64(
                    bitmap = annotated,
                    format = imageFormat,
                    quality = compressionQuality,
                )

                VisionCapturePayload(
                    imageBase64 = base64,
                    mimeType = mimeType,
                    width = screenW,
                    height = screenH,
                    marks = marks,
                    reason = reason,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            } finally {
                if (annotated != null && annotated !== rawSoftwareBitmap && !annotated.isRecycled) {
                    annotated.recycle()
                }
                if (!rawSoftwareBitmap.isRecycled) {
                    rawSoftwareBitmap.recycle()
                }
            }
        }
    }

    private suspend fun captureSoftwareBitmapApi30(service: AccessibilityService): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return withTimeoutOrNull(captureTimeoutMs) {
            suspendCancellableCoroutine { continuation ->
                try {
                    service.takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        callbackExecutor,
                        object : AccessibilityService.TakeScreenshotCallback {
                            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                                var hardwareBitmap: Bitmap? = null
                                val softwareCopy = try {
                                    val buffer = screenshot.hardwareBuffer
                                    try {
                                        hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                        hardwareBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                    } finally {
                                        buffer.close()
                                    }
                                } catch (_: Throwable) {
                                    null
                                } finally {
                                    if (hardwareBitmap != null && !hardwareBitmap.isRecycled) {
                                        hardwareBitmap.recycle()
                                    }
                                }
                                if (continuation.isActive) {
                                    continuation.resume(softwareCopy)
                                } else {
                                    softwareCopy?.recycle()
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                if (continuation.isActive) {
                                    continuation.resume(null)
                                }
                            }
                        },
                    )
                } catch (_: Throwable) {
                    if (continuation.isActive) {
                        continuation.resume(null)
                    }
                }
            }
        }
    }

    companion object {
        const val DEFAULT_CAPTURE_TIMEOUT_MS = 3_000L
    }
}
