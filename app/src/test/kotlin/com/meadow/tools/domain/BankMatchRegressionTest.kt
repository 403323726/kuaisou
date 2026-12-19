package com.meadow.tools.domain

import com.meadow.tools.data.Option
import com.meadow.tools.data.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Synthetic regression coverage for whole-OCR bank matching and for the
 * document-scoring fallback used when a parsed stem is only a prefix.
 */
class BankMatchRegressionTest {
    private fun question(
        row: Int,
        qtype: String,
        stem: String,
        options: List<String>,
        answer: String
    ): Question = Question(
        id = row.toLong(),
        libId = 1,
        qtype = qtype,
        stem = stem,
        options = options.mapIndexed { i, text ->
            Option(('A'.code + i).toChar(), text)
        },
        answerNorm = answer,
        rawAnswer = answer,
        row = row
    )

    private val rows: List<Question> = listOf(
        question(
            1, "单选",
            "安全生产责任制要求生产经营单位的主要负责人对本单位的安全生产工作负什么责任（ ）。",
            listOf("全面负责", "部分负责", "间接负责", "不承担责任"), "A"
        ),
        question(
            2, "单选",
            "在电气设备上工作，保证安全的组织措施包括下列哪一项（ ）。",
            listOf("工作票制度", "设备检修制度", "工器具保管制度", "设备报废制度"), "A"
        ),
        question(
            3, "单选",
            "进入作业现场，作业人员应当正确佩戴和使用（ ）。",
            listOf("劳动防护用品", "专用工具", "通讯设备", "应急照明"), "A"
        ),
        question(
            4, "单选",
            "发现有人触电时，首先应当采取的措施是（ ）。",
            listOf("迅速切断电源", "立即用手拉开触电者", "拨打急救电话", "进行人工呼吸"), "A"
        ),
        // A short prefix question. It has no options, so a four-option screen
        // cannot match it through the exact-stem fast path.
        question(
            5, "判断",
            "工作票应由哪一类人员签发（ ）。",
            emptyList(), "A"
        ),
        question(
            6, "单选",
            "工作票应由哪一类人员签发（ ）。根据工作票制度，下列人员中符合签发条件的是（ ）。",
            listOf(
                "经设备运维管理单位审核合格且经批准的检修单位",
                "设备运维管理单位",
                "电力调度控制中心",
                "工作负责人"
            ),
            "A"
        )
    )

    private val snapshot = BankSnapshot(rows)

    private fun screenOptions(q: Question): List<ScreenOption> =
        q.options.map { ScreenOption(it.letter, it.text, null) }

    private fun fullText(examNo: Int, q: Question): String =
        "$examNo、${q.stem} ${q.options.joinToString(" ") { it.text }}"

    @Test
    fun fullOcrTextMatchesTheRightBankRow() {
        for (q in rows.take(4)) {
            val examNo = 20 + q.row
            val hit = snapshot.match(
                rawStem = "$examNo、${q.stem}",
                fullText = fullText(examNo, q),
                screenOptions = screenOptions(q),
                matchText = fullText(examNo, q)
            )
            assertNotNull("question ${q.row} should match itself", hit)
            assertEquals("question ${q.row} matched another row", q.row, hit!!.question.row)
            assertEquals("question ${q.row} answer", q.answerNorm, hit.question.answerNorm)
        }
    }

    @Test
    fun docFallbackFindsFullQuestionWhenStemWasCutToPrefix() {
        val prefix = rows.first { it.row == 5 }
        val expected = rows.first { it.row == 6 }
        val examNo = 97
        val screen = screenOptions(expected)
        val hit = snapshot.match(
            rawStem = "$examNo、${prefix.stem}",
            fullText = fullText(examNo, expected),
            screenOptions = screen,
            matchText = fullText(examNo, expected)
        )
        assertNotNull("document fallback should find the full question", hit)
        assertEquals("prefix row should not shadow the full question", expected.row, hit!!.question.row)
        assertEquals("document fallback answer", expected.answerNorm, hit.question.answerNorm)
        assertTrue("expected a document-scored or exact match", hit.kind == "doc" || hit.kind == "exact")
    }
}
