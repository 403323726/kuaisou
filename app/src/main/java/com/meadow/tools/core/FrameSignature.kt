/** Downsampled luminance signatures for detecting frame changes and avoiding duplicate OCR work. */

package com.meadow.tools.core

import android.graphics.Bitmap
import kotlin.math.abs













data class FrameSignature(
    val cols: Int,
    val rows: Int,
    val luma: IntArray
) {
    fun meanDifference(other: FrameSignature): Float {
        if (cols != other.cols || rows != other.rows || luma.size != other.luma.size) return Float.MAX_VALUE
        if (luma.isEmpty()) return 0f
        var sum = 0L
        for (i in luma.indices) sum += abs(luma[i] - other.luma[i])
        return sum.toFloat() / luma.size
    }

    fun changedCellCount(other: FrameSignature, threshold: Int = FrameSignatures.CHANGED_CELL_LUMA_DELTA): Int {
        if (cols != other.cols || rows != other.rows || luma.size != other.luma.size) return Int.MAX_VALUE
        var changed = 0
        for (i in luma.indices) {
            if (abs(luma[i] - other.luma[i]) > threshold) changed++
        }
        return changed
    }
}

object FrameSignatures {
    const val DEFAULT_COLS = 64
    const val DEFAULT_ROWS = 64
    const val SAME_FRAME_MAX_DIFF = 6f
     
    const val CHANGED_CELL_LUMA_DELTA = 24
     
    const val SAME_FRAME_MAX_CHANGED_RATIO = 0.015f

    private const val CELL_SAMPLES_PER_AXIS = 3

    fun fromBitmap(bitmap: Bitmap, cols: Int = DEFAULT_COLS, rows: Int = DEFAULT_ROWS): FrameSignature {
        val c = cols.coerceAtLeast(1)
        val r = rows.coerceAtLeast(1)
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val out = IntArray(c * r)
        val samples = CELL_SAMPLES_PER_AXIS
        val samplesPerCell = samples * samples
        for (row in 0 until r) {
            for (col in 0 until c) {
                var sum = 0
                for (sy in 0 until samples) {
                    val fy = row + (sy + 0.5f) / samples
                    val y = (fy * h / r).toInt().coerceIn(0, h - 1)
                    for (sx in 0 until samples) {
                        val fx = col + (sx + 0.5f) / samples
                        val x = (fx * w / c).toInt().coerceIn(0, w - 1)
                        val p = bitmap.getPixel(x, y)
                        val red = (p shr 16) and 0xFF
                        val green = (p shr 8) and 0xFF
                        val blue = p and 0xFF
                        sum += (red * 77 + green * 150 + blue * 29) shr 8
                    }
                }
                out[row * c + col] = sum / samplesPerCell
            }
        }
        return FrameSignature(c, r, out)
    }

    









    fun same(
        a: FrameSignature?,
        b: FrameSignature?,
        maxDiff: Float = SAME_FRAME_MAX_DIFF,
        maxChangedRatio: Float = SAME_FRAME_MAX_CHANGED_RATIO
    ): Boolean {
        if (a == null || b == null) return false
        if (a.cols != b.cols || a.rows != b.rows || a.luma.size != b.luma.size) return false
        if (a.luma.isEmpty()) return true
        if (a.meanDifference(b) > maxDiff) return false
        val allowedChanged = maxOf(1, (a.luma.size * maxChangedRatio).toInt())
        return a.changedCellCount(b) <= allowedChanged
    }
}
