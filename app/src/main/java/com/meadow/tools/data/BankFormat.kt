package com.meadow.tools.data

import com.meadow.tools.core.Nlp

data class BankRowResult(
    val question: Question? = null,
    val error: String? = null
)

data class BankExport(
    val headers: List<String>,
    val rows: List<List<String>>
)

/**
 * Canonical demo-format rules shared by AI import, validation and XLSX export.
 *
 * Header order (strict): 题干, 答案, 选项A, 选项B, 选项C, 选项D[, 选项E...].
 * Data begins at row 2; notes and answer-format example rows are not questions.
 */
object BankFormat {
    const val MIN_OPTIONS = 2
    const val MAX_OPTIONS = 8
    val BASE_HEADERS = listOf("题干", "答案", "选项A", "选项B", "选项C", "选项D")

    private val headerStem = setOf("题干", "题目", "问题", "question", "stem")
    private val headerAnswer = setOf("答案", "answer", "correct")
    private val judgeTrue = setOf("对", "正确", "是", "√", "✓", "Y", "YES", "TRUE", "T")
    private val judgeFalse = setOf("错", "错误", "否", "×", "✗", "✘", "X", "N", "NO", "FALSE", "F", "不对", "不正确")
    private val pairPattern = Regex(
        "^(√|×|对|错|正确|错误|Y|N|YES|NO|TRUE|FALSE|是|否)\\s*[/／]\\s*(√|×|对|错|正确|错误|Y|N|YES|NO|TRUE|FALSE|是|否)$",
        RegexOption.IGNORE_CASE
    )

    /** 手动导入表头识别：题干/答案列名与现有 AI 导入、校验使用的别名一致。 */
    fun isStemHeader(raw: String): Boolean = Nlp.norm(raw) in headerStem

    fun isAnswerHeader(raw: String): Boolean = Nlp.norm(raw) in headerAnswer

    /** 手动导入选项列表头：支持“选项A”或“A”（A–H，忽略大小写与空格）。 */
    fun optionHeaderLetter(raw: String): Char? {
        val s = raw.trim().replace(Regex("\\s+"), "")
        val m = Regex("^(?:选项)?([A-Ha-h])$").matchEntire(s) ?: return null
        return m.groupValues[1].uppercase().firstOrNull()
    }

    fun headers(optionCount: Int): List<String> {
        val count = optionCount.coerceAtLeast(4).coerceAtMost(MAX_OPTIONS)
        return BASE_HEADERS.take(2) + (0 until count).map { "选项${('A'.code + it).toChar()}" }
    }

    /** Returns the single-value canonical form, or null for paired tokens and unknown values. */
    fun normalizeJudgeAnswer(raw: String): String? {
        val t = raw.trim().replace(Regex("\\s+"), "").trimEnd('。', '.', '！', '!')
        if (t.isEmpty() || t.contains('/') || t.contains('／')) return null
        val u = t.uppercase()
        return when {
            u in judgeTrue -> "对"
            u in judgeFalse -> "错"
            else -> null
        }
    }

    /** Maps a model answer to uppercase option letters by letters, judgement semantics or exact option text. */
    fun normalizeAnswerForOptions(raw: String, options: List<Option>): String? {
        if (options.isEmpty()) return null
        val available = options.associateBy { it.letter }
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lettersOnly = trimmed.uppercase().replace(Regex("[\\s,，、;；/|]+"), "")
        if (lettersOnly.isNotEmpty() && lettersOnly.length <= options.size && lettersOnly.all { it in 'A'..'H' }) {
            val distinct = lettersOnly.toSortedSet()
            if (distinct.isNotEmpty() && distinct.all { available.containsKey(it) }) {
                return distinct.joinToString("")
            }
        }
        val prefix = Regex("^([A-Ha-h])\\s*[.、:：)）\\-]\\s*").find(trimmed)
        if (prefix != null) {
            val letter = prefix.groupValues[1].uppercase().firstOrNull()
            if (letter != null && available.containsKey(letter)) return letter.toString()
        }
        val judge = normalizeJudgeAnswer(trimmed)
        if (judge != null) {
            val matches = options.filter { normalizeJudgeAnswer(it.text) == judge }
            if (matches.size == 1) return matches.single().letter.toString()
        }
        val rawNorm = Nlp.norm(trimmed)
        if (rawNorm.isNotEmpty()) {
            val exact = options.filter { Nlp.norm(it.text) == rawNorm }
            if (exact.size == 1) return exact.single().letter.toString()
            val judgeKey = Nlp.judgeKey(trimmed)
            if (judgeKey.isNotEmpty()) {
                val semantic = options.filter { Nlp.judgeKey(it.text) == judgeKey }
                if (semantic.size == 1) return semantic.single().letter.toString()
            }
        }
        return null
    }

    fun validateQuestion(sourceRow: Int, stemRaw: String, answerRaw: String, optionsRaw: List<Option>): BankRowResult {
        val stem = stemRaw.trim().replace("\r\n", "\n")
        val answer = answerRaw.trim()
        if (stem.isEmpty()) return BankRowResult(error = "题干为空")
        val stemNorm = Nlp.norm(stem)
        if (stemNorm in headerStem && Nlp.norm(answer) in headerAnswer) {
            return BankRowResult(error = "表头行")
        }
        if (stem.startsWith("备注") || stem.contains("做完题库可以删除备注") ||
            stem.contains("表格需要严格按") || stem.contains("答题卡")
        ) {
            return BankRowResult(error = "说明/备注行")
        }
        if (answer.isEmpty()) return BankRowResult(error = "答案为空")

        val cleanOptions = optionsRaw.mapNotNull { opt ->
            val text = opt.text.trim().replace("\r\n", "\n")
            if (text.isEmpty()) return@mapNotNull null
            val letter = opt.letter.uppercaseChar()
            val cleaned = stripOptionPrefix(letter, text)
            if (cleaned.isEmpty()) null else opt.copy(letter = letter, text = cleaned)
        }.distinctBy { it.letter }.sortedBy { it.letter }

        if (cleanOptions.isEmpty()) {
            if (pairPattern.matches(answer)) return BankRowResult(error = "疑似判断题答案格式示例")
            val judge = normalizeJudgeAnswer(answer)
            if (judge == null && (answer.contains('/') || answer.contains('／'))) {
                return BankRowResult(error = "无选项判断题答案无法确定")
            }
            if (judge == null) {
                val letterOnly = answer.replace(Regex("\\s+"), "").uppercase()
                if (letterOnly.isNotEmpty() && letterOnly.length <= MAX_OPTIONS && letterOnly.all { it in 'A'..'H' }) {
                    return BankRowResult(error = "答案疑似选项字母，但缺少选项")
                }
            }
            return BankRowResult(
                question = Question(
                    libId = 0,
                    qtype = if (judge != null) "判断题" else "简答题",
                    stem = stem,
                    options = emptyList(),
                    answerNorm = judge ?: answer,
                    rawAnswer = judge ?: answer,
                    row = sourceRow
                )
            )
        }

        if (cleanOptions.size < MIN_OPTIONS) return BankRowResult(error = "选项少于2个")
        if (cleanOptions.size > MAX_OPTIONS) return BankRowResult(error = "选项超过8个")
        val expectedLetters = (0 until cleanOptions.size).map { ('A'.code + it).toChar() }
        if (cleanOptions.map { it.letter } != expectedLetters) {
            return BankRowResult(error = "选项字母必须从A开始连续排列")
        }
        val normalized = normalizeAnswerForOptions(answer, cleanOptions)
            ?: return BankRowResult(error = "答案无法对应到选项")
        val multi = normalized.length > 1
        val judgePair = cleanOptions.size == 2 && cleanOptions.all { normalizeJudgeAnswer(it.text) != null }
        val qtype = when {
            multi -> "多选题"
            judgePair -> "判断题"
            else -> "单选题"
        }
        return BankRowResult(
            question = Question(
                libId = 0,
                qtype = qtype,
                stem = stem,
                options = cleanOptions,
                answerNorm = normalized,
                rawAnswer = normalized,
                row = sourceRow
            )
        )
    }

    fun export(questions: List<Question>): BankExport {
        val maxOption = maxOf(
            4,
            questions.flatMap { it.options }.maxOfOrNull { it.letter - 'A' + 1 } ?: 0
        ).coerceAtMost(MAX_OPTIONS)
        val rows = questions.sortedWith(compareBy({ it.row }, { it.id })).map { q ->
            val rawAnswer = q.rawAnswer.ifBlank { q.answerNorm }.trim()
            val answer = if (q.options.isNotEmpty()) {
                normalizeAnswerForOptions(q.answerNorm.ifBlank { rawAnswer }, q.options) ?: rawAnswer
            } else {
                normalizeJudgeAnswer(rawAnswer) ?: rawAnswer
            }
            val optionMap = q.options.associateBy { it.letter }
            val row = ArrayList<String>(maxOption + 2)
            row.add(q.stem.trim())
            row.add(answer)
            for (i in 0 until maxOption) {
                row.add(optionMap[('A'.code + i).toChar()]?.text?.trim().orEmpty())
            }
            row
        }
        return BankExport(headers(maxOption), rows)
    }

    private fun stripOptionPrefix(letter: Char, text: String): String {
        val escaped = Regex.escape(letter.toString())
        return text.replace(
            Regex("^\\s*(?:选项\\s*)?$escaped\\s*(?:[.、:：)）\\-]\\s*|\\s+)", RegexOption.IGNORE_CASE),
            ""
        ).trim()
    }
}
