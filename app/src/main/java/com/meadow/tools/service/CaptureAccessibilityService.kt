package com.meadow.tools.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.meadow.tools.MainActivity
import com.meadow.tools.core.Logs
import com.meadow.tools.runtime.EngineRuntime
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * @param windowScoped true when the bitmap is an app-window screenshot laid out in screen
 * coordinates (overlay windows are absent, so overlay masking must be skipped).
 */
data class CaptureResult(
    val bitmap: Bitmap?,
    val error: String?,
    val windowScoped: Boolean = false
)

class CaptureAccessibilityService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        EngineRuntime.setAccessibilityConnected(true)
        com.meadow.tools.core.Logs.i("A11y", "service connected")
        try {
            val homePkgs = packageManager.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME),
                0
            ).map { it.activityInfo.packageName }.toSet()
            ForegroundTracker.setHomePackages(homePkgs)
        } catch (_: Exception) {
        }
        try {
            serviceInfo = serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.DEFAULT or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            }
        } catch (_: Exception) {
        }
        // 若无障碍是在本应用已经位于前台时被系统(重新)绑定，不会再补发窗口事件；
        // 主动探测一次当前活动窗口，避免把工作台/设置页当作题目 OCR。
        main.postDelayed({
            try {
                if (foregroundApplicationPackage() == packageName &&
                    ForegroundTracker.currentSelfActivity()?.contains("DebugQuestionActivity") != true
                ) {
                    ForegroundTracker.recordSelfActivity(MainActivity::class.java.name)
                }
            } catch (_: Exception) {
            }
        }, 500L)
    }

    override fun onDestroy() {
        EngineRuntime.setAccessibilityConnected(false)
        com.meadow.tools.core.Logs.i("A11y", "service destroyed")
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) {
            // 只记录 Activity 类名；本应用悬浮窗/Toast 的 window-state 事件类名不是 Activity，
            // 若覆盖 selfActivity 会把“工作台=自己的 UI”误判成外部页面。
            val cls = e.className?.toString().orEmpty()
            if (cls.contains("Activity")) ForegroundTracker.recordSelfActivity(cls)
        } else {
            ForegroundTracker.record(pkg)
        }
    }

    override fun onInterrupt() {}

    suspend fun capture(): CaptureResult = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT < 30) {
            if (cont.isActive) cont.resume(CaptureResult(null, "需要 Android 11+"))
            return@suspendCancellableCoroutine
        }
        main.post {
            var finished = false
            val watchdog = Runnable {
                if (!finished) {
                    finished = true
                    if (cont.isActive) cont.resume(CaptureResult(null, "timeout: no screenshot callback"))
                }
            }
            fun finish(result: CaptureResult) {
                if (finished) return
                finished = true
                main.removeCallbacks(watchdog)
                if (cont.isActive) cont.resume(result)
            }
            fun captureDisplay() {
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        { r -> Thread(r).start() },
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                val bmp = toSoftwareBitmap(screenshot)
                                finish(CaptureResult(bmp, if (bmp == null) "wrap failed" else null))
                            }

                            override fun onFailure(errorCode: Int) {
                                finish(CaptureResult(null, "screenshot failed code=$errorCode"))
                            }
                        }
                    )
                } catch (e: Exception) {
                    finish(CaptureResult(null, e.message ?: "exception"))
                }
            }
            try {
                main.postDelayed(watchdog, 5000)
                val window = if (Build.VERSION.SDK_INT >= 34) targetAppWindow() else null
                if (window != null) {
                    // API 34+: capture only the app window. This excludes our overlay windows,
                    // so the OCR source is complete even when an answer card covers the text.
                    val windowBounds = Rect().also { window.getBoundsInScreen(it) }
                    takeScreenshotOfWindow(
                        window.id,
                        { r -> Thread(r).start() },
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                val bmp = toWindowScopedBitmap(screenshot, windowBounds)
                                if (bmp != null) {
                                    finish(CaptureResult(bmp, null, windowScoped = true))
                                } else {
                                    main.post { captureDisplay() }
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                main.post { captureDisplay() }
                            }
                        }
                    )
                } else {
                    captureDisplay()
                }
            } catch (e: Exception) {
                captureDisplay()
            }
        }
    }

    /**
     * One-shot FULL-DISPLAY screenshot (screen coordinates), ignoring app-window cropping.
     * Same pipeline as the captureDisplay() branch of [capture]: takeScreenshot(DEFAULT_DISPLAY)
     * + toSoftwareBitmap + 5s watchdog, all posted through the main handler.
     */
    suspend fun captureFullDisplay(): CaptureResult = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT < 30) {
            if (cont.isActive) cont.resume(CaptureResult(null, "需要 Android 11+"))
            return@suspendCancellableCoroutine
        }
        main.post {
            var finished = false
            val watchdog = Runnable {
                if (!finished) {
                    finished = true
                    if (cont.isActive) cont.resume(CaptureResult(null, "timeout: no screenshot callback"))
                }
            }
            fun finish(result: CaptureResult) {
                if (finished) return
                finished = true
                main.removeCallbacks(watchdog)
                if (cont.isActive) cont.resume(result)
            }
            try {
                main.postDelayed(watchdog, 5000)
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    { r -> Thread(r).start() },
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val bmp = toSoftwareBitmap(screenshot)
                            finish(CaptureResult(bmp, if (bmp == null) "wrap failed" else null))
                        }

                        override fun onFailure(errorCode: Int) {
                            finish(CaptureResult(null, "screenshot failed code=$errorCode"))
                        }
                    }
                )
            } catch (e: Exception) {
                finish(CaptureResult(null, e.message ?: "exception"))
            }
        }
    }

    private fun targetAppWindow(): AccessibilityWindowInfo? {
        return try {
            val appWindows = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            appWindows.firstOrNull { it.isActive }
                ?: appWindows.firstOrNull { it.isFocused }
                ?: appWindows.firstOrNull()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 当前前台“应用窗口”的包名（只看 TYPE_APPLICATION，忽略 Toast/输入法/我们的悬浮窗）。
     * 自检用它比 rootInActiveWindow 可靠：Toast 弹出时 rootInActiveWindow 可能变成系统窗口。
     */
    fun foregroundApplicationPackage(): String? {
        return try {
            val window = targetAppWindow() ?: return null
            window.root?.packageName?.toString()
        } catch (_: Exception) {
            null
        }
    }

    /** Rebuilds a full-screen bitmap in screen coordinates from the app-window capture. */
    private fun toWindowScopedBitmap(screenshot: ScreenshotResult, windowBounds: Rect): Bitmap? {
        var software: Bitmap? = null
        return try {
            val soft = toSoftwareBitmap(screenshot) ?: return null
            software = soft
            val wm = getSystemService(WindowManager::class.java)
            val display = wm.maximumWindowMetrics.bounds
            if (soft.width == display.width() && soft.height == display.height()) {
                software = null
                soft
            } else if (windowBounds.width() > 0 && windowBounds.height() > 0 &&
                soft.width == windowBounds.width() && soft.height == windowBounds.height()
            ) {
                val full = Bitmap.createBitmap(display.width(), display.height(), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(full)
                canvas.drawColor(Color.BLACK)
                canvas.drawBitmap(soft, windowBounds.left.toFloat(), windowBounds.top.toFloat(), null)
                soft.recycle()
                software = null
                full
            } else {
                Logs.w("Capture", "window bitmap ${soft.width}x${soft.height} != window ${windowBounds.width()}x${windowBounds.height()}; falling back")
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                software?.recycle()
            } catch (_: Exception) {
            }
        }
    }

    /** Sends a tap through accessibility gestures. */
    fun tap(x: Float, y: Float, onComplete: (Boolean) -> Unit = {}) {
        if (Build.VERSION.SDK_INT < 24) {
            onComplete(false)
            return
        }
        main.post {
            try {
                val path = Path().apply { moveTo(x, y) }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0L, 70L))
                    .build()
                val ok = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        onComplete(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        onComplete(false)
                    }
                }, null)
                if (!ok) onComplete(false)
            } catch (_: Exception) {
                onComplete(false)
            }
        }
    }

    fun clickNodeOrAncestor(node: AccessibilityNodeInfo?): Boolean {
        var current = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            current = current.parent
            depth++
        }
        return false
    }

    fun root(): AccessibilityNodeInfo? = try {
        rootInActiveWindow
    } catch (_: Exception) {
        null
    }

    companion object {
        @Volatile var instance: CaptureAccessibilityService? = null
            private set
    }

    private fun toSoftwareBitmap(screenshot: ScreenshotResult): Bitmap? {
        var hw: Bitmap? = null
        return try {
            hw = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
            hw?.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: Exception) {
            null
        } finally {
            try {
                hw?.recycle()
            } catch (_: Exception) {
            }
            try {
                screenshot.hardwareBuffer.close()
            } catch (_: Exception) {
            }
        }
    }
}

object ScreenChecks {
    fun likelySecure(bmp: Bitmap): Boolean {
        val step = maxOf(1, bmp.width / 24)
        var sum = 0L
        var n = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                sum += (r + g + b) / 3
                n++
                x += step
            }
            y += step
        }
        if (n == 0) return true
        return sum.toDouble() / n < 14.0
    }
}
