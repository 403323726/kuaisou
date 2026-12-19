package com.meadow.tools.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiClientTest {
    @Test
    fun extractsJsonBlockFromCodeFence() {
        val text = "```json\n{\"answer\":\"AC\",\"confidence\":0.8}\n```"
        assertEquals("{\"answer\":\"AC\",\"confidence\":0.8}", AiClient.extractJsonObject(text))
    }

    @Test
    fun handlesBracesInsideStrings() {
        val text = "prefix {\"answer\":\"A\",\"reason\":\"使用 {x} 表示\"} suffix"
        assertEquals("{\"answer\":\"A\",\"reason\":\"使用 {x} 表示\"}", AiClient.extractJsonObject(text))
    }

    @Test
    fun returnsNullForNonJson() {
        assertNull(AiClient.extractJsonObject("not json"))
    }

    @Test
    fun parsesVisionExtractionAndAssignsLetters() {
        val result = AiClient.parseVisionQuestion(
            """{"is_question":true,"type":"single","stem":"以下哪项正确？","options":[{"text":"甲"},{"text":"乙"}],"confidence":0.91}"""
        )
        assertNull(result.error)
        assertEquals("以下哪项正确？", result.stem)
        assertEquals(listOf("A" to "甲", "B" to "乙"), result.options.map { it.letter.toString() to it.text })
        assertEquals("single", result.type)
        assertEquals(0.91f, result.confidence, 0.001f)
    }

    @Test
    fun visionRejectsNonQuestionAndIncompleteOptions() {
        assertEquals("未识别到题目", AiClient.parseVisionQuestion("""{"is_question":false}""").error)
        assertNotNull(AiClient.parseVisionQuestion("""{"is_question":true,"type":"single","stem":"题干","options":[],"confidence":0.9}""").error)
    }

    @Test
    fun visionAcceptsJudgeWithoutOptions() {
        val result = AiClient.parseVisionQuestion(
            """{"is_question":true,"type":"judge","stem":"我国最高监察机关是国家监察委员会。","options":[],"confidence":0.8}"""
        )
        assertNull(result.error)
        assertEquals("judge", result.type)
        assertTrue(result.isValid)
    }

    @Test
    fun visionRequiresExplicitImageCapability() = kotlinx.coroutines.runBlocking {
        val config = AiRequestConfig(
            providerName = "CUSTOM",
            modelName = "text-only",
            baseUrl = "http://127.0.0.1:9/v1",
            apiKey = "k",
            supportsImage = false
        )
        val result = AiClient().extractQuestionFromImage(config, byteArrayOf(1, 2, 3))
        assertFalse(result.isValid)
        assertTrue(result.error!!.contains("支持图片"))
    }

    @Test
    fun visionAcceptsOptionsObjectAndSorts() {
        val result = AiClient.parseVisionQuestion(
            """{"is_question":true,"type":"multiple","stem":"多选题","options":{"B":"第二项","A":"第一项"},"confidence":0.8}"""
        )
        assertNull(result.error)
        assertEquals(listOf("第一项", "第二项"), result.options.map { it.text })
    }

    @Test
    fun answerPromptCarriesQuestionTypeSoAiDoesNotTreatMultiAsSingle() {
        val question = com.meadow.tools.domain.ScreenQuestion(
            stem = "依据线路安规，各类作业人员有权拒绝（ ）。",
            options = listOf("A" to "违章指挥", "B" to "强令冒险作业", "C" to "危险作业", "D" to "有害工作")
                .map { (letter, text) -> com.meadow.tools.domain.ScreenOption(letter[0], text, null) },
            fullText = "",
            rawOcr = "",
            fingerprint = "",
            questionType = "多选题"
        )
        val prompt = AiClient().buildUserPrompt(question, null)
        assertTrue(prompt.contains("题型：多选题"))
        assertTrue(prompt.contains("多选题必须选全所有正确选项"))
        assertTrue(prompt.contains("A. 违章指挥"))
    }
}
