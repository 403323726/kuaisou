package com.meadow.tools.domain

import com.meadow.tools.data.AiSuggestion
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.Option
import com.meadow.tools.data.Question
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SolveRouterTest {
    private val screen = ScreenQuestion(
        stem = "以下哪项属于接地方式？",
        options = listOf(
            ScreenOption('A', "接地", null),
            ScreenOption('B', "绝缘", null),
            ScreenOption('C', "短路", null)
        ),
        fullText = "以下哪项属于接地方式？ A. 接地 B. 绝缘 C. 短路",
        rawOcr = "以下哪项属于接地方式？",
        fingerprint = "fp1"
    )

    private val request = SolveRequest(
        sessionId = 1,
        generation = 1,
        question = screen,
        source = AnswerSource.QUESTION_BANK
    )

    private fun bankQuestion() = Question(
        id = 1,
        libId = 1,
        qtype = "单选",
        stem = "以下哪项属于接地方式",
        options = listOf(Option('A', "绝缘"), Option('B', "接地"), Option('C', "短路")),
        answerNorm = "B",
        rawAnswer = "B",
        row = 1
    )

    @Test
    fun bankHitNeverCallsAiEvenWithFallbackEnabled() = runBlocking {
        var aiCalls = 0
        val router = SolveRouter(
            bank = { BankMatch(bankQuestion(), 1f, "exact") },
            course = { emptyList() },
            ai = object : AiLookup {
                override val isAvailable = true
                override suspend fun answer(question: ScreenQuestion, context: String?): AiSuggestion {
                    aiCalls++
                    return AiSuggestion(letters = "A", confidence = 0.9f)
                }
            }
        )
        val outcome = router.resolve(request, AppSettings(bankAiFallback = true))
        assertEquals(0, aiCalls)
        assertTrue(outcome is SolveOutcome.Hit)
        outcome as SolveOutcome.Hit
        assertEquals(AnswerOrigin.LOCAL_BANK, outcome.origin)
        // The bank option B is "接地", which is screen option A. Semantic mapping must win.
        assertEquals("A", outcome.letters)
    }

    @Test
    fun bankMissFallsBackToAiOnlyWhenEnabled() = runBlocking {
        var aiCalls = 0
        val router = SolveRouter(
            bank = { null },
            course = { emptyList() },
            ai = object : AiLookup {
                override val isAvailable = true
                override suspend fun answer(question: ScreenQuestion, context: String?): AiSuggestion {
                    aiCalls++
                    return AiSuggestion(letters = "A", answerTexts = listOf("接地"), confidence = 0.8f)
                }
            }
        )
        val outcome = router.resolve(request, AppSettings(bankAiFallback = true))
        assertEquals(1, aiCalls)
        assertTrue(outcome is SolveOutcome.Hit)
        assertEquals(AnswerOrigin.AI_FALLBACK, (outcome as SolveOutcome.Hit).origin)

        val disabled = router.resolve(request, AppSettings(bankAiFallback = false))
        assertEquals(1, aiCalls)
        assertTrue(disabled is SolveOutcome.Miss)
    }

    @Test
    fun coursewarePassesLocalChunksToAi() = runBlocking {
        var receivedContext: String? = ""
        val router = SolveRouter(
            bank = { null },
            course = { listOf(CourseChunkHit(com.meadow.tools.data.Chunk(libId = 1, idx = 0, heading = "接地", text = "接地方式包括保护接地"), 1f)) },
            ai = object : AiLookup {
                override val isAvailable = true
                override suspend fun answer(question: ScreenQuestion, context: String?): AiSuggestion {
                    receivedContext = context
                    return AiSuggestion(letters = "A", confidence = 0.9f)
                }
            }
        )
        val courseRequest = request.copy(source = AnswerSource.COURSEWARE)
        val outcome = router.resolve(courseRequest, AppSettings())
        assertTrue(outcome is SolveOutcome.Hit)
        assertTrue(receivedContext?.contains("保护接地") == true)
        assertEquals(AnswerOrigin.COURSEWARE_AI, (outcome as SolveOutcome.Hit).origin)
    }

    @Test
    fun coursewareWithoutModelReportsConfigurationError() = runBlocking {
        val router = SolveRouter(
            bank = { null },
            course = { emptyList() },
            ai = object : AiLookup {
                override val isAvailable = false
                override suspend fun answer(question: ScreenQuestion, context: String?) = AiSuggestion(error = "未配置模型")
            }
        )
        val outcome = router.resolve(request.copy(source = AnswerSource.COURSEWARE), AppSettings())
        assertTrue(outcome is SolveOutcome.Error)
    }
}
