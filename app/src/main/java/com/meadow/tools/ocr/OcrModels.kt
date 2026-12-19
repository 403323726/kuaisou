package com.meadow.tools.ocr

import android.content.Context
import android.graphics.Bitmap
import java.io.File

object OcrModels {
    private const val DET = "det_v5.onnx"
    private const val REC = "rec_v5.onnx"
    private const val DICT = "dict.txt"
    private val lock = Any()
    @Volatile private var ready = false

    private fun dir(ctx: Context): File = File(ctx.filesDir, "ocr")

    fun ensure(ctx: Context): Boolean {
        val d = dir(ctx)
        val names = listOf(DET, REC, DICT)
        if (!names.all { File(d, it).exists() }) {
            d.mkdirs()
            for (n in names) {
                try {
                    ctx.assets.open("models/$n").use { inp ->
                        File(d, n).outputStream().use { outp -> inp.copyTo(outp) }
                    }
                } catch (_: Exception) { return false }
            }
        }
        return names.all { File(d, it).exists() }
    }

    fun init(ctx: Context): Boolean {
        synchronized(lock) {
            if (ready) return true
            if (!ensure(ctx)) return false
            val d = dir(ctx)
            val ok = OcrEngine.init(File(d, DET).absolutePath, File(d, REC).absolutePath, File(d, DICT).absolutePath)
            if (ok) ready = true
            return ok
        }
    }

    fun ready(): Boolean = ready

    fun process(bitmap: Bitmap): List<TextBlock> {
        synchronized(lock) {
            if (!ready) return emptyList()
            return try {
                val els = OcrEngine.process(bitmap, OcrEngine.TEXT_ORIENTATION_HORIZONTAL)
                OcrPostProcessor.process(els, true)
            } catch (_: Exception) { emptyList() }
        }
    }
}
