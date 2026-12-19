package com.meadow.tools.domain

import com.meadow.tools.data.AiSuggestion
import com.meadow.tools.data.Option
import com.meadow.tools.data.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerMapperTest {
    private val screen = ScreenQuestion(
        stem = "判断下列说法是否正确",
        options = listOf(
            ScreenOption('A', "错误", null),
            ScreenOption('B', "正确", null)
        ),
        fullText = "判断下列说法是否正确 A. 错误 B. 正确",
        rawOcr = "",
        fingerprint = "fp"
    )

    @Test
    fun bankAnswerMapsByTextWhenScreenOptionsAreReordered() {
        val question = Question(
            id = 1,
            libId = 1,
            qtype = "单选",
            stem = "判断下列说法是否正确",
            options = listOf(Option('A', "正确"), Option('B', "错误")),
            answerNorm = "A",
            rawAnswer = "A",
            row = 1
        )
        val mapped = AnswerMapper.mapBankAnswer(question, screen)
        assertEquals("B", mapped.letters)
        assertEquals(listOf("正确"), mapped.texts)
    }

    @Test
    fun judgmentTextMapsToYesNoOptions() {
        val question = Question(
            id = 1,
            libId = 1,
            qtype = "判断",
            stem = "判断下列说法是否正确",
            options = emptyList(),
            answerNorm = "错误",
            rawAnswer = "错误",
            row = 1
        )
        val mapped = AnswerMapper.mapBankAnswer(question, screen)
        assertEquals("A", mapped.letters)
    }

    @Test
    fun aiAnswerRejectsUnknownLettersButKeepsTexts() {
        val mapped = AnswerMapper.mapAiAnswer(
            AiSuggestion(letters = "Z", answerTexts = listOf("正确"), confidence = 0.9f),
            screen
        )
        assertEquals("B", mapped.letters)
        assertTrue(mapped.texts.contains("正确"))
        assertFalse(AnswerMapper.semanticallyEqual("正确", "错误"))
    }

    private val voltageScreen = ScreenQuestion(
        stem = "低电压：用于配电的交流系统中()的电压等级",
        options = listOf(
            ScreenOption('A', "220V以下", null),
            ScreenOption('B', "220V及以下", null),
            ScreenOption('C', "1000V以下", null),
            ScreenOption('D', "1000V及以下", null)
        ),
        fullText = "",
        rawOcr = "",
        fingerprint = "fp-voltage"
    )

    private fun voltageQuestion(answer: String) = Question(
        id = 1, libId = 1, qtype = "单选题",
        stem = "低电压：用于配电的交流系统中()的电压等级",
        options = listOf(
            Option('A', "220V以下"),
            Option('B', "220V及以下"),
            Option('C', "1000V以下"),
            Option('D', "1000V及以下")
        ),
        answerNorm = answer, rawAnswer = answer, row = 1
    )

    @Test
    fun nearDuplicateOptionsMapToSingleBestScreenOption() {
        // "1000V及以下" also matches "1000V以下" with similarity 0.875; a single-choice
        // answer must still return only D, not CD.
        val mapped = AnswerMapper.mapBankAnswer(voltageQuestion("D"), voltageScreen)
        assertEquals("D", mapped.letters)
        assertEquals(listOf("1000V及以下"), mapped.texts)
    }

    @Test
    fun multiSelectNearDuplicatesStayOneToOne() {
        val mapped = AnswerMapper.mapBankAnswer(voltageQuestion("AC"), voltageScreen)
        assertEquals("AC", mapped.letters)
    }

    @Test
    fun aiAnswerNearDuplicateTextPicksOnlyBestMatch() {
        val mapped = AnswerMapper.mapAiAnswer(
            AiSuggestion(letters = "", answerTexts = listOf("1000V及以下"), confidence = 0.9f),
            voltageScreen
        )
        assertEquals("D", mapped.letters)
        assertEquals(listOf("1000V及以下"), mapped.texts)
    }

    @Test
    fun garbledCorrectOptionFallsBackToBankLetterAnchor() {
        // Real case: bank answer D "审核合格且经批准" OCR'd as garbage; A "审核合格" is a
        // coincidental substring of the answer text and must not steal the mapping.
        val screen = ScreenQuestion(
            stem = "工作票由设备运维管理单位签发",
            options = listOf(
                ScreenOption('A', "审核合格", null),
                ScreenOption('B', "授权", null),
                ScreenOption('C', "批准", null),
                ScreenOption('D', "ムス北ル t元 マ", null)
            ),
            fullText = "",
            rawOcr = "",
            fingerprint = "fp-garbled"
        )
        val question = Question(
            id = 1, libId = 1, qtype = "单选题",
            stem = "工作票由设备运维管理单位签发",
            options = listOf(
                Option('A', "审核合格"), Option('B', "授权"),
                Option('C', "批准"), Option('D', "审核合格且经批准")
            ),
            answerNorm = "D", rawAnswer = "D", row = 1
        )
        val mapped = AnswerMapper.mapBankAnswer(question, screen)
        assertEquals("D", mapped.letters)
        // 乱码屏幕文本不入答案文本：用题库原文，便于展示与无障碍按文本自动点击。
        assertEquals(listOf("审核合格且经批准"), mapped.texts)
    }

    @Test
    fun highlightUsesExactTextBeforeLetters() {
        val answer = AnswerPresentation(
            sessionId = 1, generation = 1, source = AnswerSource.QUESTION_BANK,
            origin = AnswerOrigin.LOCAL_BANK, letters = "CD", texts = listOf("1000V及以下"),
            stem = "", options = voltageScreen.options, confidence = 1f
        )
        // Even if letters somehow carried a stray C, only the exact text row is highlighted.
        assertEquals(setOf('D'), AnswerMapper.correctOptionLetters(voltageScreen.options, answer))
    }

    @Test
    fun highlightFallsBackToLettersWhenTextsAreUnusable() {
        val options = listOf(
            ScreenOption('A', "审核合格", null),
            ScreenOption('B', "授权", null),
            ScreenOption('C', "批准", null),
            ScreenOption('D', "审核合格且经批准", null)
        )
        val answer = AnswerPresentation(
            sessionId = 1, generation = 1, source = AnswerSource.QUESTION_BANK,
            origin = AnswerOrigin.LOCAL_BANK, letters = "D", texts = listOf("ムス北ル t元 マ"),
            stem = "", options = options, confidence = 1f
        )
        assertEquals(setOf('D'), AnswerMapper.correctOptionLetters(options, answer))
    }

    @Test
    fun displayLettersUseCanonicalLibraryAnswerSoYellowAndHighlightMatch() {
        // Q510 实机：屏幕 OCR 把折行拆成 6 项，映射出 AEF；面板展示的是题库 4 个选项，
        // 旧逻辑黄字 AEF 与紫色高亮 ACD 不一致。规范展示必须使用题库答案 ACD。
        val libraryOptions = listOf(
            ScreenOption('A', "装设接地线应先接接地端，后接导体端，接地线应接触良好，连接应可靠", null),
            ScreenOption('B', "装设接地线应先接导体端，后接接地端，接地线应接触良好，连接应可靠", null),
            ScreenOption('C', "装、拆接地线导体端均应使用绝缘棒和戴绝缘手套", null),
            ScreenOption('D', "人体不得碰触接地线或未接地的导线，以防止触电", null)
        )
        val answer = AnswerPresentation(
            sessionId = 1, generation = 1, source = AnswerSource.QUESTION_BANK,
            origin = AnswerOrigin.LOCAL_BANK, letters = "AEF",
            texts = listOf("装设接地线应先接接地端，后接导体端，接地线应接", "装、拆接地线导体端均应使用绝缘棒和戴", "人体不得碰触接地线或未接地的导线，以"),
            stem = "依据变电安规，装拆接地线，以下做法正确的是（ ）。",
            options = libraryOptions, confidence = 0.96f,
            libraryStem = "依据变电安规，装拆接地线，以下做法正确的是（ ）。",
            libraryOptions = libraryOptions, libraryAnswer = "ACD"
        )
        assertEquals("ACD", AnswerMapper.displayAnswerLetters(answer))
        assertEquals("ACD", AnswerMapper.displayAnswerText(answer))
        assertEquals(setOf('A', 'C', 'D'), AnswerMapper.highlightOptionLetters(libraryOptions, answer))
    }

    @Test
    fun judgeAnswerWithGarbledNoOptionStillMapsAndHighlightsB() {
        val question = Question(
            id = 9, libId = 1, qtype = "判断题",
            stem = "2024年5月1日凌晨1时57分，梅州至大埔高速公路东延线发生塌方灾害。",
            options = emptyList(), answerNorm = "错", rawAnswer = "错", row = 9
        )
        val judgeScreen = ScreenQuestion(
            stem = question.stem,
            options = listOf(ScreenOption('A', "是", null), ScreenOption('B', "香", null)),
            fullText = "", rawOcr = "", fingerprint = "fp-judge"
        )
        val mapped = AnswerMapper.mapBankAnswer(question, judgeScreen)
        assertEquals("B", mapped.letters)
        val answer = AnswerPresentation(
            sessionId = 1, generation = 1, source = AnswerSource.QUESTION_BANK,
            origin = AnswerOrigin.LOCAL_BANK, letters = mapped.letters, texts = mapped.texts,
            stem = judgeScreen.stem, options = judgeScreen.options, confidence = 1f,
            libraryStem = question.stem, libraryOptions = emptyList(), libraryAnswer = "错"
        )
        assertEquals("B", AnswerMapper.displayAnswerLetters(answer))
        assertEquals(setOf('B'), AnswerMapper.highlightOptionLetters(judgeScreen.options, answer))
    }

    @Test
    fun judgeAnswerWithUnreadableOptionsUsesStandardPosition() {
        val options = listOf(ScreenOption('A', "春", null), ScreenOption('B', "舌", null))
        val wrong = AnswerPresentation(
            sessionId = 1, generation = 1, source = AnswerSource.QUESTION_BANK,
            origin = AnswerOrigin.LOCAL_BANK, letters = "", texts = listOf("错"),
            stem = "", options = options, confidence = 1f,
            libraryOptions = emptyList(), libraryAnswer = "错"
        )
        assertEquals("B", AnswerMapper.displayAnswerLetters(wrong))
        assertEquals(setOf('B'), AnswerMapper.highlightOptionLetters(options, wrong))

        val right = wrong.copy(texts = listOf("对"), libraryAnswer = "对")
        assertEquals("A", AnswerMapper.displayAnswerLetters(right))
        assertEquals(setOf('A'), AnswerMapper.highlightOptionLetters(options, right))
    }

    @Test
    fun judgeAnswerWithYesNoOptionsGarbledOnlyOneSide() {
        val question = Question(
            id = 10, libId = 1, qtype = "判断题", stem = "判断",
            options = emptyList(), answerNorm = "对", rawAnswer = "对", row = 10
        )
        val judgeScreen = ScreenQuestion(
            stem = "判断",
            options = listOf(ScreenOption('A', "杏", null), ScreenOption('B', "否", null)),
            fullText = "", rawOcr = "", fingerprint = "fp-judge-2"
        )
        val mapped = AnswerMapper.mapBankAnswer(question, judgeScreen)
        assertEquals("A", mapped.letters)
    }
}
