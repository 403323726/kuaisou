package com.meadow.tools.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionParserGeometryTest {
    @Test
    fun stripsExamQuestionNumberButNotDecimal() {
        assertEquals(
            "依据变电安规，各类作业人员应被告知其作业现场和工作岗位存在的危险因素、防范措施及（ ）。",
            QuestionParser.stripQuestionNumber("97、依据变电安规，各类作业人员应被告知其作业现场和工作岗位存在的危险因素、防范措施及（ ）。")
        )
        assertEquals("依据变电安规", QuestionParser.stripQuestionNumber("116、依据变电安规"))
        assertEquals("1.5倍安全距离", QuestionParser.stripQuestionNumber("1.5倍安全距离"))
        assertEquals("2024年5月1日", QuestionParser.stripQuestionNumber("2024年5月1日"))
    }

    @Test
    fun optionStartThresholdStaysAtSixtyPercentOfLineHeight() {
        // 实际测量：选项间距≈88-90px、行高≈70px（≈1.26×）；阈值必须是 0.6×（42px）才能切开。
        assertTrue(QuestionParser.optionGapThreshold(70) < 88)
        // 部分答题应用：题干/选项折行间距约 0.6–1.0×行高，先识别成多行，再由合并规则并回。
        assertTrue(QuestionParser.optionGapThreshold(39) <= 40)
    }

    @Test
    fun wrappedContinuationIsMergedButRealOptionGapIsNot() {
        // 部分答题应用 510：选项 A 折成两行（行内间距 40px、行高≈39px），选项之间 124px。
        assertTrue(QuestionParser.shouldMergeWrappedGap(gap = 40, lineHeight = 39, maxGap = 125, nextHasExplicitLetter = false))
        assertFalse(QuestionParser.shouldMergeWrappedGap(gap = 124, lineHeight = 39, maxGap = 125, nextHasExplicitLetter = false))
        // 部分答题应用：选项间距 88px、行高≈73px、最大间距 90px —— 不应被合并。
        assertFalse(QuestionParser.shouldMergeWrappedGap(gap = 88, lineHeight = 73, maxGap = 90, nextHasExplicitLetter = false))
        // 下一行有显式字母（A/B/C…）时绝不当作续行合并。
        assertFalse(QuestionParser.shouldMergeWrappedGap(gap = 20, lineHeight = 40, maxGap = 120, nextHasExplicitLetter = true))
    }
}
