package com.meadow.tools.domain

import com.meadow.tools.core.Nlp
import com.meadow.tools.core.TextSim
import com.meadow.tools.data.Chunk
import com.meadow.tools.data.Question
import kotlin.math.max

object EngineTuning {
    const val MIN_QUERY_CHARS = 4
    const val MIN_CONTAINS_CHARS = 6
    const val FUZZY_ACCEPT = 0.82f
    const val BIGRAM_ACCEPT = 0.78f
    const val CONTAINS_SCORE = 0.96f
    const val CANDIDATE_LIMIT = 40
    const val COURSE_TOP_K = 5
    const val COURSE_CONTEXT_CHARS = 7000
    const val MAX_FINGERPRINT_CHARS = 180
    const val STABLE_FRAMES_FOR_AI = 2
    const val SIMILARITY_SKIP_FRAME = 0.96f
    const val MIN_CONTAINMENT_COVERAGE = 0.65f
    const val OPTION_MATCH_SIMILARITY = 0.78f
    const val OPTION_MATCH_MIN_COVERAGE = 0.6f
    const val OPTION_SCORE_WEIGHT = 0.08f
    const val DOC_CANDIDATE_LIMIT = 60
    const val DOC_ACCEPT = 0.50f
}

data class BankMatch(
    val question: Question,
    val confidence: Float,
    val kind: String
)

data class CourseChunkHit(
    val chunk: Chunk,
    val score: Float
)

/** Immutable bank snapshot: whole-question document index + stem exact map. */
class BankSnapshot(private val questions: List<Question>) {
    private val stems: List<String> = questions.map { Nlp.norm(it.stem) }
    /** 题干+选项全文（归一化），用于整段 OCR 文本检索，不依赖切分是否完美。 */
    private val documents: List<String> = questions.map {
        Nlp.norm(it.stem + " " + it.options.joinToString(" ") { option -> option.text })
    }
    private val stemBigrams: List<Set<String>> = stems.map { Nlp.bigrams(it) }
    private val docBigrams: List<Set<String>> = documents.map { Nlp.bigrams(it) }
    private val exact: Map<String, List<Int>>
    private val docPostings: Map<String, IntArray>

    private val leadingQuestionNo = Regex("^\\s*(?:第\\s*)?[0-9０-９]{1,4}\\s*[、.．:：题]\\s*(?![0-9０-９])")

    init {
        val exactMap = HashMap<String, MutableList<Int>>()
        val postingMap = HashMap<String, MutableList<Int>>()
        questions.forEachIndexed { index, _ ->
            val stem = stems[index]
            if (stem.isNotEmpty()) exactMap.getOrPut(stem) { ArrayList() }.add(index)
            for (gram in docBigrams[index]) {
                postingMap.getOrPut(gram) { ArrayList() }.add(index)
            }
        }
        exact = exactMap
        docPostings = postingMap.mapValues { it.value.toIntArray() }
    }

    fun count(): Int = questions.size

    /**
     * 题库匹配：整段 OCR 文本 → 本地索引/最长公共序列评分 → Top1。
     *
     * 1. 快速路径：解析出的题干与题库题干完全一致，且屏幕选项与题库选项不矛盾；
     * 2. 主路径：用整段 OCR 文本 [matchText]（或 rawOcr/fullText）与每题
     *    “题干+选项”全文的字符 bigram 重叠度评分，综合：
     *      - Dice（全文双向覆盖）
     *      - 查询覆盖率（避免长文噪声稀释）
     *      - 题干 bigram 覆盖率（题干预覆盖）
     *      - 题干相似度
     *      - 选项一致率（单选/多选/判断题消歧）
     *    并剔除“判断题 vs 选择题”等类型矛盾候选。
     *
     * 这样 OCR 把题干/选项切错、混入按钮/底部统计、或只读到部分行时，仍能靠整段
     * 文本找回正确题；不再出现“题干被截短就匹配到同前缀的短判断题/多选题”。
     */
    fun match(
        rawStem: String,
        fullText: String? = null,
        screenOptions: List<ScreenOption> = emptyList(),
        matchText: String = "",
        rawOcr: String = ""
    ): BankMatch? {
        if (questions.isEmpty()) return null
        val query = Nlp.norm(stripLeadingQuestionNo(rawStem))
        val queryDoc = when {
            matchText.isNotBlank() -> matchText
            rawOcr.isNotBlank() -> rawOcr
            !fullText.isNullOrBlank() -> fullText
            else -> rawStem
        }
        val queryBigrams = Nlp.bigrams(queryDoc)
        if (queryBigrams.isEmpty()) return null

        // 1) 精确题干快速路径：仅接受与屏幕选项一致的候选（题干被截短成同前缀判断题/
        //    多选题时，选项一致率/题型校验会拦下它，落入整段文档匹配找长题干正题）。
        exact[query]?.let { indices ->
            if (indices.isNotEmpty()) {
                if (screenOptions.size < 2) {
                    return BankMatch(questions[indices.first()], 1f, "exact")
                }
                var bestIdx = -1
                var bestCompat = -1f
                for (idx in indices) {
                    val compat = optionsCompatibility(questions[idx], screenOptions)
                    if (compat > bestCompat) {
                        bestCompat = compat
                        bestIdx = idx
                    }
                }
                if (bestIdx >= 0 && bestCompat >= 0.5f) {
                    return BankMatch(questions[bestIdx], 1f, "exact")
                }
            }
        }

        // 2) 整段文本文档匹配。
        val counts = HashMap<Int, Int>()
        for (gram in queryBigrams) {
            docPostings[gram]?.forEach { idx -> counts[idx] = (counts[idx] ?: 0) + 1 }
        }
        val candidates = counts.entries
            .sortedByDescending { it.value }
            .take(EngineTuning.DOC_CANDIDATE_LIMIT)
            .map { it.key }
        if (candidates.isEmpty()) return null

        val qCount = queryBigrams.size
        var bestIndex = -1
        var bestScore = 0f
        for (idx in candidates) {
            val optionScore = optionsCompatibility(questions[idx], screenOptions)
            if (optionScore < 0f) continue // 判断题 vs 选择题：类型矛盾
            val bank = docBigrams[idx]
            if (bank.isEmpty()) continue
            val inter = bank.count { it in queryBigrams }
            if (inter < 4) continue
            val dice = 2f * inter / (qCount + bank.size).toFloat()
            val queryCoverage = inter.toFloat() / qCount
            val stem = stemBigrams[idx]
            val stemCoverage = if (stem.isEmpty()) 0f else stem.count { it in queryBigrams } / stem.size.toFloat()
            val stemSim = if (query.length >= EngineTuning.MIN_QUERY_CHARS && stems[idx].isNotEmpty()) {
                TextSim.similarity(query.take(100), stems[idx].take(100))
            } else {
                0f
            }
            val exactStemBonus = if (query.isNotEmpty() && query == stems[idx] && optionScore >= 0.5f) 0.10f else 0f
            val score = 0.45f * dice +
                0.18f * queryCoverage +
                0.12f * stemCoverage +
                0.10f * stemSim +
                0.20f * max(0f, optionScore) +
                exactStemBonus
            if (score > bestScore) {
                bestScore = score
                bestIndex = idx
            }
        }
        if (bestIndex >= 0 && bestScore >= EngineTuning.DOC_ACCEPT) {
            return BankMatch(questions[bestIndex], bestScore.coerceAtMost(1f), "doc")
        }
        return null
    }

    private fun stripLeadingQuestionNo(raw: String): String =
        raw.replace(leadingQuestionNo, "").trim()

    /**
     * 屏幕选项与题库选项的一致性：返回 [0,1] 的匹配比例；-1 表示题型/结构矛盾
     * （例如题库是判断题而屏幕是 4 选项选择题，或反过来）。
     * 屏幕选项没解析出来或不足 2 个时返回 0.5（未知，不作惩罚）。
     */
    private fun optionsCompatibility(question: Question, screenOptions: List<ScreenOption>): Float {
        val screen = screenOptions.map { Nlp.norm(it.text) }.filter { it.isNotEmpty() }
        if (screen.size < 2) return 0.5f
        val bank = question.options.map { Nlp.norm(it.text) }.filter { it.isNotEmpty() }
        if (bank.isEmpty()) {
            if (screen.size > 2) return -1f
            return if (screen.all { Nlp.judgeKey(it).isNotEmpty() }) 1f else 0.2f
        }
        val screenIsJudge = screen.size == 2 && screen.all { Nlp.judgeKey(it).isNotEmpty() }
        if (screenIsJudge && bank.any { Nlp.judgeKey(it).isEmpty() }) return -1f
        val matched = bank.count { bt -> screen.any { st -> optionTextSimilar(bt, st) } }
        return matched.toFloat() / bank.size
    }

    private fun optionTextSimilar(a: String, b: String): Boolean {
        if (a == b) return true
        val ja = Nlp.judgeKey(a)
        val jb = Nlp.judgeKey(b)
        if (ja.isNotEmpty() || jb.isNotEmpty()) return ja.isNotEmpty() && ja == jb
        if (a.isEmpty() || b.isEmpty()) return false
        val coverage = minOf(a.length, b.length).toFloat() / maxOf(a.length, b.length).toFloat()
        if (coverage < EngineTuning.OPTION_MATCH_MIN_COVERAGE) return false
        return TextSim.similarity(a.take(80), b.take(80)) >= EngineTuning.OPTION_MATCH_SIMILARITY
    }
}

/** Immutable courseware snapshot. */
class CourseSnapshot(private val chunks: List<Chunk>) {
    private val chunkBigrams: List<Set<String>> = chunks.map { Nlp.bigrams(it.text) }
    private val postings: Map<String, IntArray>

    init {
        val postingMap = HashMap<String, MutableList<Int>>()
        chunks.forEachIndexed { index, _ ->
            for (gram in chunkBigrams[index]) {
                postingMap.getOrPut(gram) { ArrayList() }.add(index)
            }
        }
        postings = postingMap.mapValues { it.value.toIntArray() }
    }

    fun count(): Int = chunks.size

    fun search(query: String, topK: Int = EngineTuning.COURSE_TOP_K): List<CourseChunkHit> {
        if (chunks.isEmpty()) return emptyList()
        val queryBigrams = Nlp.bigrams(query)
        if (queryBigrams.isEmpty()) return emptyList()
        val counts = HashMap<Int, Int>()
        for (gram in queryBigrams) {
            postings[gram]?.forEach { idx -> counts[idx] = (counts[idx] ?: 0) + 1 }
        }
        if (counts.isEmpty()) return emptyList()
        val ranked = counts.entries
            .sortedByDescending { it.value }
            .take(topK * 3)
        return ranked.mapNotNull { (idx, count) ->
            val qb = chunkBigrams[idx]
            val minSize = minOf(queryBigrams.size, qb.size)
            if (minSize == 0) null else CourseChunkHit(chunks[idx], count.toFloat() / minSize)
        }.sortedByDescending { it.score }.take(topK)
    }
}
