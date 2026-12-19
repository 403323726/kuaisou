package com.meadow.tools.data

import com.meadow.tools.core.Nlp
import com.meadow.tools.domain.ScreenQuestion
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

data class AiRequestConfig(
    val providerName: String,
    val modelName: String,
    val baseUrl: String,
    val apiKey: String,
    /** For catalog models this comes from models.dev input modalities; for CUSTOM it is user-marked. */
    val supportsImage: Boolean = false
) {
    val isValid: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && modelName.isNotBlank()
}

data class AiSuggestion(
    val letters: String = "",
    val answerTexts: List<String> = emptyList(),
    val confidence: Float = 0f,
    val reason: String = "",
    val error: String? = null,
    val providerName: String = "",
    val modelName: String = ""
) {
    val isValid: Boolean get() = error == null && (letters.isNotBlank() || answerTexts.isNotEmpty())
}

/** Result of the optional image-to-question extraction call; it never contains a guessed final answer. */
data class AiExtractedQuestion(
    val stem: String = "",
    val options: List<Option> = emptyList(),
    val type: String = "",
    val confidence: Float = 0f,
    val rawText: String = "",
    val error: String? = null
) {
    val isValid: Boolean get() = error == null && stem.isNotBlank() && (options.size >= 2 || type in setOf("judge", "fill"))
}

/** Universal OpenAI-compatible chat client used by bank fallback, courseware solving and optional vision extraction. */
class AiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun answer(
        config: AiRequestConfig,
        question: ScreenQuestion,
        context: String? = null
    ): AiSuggestion {
        if (!config.isValid) return AiSuggestion(error = "未配置模型")
        return try {
            val content = completeText(
                config = config,
                systemPrompt = SYSTEM_PROMPT,
                userPrompt = buildUserPrompt(question, context),
                temperature = 0.2
            )
            parseSuggestion(content)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AiSuggestion(error = e.message ?: "网络错误")
        }
    }

    /**
     * Sends one screenshot to a vision-capable model and asks only for a verbatim structured
     * transcription. The engine then matches that transcription against the local bank.
     */
    suspend fun extractQuestionFromImage(
        config: AiRequestConfig,
        jpeg: ByteArray
    ): AiExtractedQuestion {
        if (!config.isValid) return AiExtractedQuestion(error = "未配置模型")
        if (!config.supportsImage) return AiExtractedQuestion(error = "当前模型不支持图片输入")
        if (jpeg.isEmpty()) return AiExtractedQuestion(error = "截图内容为空")
        return try {
            val dataUrl = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg)
            val textPart = JSONObject().put("type", "text").put("text", VISION_USER_PROMPT)
            val imagePart = JSONObject()
                .put("type", "image_url")
                .put("image_url", JSONObject().put("url", dataUrl))
            val userContent = JSONArray().put(textPart).put(imagePart)
            val messages = JSONArray()
                .put(JSONObject().put("role", "system").put("content", VISION_SYSTEM_PROMPT))
                .put(JSONObject().put("role", "user").put("content", userContent))
            val content = completeChat(config, messages, temperature = 0.0)
            parseVisionQuestion(content)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AiExtractedQuestion(error = e.message ?: "网络错误")
        }
    }

    /** Generic text completion used by the AI spreadsheet converter. Throws on HTTP/network errors. */
    suspend fun completeText(
        config: AiRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.2
    ): String {
        if (!config.isValid) throw IOException("未配置模型")
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userPrompt))
        return completeChat(config, messages, temperature)
    }

    private suspend fun completeChat(config: AiRequestConfig, messages: JSONArray, temperature: Double): String {
        val body = JSONObject().apply {
            put("model", config.modelName)
            put("stream", false)
            put("temperature", temperature)
            put("messages", messages)
        }.toString()
        val request = Request.Builder()
            .url(endpoint(config.baseUrl))
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val responseBody = execute(request)
        return extractContent(responseBody)
    }

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    val text = r.body?.string().orEmpty()
                    val result = if (r.isSuccessful) {
                        Result.success(text)
                    } else {
                        Result.failure(IOException("HTTP ${r.code}: ${text.take(240)}"))
                    }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
            }
        })
    }

    private fun endpoint(base: String): String {
        val trimmed = base.trim().trimEnd('/')
        return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
    }

    private fun extractContent(responseBody: String): String {
        val root = JSONObject(responseBody)
        val choices = root.optJSONArray("choices") ?: error("响应缺少 choices")
        val message = choices.optJSONObject(0)?.optJSONObject("message") ?: error("响应缺少 message")
        return message.optString("content").ifBlank { error("模型返回空内容") }
    }

    internal fun buildUserPrompt(question: ScreenQuestion, context: String?): String {
        val sb = StringBuilder()
        if (!context.isNullOrBlank()) {
            sb.append("参考资料：\n").append(context.take(7000)).append("\n\n")
        }
        val typeHint = question.questionType.ifBlank {
            if (question.options.size == 2 &&
                question.options.all { Nlp.judgeKey(Nlp.norm(it.text)).isNotEmpty() }
            ) {
                "判断题"
            } else {
                ""
            }
        }
        if (typeHint.isNotBlank()) sb.append("题型：").append(typeHint).append("\n")
        sb.append("题目：").append(question.stem.take(4000)).append("\n")
        if (question.options.isNotEmpty()) {
            sb.append("选项：\n")
            question.options.forEach { option ->
                sb.append(option.letter).append(". ").append(option.text.take(800)).append("\n")
            }
        }
        sb.append(
            """
            请解答题目，有参考资料时优先依据参考资料，否则依据你自己的知识。
            只输出一个 JSON 对象，不要输出 markdown 或其它文字：
            {"answer":"A","answer_texts":["正确选项文本"],"confidence":0.0,"reason":"简短依据"}
            规则：
            - answer 使用上面选项的字母；多选题必须选全所有正确选项并按顺序写成如 "ACD"，单选题只选一个字母；没有选项时留空字符串。
            - answer_texts 写正确选项文本或最终答案内容；没有把握时 answer 与 answer_texts 都留空，confidence 设为 0。
            - 不要改变题干或选项的含义，不确定就明确留空。
            """.trimIndent()
        )
        return sb.toString()
    }

    private fun parseSuggestion(content: String): AiSuggestion {
        val json = extractJsonObject(content) ?: return AiSuggestion(error = "模型返回格式无法解析")
        return try {
            val obj = JSONObject(json)
            val letters = obj.optString("answer")
                .uppercase()
                .filter { it in "ABCDEFGH" }
                .toSet()
                .joinToString("")
            val texts = ArrayList<String>()
            obj.optJSONArray("answer_texts")?.let { array ->
                for (i in 0 until array.length()) {
                    val text = array.optString(i).trim()
                    if (text.isNotBlank()) texts.add(text)
                }
            }
            if (letters.isBlank() && texts.isEmpty()) {
                return AiSuggestion(error = "模型未给出答案")
            }
            AiSuggestion(
                letters = letters,
                answerTexts = texts,
                confidence = obj.optDouble("confidence", 0.6).toFloat().coerceIn(0f, 1f),
                reason = obj.optString("reason").trim()
            )
        } catch (_: Exception) {
            AiSuggestion(error = "模型返回格式无法解析")
        }
    }

    companion object {
        private const val SYSTEM_PROMPT =
            "你是严谨的答题助手。只输出用户要求的 JSON 对象。不要输出 JSON 之外的任何文字。"
        private const val VISION_SYSTEM_PROMPT =
            "你是题目视觉识别器。只逐字转写题目，不解答题目，只输出严格 JSON。"
        private val VISION_USER_PROMPT =
            """
            请从这张屏幕截图中识别当前正在作答的一道题，逐字转写题干和所有可见选项。
            要求：
            1. 只转写题目本身，忽略状态栏、计时器、按钮、广告、聊天内容、用户资料等无关元素。
            2. 保持题干和选项原文，不要纠错、改写、翻译、补全或总结，也不要输出解题过程。
            3. 选项按视觉顺序输出，字母使用 A、B、C…；没有选项时 options 输出 []。
            4. type 取值：single、multiple、judge、fill、other。
            5. 图片中没有完整题目时输出 {"is_question":false}。
            6. 只输出一个 JSON 对象，不要输出 markdown 或其它文字：
            {"is_question":true,"type":"single","stem":"题干原文","options":[{"letter":"A","text":"选项原文"}],"confidence":0.0}
            """.trimIndent()

        internal fun extractJsonObject(text: String): String? {
            var start = -1
            var depth = 0
            var inString = false
            var escaped = false
            for (i in text.indices) {
                val c = text[i]
                if (start < 0) {
                    if (c == '{') {
                        start = i
                        depth = 1
                    }
                    continue
                }
                if (inString) {
                    when {
                        escaped -> escaped = false
                        c == '\\' -> escaped = true
                        c == '"' -> inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) return text.substring(start, i + 1)
                        }
                    }
                }
            }
            return null
        }

        /** Visible for tests. */
        internal fun parseVisionQuestion(content: String): AiExtractedQuestion {
            val json = extractJsonObject(content) ?: return AiExtractedQuestion(error = "模型返回格式无法解析")
            return try {
                val obj = JSONObject(json)
                if (!obj.optBoolean("is_question", true)) {
                    return AiExtractedQuestion(error = "未识别到题目")
                }
                val stem = obj.optString("stem").trim()
                if (stem.length < 2) return AiExtractedQuestion(error = "模型未返回题干")
                val type = normalizeType(obj.optString("type"))
                val options = parseExtractedOptions(obj.opt("options"))
                val confidence = obj.optDouble("confidence", 0.0).toFloat().coerceIn(0f, 1f)
                if (options.isEmpty() && type !in setOf("judge", "fill")) {
                    return AiExtractedQuestion(error = "模型未返回有效选项")
                }
                if (options.size == 1) return AiExtractedQuestion(error = "模型返回的选项不完整")
                AiExtractedQuestion(
                    stem = stem,
                    options = options,
                    type = type,
                    confidence = confidence,
                    rawText = content
                )
            } catch (_: Exception) {
                AiExtractedQuestion(error = "模型返回格式无法解析")
            }
        }

        private fun normalizeType(raw: String): String {
            val t = raw.trim().lowercase()
            return when {
                t.contains("multiple") || t.contains("multi") || t.contains("多选") -> "multiple"
                t.contains("judge") || t.contains("true") || t.contains("判断") -> "judge"
                t.contains("fill") || t.contains("blank") || t.contains("填空") -> "fill"
                t.contains("single") || t.contains("单选") -> "single"
                else -> if (t.isBlank()) "other" else "other"
            }
        }

        private fun parseExtractedOptions(raw: Any?): List<Option> {
            val rawOptions = ArrayList<String>()
            when (raw) {
                is JSONArray -> {
                    for (i in 0 until raw.length()) {
                        val item = raw.opt(i)
                        val text = when (item) {
                            is JSONObject -> item.optString("text").trim()
                            else -> item?.toString()?.trim().orEmpty()
                        }
                        if (text.isNotEmpty()) rawOptions.add(text)
                    }
                }
                is JSONObject -> {
                    val keys = raw.keys().asSequence().sorted().toList()
                    for (key in keys) {
                        val text = raw.optString(key).trim()
                        if (text.isNotEmpty()) rawOptions.add(text)
                    }
                }
            }
            return rawOptions.take(8).mapIndexed { index, text ->
                Option(('A'.code + index).toChar(), text)
            }
        }
    }
}
