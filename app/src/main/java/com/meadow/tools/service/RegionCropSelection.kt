package com.meadow.tools.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 悬浮式扫描区域选择：全屏截图底图 + 四点裁剪。
 *
 * 全屏 overlay 窗口：底层铺一张整屏截图（[background] 为 null 时退化为深色纯色底），
 * 上面叠一层半透明遮罩，再盖 [FourPointCropView]（四角点 / 四边中点 / 整框平移），
 * 底部为“重置 / 取消 / 确定”按钮条。确认时把四点包围矩形换算成屏幕绝对坐标
 * （与 AccessibilityService.takeScreenshot 位图同一坐标系，见 RegionSelectionView.screenRect）。
 * 窗口参数沿用 RegionSelectionView.show() 的写法：TYPE_APPLICATION_OVERLAY + FLAG_NOT_FOCUSABLE，
 * 不抢焦点、不触发宿主 onPause。
 */
class RegionCropSelection(
    context: Context,
    private val background: Bitmap?,
    existing: Rect?,
    private val onConfirmed: (Rect) -> Unit,
    private val onCanceled: () -> Unit
) {
    private val appContext: Context = context.applicationContext
    private val density = appContext.resources.displayMetrics.density
    private val existingRect: Rect? = existing
    private var root: FrameLayout? = null
    private var cropView: FourPointCropView? = null

    /** Shows the overlay. On window failure it falls back to [onCanceled] so the caller's flag reset happens exactly once. */
    fun show() {
        if (root != null) return
        val wm = appContext.getSystemService(WindowManager::class.java)
        if (wm == null) {
            onCanceled()
            return
        }
        val view = buildHierarchy()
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
            wm.addView(view, params)
            root = view
        } catch (_: Exception) {
            root = null
            onCanceled()
        }
    }

    fun dismiss() {
        val view = root ?: return
        root = null
        try {
            appContext.getSystemService(WindowManager::class.java)?.removeView(view)
        } catch (_: Exception) {
        }
        try { background?.recycle() } catch (_: Exception) {}
    }

    private fun resetPoints() {
        cropView?.resetToDefault()
    }

    private fun cancel() {
        dismiss()
        onCanceled()
    }

    private fun confirm() {
        val cv = cropView ?: return
        val pts = cv.points
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in pts) {
            minX = min(minX, p.x); maxX = max(maxX, p.x)
            minY = min(minY, p.y); maxY = max(maxY, p.y)
        }
        val loc = IntArray(2)
        cv.getLocationOnScreen(loc)
        var left = minX.toInt() + loc[0]
        var top = minY.toInt() + loc[1]
        var right = maxX.toInt() + loc[0]
        var bottom = maxY.toInt() + loc[1]
        appContext.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds?.let { bounds ->
            left = left.coerceIn(bounds.left, bounds.right)
            top = top.coerceIn(bounds.top, bounds.bottom)
            right = right.coerceIn(bounds.left, bounds.right)
            bottom = bottom.coerceIn(bounds.top, bounds.bottom)
        }
        val minPx = 40f * density
        if (right - left < minPx || bottom - top < minPx) {
            Toast.makeText(appContext, "选区太小", Toast.LENGTH_SHORT).show()
            return
        }
        dismiss()
        onConfirmed(Rect(left, top, right, bottom))
    }

    private fun roundedBg(color: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * density
        }
    }

    private fun buildHierarchy(): FrameLayout {
        val root = FrameLayout(appContext)
        if (background != null && !background.isRecycled) {
            val image = ImageView(appContext)
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.setImageBitmap(background)
            root.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            root.setBackgroundColor(Color.parseColor("#CC101418"))
        }
        val shade = View(appContext)
        shade.setBackgroundColor(Color.parseColor("#66000000"))
        root.addView(shade, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val crop = FourPointCropView(appContext)
        cropView = crop
        root.addView(crop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val bar = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = roundedBg(Color.parseColor("#88000000"), 14f)
            val pad = (12f * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        fun addButton(label: String, first: Boolean, action: () -> Unit) {
            val tv = TextView(appContext).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 15f
                isClickable = true
                background = roundedBg(Color.parseColor("#33FFFFFF"), 10f)
                val padH = (16f * density).toInt()
                val padV = (8f * density).toInt()
                setPadding(padH, padV, padH, padV)
                setOnClickListener { action() }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            if (!first) lp.marginStart = (10f * density).toInt()
            bar.addView(tv, lp)
        }
        addButton("重置", true) { resetPoints() }
        addButton("取消", false) { cancel() }
        addButton("确定", false) { confirm() }
        val barLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        barLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        barLp.bottomMargin = (40f * density).toInt()
        root.addView(bar, barLp)
        return root
    }

    /**
     * 四点裁剪画布。点顺序：0=左上 1=右上 2=右下 3=左下；边 i 连接点 i 与点 (i+1)%4
     * （边 0=顶 1=右 2=底 3=左）。
     */
    @SuppressLint("ViewConstructor")
    private inner class FourPointCropView(context: Context) : View(context) {
        val points: Array<PointF> = Array(4) { PointF() }

        private val quadPath = Path()
        private val maskPath = Path()

        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F75A23")
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }
        private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#88000000")
            style = Paint.Style.FILL
        }
        private val cornerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F75A23")
            style = Paint.Style.FILL
        }
        private val cornerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
        }
        private val midFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val midStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F75A23")
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
        }
        private val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                17f,
                resources.displayMetrics
            )
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        private val hintBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#88000000")
            style = Paint.Style.FILL
        }
        private val hintRect = RectF()

        private val cornerRadius = 10f * density
        private val midRadius = 7f * density
        private val hitRadius = 40f * density
        private val minGap = 8f * density
        private val loc = IntArray(2)

        private var dragIndex = -1          // 0..3 = 角点，4..7 = 边中点，-1 = 无
        private var translating = false
        private val downPoint = PointF()
        private val downPoints = Array(4) { PointF() }

        init {
            isClickable = true
        }

        private fun defaultPoints(): Array<PointF> {
            val w = width.toFloat()
            val h = height.toFloat()
            return arrayOf(
                PointF(w * 0.2f, h * 0.3f),
                PointF(w * 0.8f, h * 0.3f),
                PointF(w * 0.8f, h * 0.7f),
                PointF(w * 0.2f, h * 0.7f)
            )
        }

        /** Reset to the default centered 60%×40% rectangle. */
        fun resetToDefault() {
            val d = defaultPoints()
            for (i in 0 until 4) points[i] = d[i]
            invalidate()
        }

        /** existing 屏幕矩形 → 视图坐标四角（钳制到视图内）；否则默认中央 60%×40%。 */
        fun initializePoints() {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = existingRect
            if (r == null || r.width() <= 0 || r.height() <= 0) {
                val d = defaultPoints()
                for (i in 0 until 4) points[i] = d[i]
            } else {
                getLocationOnScreen(loc)
                val ox = loc[0].toFloat()
                val oy = loc[1].toFloat()
                points[0] = PointF((r.left - ox).coerceIn(0f, w), (r.top - oy).coerceIn(0f, h))
                points[1] = PointF((r.right - ox).coerceIn(0f, w), (r.top - oy).coerceIn(0f, h))
                points[2] = PointF((r.right - ox).coerceIn(0f, w), (r.bottom - oy).coerceIn(0f, h))
                points[3] = PointF((r.left - ox).coerceIn(0f, w), (r.bottom - oy).coerceIn(0f, h))
            }
            invalidate()
        }

        override fun onSizeChanged(sw: Int, sh: Int, ow: Int, oh: Int) {
            super.onSizeChanged(sw, sh, ow, oh)
            if (sw > 0 && sh > 0) initializePoints()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()

            quadPath.reset()
            quadPath.moveTo(points[0].x, points[0].y)
            for (i in 1 until 4) quadPath.lineTo(points[i].x, points[i].y)
            quadPath.close()

            // 四边形外区域加暗遮罩：全屏矩形 + 四边形，even-odd 填充 = 只填外部。
            maskPath.reset()
            maskPath.addRect(0f, 0f, w, h, Path.Direction.CW)
            maskPath.addPath(quadPath)
            maskPath.fillType = Path.FillType.EVEN_ODD
            canvas.drawPath(maskPath, dimPaint)

            canvas.drawPath(quadPath, linePaint)

            for (i in 0 until 4) {
                val p = points[i]
                canvas.drawCircle(p.x, p.y, cornerRadius, cornerFillPaint)
                canvas.drawCircle(p.x, p.y, cornerRadius, cornerStrokePaint)
                val a = points[i]
                val b = points[(i + 1) % 4]
                val mx = (a.x + b.x) / 2f
                val my = (a.y + b.y) / 2f
                canvas.drawCircle(mx, my, midRadius, midFillPaint)
                canvas.drawCircle(mx, my, midRadius, midStrokePaint)
            }
            drawHint(canvas)
        }

        private fun drawHint(canvas: Canvas) {
            val text = "拖动角点或四边中点调整选区"
            val maxW = width - 32f * density
            var line1 = text
            var line2: String? = null
            if (hintPaint.measureText(text) > maxW) {
                val mid = text.length / 2
                line1 = text.substring(0, mid)
                line2 = text.substring(mid)
            }
            val w1 = hintPaint.measureText(line1)
            val w2 = line2?.let { hintPaint.measureText(it) } ?: 0f
            val lineH = hintPaint.fontSpacing
            val textW = max(w1, w2)
            val textH = lineH * (if (line2 == null) 1 else 2)
            val padH = 14f * density
            val padV = 8f * density
            val bgW = textW + padH * 2f
            val bgH = textH + padV * 2f
            val left = (width - bgW) / 2f
            val top = (height - bgH) / 2f
            hintRect.set(left, top, left + bgW, top + bgH)
            canvas.drawRoundRect(hintRect, 10f * density, 10f * density, hintBgPaint)
            val fm = hintPaint.fontMetrics
            var baseline = top + padV - fm.ascent
            canvas.drawText(line1, width / 2f, baseline, hintPaint)
            if (line2 != null) {
                baseline += lineH
                canvas.drawText(line2, width / 2f, baseline, hintPaint)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val x = event.x
            val y = event.y
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    downPoint.set(x, y)
                    val corner = nearest(x, y, corner = true)
                    val mid = if (corner >= 0) -1 else nearest(x, y, corner = false)
                    when {
                        corner >= 0 -> {
                            dragIndex = corner
                            translating = false
                            snapshot()
                        }
                        mid >= 0 -> {
                            dragIndex = 4 + mid
                            translating = false
                            snapshot()
                        }
                        insideQuad(x, y) -> {
                            dragIndex = -1
                            translating = true
                            snapshot()
                        }
                        else -> {
                            // 无命中 → 不动作（仍消费事件，避免透传到下层 App）
                            dragIndex = -1
                            translating = false
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    when {
                        dragIndex in 0..3 -> dragCorner(dragIndex, x, y)
                        dragIndex in 4..7 -> moveEdge(dragIndex - 4, x, y)
                        translating -> translate(x, y)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragIndex = -1
                    translating = false
                    return true
                }
            }
            return true
        }

        private fun snapshot() {
            for (i in 0 until 4) downPoints[i].set(points[i])
        }

        /** 最近命中：角点或边中点（40dp 命中半径），返回索引；无命中 -1。 */
        private fun nearest(x: Float, y: Float, corner: Boolean): Int {
            var best = -1
            var bestD = hitRadius
            for (i in 0 until 4) {
                val a = points[i]
                val b = points[(i + 1) % 4]
                val px: Float
                val py: Float
                if (corner) {
                    px = a.x; py = a.y
                } else {
                    px = (a.x + b.x) / 2f; py = (a.y + b.y) / 2f
                }
                val d = dist(x, y, px, py)
                if (d < bestD) {
                    bestD = d
                    best = i
                }
            }
            return best
        }

        private fun dist(x: Float, y: Float, px: Float, py: Float): Float {
            val dx = x - px
            val dy = y - py
            return sqrt(dx * dx + dy * dy)
        }

        /** 用矩形四边一次性写回四个点；始终保持 TL→TR→BR→BL 的顺序。 */
        private fun applyRect(left: Float, top: Float, right: Float, bottom: Float) {
            points[0].set(left, top)
            points[1].set(right, top)
            points[2].set(right, bottom)
            points[3].set(left, bottom)
            invalidate()
        }

        /**
         * 角点拖动：只移动该角点相邻的两条边（水平/竖直），把四个点始终规范成轴对齐矩形。
         * 0=左上 1=右上 2=右下 3=左下。
         */
        private fun dragCorner(index: Int, x: Float, y: Float) {
            val w = width.toFloat()
            val h = height.toFloat()
            val gap = minGap
            var left = min(points[0].x, points[3].x)
            var top = min(points[0].y, points[1].y)
            var right = max(points[1].x, points[2].x)
            var bottom = max(points[2].y, points[3].y)
            when (index) {
                0 -> {
                    left = x.coerceIn(0f, max(0f, right - gap))
                    top = y.coerceIn(0f, max(0f, bottom - gap))
                }
                1 -> {
                    right = x.coerceIn(min(w, left + gap), w)
                    top = y.coerceIn(0f, max(0f, bottom - gap))
                }
                2 -> {
                    right = x.coerceIn(min(w, left + gap), w)
                    bottom = y.coerceIn(min(h, top + gap), h)
                }
                3 -> {
                    left = x.coerceIn(0f, max(0f, right - gap))
                    bottom = y.coerceIn(min(h, top + gap), h)
                }
            }
            applyRect(left, top, right, bottom)
        }

        /**
         * 边中点拖动：整条边沿法向平移（顶/底边只动 y，左/右边只动 x），
         * 并保持轴对齐矩形；0=顶 1=右 2=底 3=左。
         */
        private fun moveEdge(edge: Int, x: Float, y: Float) {
            val w = width.toFloat()
            val h = height.toFloat()
            var left = points[0].x
            var top = points[0].y
            var right = points[2].x
            var bottom = points[2].y
            when (edge) {
                0 -> top = y.coerceIn(0f, max(0f, bottom - minGap))
                1 -> right = x.coerceIn(min(w, left + minGap), w)
                2 -> bottom = y.coerceIn(min(h, top + minGap), h)
                3 -> left = x.coerceIn(0f, max(0f, right - minGap))
            }
            applyRect(left, top, right, bottom)
        }

        /** 射线法：点是否在四边形内。 */
        private fun insideQuad(x: Float, y: Float): Boolean {
            var inside = false
            var j = 3
            for (i in 0 until 4) {
                val xi = points[i].x
                val yi = points[i].y
                val xj = points[j].x
                val yj = points[j].y
                if ((yi > y) != (yj > y) &&
                    x < (xj - xi) * (y - yi) / (yj - yi) + xi
                ) inside = !inside
                j = i
            }
            return inside
        }

        /** 整框平移：delta 同步到四条边，保持轴对齐矩形并钳制在视图内。 */
        private fun translate(x: Float, y: Float) {
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (p in downPoints) {
                minX = min(minX, p.x); maxX = max(maxX, p.x)
                minY = min(minY, p.y); maxY = max(maxY, p.y)
            }
            val w = width.toFloat()
            val h = height.toFloat()
            val dx = (x - downPoint.x).coerceIn(-minX, w - maxX)
            val dy = (y - downPoint.y).coerceIn(-minY, h - maxY)
            applyRect(minX + dx, minY + dy, maxX + dx, maxY + dy)
        }
    }
}
