package com.meadow.tools.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionIdentityTest {
    private fun screen(stem: String, vararg options: String): ScreenQuestion = ScreenQuestion(
        stem = stem,
        options = options.mapIndexed { i, t -> ScreenOption(('A'.code + i).toChar(), t, null) },
        fullText = "", rawOcr = "", fingerprint = "fp"
    )

    @Test
    fun sameQuestionToleratesTrailingOptionNoise() {
        val a = screen("依据变电安规，验电时，以下做法正确的是（ ）。", "应使用相应电压等级且合格的接触式验电器", "在装设接地线处对其中一相验电", "验电前应先在有电设备上试验", "确认验电器良好")
        val b = screen("依据变电安规，验电时，以下做法正确的是（ ）。", "应使用相应电压等级且合格的接触式验电器", "在装设接地线处对其中一相验电", "验电前应先在有电设备上试验", "确认验电器良好 P")
        assertTrue(QuestionIdentity.sameQuestion(a, b))
    }

    @Test
    fun sameQuestionToleratesStemOcrOneCharNoise() {
        val a = screen("依据变电安规，各类作业人员应被告知其作业现场和工作岗位存在的危险因素、防范措施及（ ）。", "事故紧急处理措施", "紧急救护措施", "应急预案", "逃生方法")
        val b = screen("依据变电安规，各类作业人员应被告知其作业现场和工作岗位存在的危险因素、防范措施及（ ）。", "事故紧急处理措施", "紧急救护措施", "应急预案", "逃生方法")
        assertEquals(a.stem, b.stem)
        assertTrue(QuestionIdentity.sameQuestion(a, b))
    }

    @Test
    fun differentQuestionsWithSharedPrefixAreNotSame() {
        val a = screen("依据变电安规，第一种工作票所列工作地点超过两个，可采用总工作票和分工作票。总、分工作票应由（ ）签发。", "值班调控人员和工作票签发人", "同一个工作票签发人", "工作票签发人和工作负责人", "不同的工作票签发人")
        val b = screen("依据变电安规，第一种工作票应在工作前一日预先送达运维人员，可（ ）。", "直接送达", "通过传真传送", "通过电话传达", "通过局域网传送")
        assertFalse(QuestionIdentity.sameQuestion(a, b))
    }

    @Test
    fun sameQuestionToleratesOptionLetterMissingAndOptionMergedIntoStem() {
        // 第 516 题的选项抖动：有时识别到 A 字母（4 个选项），有时 A 漏识别，
        // A 的文字被并进题干（3 个选项）。
        val withLetter = screen(
            "依据变电安规，工作票可由（）签发。",
            // OCR 在 4 选项帧里把 A/D 的尾部截短，模拟真实日志。
            "经设备运维管理单位审核合格且经批 准",
            "设备运维管理单位",
            "电力调度控制中心",
            "经设备运维管理单位审核合格且经批 准"
        )
        val missingLetter = screen(
            "依据变电安规，工作票可由（）签发。经设备运维管理单位审核合格且经批准的检修单位",
            "设备运维管理单位",
            "电力调度控制中心",
            "经设备运维管理单位审核合格且经批 准"
        )
        assertTrue(QuestionIdentity.sameQuestion(withLetter, missingLetter))
    }

    @Test
    fun sharedStemPrefixWithUnrelatedExtraClauseIsNotSame() {
        val a = screen(
            "依据变电安规，工作票可由（）签发。",
            "经设备运维管理单位审核合格且经批准的检修单位",
            "设备运维管理单位",
            "电力调度控制中心",
            "经设备运维管理单位审核合格且经批准的基建单位"
        )
        val b = screen(
            "依据变电安规，工作票可由（）签发。以下说法错误的是",
            "经设备运维管理单位审核合格且经批准的检修单位",
            "设备运维管理单位",
            "电力调度控制中心",
            "经设备运维管理单位审核合格且经批准的基建单位"
        )
        assertFalse(QuestionIdentity.sameQuestion(a, b))
    }

    @Test
    fun sameStemWithCompletelyDifferentOptionsIsNotSame() {
        val single = screen("依据配电安规，在原工作票的停电及安全措施范围内增加工作任务时，应（ ）。", "由工作负责人征得工作班成员同意", "由工作负责人征得工作票签发人和工作许可人同意", "在工作票上增填工作项目", "在工作票上增填安全措施")
        val other = screen("依据配电安规，在原工作票的停电及安全措施范围内增加工作任务时，应（ ）。", "直接送达", "通过传真传送", "通过电话传达", "通过局域网传送")
        assertFalse(QuestionIdentity.sameQuestion(single, other))
    }
}
