package com.meadow.tools.core

import kotlin.math.max
import kotlin.math.min

/** 纯 Kotlin 矩形（不依赖 android.graphics），便于 JVM 单测。 */
data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

/** 保存区域时的屏幕签名（宽、高、方向），用于判断区域是否仍适用于当前屏幕。 */
data class ScreenSig(val width: Int, val height: Int, val rotation: Int)

/**
 * OCR 识别区域：把用户框选的屏幕坐标解析成“对某张截图合法的裁剪区域”。
 * 全部是纯函数，EngineService 只负责 Bitmap 裁剪与 OCR 文本块坐标回填。
 */
object OcrRegion {

    /** 屏幕尺寸或方向与保存时不一致（例如旋转/分屏/分辨率变化）→ 视为失效。 */
    fun isCompatible(saved: ScreenSig?, current: ScreenSig): Boolean {
        if (saved == null) return false
        return saved.width == current.width && saved.height == current.height && saved.rotation == current.rotation
    }

    /** 把区域钳制到位图范围内；完全无效（宽或高 <= 0）时返回 null。 */
    fun clamp(rect: IntRect, bitmapW: Int, bitmapH: Int): IntRect? {
        if (bitmapW <= 0 || bitmapH <= 0) return null
        val l = rect.left.coerceIn(0, bitmapW)
        val t = rect.top.coerceIn(0, bitmapH)
        val r = rect.right.coerceIn(0, bitmapW)
        val b = rect.bottom.coerceIn(0, bitmapH)
        if (r - l <= 0 || b - t <= 0) return null
        return IntRect(l, t, r, b)
    }

    /**
     * 解析当前应使用的区域：
     * - 开关关闭 / 未保存 / 屏幕签名不匹配 → null（回退整屏 OCR）
     * - 否则返回钳制后的区域；完全越界同样回退 null
     */
    fun resolve(
        enabled: Boolean,
        saved: IntRect?,
        savedSig: ScreenSig?,
        current: ScreenSig,
        bitmapW: Int,
        bitmapH: Int
    ): IntRect? {
        if (!enabled || saved == null) return null
        if (!isCompatible(savedSig, current)) return null
        return clamp(saved, bitmapW, bitmapH)
    }

    /** 计算两个矩形的交集面积占比（0..1），用于“框选预览/有效性”等场景。 */
    fun coverage(inner: IntRect, outer: IntRect): Float {
        if (inner.isEmpty || outer.isEmpty) return 0f
        val l = max(inner.left, outer.left)
        val t = max(inner.top, outer.top)
        val r = min(inner.right, outer.right)
        val b = min(inner.bottom, outer.bottom)
        if (r <= l || b <= t) return 0f
        return ((r - l).toLong() * (b - t).toLong()).toFloat() / (inner.width.toLong() * inner.height.toLong()).toFloat()
    }
}