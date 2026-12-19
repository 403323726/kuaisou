package com.meadow.tools.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.meadow.tools.data.OverlayAnchor
import com.meadow.tools.data.OverlayConfig
import com.meadow.tools.data.OverlayContentMode
import com.meadow.tools.core.Logs
import com.meadow.tools.domain.AnswerMapper
import com.meadow.tools.domain.AnswerPresentation

/**
 * The lightweight "覆盖层" path. It is intentionally non-interactive and only draws
 * an answer label; all five overlay setting groups are applied here.
 */
class OverlayManager(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var current: AnswerPresentation? = null
    private var config = OverlayConfig()
    private var screenW = 0
    private var screenH = 0
    private val hideRunnable = Runnable { hideOnly() }
    @Volatile private var showing = false
    @Volatile private var lastRect: Rect? = null
    @Volatile private var avoidRects: List<Rect> = emptyList()

    /** Current OCR line boxes in screen coordinates; used to keep the following overlay off text. */
    fun setAvoidRects(rects: List<Rect>) {
        avoidRects = rects.map { Rect(it) }
    }

    fun applyConfig(config: OverlayConfig) {
        main.post {
            this.config = config
            current?.let { answer ->
                if (showing || lastRect != null) render(answer, animate = false)
                scheduleHide()
            }
        }
    }

    fun show(answer: AnswerPresentation, screenWidth: Int, screenHeight: Int, animate: Boolean = true) {
        main.post {
            current = answer
            screenW = screenWidth
            screenH = screenHeight
            render(answer, animate)
            scheduleHide()
        }
    }

    fun touch() {
        main.post {
            if (!showing) {
                current?.let { render(it, animate = false) }
            }
            scheduleHide()
        }
    }

    fun hide(clearAnswer: Boolean = true) {
        main.post {
            hideOnly()
            if (clearAnswer) current = null
        }
    }

    fun currentRect(): Rect? = lastRect

    fun destroy() {
        main.post {
            hideOnly()
            current = null
            view = null
            params = null
        }
    }

    private fun hideOnly() {
        main.removeCallbacks(hideRunnable)
        if (showing) {
            try {
                view?.let { wm?.removeView(it) }
            } catch (_: Exception) {
            }
        }
        showing = false
        lastRect = null
    }

    private fun scheduleHide() {
        main.removeCallbacks(hideRunnable)
        if (showing) {
            main.postDelayed(hideRunnable, config.autoHideSeconds.coerceIn(1, 30) * 1000L)
        }
    }

    private fun render(answer: AnswerPresentation, animate: Boolean) {
        if (wm == null || !Settings.canDrawOverlays(ctx)) {
            Logs.w("Overlay", "render skipped: permission missing")
            return
        }
        if (screenW <= 0 || screenH <= 0) return

        val letters = AnswerMapper.displayAnswerLetters(answer)
        val text = when (config.content) {
            OverlayContentMode.LETTERS -> AnswerMapper.displayAnswerText(answer)
            OverlayContentMode.LETTERS_AND_TEXT -> {
                val content = answer.texts.joinToString(" / ")
                when {
                    letters.isNotBlank() && content.isNotBlank() -> "$letters  $content"
                    letters.isNotBlank() -> letters
                    else -> content
                }
            }
        }.trim()
        if (text.isEmpty()) return

        val v = view ?: TextView(ctx).apply {
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(4), dp(10), dp(4))
            view = this
        }
        val changed = v.text.toString() != text
        v.text = text
        v.textSize = config.fontSizeSp.coerceIn(9f, 40f)
        v.setTextColor(withAlpha(config.textColor, config.textAlpha))
        v.setBackgroundColor(withAlpha(config.backgroundColor, config.backgroundAlpha))
        v.maxWidth = (screenW * 0.58f).toInt().coerceAtLeast(dp(120))

        val widthSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        v.measure(widthSpec, heightSpec)
        val measuredW = v.measuredWidth.coerceAtLeast(1)
        val measuredH = v.measuredHeight.coerceAtLeast(1)

        val p = params ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).also { params = it }

        val selectedBounds = correctOptionBounds(answer)
        var rect: Rect
        when (config.anchor) {
            OverlayAnchor.TOP_RIGHT -> {
                p.gravity = Gravity.TOP or Gravity.END
                p.x = dp(8)
                p.y = dp(60)
                rect = Rect(screenW - p.x - measuredW, p.y, screenW - p.x, p.y + measuredH)
            }
            OverlayAnchor.BOTTOM -> {
                p.gravity = Gravity.BOTTOM or Gravity.START
                p.x = dp(12)
                p.y = dp(70)
                rect = Rect(p.x, screenH - p.y - measuredH, p.x + measuredW, screenH - p.y)
            }
            OverlayAnchor.CUSTOM -> {
                p.gravity = Gravity.TOP or Gravity.START
                p.x = config.customX.coerceIn(0, (screenW - measuredW).coerceAtLeast(0))
                p.y = config.customY.coerceIn(0, (screenH - measuredH).coerceAtLeast(0))
                rect = Rect(p.x, p.y, p.x + measuredW, p.y + measuredH)
            }
            OverlayAnchor.FOLLOW_OPTION -> {
                p.gravity = Gravity.TOP or Gravity.START
                if (selectedBounds != null) {
                    // “选项旁”始终贴靠正确选项；旧 stickToOption 开关已移除，字段仅为兼容旧设置保留。
                    val gap = dp(6)
                    val margin = dp(8)
                    val maxX = (screenW - measuredW - margin).coerceAtLeast(0)
                    val maxY = (screenH - measuredH - margin).coerceAtLeast(0)
                    // Prefer the right side of the correct option, then below/above it.
                    // Pick the first candidate that does not hide the question itself.
                    val candidates = listOf(
                        (selectedBounds.right + gap) to (selectedBounds.centerY() - measuredH / 2),
                        selectedBounds.left to (selectedBounds.bottom + gap),
                        (selectedBounds.right - measuredW) to (selectedBounds.bottom + gap),
                        selectedBounds.left to (selectedBounds.top - gap - measuredH)
                    ).map { (x, y) ->
                        x.coerceIn(margin.coerceAtMost(maxX), maxX) to
                            y.coerceIn(margin.coerceAtMost(maxY), maxY)
                    }
                    val chosen = candidates.firstOrNull { (x, y) ->
                        val candidate = Rect(x, y, x + measuredW, y + measuredH)
                        avoidRects.none { overlap(candidate, it) }
                    } ?: candidates.first()
                    p.x = chosen.first
                    p.y = chosen.second
                } else if (selectedBounds == null && letters.isBlank() && answer.texts.isNotEmpty()) {
                    // 简答题 / 无选项题：没有可跟随的选项，底部居中显示答案文本。
                    p.gravity = Gravity.TOP or Gravity.START
                    p.x = ((screenW - measuredW) / 2).coerceAtLeast(0)
                    p.y = (screenH - dp(70) - measuredH).coerceAtLeast(0)
                } else {
                    p.x = dp(12)
                    p.y = dp(80)
                }
                rect = Rect(p.x, p.y, p.x + measuredW, p.y + measuredH)
            }
        }
        lastRect = rect

        try {
            if (!showing) {
                wm.addView(v, p)
                showing = true
                Logs.i("Overlay", "shown at ${p.x},${p.y} text=${text.take(30)}")
                if (animate) {
                    v.alpha = 0f
                    v.animate().alpha(1f).setDuration(180).start()
                } else {
                    v.alpha = 1f
                }
            } else {
                wm.updateViewLayout(v, p)
                if (changed && animate) {
                    v.alpha = 0.5f
                    v.animate().alpha(1f).setDuration(180).start()
                } else {
                    v.alpha = 1f
                }
            }
        } catch (e: Exception) {
            Logs.w("Overlay", "add/update failed: ${e.message}")
            showing = false
            lastRect = null
        }
    }

    private fun overlap(a: Rect, b: Rect): Boolean {
        return a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top
    }

    private fun correctOptionBounds(answer: AnswerPresentation): Rect? {
        val letters = AnswerMapper.highlightOptionLetters(answer.options, answer)
        if (letters.isNotEmpty()) {
            return answer.options.firstOrNull { it.letter in letters }?.bounds
        }
        return answer.options.firstOrNull { option ->
            answer.texts.any { text ->
                AnswerMapper.semanticallyEqual(text, option.text)
            }
        }?.bounds
    }

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), ctx.resources.displayMetrics).toInt()
}
