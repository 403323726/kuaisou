package com.meadow.tools.data

import android.content.Context
import android.net.Uri
import com.meadow.tools.ocr.OcrModels
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

data class ImportSummary(
    val success: Boolean,
    val message: String,
    val libId: Long? = null
)

class ImportManager(
    private val context: Context,
    private val db: Db
) {
    suspend fun importCourseware(
        uri: Uri,
        ocrImages: Boolean = false,
        progress: (String, Float?) -> Unit = { _, _ -> }
    ): ImportSummary = withContext(Dispatchers.IO) {
        val bytes = Imports.readBytes(context, uri) ?: return@withContext ImportSummary(false, "无法读取文件")
        val fileName = Imports.importName(context, uri)
        val hash = sha256(bytes)
        if (db.fileHashExists("book", hash)) return@withContext ImportSummary(false, "文件已导入")
        try {
            val lower = fileName.lowercase()
            val text = when {
                Imports.isPdf(bytes) -> {
                    progress("读取文字层", null)
                    PDFBoxResourceLoader.init(context)
                    val extracted = PdfTexts.extract(bytes)
                    if (extracted.trim().length >= 20) {
                        extracted
                    } else if (ocrImages) {
                        progress("OCR 扫描件", null)
                        pdfOcr(bytes) { message, fraction -> progress(message, fraction) }
                    } else {
                        return@withContext ImportSummary(
                            false,
                            "PDF 没有文字层。可在知识库打开“识别课件内的图片文字”后重新导入。"
                        )
                    }
                }
                lower.endsWith(".docx") -> {
                    progress("读取 DOCX", null)
                    val base = DocxParser.parse(bytes)
                    if (ocrImages) {
                        val imageText = docxImageOcr(bytes) { message, fraction -> progress(message, fraction) }
                        if (imageText.isNotBlank()) "$base\n$imageText" else base
                    } else {
                        base
                    }
                }
                else -> {
                    progress("读取文本", null)
                    Imports.decodeText(bytes)
                }
            }
            val normalizedText = text.trim()
            if (normalizedText.isEmpty()) return@withContext ImportSummary(false, "未提取到文字内容")
            val chunks = Chunker.chunk(normalizedText)
            if (chunks.isEmpty()) return@withContext ImportSummary(false, "未提取到有效分段")
            progress("写入课件", null)
            val libId = db.importCourseware(
                name = fileName.substringBeforeLast('.').ifBlank { fileName },
                fileName = fileName,
                fileHash = hash,
                chunks = chunks
            )
            ImportSummary(true, "已导入 ${chunks.size} 段（${normalizedText.length} 字）", libId)
        } catch (e: Exception) {
            ImportSummary(false, "导入失败: ${e.message ?: "未知错误"}")
        }
    }

    /** OCRs embedded images of a DOCX package (word/media entries), appending recognized text. */
    private fun docxImageOcr(bytes: ByteArray, progress: (String, Float?) -> Unit): String {
        val images = DocxMedia.images(bytes)
        if (images.isEmpty()) return ""
        if (!OcrModels.init(context)) return ""
        val sb = StringBuilder()
        images.forEachIndexed { index, raw ->
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size)
            if (bitmap == null) return@forEachIndexed
            // Skip tiny decorations (icons, separators).
            if (bitmap.width < 120 || bitmap.height < 60) {
                bitmap.recycle()
                return@forEachIndexed
            }
            val blocks = OcrModels.process(bitmap)
            if (!bitmap.isRecycled) bitmap.recycle()
            blocks.sortedWith(compareBy({ it.bounds.top / 8 }, { it.bounds.left }))
                .forEach { sb.append(it.text.trim()).append("\n") }
            progress("OCR 图片 ${index + 1}/${images.size}", (index + 1).toFloat() / images.size)
        }
        return sb.toString()
    }

    private fun pdfOcr(bytes: ByteArray, progress: (String, Float?) -> Unit): String {
        if (!OcrModels.init(context)) return ""
        val file = Pdfs.toFile(context, bytes)
        val pages = Pdfs.pageCount(file)
        val sb = StringBuilder()
        try {
            for (i in 0 until pages) {
                val bitmap = Pdfs.render(file, i, 2.0f) ?: continue
                val blocks = OcrModels.process(bitmap)
                blocks.sortedWith(compareBy({ it.bounds.top / 8 }, { it.bounds.left }))
                    .forEach { sb.append(it.text.trim()).append("\n") }
                if (!bitmap.isRecycled) bitmap.recycle()
                progress("OCR ${i + 1}/$pages", (i + 1).toFloat() / pages.coerceAtLeast(1))
            }
        } finally {
            file.delete()
        }
        return sb.toString()
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
