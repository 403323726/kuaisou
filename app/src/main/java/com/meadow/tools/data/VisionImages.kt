package com.meadow.tools.data

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

/** Small utility to turn a screen capture into a bounded JPEG payload for vision models. */
object VisionImages {
    fun toJpeg(bitmap: Bitmap, maxLongEdge: Int = 1600, quality: Int = 86): ByteArray? {
        var scaled: Bitmap? = null
        return try {
            val longest = maxOf(bitmap.width, bitmap.height)
            val target = if (longest > maxLongEdge) {
                val scale = maxLongEdge.toFloat() / longest.toFloat()
                val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
                val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, w, h, true).also { scaled = it }
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            if (!target.compress(Bitmap.CompressFormat.JPEG, quality, out)) return null
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            try {
                if (scaled != null && !scaled!!.isRecycled) scaled!!.recycle()
            } catch (_: Exception) {
            }
        }
    }
}
