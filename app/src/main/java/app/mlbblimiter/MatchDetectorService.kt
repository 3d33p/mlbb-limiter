package app.mlbblimiter

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent

/**
 * Match detection: takes a screenshot through the Accessibility API every
 * ~1.5 s, but only while the game is in the foreground, and hands it to [MatchDetector].
 *
 * This service is used ONLY for screenshots. It does not read or touch anything else.
 */
class MatchDetectorService : AccessibilityService() {

    companion object {
        private const val SCAN_MS = 1500L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val detector by lazy { MatchDetector(this) }

    // Crops and shrinks screenshots on the graphics chip. Switched off for good (until the service
    // restarts) if it ever fails on this phone; then the old full-copy path is used.
    private val gpu = GpuCropper()
    private var gpuOk = true
    private var gpuError = ""

    private val tick = object : Runnable {
        override fun run() {
            try {
                if (State.mlbbForeground && !detector.inQuietPeriod()) {
                    requestShot()
                } else {
                    detector.noteMiss()
                }
            } catch (e: Exception) {
                State.lastOcr = "error: ${e.message}"
                detector.busy = false
            }
            handler.postDelayed(this, SCAN_MS)
        }
    }

    override fun onServiceConnected() {
        State.captureRunning = true
        // Only screenshots are used, so ask for window events from the game alone instead of
        // from every app on the phone. Fewer wake-ups for this process.
        try {
            serviceInfo = serviceInfo.apply { packageNames = arrayOf(Prefs.targetPackage(this@MatchDetectorService)) }
        } catch (e: Exception) {
            // keep the defaults
        }
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, SCAN_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    private fun requestShot() {
        if (detector.busy) return
        detector.busy = true
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val buffer = result.hardwareBuffer
                try {
                    val hw = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                    if (hw == null) {
                        detector.busy = false
                        return
                    }
                    if (gpuOk) {
                        var why = "no image"
                        val small = try {
                            val r = detector.cropRect(hw.width, hw.height)
                            gpu.crop(hw, r, detector.scaledWidth(r), detector.scaledHeight(r))
                                ?.also { detector.analyzeCrop(it, r, hw.width, hw.height) }
                        } catch (e: Throwable) {
                            why = e.javaClass.simpleName + ": " + e.message
                            null
                        }
                        if (small != null) {
                            State.scanPath = "GPU"
                            hw.recycle()
                            return
                        }
                        // Didn't work on this phone: use the full copy from now on.
                        gpuOk = false
                        gpu.close()
                        gpuError = why
                    }
                    State.scanPath = if (gpuError.isEmpty()) "full copy" else "full copy, GPU failed: $gpuError"
                    // OCR needs a normal (software) bitmap.
                    val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                    hw.recycle()
                    if (soft == null) {
                        detector.busy = false
                        return
                    }
                    // The detector crops and shrinks its own copy, so the full frame can go now.
                    try {
                        detector.analyze(soft)
                    } finally {
                        soft.recycle()
                    }
                } catch (e: Throwable) {
                    // Never let an error here crash the process (a crash can switch the service off).
                    State.lastOcr = "error: ${e.message}"
                    detector.busy = false
                } finally {
                    buffer.close()
                }
            }

            override fun onFailure(errorCode: Int) {
                State.lastOcr = "screenshot failed (code $errorCode)"
                detector.busy = false
            }
        })
    }

    override fun onUnbind(intent: Intent?): Boolean {
        handler.removeCallbacks(tick)
        State.captureRunning = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        State.captureRunning = false
        detector.close()
        gpu.close()
        super.onDestroy()
    }
}
