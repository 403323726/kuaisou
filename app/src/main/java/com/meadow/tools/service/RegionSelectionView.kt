package com.meadow.tools.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 全屏框选视图。
 *
 * 交互：拖拽画框 → 松开进入微调（虚线框 + 拖动四条边）→ 顶部“重选 / 取消 / 确定”。
 * 输出坐标为屏幕坐标系（通过 locationOnScreen 换算），与 AccessibilityService.takeScreenshot() 位图一致。
 * 窗口使用 TYPE_APPLICATION_OVERLAY + FLAG_NOT_FOCUSABLE，不抢焦点、不触发宿主 onPause（不惊动切屏检测）。
 */
class RegionSelectionView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    existing: Rect? = null,
    private val onConfirmed: ((Rect) -> Unit)? = null,
    private val onCanceled: (() -> Unit)? = null
) : View(context, attrs, defStyleAttr) {

    private companion object {
        const val MODE_IDLE = 0
        const val MODE_DRAG = 1
        const val MODE_ADJUST = 2
    }

    private val density = resources.displayMetrics.density
    private val sel = RectF()
    private var pendingInitial: Rect? = existing
    private var mode = MODE_IDLE
    private var startX = 0f
    private var startY = 0f
    private var curX = 0f
    private var curY = 0f
    private var edgeMask = 0            // 1=top 2=bottom 4=left 8=right
    private var pressedButton = 0      // 0=无 1=重选 2=取消 3=确定
    private val locationOnScreen = IntArray(2)

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFCC00")
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        pathEffect = DashPathEffect(floatArrayOf(12f * density, 8f * density), 0f)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3300E5FF")
        style = Paint.Style.FILL
    }
    private val maskPaint = Paint().apply { color = Color.parseColor("#99000000") }
    private val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 16f * density
    }
    private val btnBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC222222")
        style = Paint.Style.FILL
    }
    private val btnSelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0077AA")
        style = Paint.Style.FILL
    }
    private val btnTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 15f * density
    }
    private val reselectRect = RectF()
    private val cancelRect = RectF()
    private val confirmRect = RectF()
    private val btnRadius = 8f * density
    private val edgeSlop = 28f * density
    private val minSize = 16f * density
    private val topMargin = 52f * density

    init {
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        getLocationOnScreen(locationOnScreen)
        pendingInitial?.let { r ->
            sel.set(
                (r.left - locationOnScreen[0]).toFloat(),
                (r.top - locationOnScreen[1]).toFloat(),
                (r.right - locationOnScreen[0]).toFloat(),
                (r.bottom - locationOnScreen[1]).toFloat()
            )
            pendingInitial = null
            mode = MODE_ADJUST
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), maskPaint)
        val r = when (mode) {
            MODE_DRAG -> RectF(min(startX, curX), min(startY, curY), max(startX, curX), max(startY, curY))
            else -> sel
        }
        if (mode != MODE_IDLE && r.width() > 1f && r.height() > 1f) {
            canvas.drawRect(r, fillPaint)
            canvas.drawRect(r, borderPaint)
        }
        if (mode == MODE_IDLE) drawHint(canvas) else drawButtons(canvas)
    }

    private fun drawHint(canvas: Canvas) {
        val lines = listOf(
            "拖动框选 OCR 识别区域",
            "请包含题干、题型标签和全部选项",
            "松开后可拖动四条边微调"
        )
        val cx = width / 2f
        var y = height / 2f - 40f * density
        for (t in lines) {
            val tw = hintPaint.measureText(t)
            canvas.drawText(t, cx - tw / 2f, y, hintPaint)
            y += 26f * density
        }
    }

    private fun drawButtons(canvas: Canvas) {
        val labels = listOf("重选", "取消", "确定")
        val padH = 18f * density
        val h = 40f * density
        val widths = labels.map { hintPaint.measureText(it) + padH * 2 }
        val total = widths.sum() + 16f * density * 2
        var x = (width - total) / 2f
        val y = topMargin
        fun rectFor(i: Int): RectF {
            val w = widths[i]
            val r = RectF(x, y, x + w, y + h)
            x += w + 16f * density
            return r
        }
        reselectRect.set(rectFor(0))
        cancelRect.set(rectFor(1))
        confirmRect.set(rectFor(2))
        val rects = listOf(reselectRect, cancelRect, confirmRect)
        for (i in rects.indices) {
            val p = if (pressedButton == i + 1) btnSelPaint else btnBgPaint
            canvas.drawRoundRect(rects[i], btnRadius, btnRadius, p)
            val t = labels[i]
            val tw = btnTextPaint.measureText(t)
            val baseline = rects[i].centerY() - (btnTextPaint.descent() + btnTextPaint.ascent()) / 2f
            canvas.drawText(t, rects[i].centerX() - tw / 2f, baseline, btnTextPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (mode != MODE_IDLE) {
                    val p = when {
                        reselectRect.contains(x, y) -> 1
                        cancelRect.contains(x, y) -> 2
                        confirmRect.contains(x, y) -> 3
                        else -> 0
                    }
                    if (p != 0) {
                        pressedButton = p
                        invalidate()
                        return true
                    }
                    edgeMask = hitEdge(x, y)
                    if (edgeMask != 0) return true
                    if (mode == MODE_ADJUST) return true
                }
                mode = MODE_DRAG
                startX = x
                startY = y
                curX = x
                curY = y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressedButton != 0) return true
                if (mode == MODE_DRAG) {
                    curX = x
                    curY = y
                    invalidate()
                    return true
                }
                if (edgeMask != 0) {
                    adjustEdges(x, y)
                    invalidate()
                    return true
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (pressedButton != 0) {
                    val p = pressedButton
                    pressedButton = 0
                    val inside = when (p) {
                        1 -> reselectRect.contains(x, y)
                        2 -> cancelRect.contains(x, y)
                        else -> confirmRect.contains(x, y)
                    }
                    if (inside) {
                        when (p) {
                            1 -> {
                                sel.setEmpty()
                                mode = MODE_IDLE
                            }
                            2 -> cancel()
                            else -> confirm()
                        }
                    }
                    invalidate()
                    return true
                }
                if (mode == MODE_DRAG) {
                    sel.set(min(startX, curX), min(startY, curY), max(startX, curX), max(startY, curY))
                    if (sel.width() >= minSize && sel.height() >= minSize) {
                        mode = MODE_ADJUST
                    } else {
                        sel.setEmpty()
                        mode = MODE_IDLE
                    }
                    invalidate()
                    return true
                }
                if (edgeMask != 0) {
                    edgeMask = 0
                    return true
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedButton = 0
                edgeMask = 0
                if (mode == MODE_DRAG) {
                    sel.setEmpty()
                    mode = MODE_IDLE
                }
                invalidate()
            }
        }
        return true
    }

    private fun hitEdge(x: Float, y: Float): Int {
        if (sel.width() <= 0f) return 0
        var m = 0
        if (abs(y - sel.top) <= edgeSlop && x >= sel.left - edgeSlop && x <= sel.right + edgeSlop) m = m or 1
        if (abs(y - sel.bottom) <= edgeSlop && x >= sel.left - edgeSlop && x <= sel.right + edgeSlop) m = m or 2
        if (abs(x - sel.left) <= edgeSlop && y >= sel.top - edgeSlop && y <= sel.bottom + edgeSlop) m = m or 4
        if (abs(x - sel.right) <= edgeSlop && y >= sel.top - edgeSlop && y <= sel.bottom + edgeSlop) m = m or 8
        return m
    }

    private fun adjustEdges(x: Float, y: Float) {
        if (edgeMask and 1 != 0) sel.top = y.coerceIn(0f, sel.bottom - minSize)
        if (edgeMask and 2 != 0) sel.bottom = y.coerceIn(sel.top + minSize, height.toFloat())
        if (edgeMask and 4 != 0) sel.left = x.coerceIn(0f, sel.right - minSize)
        if (edgeMask and 8 != 0) sel.right = x.coerceIn(sel.left + minSize, width.toFloat())
    }

    private fun screenRect(): Rect? {
        if (sel.width() < minSize || sel.height() < minSize) return null
        val l = (sel.left + locationOnScreen[0]).toInt()
        val t = (sel.top + locationOnScreen[1]).toInt()
        val r = (sel.right + locationOnScreen[0]).toInt()
        val b = (sel.bottom + locationOnScreen[1]).toInt()
        if (r - l <= 0 || b - t <= 0) return null
        return Rect(l, t, r, b)
    }

    private fun confirm() {
        val r = screenRect()
        if (r == null) {
            cancel()
            return
        }
        dismiss()
        onConfirmed?.invoke(r)
    }

    private fun cancel() {
        dismiss()
        onCanceled?.invoke()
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
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        params.gravity = Gravity.TOP or Gravity.START
        try { wm.addView(this, params) } catch (_: Exception) {}
    }

    fun dismiss() {
        visibility = GONE
        try { (context.getSystemService(WindowManager::class.java))?.removeView(this) } catch (_: Exception) {}
    }
}

/** 框选确认后的临时虚线预览（默认 3 秒），非聚焦、不可触摸。 */
class RegionPreviewView(context: Context, private val target: Rect) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        pathEffect = DashPathEffect(floatArrayOf(14f * density, 8f * density), 0f)
    }
    private val loc = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        getLocationOnScreen(loc)
        canvas.drawRect(
            (target.left - loc[0]).toFloat(),
            (target.top - loc[1]).toFloat(),
            (target.right - loc[0]).toFloat(),
            (target.bottom - loc[1]).toFloat(),
            paint
        )
    }
}

object RegionOverlay {
    fun showPreview(context: Context, rect: Rect, durationMs: Long = 3000L) {
        val wm = context.getSystemService(WindowManager::class.java) ?: return
        val v = RegionPreviewView(context, rect)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        try { wm.addView(v, params) } catch (_: Exception) { return }
        Handler(Looper.getMainLooper()).postDelayed({
            try { wm.removeView(v) } catch (_: Exception) {}
        }, durationMs)
    }
}