package com.meadow.tools.data

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Minimal OOXML XLSX writer (single sheet, inline strings) with no heavyweight dependencies. */
object XlsxWriter {
    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    fun write(headers: List<String>, rows: List<List<String>>, sheetName: String = "Sheet1"): ByteArray {
        val sheet = buildSheetXml(headers, rows)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            put(zip, "[Content_Types].xml", CONTENT_TYPES)
            put(zip, "_rels/.rels", ROOT_RELS)
            put(zip, "xl/workbook.xml", workbookXml(sheetName))
            put(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put(zip, "xl/worksheets/sheet1.xml", sheet)
        }
        return out.toByteArray()
    }

    private fun put(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun workbookXml(sheetName: String): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="${escape(sanitizeSheetName(sheetName))}" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

    /** Excel forbids \\ / ? * [ ] : in sheet names, leading/trailing apostrophes, and names >31 chars. */
    internal fun sanitizeSheetName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/?*\\[\\]:]"), "_").trim().trim('\'').take(31)
        return cleaned.ifBlank { "Sheet1" }
    }

    private fun buildSheetXml(headers: List<String>, rows: List<List<String>>): String {
        val allRows = ArrayList<List<String>>(rows.size + 1)
        allRows.add(headers)
        allRows.addAll(rows)
        val maxCols = allRows.maxOfOrNull { it.size } ?: headers.size
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        if (maxCols > 0) {
            sb.append("<cols>")
            for (i in 0 until maxCols) {
                val width = if (i == 0) 54 else if (i == 1) 14 else 24
                sb.append("""<col min="${i + 1}" max="${i + 1}" width="$width" customWidth="1"/>""")
            }
            sb.append("</cols>")
        }
        sb.append("<sheetData>")
        allRows.forEachIndexed { rowIndex, values ->
            val r = rowIndex + 1
            sb.append("""<row r="$r">""")
            values.forEachIndexed { colIndex, raw ->
                val text = raw
                if (text.isEmpty()) return@forEachIndexed
                val ref = columnName(colIndex) + r
                sb.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">""")
                sb.append(escape(text))
                sb.append("</t></is></c>")
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun columnName(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun escape(value: String): String {
        val sb = StringBuilder(value.length + 16)
        for (c in value) {
            val code = c.code
            if (code < 0x20 && c != '\t' && c != '\n' && c != '\r') continue
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private const val CONTENT_TYPES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""

    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private const val WORKBOOK_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
}
