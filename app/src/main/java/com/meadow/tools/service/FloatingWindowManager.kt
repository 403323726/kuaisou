package com.meadow.tools.service

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import com.meadow.tools.AppGraph
import com.meadow.tools.runtime.EngineRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The "悬浮窗" path: a touchable native panel (compact floating-panel style) hosted in its own
 * window. Independent from the legacy OverlayManager; never reads OverlayConfig.
 * Content is rebuilt from [EngineRuntime.state]; drag with edge snap; tap on the
 * panel body toggles expand/collapse.
 */
class FloatingWindowManager(
    private val ctx: Context,
    private val onClose: () -> Unit,
    private val initialXRatio: Float,
    private val initialYRatio: Float,
    private val initialStyle: FloatWindowPanel.Style,
    private val onPositionChanged: (Float, Float) -> Unit,
    private val onExpandedChanged: (Boolean) -> Unit,
    private val onScanRegion: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var panel: FloatWindowPanel? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false
    private var lastState: com.meadow.tools.runtime.EngineUiState? = null
    private var pendingInitialPosition = true
    private var style = initialStyle
    @Volatile private var lastRect: Rect? = null
    @Volatile private var showing = false
    /** 当前吸附在屏幕左/右哪一侧；展开、收起或尺寸变化时都保持同一侧贴边。 */
    private var snapEdge: SnapEdge? = null
    private var draggingWindow = false

    private enum class SnapEdge { LEFT, RIGHT }

    private val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        updateRectAndClamp()
    }

    init {
        scope.launch {
            EngineRuntime.state.collect { state ->
                lastState = state
                panel?.bind(state, expanded)
            }
        }
        scope.launch {
            AppGraph.settings.settings.collect { settings ->
                panel?.setAutoClickEnabled(settings.autoClickEnabled)
            }
        }
    }

    fun setVisible(visible: Boolean) {
        main.post {
            if (visible) attach() else detach()
        }
    }

    fun currentRect(): Rect? = lastRect

    /** 屏幕坐标是否落在当前显示的悬浮窗内（用于自动点击前判断是否会被悬浮窗拦截）。 */
    fun containsPoint(x: Float, y: Float): Boolean {
        val rect = lastRect ?: return false
        return showing && rect.contains(x.toInt(), y.toInt())
    }

    /**
     * 自动点击注入坐标手势前临时把悬浮窗设为不可触摸，让手势落到下方答题 App；
     * 点击结束后恢复。只在本次点击被悬浮窗覆盖时调用；即使窗口期间被隐藏，
     * 也把 params 上的 FLAG_NOT_TOUCHABLE 清掉，避免下次 attach 继承不可触摸状态。
     */
    fun setTouchThrough(enabled: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { setTouchThrough(enabled) }
            return
        }
        val p = params ?: return
        if (enabled && !showing) return
        val newFlags = if (enabled) {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        if (newFlags == p.flags) return
        p.flags = newFlags
        val v = panel ?: return
        if (showing) {
            try {
                wm?.updateViewLayout(v, p)
            } catch (_: Exception) {
            }
        }
    }

    fun updateStyle(newStyle: FloatWindowPanel.Style) {
        main.post {
            style = newStyle
            panel?.updateStyle(style)
            panel?.requestLayout()
        }
    }

    fun destroy() {
        main.post {
            detach()
            panel = null
            params = null
        }
        scope.cancel()
    }

    private fun attach() {
        if (wm == null || !Settings.canDrawOverlays(ctx)) return
        if (showing) return
        val p = panel ?: buildPanel().also {
            panel = it
            it.updateStyle(style)
            it.setAutoClickEnabled(AppGraph.settings.settings.value.autoClickEnabled)
            it.addOnLayoutChangeListener(layoutListener)
            it.bind(lastState ?: EngineRuntime.state.value, expanded)
        }
        val lp = params ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val bounds = wm!!.currentWindowMetrics.bounds
            x = (bounds.width() * initialXRatio).toInt().coerceAtLeast(0)
            y = (bounds.height() * initialYRatio).toInt().coerceAtLeast(0)
            pendingInitialPosition = true
        }.also { params = it }
        try {
            wm!!.addView(p, lp)
            showing = true
            p.requestLayout()
        } catch (_: Exception) {
            showing = false
            lastRect = null
        }
    }

    private fun detach() {
        val v = panel
        if (v != null && showing) {
            try {
                wm?.removeView(v)
            } catch (_: Exception) {
            }
        }
        showing = false
        lastRect = null
        if (expanded) {
            expanded = false
            panel?.bind(lastState ?: return, false)
            onExpandedChanged(false)
        }
    }

    private fun buildPanel(): FloatWindowPanel = FloatWindowPanel(
        ctx,
        onTap = { setExpanded(!expanded) },
        onScanRegion = onScanRegion,
        onToggleAutoClick = {
            val newValue = !AppGraph.settings.settings.value.autoClickEnabled
            scope.launch { AppGraph.settings.setAutoClick(newValue) }
        },
        onCloseClick = {
            setVisible(false)
            onClose()
        },
        onDragDelta = { dx, dy ->
            draggingWindow = true
            dragBy(dx, dy)
        },
        onDragEnd = {
            draggingWindow = false
            snapToEdge()
            reportPosition()
        }
    )

    private fun setExpanded(value: Boolean) {
        if (expanded == value) return
        expanded = value
        panel?.bind(lastState ?: EngineRuntime.state.value, expanded)
        panel?.requestLayout()
        onExpandedChanged(expanded)
    }

    private fun dragBy(dx: Float, dy: Float) {
        val p = params ?: return
        val v = panel ?: return
        val bounds = wm?.currentWindowMetrics?.bounds ?: return
        val width = v.width.coerceAtLeast(1)
        val height = v.height.coerceAtLeast(1)
        p.x = (p.x + dx.toInt()).coerceIn(0, (bounds.width() - width).coerceAtLeast(0))
        p.y = (p.y + dy.toInt()).coerceIn(0, (bounds.height() - height).coerceAtLeast(0))
        try {
            wm?.updateViewLayout(v, p)
        } catch (_: Exception) {
        }
        updateRect()
    }

    /** On drag release, snap horizontally to the nearest screen edge. */
    private fun snapToEdge() {
        val p = params ?: return
        val v = panel ?: return
        val bounds = wm?.currentWindowMetrics?.bounds ?: return
        if (v.width <= 0) return
        val centerX = p.x + v.width / 2
        val edge = if (centerX < bounds.width() / 2) SnapEdge.LEFT else SnapEdge.RIGHT
        snapEdge = edge
        applyEdgePosition(p, v, bounds, edge)
        p.y = p.y.coerceIn(0, (bounds.height() - v.height).coerceAtLeast(0))
        try {
            wm?.updateViewLayout(v, p)
        } catch (_: Exception) {
        }
        updateRect()
        pendingInitialPosition = false
    }

    private fun applyEdgePosition(
        p: WindowManager.LayoutParams,
        v: android.view.View,
        bounds: Rect,
        edge: SnapEdge
    ) {
        p.x = if (edge == SnapEdge.LEFT) {
            0
        } else {
            (bounds.width() - v.width).coerceAtLeast(0)
        }
    }

    private fun reportPosition() {
        val p = params ?: return
        val bounds = wm?.currentWindowMetrics?.bounds ?: return
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        onPositionChanged(p.x.toFloat() / bounds.width(), p.y.toFloat() / bounds.height())
    }

    private fun updateRectAndClamp() {
        val p = params ?: return
        val v = panel ?: return
        val bounds = wm?.currentWindowMetrics?.bounds ?: return
        if (v.width <= 0 || v.height <= 0) return
        if (!draggingWindow) {
            // 首次显示按当前位置就近选边；之后展开/收起/内容尺寸变化保持已吸附的边，
            // 不再停在屏幕中间（双击/点胶囊后也会自动贴边）。
            val edge = snapEdge ?: if (p.x + v.width / 2 < bounds.width() / 2) {
                SnapEdge.LEFT
            } else {
                SnapEdge.RIGHT
            }
            snapEdge = edge
            applyEdgePosition(p, v, bounds, edge)
        } else {
            p.x = p.x.coerceIn(0, (bounds.width() - v.width).coerceAtLeast(0))
        }
        p.y = p.y.coerceIn(0, (bounds.height() - v.height).coerceAtLeast(0))
        if (showing) {
            try {
                wm?.updateViewLayout(v, p)
            } catch (_: Exception) {
            }
        }
        updateRect()
        pendingInitialPosition = false
    }

    private fun updateRect() {
        val p = params ?: return
        val v = panel ?: return
        if (!showing || v.width <= 0 || v.height <= 0) {
            lastRect = null
            return
        }
        val bounds = wm?.currentWindowMetrics?.bounds ?: return
        val rect = Rect(p.x, p.y, p.x + v.width, p.y + v.height)
        lastRect = if (rect.intersect(bounds) && !rect.isEmpty) rect else null
    }
}
