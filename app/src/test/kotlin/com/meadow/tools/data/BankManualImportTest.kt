package com.meadow.tools.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankManualImportTest {
    private val header = listOf("题干", "答案", "选项A", "选项B", "选项C", "选项D")

    @Test
    fun parsesSingleMultiJudgeAndShortAnswerRows() {
        val rows = listOf(
            header,
            listOf("以下哪项属于保护接地方式？", "B", "绝缘", "接地", "短路", "断路"),
            listOf("下列属于绝缘安全工器具的是（ ）。", "ABC", "绝缘手套", "验电器", "绝缘靴", "安全帽"),
            listOf("安全工器具使用前应进行检查。", "对", "正确", "错误", "", ""),
            listOf("发现有人触电时，应立即切断电源或使触电者脱离电源。", "对", "", "", "", ""),
            listOf("简述发现有人触电时的处理步骤。", "立即切断电源并拨打急救电话。", "", "", "", "")
        )
        val result = BankManualImport.convert("manual.xlsx", "hash-1", "Sheet1", rows)
        val preview = result.preview
        assertNotNull(preview)
        preview!!
        assertEquals("手动导入", preview.providerName)
        assertEquals("本地解析", preview.modelName)
        assertEquals(5, preview.sourceRowCount)
        assertEquals(0, preview.skipped.size)
        assertEquals(5, preview.questions.size)
        assertEquals(listOf("单选题", "多选题", "判断题", "判断题", "简答题"),
            preview.questions.map { it.qtype })
        assertEquals(listOf("B", "ABC", "A", "对", "立即切断电源并拨打急救电话。"),
            preview.questions.map { it.answerNorm })
        assertEquals(listOf(2, 3, 4, 5, 6), preview.questions.map { it.row })
    }

    @Test
    fun mapsReorderedHeaderColumnsAndIgnoresExtraColumns() {
        val rows = listOf(
            listOf("选项B", "备注", "答案", "选项A", "题干"),
            listOf("乙", "忽略", "B", "甲", "以下哪项正确？")
        )
        val preview = BankManualImport.convert("manual.csv", "hash-2", "Sheet1", rows).preview
        assertNotNull(preview)
        preview!!
        assertEquals(1, preview.questions.size)
        val q = preview.questions.single()
        assertEquals("以下哪项正确？", q.stem)
        assertEquals("B", q.answerNorm)
        assertEquals(listOf("A" to "甲", "B" to "乙"), q.options.map { it.letter.toString() to it.text })
    }

    @Test
    fun invalidRowsAreSkippedWithReasons() {
        val rows = listOf(
            header,
            listOf("正常题", "A", "甲", "乙", "", ""),
            listOf("缺选项C的题", "C", "甲", "乙", "", "丁"),
            listOf("没有答案的题", "", "甲", "乙", "", "")
        )
        val preview = BankManualImport.convert("manual.xlsx", "hash-3", "Sheet1", rows).preview
        assertNotNull(preview)
        preview!!
        assertEquals(1, preview.questions.size)
        assertEquals(2, preview.skipped.size)
        assertEquals(3, preview.skipped[0].sourceRow)
        assertEquals(4, preview.skipped[1].sourceRow)
        assertTrue(preview.skipped.any { it.reason.contains("选项字母必须从A开始连续排列") })
        assertTrue(preview.skipped.any { it.reason.contains("答案为空") })
    }

    @Test
    fun missingHeaderAndNoValidQuestionsReturnErrors() {
        val noHeader = BankManualImport.convert("x.xlsx", "h", "S", listOf(listOf("说明", "随便写")))
        assertTrue(noHeader.preview == null)
        assertTrue(noHeader.error!!.contains("未找到表头"))

        val headerOnly = BankManualImport.convert("x.xlsx", "h", "S", listOf(header, listOf("题干", "答案")))
        assertTrue(headerOnly.preview == null)
        assertTrue(headerOnly.error!!.contains("没有可导入的有效题目"))
    }

    @Test
    fun demoExistsAndEveryDemoRowIsValid() {
        val demo = BankManualImport.demo()
        assertEquals(listOf("题干", "答案", "选项A", "选项B", "选项C", "选项D"), demo.headers)
        val preview = BankManualImport.convert(
            "demo.xlsx", "h", "Sheet1", listOf(demo.headers) + demo.rows
        ).preview
        assertNotNull(preview)
        preview!!
        assertEquals(demo.rows.size, preview.questions.size)
        assertEquals(0, preview.skipped.size)
        assertEquals(setOf("单选题", "多选题", "判断题", "简答题"), preview.questions.map { it.qtype }.toSet())
    }
}
