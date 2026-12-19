package com.meadow.tools.data

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XlsxWriterTest {
    @Test
    fun writesReadableSingleSheetAndEscapesXml() {
        val headers = BankFormat.BASE_HEADERS
        val rows = listOf(
            listOf("题干含 <标签> & \"引号\"", "B", "改革开放", "“一国两制”", "A&B", "C < D"),
            listOf("判断题", "对", "", "", "", "")
        )
        val bytes = XlsxWriter.write(headers, rows)
        var entries = emptyList<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                entries = entries + e.name
            }
        }
        assertTrue(entries.contains("[Content_Types].xml"))
        assertTrue(entries.contains("xl/workbook.xml"))
        assertTrue(entries.contains("xl/worksheets/sheet1.xml"))

        val sheets = XlsxParser.parse(bytes)
        assertEquals(1, sheets.size)
        assertEquals(headers, sheets[0].rows[0])
        assertEquals(rows[0][0], sheets[0].rows[1][0])
        assertEquals(rows[0][4], sheets[0].rows[1][4])
        assertEquals("对", sheets[0].rows[2][1])
    }

    @Test
    fun sanitizesInvalidSheetNames() {
        assertEquals("a_b_c_d_e_f_g", XlsxWriter.sanitizeSheetName("a/b\\c?d*e[f:g"))
        assertEquals("Sheet1", XlsxWriter.sanitizeSheetName("   "))
        assertEquals(31, XlsxWriter.sanitizeSheetName("题".repeat(40)).length)
    }

    @Test
    fun supportsMoreThanTwentySixColumns() {
        val headers = (0 until 28).map { "列${it + 1}" }
        val bytes = XlsxWriter.write(headers, listOf(headers))
        val sheets = XlsxParser.parse(bytes)
        assertEquals(headers, sheets[0].rows[0])
        assertEquals(headers, sheets[0].rows[1])
    }
}
