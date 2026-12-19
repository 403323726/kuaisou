package com.meadow.tools.domain

import com.meadow.tools.data.AiSuggestion
import com.meadow.tools.data.AppSettings

fun interface BankLookup {
    fun match(question: ScreenQuestion): BankMatch?
}

fun interface CourseLookup {
    fun search(question: ScreenQuestion): List<CourseChunkHit>
}

interface AiLookup {
    val isAvailable: Boolean
    suspend fun answer(question: ScreenQuestion, context: String?): AiSuggestion
}

/**
 * Strict routing:
 *  QUESTION_BANK: local bank -> (only on Miss and when enabled) AI fallback
 *  COURSEWARE:    local chunks -> AI (context when chunks exist, direct otherwise)
 * AI is never called to rewrite a local bank hit and never performs answer mapping.
 */
class SolveRouter(
    private val bank: BankLookup,
    private val course: CourseLookup,
    private val ai: AiLookup
) {
    suspend fun resolve(request: SolveRequest, settings: AppSettings): SolveOutcome {
        return when (request.source) {
            AnswerSource.QUESTION_BANK -> resolveBank(request, settings)
            AnswerSource.COURSEWARE -> resolveCourse(request)
        }
    }

    private suspend fun resolveBank(request: SolveRequest, settings: AppSettings): SolveOutcome {
        bank.match(request.question)?.let { hit ->
            val mapped = AnswerMapper.mapBankAnswer(hit.question, request.question)
            // 屏幕 OCR 解析不完整（无字母选项行等）时映射会为空/偏少；此时退回题库
            // 自身答案字母（题目 App 按原选项顺序展示时与屏幕一致，修复“匹配到题库但
            // 答案是错的/只显示答”）。
            val bankLetters = hit.question.answerNorm.uppercase().filter { it in 'A'..'H' }
            val mappedIncomplete = mapped.letters.isBlank() || mapped.letters.length < bankLetters.length
            val effective = if (mappedIncomplete && bankLetters.isNotEmpty()) {
                MappedAnswer(
                    letters = bankLetters,
                    texts = hit.question.options.filter { it.letter in bankLetters }.map { it.text }
                        .ifEmpty { mapped.texts }
                )
            } else {
                mapped
            }
            return SolveOutcome.Hit(
                request = request,
                origin = AnswerOrigin.LOCAL_BANK,
                letters = effective.letters,
                texts = effective.texts,
                confidence = hit.confidence,
                library = hit.question
            )
        }
        if (!settings.bankAiFallback || !ai.isAvailable) {
            return SolveOutcome.Miss(request, "本地未命中")
        }
        val result = ai.answer(request.question, context = null)
        if (result.error != null) return SolveOutcome.Error(request, result.error)
        val mapped = AnswerMapper.mapAiAnswer(result, request.question)
        if (mapped.texts.isEmpty()) return SolveOutcome.Miss(request, "模型未返回有效答案")
        return SolveOutcome.Hit(
            request = request,
            origin = AnswerOrigin.AI_FALLBACK,
            letters = mapped.letters,
            texts = mapped.texts,
            confidence = result.confidence,
            reason = result.reason.ifBlank { null },
            providerName = result.providerName.ifBlank { null },
            modelName = result.modelName.ifBlank { null }
        )
    }

    private suspend fun resolveCourse(request: SolveRequest): SolveOutcome {
        val hits = course.search(request.question)
        if (!ai.isAvailable) {
            return SolveOutcome.Error(request, "未配置模型")
        }
        val context = hits.joinToString("\n---\n") {
            val heading = it.chunk.heading.trim()
            if (heading.isEmpty()) it.chunk.text else "$heading\n${it.chunk.text}"
        }.take(EngineTuning.COURSE_CONTEXT_CHARS).ifBlank { null }
        val result = ai.answer(request.question, context)
        if (result.error != null) return SolveOutcome.Error(request, result.error)
        val mapped = AnswerMapper.mapAiAnswer(result, request.question)
        if (mapped.texts.isEmpty()) return SolveOutcome.Miss(request, "模型未返回有效答案")
        return SolveOutcome.Hit(
            request = request,
            origin = if (context == null) AnswerOrigin.AI_FALLBACK else AnswerOrigin.COURSEWARE_AI,
            letters = mapped.letters,
            texts = mapped.texts,
            confidence = result.confidence,
            reason = result.reason.ifBlank { null },
            providerName = result.providerName.ifBlank { null },
            modelName = result.modelName.ifBlank { null }
        )
    }
}
