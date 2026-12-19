package com.meadow.tools.service

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.os.SystemClock
import com.meadow.tools.domain.AnswerMapper
import com.meadow.tools.domain.AnswerOrigin
import com.meadow.tools.domain.AnswerPresentation
import com.meadow.tools.domain.EngineStatus
import com.meadow.tools.domain.ScreenOption
import com.meadow.tools.runtime.EngineUiState
import kotlin.math.hypot

/**
 * Native floating window content with a compact card style:
 * dark translucent panel (user-configurable opacity), toolbar with scan-region/close,
 * clean question stem + option rows (M3E styling:
 * horizontal connected group for short options, plan-card list for long ones),
 * and a collapsed pill that keeps the answer letter + short text visible.
 * Touch on non-button areas = drag (edge snap done by the manager); short tap
 * on non-button areas toggles expand/collapse (tap anywhere outside the toolbar
 * action buttons in the expanded panel collapses it).
 */
class FloatWindowPanel(
    context: Context,
    private val onTap: () -> Unit,
    private val onScanRegion: () -> Unit,
    private val onToggleAutoClick: () -> Unit,
    private val onCloseClick: () -> Unit,
    private val onDragDelta: (Float, Float) -> Unit,
    private val onDragEnd: () -> Unit
) : FrameLayout(context) {

    /**
     * User-configurable appearance. All text uses [textColor] × [textAlpha]; panel/background
     * uses [backgroundColor] × [backgroundAlpha]. [textSizeSp] applies identically to stem,
     * answer line and options (SP, not a multiplier).
     */
    data class Style(
        val textSizeSp: Float = 14f,
        val textColor: Int = 0xFFF2F2F2.toInt(),
        val textAlpha: Float = 1f,
        val backgroundColor: Int = 0xFF101418.toInt(),
        val backgroundAlpha: Float = 0.95f,
        /** Color highlight: yellow answer/collapsed letters, purple selected row. Default on. */
        val keepHighlightColor: Boolean = true
    )

    private var style = Style()
    private val expandedPanel: LinearLayout = buildExpandedPanel()
    private val collapsedPanel: LinearLayout = buildCollapsedPanel()
    private var lastState: EngineUiState? = null
    private var expanded = false
    private var autoClickEnabled = false

    // Drag/tap bookkeeping.
    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val touchSlopPx = (8f * resources.displayMetrics.density).toInt()

    init {
        addView(expandedPanel)
        addView(collapsedPanel)
        setExpandedInternal(false)
    }

    fun updateStyle(newStyle: Style) {
        style = newStyle
        lastState?.let { bind(it, expanded) }
    }

    fun bind(state: EngineUiState, expanded: Boolean) {
        lastState = state
        this.expanded = expanded
        setExpandedInternal(expanded)
        if (expanded) renderExpanded(state) else renderCollapsed(state)
    }

    /** 设置页或快捷按钮切换“自动点击”后，同步更新顶部“自动点击：开/关”胶囊。 */
    fun setAutoClickEnabled(enabled: Boolean) {
        if (autoClickEnabled == enabled) return
        autoClickEnabled = enabled
        if (expanded) lastState?.let { renderExpanded(it) }
    }

    private fun setExpandedInternal(value: Boolean) {
        expandedPanel.visibility = if (value) VISIBLE else GONE
        collapsedPanel.visibility = if (value) GONE else VISIBLE
    }

    private fun panelColor(): Int = applyAlpha(style.backgroundColor, style.backgroundAlpha)
    private fun primaryTextColor(): Int = applyAlpha(style.textColor, style.textAlpha)
    /** 答案行/折叠字母：保留高亮色时用旧版黄色，否则跟随文字颜色。 */
    private fun highlightTextColor(): Int =
        if (style.keepHighlightColor) applyAlpha(LegacyColors.YELLOW, style.textAlpha) else primaryTextColor()
    /** 选项文字：保留高亮色时，选中项沿用旧版深紫文字。 */
    private fun optionTextColor(selected: Boolean): Int =
        if (style.keepHighlightColor && selected) applyAlpha(LegacyColors.SELECTED_TEXT, style.textAlpha)
        else primaryTextColor()
    /** 选项底色：保留高亮色时紫色底的不透明度与面板背景一致。 */
    private fun optionBackground(selected: Boolean): Int = when {
        style.keepHighlightColor && selected -> applyAlpha(LegacyColors.PURPLE, style.backgroundAlpha)
        style.keepHighlightColor -> applyAlpha(LegacyColors.WHITE, 0.10f)
        selected -> textTint(0.22f)
        else -> textTint(0.055f)
    }
    /** 工具栏 chip 底色：保留高亮色时沿用旧版白色 15%。 */
    private fun chipBackground(): Int =
        if (style.keepHighlightColor) applyAlpha(LegacyColors.WHITE, 0.15f) else textTint(0.12f)
    /** Accent surfaces (chips / option rows) derived from the chosen text colour. */
    private fun textTint(alpha: Float): Int = applyAlpha(style.textColor, alpha)

    // ---------------------------------------------------------------- expanded

    private fun buildExpandedPanel(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(12f))
        }
    }

    private fun renderExpanded(state: EngineUiState) {
        val answer = state.answer
        expandedPanel.removeAllViews()
        expandedPanel.background = roundRect(16f, panelColor())

        expandedPanel.addView(buildToolbar(if (answer != null) sourceLabel(answer) else statusLabel(state.status)))

        if (answer == null) {
            expandedPanel.addView(
                text(
                    statusLabel(state.status),
                    style.textSizeSp,
                    primaryTextColor(),
                    Typeface.DEFAULT_BOLD
                ).apply {
                    if (state.status == EngineStatus.ERROR) {
                        state.note?.takeIf { it.isNotBlank() }?.let {
                            text = "${statusLabel(state.status)}：${it.take(80)}"
                        }
                    }
                }
            )
            return
        }

        // 题库命中时优先显示题库原题（题干/选项逐字正确，不受屏幕 OCR 截断影响）；
        // AI 兜底/课件模式没有题库原题，回退屏幕解析内容。
        val displayStem = answer.libraryStem?.takeIf { it.isNotBlank() } ?: answer.stem
        val displayOptions = answer.libraryOptions.ifEmpty { answer.options }

        if (displayStem.isNotBlank()) {
            expandedPanel.addView(
                text(displayStem, style.textSizeSp, primaryTextColor(), maxLines = 6)
                    .withPadding(bottom = 4f)
            )
        }

        // 答案行/高亮/折叠态字母共用同一套规范字母（题库原答案/判断题语义/屏幕映射），
        // 不再混用屏幕字母映射与题库选项，避免“答案 ACD 却高亮 ABC”这类错位。
        val answerText = "答案 " + AnswerMapper.displayAnswerText(answer)
        expandedPanel.addView(
            text(answerText, style.textSizeSp, highlightTextColor(), Typeface.DEFAULT_BOLD)
                .withPadding(bottom = 4f)
        )

        if (displayOptions.isEmpty()) return

        // 选项一律竖向排列（套餐卡式：选中=对角变形圆角实底，未选中=浅灰圆角无描边）。
        val correctLetters = AnswerMapper.highlightOptionLetters(displayOptions, answer)
        displayOptions.forEachIndexed { index, option ->
            expandedPanel.addView(optionCard(option, option.letter in correctLetters, index))
        }
    }

    /** Plan-card styling with asymmetric rounded corners. */
    private fun optionCard(option: ScreenOption, correct: Boolean, index: Int): TextView {
        return TextView(context).apply {
            textSize = style.textSizeSp
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            typeface = if (correct) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            text = "${option.letter}. ${option.text}"
            background = if (correct) {
                planCardShape(selected = true)
            } else {
                planCardShape(selected = false)
            }
            setTextColor(optionTextColor(correct))
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = if (index > 0) dp(4f) else dp(3f)
            layoutParams = lp
        }
    }

    private fun buildToolbar(badgeLabel: String): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6f))
        }
        val badge = toolbarChip(badgeLabel)
        row.addView(badge, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            actionButton("自动点击：${if (autoClickEnabled) "开" else "关"}") { onToggleAutoClick() },
            rowParams(dp(6f))
        )
        row.addView(actionButton("扫描范围") { onScanRegion() }, rowParams(dp(6f)))
        row.addView(actionButton("✕") { onCloseClick() }, rowParams(dp(6f)))
        return row
    }

    /** 左侧状态徽标与右侧操作按钮共用同一套胶囊文字规格，保证字号、内边距和高度一致。 */
    private fun toolbarChip(label: String): TextView {
        return TextView(context).apply {
            text = label
            textSize = 11f
            setTextColor(primaryTextColor())
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            background = pill(chipBackground())
            setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
    }

    private fun rowParams(marginStartDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = marginStartDp }

    private fun actionButton(label: String, onClick: () -> Unit): TextView {
        return toolbarChip(label).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    // --------------------------------------------------------------- collapsed

    private fun buildCollapsedPanel(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun renderCollapsed(state: EngineUiState) {
        collapsedPanel.removeAllViews()
        collapsedPanel.background = pill(panelColor())
        val answer = state.answer

        // WAITING 是空闲等待题目/桌面暂停，不显示忙碌省略号；只有真正处理中才显示“…”。
        // 桌面暂停 + 无答案时显示稳定的“搜”，有答案时显示答案字母。
        val busy = state.status == EngineStatus.READING || state.status == EngineStatus.MATCHING ||
            state.status == EngineStatus.AI_PENDING
        // 单选/多选：折叠态只显示选项字母（A / ABD）；无字母映射（简答类）才显示"答"+文本。
        val letters = answer?.let { AnswerMapper.displayAnswerLetters(it) }.orEmpty()
        val label = when {
            answer != null && letters.isNotBlank() -> letters
            answer != null -> "答"
            busy -> "…"
            else -> "搜"
        }
        collapsedPanel.addView(
            text(label, (style.textSizeSp + 3f).coerceIn(12f, 44f), highlightTextColor(), Typeface.DEFAULT_BOLD)
                .withPadding(horizontal = 12f, vertical = 9f)
        )
        // 简答题（无选项可映射字母）才显示首条答案文本；单选/多选只显示字母。
        if (answer != null && letters.isBlank() && answer.options.isEmpty()) {
            val short = answer.texts.firstOrNull()?.take(14).orEmpty()
            if (short.isNotBlank()) {
                collapsedPanel.addView(
                    text(short, style.textSizeSp, primaryTextColor(), maxLines = 1)
                        .withPadding(horizontal = 0f, vertical = 9f, end = 12f)
                )
            }
        }
    }

    /** Answer letters, deriving them from option-text semantic match when the bank stores text answers. */
    private fun displayLetters(answer: AnswerPresentation): String =
        AnswerMapper.displayAnswerLetters(answer)

    // ------------------------------------------------------------------ touch

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downAt = SystemClock.uptimeMillis()
                downX = event.rawX
                downY = event.rawY
                lastX = downX
                lastY = downY
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastX
                val dy = event.rawY - lastY
                val dist = hypot(event.rawX - downX, event.rawY - downY)
                if (!dragging && dist > touchSlopPx && SystemClock.uptimeMillis() - downAt > 80) {
                    dragging = true
                }
                if (dragging) {
                    onDragDelta(dx, dy)
                    lastX = event.rawX
                    lastY = event.rawY
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val elapsed = SystemClock.uptimeMillis() - downAt
                if (dragging) {
                    dragging = false
                    onDragEnd()
                } else if (event.actionMasked == MotionEvent.ACTION_UP && elapsed < 300) {
                    onTap()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // ------------------------------------------------------------------- util

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    private fun px(v: Float): Float = v * resources.displayMetrics.density

    private fun applyAlpha(baseRgb: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        return (a shl 24) or (baseRgb and 0xFFFFFF)
    }

    private fun text(
        value: String,
        sizeSp: Float,
        color: Int,
        typeface: Typeface = Typeface.DEFAULT,
        maxLines: Int = Int.MAX_VALUE
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        this.typeface = typeface
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = true
    }

    private fun TextView.withPadding(
        horizontal: Float = 0f,
        vertical: Float = 0f,
        start: Float = 0f,
        end: Float = -1f,
        bottom: Float = -1f
    ): TextView {
        val left = if (start > 0) dp(start) else dp(horizontal)
        val right = if (end >= 0) dp(end) else dp(horizontal)
        val bottomPx = if (bottom >= 0) dp(bottom) else dp(vertical)
        setPadding(left, dp(vertical), right, bottomPx)
        return this
    }

    private fun roundRect(cornerDp: Float, color: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(cornerDp).toFloat()
            setColor(color)
        }

    private fun pill(color: Int): GradientDrawable = roundRect(999f, color)

    private fun statusLabel(status: EngineStatus): String = when (status) {
        EngineStatus.STOPPED -> "已停止"
        EngineStatus.WAITING -> "等待题目"
        EngineStatus.READING -> "读屏中"
        EngineStatus.MATCHING -> "本地匹配"
        EngineStatus.AI_PENDING -> "AI 解答中"
        EngineStatus.ANSWERED -> "已找到答案"
        EngineStatus.NO_MATCH -> "未命中"
        EngineStatus.BLOCKED -> "当前页面受限"
        EngineStatus.ERROR -> "出错了"
    }

    private fun sourceLabel(answer: AnswerPresentation): String = when (answer.origin) {
        AnswerOrigin.LOCAL_BANK -> "本地题库"
        AnswerOrigin.COURSEWARE_AI -> "课件"
        AnswerOrigin.AI_FALLBACK -> "AI 兜底"
    }

    /** 紧凑竖排选项：无外部轮廓；选中用实底 primaryContainer 区分（plan-card 变体）。 */
    private fun planCardShape(selected: Boolean): GradientDrawable {
        val radius = px(if (selected) 20f else 16f)
        val seam = px(if (selected) 8f else 16f)
        return GradientDrawable().apply {
            setCornerRadii(
                if (selected) {
                    floatArrayOf(radius, radius, seam, seam, radius, radius, seam, seam)
                } else {
                    floatArrayOf(radius, radius, radius, radius, radius, radius, radius, radius)
                }
            )
            setColor(optionBackground(selected))
        }
    }

    private object LegacyColors {
        val YELLOW = 0xFFFFD54F.toInt()
        val PURPLE = 0xFFD0BCFF.toInt()
        val SELECTED_TEXT = 0xFF21005D.toInt()
        val WHITE = 0xFFFFFFFF.toInt()
    }
}
