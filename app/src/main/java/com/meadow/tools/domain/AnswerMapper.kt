package com.meadow.tools.domain

import com.meadow.tools.core.Nlp
import com.meadow.tools.core.TextSim
import com.meadow.tools.data.AiSuggestion
import com.meadow.tools.data.Question

/**
 * Maps semantic answers to the options currently visible on screen.
 * A bank hit is never enhanced by the LLM: all mapping stays deterministic and local.
 *
 * 关键：每一条答案文本只选择“最佳”的一个屏幕选项，而不是把所有相似选项都算命中。
 * 题库里常见仅差一两个字的选项（如“1000V以下 / 1000V及以下”“220V以下 / 220V及以下”），
 * 若收集所有 fuzzy 命中，单选会映射成两个字母（CD），显示为错误答案。
 */
object AnswerMapper {
    fun mapBankAnswer(question: Question, screen: ScreenQuestion): MappedAnswer {
        val letters = question.answerNorm.uppercase().filter { it in 'A'..'H' }
        val selectedOptions = if (letters.isNotEmpty()) {
            question.options.filter { it.letter in letters }
        } else {
            emptyList()
        }
        val targetTexts = buildList {
            selectedOptions.forEach { if (it.text.isNotBlank()) add(it.text) }
            if (isEmpty()) {
                val answer = question.rawAnswer.ifBlank { question.answerNorm }.trim()
                if (answer.isNotEmpty()) add(answer)
            }
        }
        if (targetTexts.isEmpty()) return MappedAnswer("", emptyList())
        val hints = if (selectedOptions.size == targetTexts.size) selectedOptions.map { it.letter } else emptyList()
        val picked = pickBest(targetTexts, screen.options, hints)
        return MappedAnswer(
            letters = picked.joinToString("") { it.second.letter.toString() },
            texts = picked.map { (targetIndex, option) ->
                // 字母锚定兜底（屏幕选项 OCR 乱码）时用题库给出的原文答案文本，
                // 既便于悬浮窗/工作台高亮，也便于无障碍自动点击按文本找节点。
                if (semanticScore(targetTexts[targetIndex], option.text) >= 0f) option.text
                else targetTexts[targetIndex]
            }.ifEmpty { targetTexts }
        )
    }

    fun mapAiAnswer(suggestion: AiSuggestion, screen: ScreenQuestion): MappedAnswer {
        if (!suggestion.isValid) return MappedAnswer("", emptyList())

        if (suggestion.letters.isNotEmpty()) {
            val valid = suggestion.letters.all { letter -> screen.options.any { it.letter == letter } }
            if (valid) {
                val screenOptions = screen.options.filter { it.letter in suggestion.letters }
                return MappedAnswer(
                    letters = screenOptions.joinToString("") { it.letter.toString() },
                    texts = screenOptions.map { it.text }.ifEmpty { suggestion.answerTexts }
                )
            }
        }

        if (suggestion.answerTexts.isNotEmpty()) {
            val picked = pickBest(suggestion.answerTexts, screen.options, emptyList()).map { it.second }
            if (picked.isNotEmpty()) {
                return MappedAnswer(
                    letters = picked.joinToString("") { it.letter.toString() },
                    texts = picked.map { it.text }
                )
            }
        }
        return MappedAnswer("", suggestion.answerTexts)
    }

    /**
     * Best one-to-one assignment between answer texts and screen options.
     *
     * Phases:
     *  1. Exact normalized/judge matches win (handles option reordering, near-duplicates).
     *  2. Targets still unmatched fall back to their bank letter anchor when that screen
     *     option exists — the intended option's OCR text may be garbled, while another
     *     option's text can be a coincidental substring of the answer text
     *     (e.g. A "审核合格" vs correct D "审核合格且经批准").
     *  3. Everything else (AI answer texts / judge words, no letter hints) picks the best
     *     remaining semantic candidate.
     */
    private fun pickBest(
        targetTexts: List<String>,
        options: List<ScreenOption>,
        hints: List<Char>
    ): List<Pair<Int, ScreenOption>> {
        if (targetTexts.isEmpty() || options.isEmpty()) return emptyList()
        val assigned = arrayOfNulls<ScreenOption>(targetTexts.size)
        val usedLetters = HashSet<Char>()

        // Phase 1: exact textual or judge-key matches (hint-consistent rows first).
        val exacts = ArrayList<Pair<Int, ScreenOption>>()
        targetTexts.forEachIndexed { ti, target ->
            options.forEach { option ->
                if (semanticScore(target, option.text) == 3f) exacts.add(ti to option)
            }
        }
        exacts.sortWith(
            compareByDescending<Pair<Int, ScreenOption>> { hints.getOrNull(it.first) == it.second.letter }
                .thenBy { it.first }
                .thenBy { it.second.letter }
        )
        for ((ti, option) in exacts) {
            if (assigned[ti] != null || option.letter in usedLetters) continue
            assigned[ti] = option
            usedLetters.add(option.letter)
        }

        // Phase 1.5: judgment questions. OCR often reads “否” as “香/查” etc., so when one
        // of the two options has no recognizable judge word, infer it by elimination/position.
        // Standard exam layouts use A = 是/对/正确, B = 否/错/错误.
        for (ti in targetTexts.indices) {
            if (assigned[ti] != null) continue
            val key = Nlp.judgeKey(targetTexts[ti])
            if (key.isEmpty()) continue
            val unused = options.filter { it.letter !in usedLetters }
            var pick = unused.firstOrNull { Nlp.judgeKey(it.text) == key }
            if (pick == null && unused.size == 2) {
                val oppositeKey = if (key == "Y") "N" else "Y"
                val opposite = unused.firstOrNull { Nlp.judgeKey(it.text) == oppositeKey }
                pick = if (opposite != null) unused.firstOrNull { it !== opposite }
                else unused[if (key == "Y") 0 else 1]
            } else if (pick == null && unused.size == 1) {
                val only = unused[0]
                if (Nlp.judgeKey(only.text).isEmpty()) pick = only
            }
            if (pick != null) {
                assigned[ti] = pick
                usedLetters.add(pick.letter)
            }
        }

        // Phase 2: letter anchors (bank letter equals screen letter) when no exact text hit.
        for (ti in targetTexts.indices) {
            if (assigned[ti] != null) continue
            val hint = hints.getOrNull(ti) ?: continue
            val hintOption = options.firstOrNull { it.letter == hint && it.letter !in usedLetters } ?: continue
            assigned[ti] = hintOption
            usedLetters.add(hintOption.letter)
        }

        // Phase 3: remaining targets pick the best remaining semantic match.
        for (ti in targetTexts.indices) {
            if (assigned[ti] != null) continue
            var best: ScreenOption? = null
            var bestScore = -1f
            for (option in options) {
                if (option.letter in usedLetters) continue
                val score = semanticScore(targetTexts[ti], option.text)
                if (score > bestScore) {
                    bestScore = score
                    best = option
                }
            }
            if (best != null && bestScore >= 0f) {
                assigned[ti] = best
                usedLetters.add(best.letter)
            }
        }

        val picked = ArrayList<Pair<Int, ScreenOption>>()
        for (ti in targetTexts.indices) assigned[ti]?.let { picked.add(ti to it) }
        return picked
    }

    /** Options that best correspond to the given answer texts (for panel highlighting). */
    fun bestMatches(
        targetTexts: List<String>,
        options: List<ScreenOption>
    ): List<ScreenOption> = pickBest(targetTexts, options, emptyList()).map { it.second }

    /**
     * Which displayed options should be highlighted for [answer]: exact text matches first,
     * then best semantic matches for leftover texts, and only when nothing textual matches
     * at all fall back to the mapped letters. Prevents near-duplicate options (e.g.
     * “1000V以下 / 1000V及以下”) from being highlighted together.
     */
    fun correctOptionLetters(options: List<ScreenOption>, answer: AnswerPresentation): Set<Char> {
        val picked = LinkedHashSet<Char>()
        val remainingTexts = ArrayList<String>()
        for (text in answer.texts) {
            val exact = options.firstOrNull { it.letter !in picked && exactlyEqual(text, it.text) }
            if (exact != null) picked.add(exact.letter) else remainingTexts.add(text)
        }
        if (remainingTexts.isNotEmpty()) {
            bestMatches(remainingTexts, options.filter { it.letter !in picked })
                .forEach { picked.add(it.letter) }
        }
        if (picked.isEmpty() && answer.letters.isNotBlank()) {
            options.filter { it.letter in answer.letters }.forEach { picked.add(it.letter) }
        }
        return picked
    }

    /**
     * Canonical answer letters for the content being displayed.
     *
     * 展示层（悬浮窗黄色“答案 X”、工作台大字母、折叠胶囊）统一用这里的结果：
     *  1. 题库命中且展示了题库选项：直接用题库答案字母（A–H），不受屏幕 OCR 映射偏差影响；
     *  2. 题库判断题答案存“对/错”时，按题库/屏幕选项的“是/否/正确/错误”语义取字母；
     *     两个选项都识别不出时按标准考试布局 A=对/是、B=错/否 兜底；
     *  3. 其它（AI 兜底/课件/屏幕文本答案）：用屏幕映射出的 letters。
     */
    fun displayAnswerLetters(answer: AnswerPresentation): String {
        val libLetters = answer.libraryAnswer.uppercase().filter { it in 'A'..'H' }
        if (answer.libraryOptions.isNotEmpty() && libLetters.isNotEmpty() &&
            libLetters.all { letter -> answer.libraryOptions.any { it.letter == letter } }
        ) {
            return libLetters
        }
        val judge = Nlp.judgeKey(answer.libraryAnswer)
        if (judge.isNotEmpty()) {
            val pool = answer.libraryOptions.ifEmpty { answer.options }
            if (pool.isNotEmpty()) {
                pool.firstOrNull { Nlp.judgeKey(it.text) == judge }?.let { return it.letter.toString() }
                if (pool.size == 2) {
                    val positional = pool[if (judge == "Y") 0 else 1]
                    val other = pool.firstOrNull { it !== positional }
                    if (other == null || Nlp.judgeKey(other.text) != judge) {
                        return positional.letter.toString()
                    }
                }
            }
        }
        if (answer.letters.isNotBlank()) return answer.letters
        return ""
    }

    /** Text shown after “答案 ” in the floating panel. Keeps letters and highlight in sync. */
    fun displayAnswerText(answer: AnswerPresentation): String {
        val letters = displayAnswerLetters(answer)
        if (letters.isNotBlank()) return letters
        val rawJudge = answer.libraryAnswer.trim()
        if (Nlp.judgeKey(rawJudge).isNotEmpty()) return rawJudge
        return answer.texts.joinToString(" / ")
    }

    /**
     * Purple option highlight letters for [displayOptions]. When the canonical displayed
     * letters exist in those options, highlight exactly those letters, so the yellow
     * “答案 X” and purple rows can never disagree. Otherwise fall back to judge semantics
     * then the mapper's screen letters / texts.
     */
    fun highlightOptionLetters(displayOptions: List<ScreenOption>, answer: AnswerPresentation): Set<Char> {
        if (displayOptions.isEmpty()) return emptySet()
        val letters = displayAnswerLetters(answer)
        if (letters.isNotEmpty()) {
            val hits = letters.mapNotNull { letter -> displayOptions.firstOrNull { it.letter == letter } }
            if (hits.size == letters.length) return hits.map { it.letter }.toSet()
        }
        val judge = Nlp.judgeKey(answer.libraryAnswer)
        if (judge.isNotEmpty()) {
            val byText = displayOptions.filter { Nlp.judgeKey(it.text) == judge }.map { it.letter }
            if (byText.isNotEmpty()) return byText.toSet()
            if (displayOptions.size == 2) {
                val positional = displayOptions[if (judge == "Y") 0 else 1]
                val other = displayOptions.firstOrNull { it !== positional }
                if (other == null || Nlp.judgeKey(other.text) != judge) {
                    return setOf(positional.letter)
                }
            }
        }
        return correctOptionLetters(displayOptions, answer)
    }

    /** Exact normalized equality or identical judge meaning (对/正确). */
    fun exactlyEqual(a: String, b: String): Boolean {
        val ja = Nlp.judgeKey(a)
        val jb = Nlp.judgeKey(b)
        if (ja.isNotEmpty() || jb.isNotEmpty()) return ja.isNotEmpty() && ja == jb
        val na = Nlp.norm(a)
        val nb = Nlp.norm(b)
        return na.isNotEmpty() && na == nb
    }

    /**
     * Graded similarity: 3 = exact/judge-equal, (2,3) = containment, (0.86,1) = fuzzy, -1 = no match.
     * Thresholds are the same as the former boolean [semanticallyEqual].
     */
    fun semanticScore(a: String, b: String): Float {
        val ja = Nlp.judgeKey(a)
        val jb = Nlp.judgeKey(b)
        if (ja.isNotEmpty() || jb.isNotEmpty()) return if (ja.isNotEmpty() && ja == jb) 3f else -1f
        val na = Nlp.norm(a)
        val nb = Nlp.norm(b)
        if (na.isEmpty() || nb.isEmpty()) return -1f
        if (na == nb) return 3f
        if (na.length >= 3 && nb.length >= 3 && (na.contains(nb) || nb.contains(na))) {
            val ratio = minOf(na.length, nb.length).toFloat() / maxOf(na.length, nb.length)
            return 2f + ratio
        }
        if (na.length >= 6 && nb.length >= 6) {
            val sim = TextSim.similarity(na.take(100), nb.take(100))
            if (sim >= 0.86f) return sim
        }
        return -1f
    }

    fun semanticallyEqual(a: String, b: String): Boolean = semanticScore(a, b) >= 0f
}
