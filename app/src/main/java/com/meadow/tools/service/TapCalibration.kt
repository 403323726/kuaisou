package com.meadow.tools.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** One-tap calibration for the next-question button. */
object TapCalibration {
    private fun currentAppPackage(ctx: Context, fallback: String?): String? {
        val self = ctx.packageName
        val rootPkg = runCatching {
            CaptureAccessibilityService.instance?.root()?.packageName?.toString()
        }.getOrNull()
        if (!rootPkg.isNullOrBlank() && rootPkg != self && rootPkg != "com.android.systemui") return rootPkg
        val recent = ForegroundTracker.recentCandidates(self).firstOrNull()
        if (!recent.isNullOrBlank()) return recent
        return fallback
    }

    fun start(
        ctx: Context,
        onPicked: (xRatio: Float, yRatio: Float, packageName: String) -> Unit,
        onCanceled: () -> Unit = {},
        onError: (String) -> Unit = {}
    ): Boolean {
        if (!Settings.canDrawOverlays(ctx)) {
            onError("请先开启悬浮层权限")
            return false
        }
        // 真正切回“最近一个可启动的前台 App”，并先用它作为回退包名；
        // 不再拿 MRU 队首盲信（队首可能是输入法/搜索等无启动入口的窗口包）。
        val launchedPkg = StageActions.bringBackPreviousPackage(ctx)
        val fallbackPkg = launchedPkg
            ?: ForegroundTracker.recentCandidates(ctx.packageName).firstOrNull()
        if (fallbackPkg == null) {
            onError("请先在目标 App 停留一次")
            return false
        }
        EngineService.setRegionSelecting(true)
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                // 回到目标 App 后重新确认当前前台包名，避免 MRU 被瞬态窗口污染。
                val resolvedPkg = currentAppPackage(ctx, fallbackPkg) ?: fallbackPkg
                val view = TapPickerView(
                    ctx.applicationContext,
                    onPicked = { x, y ->
                        // 点击时目标 App 仍在浮层下方（浮层不可聚焦），再取一次真实前台包名。
                        val pickedPkg = currentAppPackage(ctx, resolvedPkg) ?: resolvedPkg
                        EngineService.setRegionSelecting(false)
                        com.meadow.tools.core.Logs.i(
                            "TapCalibration",
                            "picked x=$x y=$y target=$pickedPkg (launched=$launchedPkg fallback=$fallbackPkg)"
                        )
                        onPicked(x, y, pickedPkg)
                    },
                    onCanceled = {
                        EngineService.setRegionSelecting(false)
                        onCanceled()
                    }
                )
                view.show()
            } catch (_: Exception) {
                EngineService.setRegionSelecting(false)
                onError("校准失败")
            }
        }, if (launchedPkg != null) 850L else 0L)
        return true
    }
}

@SuppressLint("ViewConstructor")
private class TapPickerView(
    context: Context,
    private val onPicked: (Float, Float) -> Unit,
    private val onCanceled: () -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val maskPaint = Paint().apply { color = Color.parseColor("#99000000") }
    private val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            17f,
            resources.displayMetrics
        )
    }
    private val btnBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC222222")
        style = Paint.Style.FILL
    }
    private val btnText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            15f,
            resources.displayMetrics
        )
    }
    private val cancelRect = RectF()
    private val location = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), maskPaint)
        val text = "点击下一题位置"
        canvas.drawText(
            text,
            width / 2f - hintPaint.measureText(text) / 2f,
            96f * density,
            hintPaint
        )
        getLocationOnScreen(location)
        val rw = 64f * density
        val rh = 36f * density
        val margin = 16f * density
        cancelRect.set(width - margin - rw, 48f * density, width - margin, 48f * density + rh)
        canvas.drawRoundRect(cancelRect, 10f * density, 10f * density, btnBg)
        val ct = "取消"
        val tw = btnText.measureText(ct)
        val baseline = cancelRect.centerY() - (btnText.descent() + btnText.ascent()) / 2f
        canvas.drawText(ct, cancelRect.centerX() - tw / 2f, baseline, btnText)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            if (cancelRect.contains(event.x, event.y)) {
                dismiss()
                onCanceled()
                return true
            }
            getLocationOnScreen(location)
            val wm = context.getSystemService(WindowManager::class.java)
            val bounds = wm.currentWindowMetrics.bounds
            val screenX = event.x + location[0]
            val screenY = event.y + location[1]
            val xRatio = (screenX / bounds.width().toFloat()).coerceIn(0f, 1f)
            val yRatio = (screenY / bounds.height().toFloat()).coerceIn(0f, 1f)
            dismiss()
            onPicked(xRatio, yRatio)
            return true
        }
        return true
    }

    fun show() {
        val wm = context.getSystemService(WindowManager::class.java) ?: return
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        params.gravity = Gravity.TOP or Gravity.START
        try {
            wm.addView(this, params)
        } catch (_: Exception) {
        }
    }

    fun dismiss() {
        visibility = GONE
        try {
            context.getSystemService(WindowManager::class.java)?.removeView(this)
        } catch (_: Exception) {
        }
    }
}
