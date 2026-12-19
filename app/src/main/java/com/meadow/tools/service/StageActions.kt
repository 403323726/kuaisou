package com.meadow.tools.service

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.provider.Settings
import android.widget.Toast
import com.meadow.tools.core.IntRect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Foreground/selection helpers shared by scan-region and auto-click calibration. */
object StageActions {
    /** Brings back the last non-own launchable foreground app; returns false when unknown. */
    fun bringBackPrevious(ctx: Context): Boolean = bringBackPreviousPackage(ctx) != null

    /**
     * Same as [bringBackPrevious] but returns the package actually launched. Calibration must
     * record the app that was really brought to the foreground (not merely the first MRU entry,
     * which can be a keyboard/search overlay with no launch intent).
     */
    fun bringBackPreviousPackage(ctx: Context): String? {
        val pm = ctx.packageManager
        for (pkg in ForegroundTracker.recentCandidates(ctx.packageName)) {
            try {
                val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(launch)
                return pkg
            } catch (_: Exception) {
            }
        }
        return null
    }

    /**
     * Starts KuaiSou-style scan-region selection over the previous app: the engine is
     * paused while selecting so the selector itself is never OCred. Flow: hide the
     * floating panel → pause engine → bring back the previous app → wait briefly →
     * one-shot FULL-DISPLAY screenshot (retry once) → four-point crop overlay
     * (RegionCropSelection) on top of that screenshot → restore the panel on exit.
     *
     * Failure of the screenshot (no accessibility service / bitmap null / overlay window
     * error) resets the flag and fires [onCanceled]; this still returns true because the
     * selection flow itself was launched. Signature kept compatible with the Compose
     * caller (non-suspend, fire-and-forget like the previous Handler.postDelayed flow).
     */
    fun startRegionSelection(
        ctx: Context,
        existing: IntRect?,
        onConfirmed: (Rect) -> Unit,
        onCanceled: () -> Unit = {}
    ): Boolean {
        if (!Settings.canDrawOverlays(ctx)) return false
        EngineService.suspendFloatingWindow()
        EngineService.setRegionSelecting(true)
        var finished = false
        fun finish(confirm: Boolean, rect: Rect? = null) {
            if (finished) return
            finished = true
            EngineService.setRegionSelecting(false)
            EngineService.resumeFloatingWindow()
            if (confirm && rect != null) onConfirmed(rect) else onCanceled()
        }
        val broughtBack = bringBackPrevious(ctx)
        CoroutineScope(Dispatchers.Main).launch {
            try {
                delay(if (broughtBack) 400L else 0L)
                var bitmap: android.graphics.Bitmap? = null
                repeat(2) { attempt ->
                    if (bitmap == null) {
                        // capture() 是 OCR 每轮都在用的稳定路径：API 34+ 抓目标 App 窗口
                        // 并重建全屏坐标位图；失败自动回退整屏截图。
                        bitmap = CaptureAccessibilityService.instance?.capture()?.bitmap
                        if (bitmap == null && attempt == 0) delay(200L)
                    }
                }
                val shot = bitmap
                if (shot == null) {
                    com.meadow.tools.core.Logs.w("Region", "screenshot unavailable (no a11y or capture failed)")
                    Toast.makeText(ctx, "截屏失败，请重试", Toast.LENGTH_SHORT).show()
                    finish(confirm = false)
                    return@launch
                }
                RegionCropSelection(
                    ctx.applicationContext,
                    background = shot,
                    existing = existing?.let { Rect(it.left, it.top, it.right, it.bottom) },
                    onConfirmed = { rect -> finish(confirm = true, rect = rect) },
                    onCanceled = { finish(confirm = false) }
                ).show()
            } catch (_: Exception) {
                finish(confirm = false)
            }
        }
        return true
    }
}
