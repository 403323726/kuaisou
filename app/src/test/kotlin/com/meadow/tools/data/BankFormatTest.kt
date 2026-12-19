package com.meadow.tools.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankFormatTest {
    private val demoOptions = listOf("改革开放", "“一国两制”", "全方位外交", "其他").mapIndexed { i, text ->
        Option(('A'.code + i).toChar(), text)
    }

    private fun question(
        row: Int,
        stem: String,
        answer: String,
        options: List<Option>,
        id: Long = row.toLong()
    ) = Question(id = id, libId = 1, qtype = "单选题", stem = stem, options = options, answerNorm = answer, rawAnswer = answer, row = row)

    @Test
    fun validatesDemoChoiceAndKeepsOriginalOrder() {
        val r = BankFormat.validateQuestion(
            2,
            "1997年7月1日,香港回归祖国,标志着邓小平(  )构想获得巨大成功。",
            "B",
            demoOptions
        )
        assertNull(r.error)
        val q = r.question
        assertNotNull(q)
        assertEquals("B", q!!.answerNorm)
        assertEquals("单选题", q.qtype)
        assertEquals(listOf('A', 'B', 'C', 'D'), q.options.map { it.letter })
        assertEquals("“一国两制”", q.options[1].text)
    }

    @Test
    fun validatesJudgeWithOptionsAndNoOptions() {
        val withOptions = BankFormat.validateQuestion(
            4, "我国的最高监察机关是国家监察委员会。", "A",
            listOf(Option('A', "对         "), Option('B', "错"))
        ).question
        assertNotNull(withOptions)
        assertEquals("判断题", withOptions!!.qtype)
        assertEquals("A", withOptions.answerNorm)
        assertEquals("对", withOptions.options[0].text)

        val noOptions = BankFormat.validateQuestion(3, "我国最高监察机关是国家监察委员会。", "√", emptyList()).question
        assertNotNull(noOptions)
        assertEquals("判断题", noOptions!!.qtype)
        assertEquals("对", noOptions.answerNorm)
    }

    @Test
    fun normalizesAnswerLettersTextAndJudgeTokens() {
        val options = demoOptions
        assertEquals("AC", BankFormat.normalizeAnswerForOptions("A, C", options))
        assertEquals("AC", BankFormat.normalizeAnswerForOptions("ca", options))
        assertEquals("B", BankFormat.normalizeAnswerForOptions("“一国两制”", options))
        assertEquals("对", BankFormat.normalizeJudgeAnswer("正确"))
        assertEquals("错", BankFormat.normalizeJudgeAnswer("FALSE"))
        assertNull(BankFormat.normalizeJudgeAnswer("正确/错误"))
        assertNull(BankFormat.normalizeJudgeAnswer("√/×"))
    }

    @Test
    fun rejectsFormatExamplesHeadersAndIncompleteOptions() {
        val pair = BankFormat.validateQuestion(5, "我国的最高监察机关是国家监察委员会。", "√/×", emptyList())
        assertNull(pair.question)
        assertTrue(pair.error!!.contains("格式示例"))

        val letterMissingOptions = BankFormat.validateQuestion(6, "以下哪项正确？", "B", emptyList())
        assertNull(letterMissingOptions.question)
        assertTrue(letterMissingOptions.error!!.contains("缺少选项"))

        val header = BankFormat.validateQuestion(1, "题干", "答案", emptyList())
        assertNull(header.question)
        assertEquals("表头行", header.error)

        val note = BankFormat.validateQuestion(10, "备注：（做完题库可以删除备注）", "", emptyList())
        assertNull(note.question)
        assertEquals("说明/备注行", note.error)

        val single = BankFormat.validateQuestion(2, "以下哪项正确？", "A", listOf(Option('A', "甲")))
        assertNull(single.question)
        assertTrue(single.error!!.contains("少于2个"))
    }

    @Test
    fun stripsOptionPrefixOnlyWhenItIsAnActualPrefix() {
        val q = BankFormat.validateQuestion(
            2, "以下哪项正确？", "A",
            listOf(Option('A', "A. 绝缘"), Option('B', "B、接地"))
        ).question
        assertNotNull(q)
        assertEquals("绝缘", q!!.options[0].text)
        assertEquals("接地", q.options[1].text)

        val apple = BankFormat.validateQuestion(
            3, "以下哪项正确？", "A",
            listOf(Option('A', "Apple"), Option('B', "Banana"))
        ).question
        assertEquals("Apple", apple!!.options[0].text)
    }

    @Test
    fun exportUsesDemoHeadersAndCanonicalAnswers() {
        val single = question(4, "单选", "b", demoOptions)
        val judge = question(2, "判断", "√", emptyList())
        val exported = BankFormat.export(listOf(single, judge))
        assertEquals(BankFormat.BASE_HEADERS, exported.headers)
        assertEquals(2, exported.rows.size)
        assertEquals("判断", exported.rows[0][0])
        assertEquals("对", exported.rows[0][1])
        assertEquals("单选", exported.rows[1][0])
        assertEquals("B", exported.rows[1][1])
        assertEquals("改革开放", exported.rows[1][2])
        assertEquals("“一国两制”", exported.rows[1][3])
    }

    @Test
    fun exportAddsExtraOptionColumnsForMoreThanFourOptions() {
        val options = ('A'..'E').map { it to "选项$it" }.map { Option(it.first, it.second) }
        val exported = BankFormat.export(listOf(question(2, "五选项", "E", options)))
        assertEquals(
            listOf("题干", "答案", "选项A", "选项B", "选项C", "选项D", "选项E"),
            exported.headers
        )
        assertEquals("E", exported.rows[0][1])
        assertEquals("选项E", exported.rows[0][6])
    }
}
