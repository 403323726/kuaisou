package com.meadow.tools.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionParserTest {
    @Test
    fun splitsOptionsMergedIntoSingleOcrLine() {
        val split = QuestionParser.splitGluedOptions("A.绝缘B.接地C.短路")
        assertEquals(
            listOf('A' to "绝缘", 'B' to "接地", 'C' to "短路"),
            split
        )
    }

    @Test
    fun splitsOptionsWithSpacesAndChineseSeparators() {
        val split = QuestionParser.splitGluedOptions("A、 绝缘 B、 接地 C、 短路")
        assertEquals(
            listOf('A' to "绝缘", 'B' to "接地", 'C' to "短路"),
            split
        )
    }

    @Test
    fun footerStopLinesArePreciseAndDoNotMatchStems() {
        assertTrue(QuestionParser.isFooterStopLine("上一题"))
        assertTrue(QuestionParser.isFooterStopLine("下一题"))
        assertTrue(QuestionParser.isFooterStopLine("X 30/1173"))
        assertTrue(QuestionParser.isFooterStopLine("☆"))
        assertTrue(QuestionParser.isFooterStopLine("已做题"))
        assertTrue(QuestionParser.isFooterStopLine("上一题 下一题"))
        assertFalse(QuestionParser.isFooterStopLine("依据线路安规，工作票填写如有错、漏字需要修改时，应使用（），字迹应清楚。"))
        assertFalse(QuestionParser.isFooterStopLine("上一题做错后应如何修改工作票"))
    }

    @Test
    fun answerFeedbackPageIsDetectedButNormalQuestionIsNot() {
        val examFeedback = "单选108、依据变电安规，装、拆接地线导体端均应使用绝缘棒和戴（）。 " +
            "A 绝缘手套 | 正确答案B 您选择B | 本人作答：1次正确率：100.0% | 全站作答：297495次正确率：92.37% | 试题详解"
        assertTrue(QuestionParser.hasAnswerFeedback(examFeedback))
        assertTrue(QuestionParser.hasAnswerFeedback("正确答案：C 答案解析：依据安规..."))
        assertFalse(QuestionParser.hasAnswerFeedback("单选35、依据线路安规，工作票填写如有错、漏字需要修改时，应使用（）。 A 修正液修改 B 附纸修改 C 规范的符号 D 备注修改"))
        // 题干本身提到“正确答案”但没有作答/解析上下文时，不应判为反馈页。
        assertFalse(QuestionParser.hasAnswerFeedback("依据安规，以下关于正确答案的说法，正确的是（ ）。 A 甲 B 乙"))
    }

    @Test
    fun inferredLettersAnchorToExplicitLetters() {
        // Two icon-only rows before explicit C/D (real 答题宝 answered state: ✕ 规范, ✓ 合格).
        assertEquals(listOf('A', 'B', 'C', 'D'), QuestionParser.inferLetters(listOf(null, null, 'C', 'D')))
        // First option row missed entirely: lone icon row before C must be B, not A.
        assertEquals(listOf('B', 'C', 'D'), QuestionParser.inferLetters(listOf(null, 'C', 'D')))
        // Explicit C was lost by OCR; D still anchors the preceding rows.
        assertEquals(listOf('A', 'B', 'C', 'D'), QuestionParser.inferLetters(listOf('A', 'B', null, 'D')))
        // Trailing rows continue after the last explicit letter.
        assertEquals(listOf('A', 'B', 'C'), QuestionParser.inferLetters(listOf('A', 'B', null)))
        // No explicit letters at all: plain A/B/C sequence.
        assertEquals(listOf('A', 'B'), QuestionParser.inferLetters(listOf(null, null)))
        // Explicit letters are trusted as-is.
        assertEquals(listOf('C', 'D'), QuestionParser.inferLetters(listOf('C', 'D')))
    }
}
