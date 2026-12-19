package com.meadow.tools.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

data class SheetData(val name: String, val rows: List<List<String>>)

object Imports {
    fun readBytes(ctx: Context, uri: Uri): ByteArray? = try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }

    fun importName(ctx: Context, uri: Uri): String {
        return try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) n else (uri.lastPathSegment ?: "import")
                } else uri.lastPathSegment ?: "import"
            } ?: (uri.lastPathSegment ?: "import")
        } catch (_: Exception) { uri.lastPathSegment ?: "import" }
    }
    fun isZip(b: ByteArray): Boolean = b.size > 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte()
    fun isCsv(b: ByteArray): Boolean = !isZip(b) && looksText(b)
    fun isPdf(b: ByteArray): Boolean = b.size > 4 && b[0] == 0x25.toByte() && b[1] == 0x50.toByte() && b[2] == 0x44.toByte() && b[3] == 0x46.toByte()
    private fun looksText(b: ByteArray): Boolean {
        var bin = 0
        for (i in 0 until minOf(b.size, 512)) { val c = b[i].toInt() and 0xFF; if (c == 0) return false; if (c < 9 || (c > 13 && c < 32)) bin++ }
        return bin < 8
    }
    fun decodeText(b: ByteArray): String {
        val u = try { String(b, Charsets.UTF_8) } catch (_: Exception) { "" }
        if (!u.contains("\uFFFD")) return u
        return try { String(b, Charset.forName("GBK")) } catch (_: Exception) { u }
    }
}

object XlsxParser {
    private val siRe = Regex("""<si>(.*?)</si>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val tRe = Regex("""<t[^>]*>(.*?)</t>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val rowRe = Regex("""<row\b([^>]*?)(?:/>|>(.*?)</row>)""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val rowNumRe = Regex("""\br="([0-9]+)"""")
    private val cellRe = Regex("""<c\b([^>]*?)(?:/>|>(.*?)</c>)""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val attrRe = Regex("""\br="([^"]+)"""")
    private val typeRe = Regex("""\bt="([^"]+)"""")
    private val vRe = Regex("""<v>(.*?)</v>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val isRe = Regex("""<is>(.*?)</is>""", setOf(RegexOption.DOT_MATCHES_ALL))

    fun parse(bytes: ByteArray): List<SheetData> {
        val texts = HashMap<String, String>()
        val zin = ZipInputStream(ByteArrayInputStream(bytes))
        try {
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.name.startsWith("xl/")) {
                    val txt = zin.readBytes().toString(Charsets.UTF_8)
                    texts[e.name] = txt
                }
                zin.closeEntry()
            }
        } finally { zin.close() }
        val shared = parseShared(texts["xl/sharedStrings.xml"] ?: "")
        val out = ArrayList<SheetData>()
        for ((name, text) in texts) {
            if (name.contains("worksheets/") && name.endsWith(".xml")) {
                val n = name.substringAfterLast("sheet").substringBefore(".xml")
                out.add(SheetData("Sheet$n", parseSheet(text, shared)))
            }
        }
        return out
    }

    private fun parseShared(text: String): List<String> {
        val out = ArrayList<String>()
        for (si in siRe.findAll(text)) {
            val sb = StringBuilder()
            for (t in tRe.findAll(si.groupValues[1])) sb.append(t.groupValues[1])
            out.add(unescape(sb.toString()))
        }
        return out
    }

    private fun parseSheet(text: String, shared: List<String>): MutableList<List<String>> {
        val rows = ArrayList<List<String>>()
        for (rowM in rowRe.findAll(text)) {
            val attrs = rowM.groupValues[1]
            val rowBody = rowM.groupValues[2]
            val rowArr = ArrayList<String>()
            var rowMax = -1
            for (c in cellRe.findAll(rowBody)) {
                val cellAttrs = c.groupValues[1]
                val content = c.groupValues[2]
                val ref = attrRe.find(cellAttrs)?.groupValues?.get(1) ?: ""
                val ct = typeRe.find(cellAttrs)?.groupValues?.get(1) ?: ""
                val col = colIndex(ref)
                if (col < 0) continue
                val value = when {
                    ct == "s" -> vRe.find(content)?.groupValues?.get(1)?.trim()?.toIntOrNull()?.let { if (it in shared.indices) shared[it] else "" } ?: ""
                    ct == "inlineStr" -> isRe.find(content)?.let { m -> tRe.findAll(m.groupValues[1]).joinToString("") { it.groupValues[1] } }?.let { unescape(it) } ?: ""
                    else -> { val vv = vRe.find(content)?.groupValues?.get(1)?.trim() ?: ""; if (vv.isEmpty()) "" else unescape(vv) }
                }
                while (rowArr.size <= col) rowArr.add("")
                rowArr[col] = value
                if (col > rowMax) rowMax = col
            }
            while (rowArr.size <= rowMax) rowArr.add("")
            val rowNumber = rowNumRe.find(attrs)?.groupValues?.get(1)?.toIntOrNull()
            if (rowNumber != null && rowNumber > 0) {
                while (rows.size < rowNumber - 1) rows.add(emptyList())
                if (rows.size == rowNumber - 1) rows.add(rowArr) else rows[rowNumber - 1] = rowArr
            } else {
                rows.add(rowArr)
            }
        }
        return rows
    }

    private fun colIndex(ref: String): Int {
        var idx = 0
        var found = false
        for (ch in ref) {
            if (!ch.isLetter()) break
            found = true
            idx = idx * 26 + (ch.uppercaseChar().code - 64)
        }
        return if (!found) 0 else idx - 1
    }

    /** Decode XML entities without HTML tag handling (cell text is plain text, not markup). */
    internal fun unescape(s: String): String {
        if (!s.contains('&')) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '&') {
                sb.append(c)
                i++
                continue
            }
            val end = s.indexOf(';', i + 1)
            if (end < 0 || end - i > 12) {
                sb.append(c)
                i++
                continue
            }
            val entity = s.substring(i + 1, end)
            val decoded = when {
                entity == "amp" -> "&"
                entity == "lt" -> "<"
                entity == "gt" -> ">"
                entity == "quot" -> "\""
                entity == "apos" -> "'"
                entity.startsWith("#x") || entity.startsWith("#X") -> {
                    entity.substring(2).toIntOrNull(16)?.let { cp -> if (Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else null }
                }
                entity.startsWith("#") -> entity.substring(1).toIntOrNull()?.let { cp -> if (Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else null }
                else -> null
            }
            if (decoded != null) {
                sb.append(decoded)
                i = end + 1
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}

object CsvParser {
    fun parse(text: String): List<List<String>> {
        val lines = text.split(Regex("\r?\n"))
        val out = ArrayList<List<String>>()
        val delim = detectDelim(lines.firstOrNull() ?: "")
        for (ln in lines) { if (ln.isBlank()) continue; out.add(splitLine(ln, delim)) }
        return out
    }
    private fun detectDelim(line: String): Char { for (d in listOf(",", "\t", ";", "|")) if (line.contains(d)) return d[0]; return ","[0] }
    private fun splitLine(line: String, d: Char): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var q = false
        for (c in line) {
            if (c == d && !q) { out.add(sb.toString().trim()); sb.setLength(0) }
            else if (c == 0x22.toChar()) q = !q
            else sb.append(c)
        }
        out.add(sb.toString().trim())
        return out
    }
}

object DocxParser {
    fun parse(bytes: ByteArray): String {
        val sb = StringBuilder()
        val zin = ZipInputStream(ByteArrayInputStream(bytes))
        try {
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.name == "word/document.xml") { extractDocXml(zin, sb); break }
                zin.closeEntry()
            }
        } finally { zin.close() }
        return sb.toString()
    }
    private fun extractDocXml(inp: InputStream, sb: StringBuilder) {
        try {
            val x = Xml.newPullParser(); x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            x.setInput(inp, null)
            var inT = false
            while (x.eventType != XmlPullParser.END_DOCUMENT) {
                val tag = x.name?.substringAfterLast(":")
                when (x.eventType) {
                    XmlPullParser.START_TAG -> when (tag) {
                        "t" -> inT = true
                        "p", "tr", "tab", "br" -> sb.append("\n")
                    }
                    XmlPullParser.TEXT -> if (inT) sb.append(x.text)
                    XmlPullParser.END_TAG -> if (tag == "t") inT = false
                    else -> {}
                }
                x.next()
            }
        } catch (_: Exception) {}
    }
}

/** Embedded media entries of a DOCX package that Android can decode to bitmaps. */
object DocxMedia {
    fun images(bytes: ByteArray): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        val zin = ZipInputStream(ByteArrayInputStream(bytes))
        try {
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.name.startsWith("word/media/") && isDecodable(e.name)) {
                    val raw = zin.readBytes()
                    if (raw.isNotEmpty() && BitmapFactory.decodeByteArray(raw, 0, raw.size) != null) {
                        out.add(raw)
                    }
                }
                zin.closeEntry()
            }
        } catch (_: Exception) {
        } finally {
            zin.close()
        }
        return out
    }

    private fun isDecodable(name: String): Boolean = listOf(
        ".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp"
    ).any { name.lowercase().endsWith(it) }
}

object Pdfs {
    fun toFile(ctx: Context, bytes: ByteArray): File { val f = File(ctx.cacheDir, "tmp_import.pdf"); f.writeBytes(bytes); return f }
    fun pageCount(f: File): Int = try { PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount } } catch (_: Exception) { 0 }
    fun render(f: File, page: Int, scale: Float): Bitmap? {
        return try {
            PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
                if (page >= r.pageCount) return@use null
                val pd = r.openPage(page)
                val w = (pd.width * scale).toInt().coerceAtLeast(1)
                val h = (pd.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(0xFFFFFFFF.toInt())
                pd.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                pd.close()
                bmp
            }
        } catch (_: Exception) { null }
    }
}

/** 纯文字 PDF 提取（无需 OCR）。适用于文字型 PDF；扫描件会返回空/极少文字。 */
object PdfTexts {
    fun extract(bytes: ByteArray): String {
        return try {
            PDDocument.load(bytes).use { doc ->
                val st = PDFTextStripper()
                st.sortByPosition = true
                st.getText(doc)
            }
        } catch (_: Throwable) { "" }
    }
}

object Chunker {
    private val markers = "章节篇部卷讲"
    private fun isHeading(line: String): Boolean {
        if (line.length >= 80) return false
        if (line.startsWith("第")) {
            val p = line.indexOfFirst { it in markers }
            if (p in 1..15) return true
        }
        if (line.firstOrNull()?.isDigit() == true) {
            val head = line.takeWhile { it.isDigit() || it.code == 46 }
            if (head.isNotEmpty() && head.length < 6) {
                val rest = line.removePrefix(head)
                if (rest.isNotEmpty()) { val c0 = rest[0].code; if (c0 == 12289 || c0 == 46 || c0 == 32 || c0 == 0x3000) return true }
            }
        }
        return false
    }
    fun chunk(text: String, maxLen: Int = 700): List<Chunk> {
        val paras = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val out = ArrayList<Chunk>()
        var heading = ""
        var buf = StringBuilder()
        var idx = 0
        fun flush() { if (buf.isNotBlank()) { out.add(Chunk(libId = 0, idx = idx++, heading = heading, text = buf.toString().trim())); buf = StringBuilder() } }
        for (raw in paras) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (isHeading(line)) { flush(); heading = line; continue }
            if (buf.length + line.length > maxLen) { flush(); buf.append(line).append("\n") } else buf.append(line).append("\n")
        }
        flush()
        return out
    }
}
