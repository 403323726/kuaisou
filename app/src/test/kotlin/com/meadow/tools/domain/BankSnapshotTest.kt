package com.meadow.tools.domain

import com.meadow.tools.data.Option
import com.meadow.tools.data.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankSnapshotTest {
    private fun q(id: Long, stem: String) = Question(
        id = id, libId = 1, qtype = "单选", stem = stem,
        options = listOf(Option('A', "选项一"), Option('B', "选项二")),
        answerNorm = "A", rawAnswer = "A", row = id.toInt()
    )

    private fun choice(
        id: Long,
        stem: String,
        texts: List<String>,
        answer: String,
        qtype: String = "单选题"
    ) = Question(
        id = id, libId = 1, qtype = qtype, stem = stem,
        options = texts.mapIndexed { i, t -> Option(('A'.code + i).toChar(), t) },
        answerNorm = answer, rawAnswer = answer, row = id.toInt()
    )

    private fun judge(id: Long, stem: String, answer: String) = Question(
        id = id, libId = 1, qtype = "判断题", stem = stem,
        options = emptyList(), answerNorm = answer, rawAnswer = answer, row = id.toInt()
    )

    private fun screen(vararg texts: String) =
        texts.mapIndexed { i, t -> ScreenOption(('A'.code + i).toChar(), t, null) }

    private val safetyOptions = listOf("事故紧急处理措施", "紧急救护措施", "应急预案", "逃生方法")
    private val workTicketOptions = listOf(
        "值班调控人员和工作票签发人", "同一个工作票签发人", "工作票签发人和工作负责人", "不同的工作票签发人"
    )

    @Test
    fun exactAndContainsMatch() {
        val snapshot = BankSnapshot(listOf(q(1, "以下哪项属于保护接地方式")))
        val exact = snapshot.match("以下哪项属于保护接地方式")
        assertNotNull(exact)
        assertTrue(exact!!.confidence == 1f)
        val contains = snapshot.match("题目：以下哪项属于保护接地方式（ ）")
        assertNotNull(contains)
    }

    @Test
    fun fuzzyMatchToleratesOcrNoise() {
        val snapshot = BankSnapshot(listOf(q(1, "以下哪项属于保护接地方式")))
        val fuzzy = snapshot.match("以下哪项属于保护接地方试")
        assertNotNull(fuzzy)
    }

    @Test
    fun unrelatedTextDoesNotMatch() {
        val snapshot = BankSnapshot(listOf(q(1, "以下哪项属于保护接地方式")))
        assertNull(snapshot.match("请选择一个完全不同的题目内容"))
        assertNull(snapshot.match(""))
    }

    @Test
    fun fullSingleStemBeatsShorterJudgmentPrefix() {
        val full = "依据变电安规，第一种工作票所列工作地点超过两个，或有两个及以上不同的工作单位（班组）在一起工作时，" +
            "可采用总工作票和分工作票。总、分工作票应由（ ）签发。"
        val prefix = "依据变电安规，第一种工作票所列工作地点超过两个，或有两个及以上不同的工作单位（班组）在一起工作时，" +
            "可采用总工作票和分工作票。（ ）"
        val snapshot = BankSnapshot(
            listOf(
                choice(1, full, workTicketOptions, "B"),
                judge(2, prefix, "对")
            )
        )
        val hit = snapshot.match("116、$full", null, screen(*workTicketOptions.toTypedArray()))
        assertNotNull(hit)
        assertEquals(1L, hit!!.question.id)
        assertEquals("B", hit.question.answerNorm)
    }

    @Test
    fun fullSingleStemBeatsShorterMultiPrefixes() {
        val full = "依据变电安规，各类作业人员应被告知其作业现场和工作岗位存在的危险因素、防范措施及（ ）。"
        val shortMulti = "依据变电安规，各类作业人员应被告知其作业现场和工作岗位（ ）。"
        val snapshot = BankSnapshot(
            listOf(
                choice(1, full, safetyOptions, "A"),
                choice(2, shortMulti, listOf("存在的危险因素", "反事故措施", "防范措施", "事故紧急处理措施"), "ACD", "多选题")
            )
        )
        val hit = snapshot.match("97、$full", null, screen(*safetyOptions.toTypedArray()))
        assertNotNull(hit)
        assertEquals(1L, hit!!.question.id)
    }

    @Test
    fun shortMultiDoesNotStealLongSingleAndOptionsChooseTheRightOne() {
        val shortMulti = "依据变电安规，在原工作票的停电及安全措施范围内增加工作任务时，应（ ）。"
        val longSingle = "依据变电安规，在原工作票的停电及安全措施范围内增加工作任务时，应由工作负责人征得工作票签发人和（ ）同意，" +
            "并在工作票上增填工作项目。"
        val shortOptions = listOf("由工作负责人征得工作班成员同意", "由工作负责人征得工作票签发人和工作许可人同意", "在工作票上增填工作项目", "在工作票上增填安全措施")
        val longOptions = listOf("值班调控人员", "专责监护人", "工作许可人", "运维负责人")
        val snapshot = BankSnapshot(
            listOf(
                choice(1, shortMulti, shortOptions, "BC", "多选题"),
                choice(2, longSingle, longOptions, "C")
            )
        )
        val hitSingle = snapshot.match("119、$longSingle", null, screen(*longOptions.toTypedArray()))
        assertEquals(2L, hitSingle?.question?.id)
        val hitMulti = snapshot.match("520、$shortMulti", null, screen(*shortOptions.toTypedArray()))
        assertEquals(1L, hitMulti?.question?.id)
    }

    @Test
    fun judgmentScreenDoesNotMatchChoiceBankQuestion() {
        val choiceStem = "依据配电安规，可直接在地面操作的断路器（开关）、隔离开关（刀闸）的操作机构应（ ）。"
        val judgmentStem = "依据配电安规，可直接在地面操作的断路器（开关）、隔离开关（刀闸）的操作机构应悬挂" +
            "“禁止合闸，有人工作！”或“禁止合闸，线路有人工作！”的标示牌。（ ）"
        val snapshot = BankSnapshot(
            listOf(
                choice(1, choiceStem, listOf("隔离", "遮蔽", "拆除", "加锁"), "D"),
                judge(2, judgmentStem, "对")
            )
        )
        val hit = snapshot.match(judgmentStem, null, screen("是", "否"))
        assertNotNull(hit)
        assertEquals(2L, hit!!.question.id)
        // 即便题干前缀高度相似，也不能把 4 选项单选题配给“是/否”判断题。
        val choiceOnly = BankSnapshot(listOf(choice(1, choiceStem, listOf("隔离", "遮蔽", "拆除", "加锁"), "D")))
        assertNull(choiceOnly.match(judgmentStem, null, screen("是", "否")))
    }

    @Test
    fun optionsDisambiguateDuplicateExactStems() {
        val stem = "依据配电安规，工作完工后，应清扫整理现场，工作负责人（包括小组负责人）应（ ）。"
        val optionsA = listOf("检查工作地段的状况", "确认检修设备无遗留", "查明人员已撤离", "命令拆除接地线")
        val optionsB = listOf("工作内容", "人员分工", "带电部位", "现场安全措施")
        val snapshot = BankSnapshot(
            listOf(
                choice(1, stem, optionsA, "ABCD", "多选题"),
                choice(2, stem, optionsB, "ABCD", "多选题")
            )
        )
        assertEquals(1L, snapshot.match(stem, null, screen(*optionsA.toTypedArray()))?.question?.id)
        assertEquals(2L, snapshot.match(stem, null, screen(*optionsB.toTypedArray()))?.question?.id)
    }

    @Test
    fun questionNumberPrefixIsIgnoredForExactMatch() {
        val snapshot = BankSnapshot(listOf(choice(1, "依据变电安规，工作票由（ ）填写。", listOf("工作负责人", "工作许可人", "工作班成员"), "A")))
        val hit = snapshot.match("511、依据变电安规，工作票由（ ）填写。", null, screen("工作负责人", "工作许可人", "工作班成员"))
        assertNotNull(hit)
        assertEquals("exact", hit!!.kind)
        assertEquals(1L, hit.question.id)
    }

    // ---- 整段 OCR 文本检索（通用回退）：题干/选项切分被 UI 噪声干扰时仍能找回正题 ----

    @Test
    fun documentMatchingFindsQuestionWhenParsedStemIsOnlyTopChromeGarbage() {
        val q6 = choice(
            1, "依据线路安规，各类作业人员有权拒绝（ ）。",
            listOf("违章指挥", "强令冒险作业", "危险作业", "有害工作"), "AB", "多选题"
        )
        val q7 = choice(
            2, "依据线路安规，工作前，专责监护人应对被监护人员交代监护范围内的（ ）。",
            listOf("安全措施", "技术措施", "危险点", "安全注意事项"), "ACD", "多选题"
        )
        val snapshot = BankSnapshot(listOf(q6, q7))
        val hit = snapshot.match(
            rawStem = "P … 答题背题语音 园",
            fullText = "多选6、依据线路安规，各类作业人员有权拒绝（ ）。 A 违章指挥 B 强令冒险作业 C 危险作业 D 有害工作",
            screenOptions = screen("违章指挥", "强令冒险作业", "危险作业", "有害工作"),
            matchText = "多选6、依据线路安规，各类作业人员有权拒绝（）。 A 违章指挥 B 强令冒险作业 危险作业 D 有害工作"
        )
        assertNotNull(hit)
        assertEquals(1L, hit!!.question.id)
        assertEquals("AB", hit.question.answerNorm)
    }

    @Test
    fun documentMatchingFindsFullSingleWhenParserStemWasTruncatedToShorterJudgment() {
        val judgmentStem = "依据变电安规，第一种工作票所列工作地点超过两个，或有两个及以上不同的工作单位（班组）在一起工作时，" +
            "可采用总工作票和分工作票。（ ）"
        val singleStem = "依据变电安规，第一种工作票所列工作地点超过两个，或有两个及以上不同的工作单位（班组）在一起工作时，" +
            "可采用总工作票和分工作票。总、分工作票应由（ ）签发。"
        val singleOptions = listOf("值班调控人员和工作票签发人", "同一个工作票签发人", "工作票签发人和工作负责人", "不同的工作票签发人")
        val snapshot = BankSnapshot(
            listOf(
                choice(1, singleStem, singleOptions, "B"),
                judge(2, judgmentStem, "对")
            )
        )
        // 模拟解析器把题干截短成判断题前缀的情况；整段 matchText/屏幕选项仍是完整单选题。
        val hit = snapshot.match(
            rawStem = judgmentStem,
            fullText = singleStem + " " + singleOptions.joinToString(" "),
            screenOptions = screen(*singleOptions.toTypedArray()),
            matchText = "116、$singleStem ${singleOptions.joinToString(" ")}"
        )
        assertNotNull(hit)
        assertEquals(1L, hit!!.question.id)
        assertEquals("B", hit.question.answerNorm)
    }

    @Test
    fun documentMatchingDoesNotLetShortMultiPrefixStealSingleWithDifferentOptions() {
        val singleStem = "依据变电安规，在原工作票的停电及安全措施范围内增加工作任务时，应由工作负责人征得工作票签发人和（ ）同意，并在工作票上增填工作项目。"
        val singleOptions = listOf("值班调控人员", "专责监护人", "工作许可人", "运维负责人")
        val multiStem = "依据变电安规，在原工作票的停电及安全措施范围内增加工作任务时，应（ ）。"
        val multiOptions = listOf("由工作负责人征得工作班成员同意", "由工作负责人征得工作票签发人和工作许可人同意", "在工作票上增填工作项目", "在工作票上增填安全措施")
        val snapshot = BankSnapshot(
            listOf(
                choice(1, singleStem, singleOptions, "C"),
                choice(2, multiStem, multiOptions, "BC", "多选题")
            )
        )
        // 模拟解析器把完整单选题截成短多选题题干：题型/选项不一致，不能走精确命中；
        // 整段文档仍能找回完整单选题。
        val hit = snapshot.match(
            rawStem = multiStem,
            fullText = singleStem + " " + singleOptions.joinToString(" "),
            screenOptions = screen(*singleOptions.toTypedArray()),
            matchText = "119、$singleStem ${singleOptions.joinToString(" ")}"
        )
        assertNotNull(hit)
        assertEquals(1L, hit!!.question.id)
        assertEquals("C", hit.question.answerNorm)
    }

    @Test
    fun topChromeAndFooterWordsDoNotCreateAFalseHit() {
        val snapshot = BankSnapshot(
            listOf(
                choice(1, "依据线路安规，各类作业人员有权拒绝（ ）。", listOf("违章指挥", "强令冒险作业", "危险作业", "有害工作"), "AB", "多选题")
            )
        )
        // 只有页面按钮/底部统计，没有题目文本：不应命中。
        val hit = snapshot.match(
            rawStem = "答题背题语音",
            fullText = "提交答案 全选 上一题 下一题 分享 收藏 已做题",
            screenOptions = screen("提交答案", "全选"),
            matchText = "答题背题语音 提交答案 全选 上一题 下一题 分享 收藏 已做题"
        )
        assertNull(hit)
    }
}
