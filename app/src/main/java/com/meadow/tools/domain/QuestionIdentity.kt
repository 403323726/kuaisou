package com.meadow.tools.domain

import com.meadow.tools.core.Nlp
import com.meadow.tools.core.TextSim

/**
 * 判断两次 OCR 结果是否是同一道题（用于吸收 OCR 抖动，避免同一题被反复当成新题刷新）。
 *
 * 旧逻辑直接比较 fingerprint 全字符串：选项末尾多识别出一个“R/0/P”、少一个标点就会
 * 重置会话、重新匹配、重新触发自动点击，并产生大量日志与耗电。
 */
object QuestionIdentity {
    const val STEM_SIMILARITY = 0.86f
    const val STEM_CONTAINMENT_COVERAGE = 0.82f
    const val OPTION_OVERLAP_MIN = 0.5f

    private val leadingQuestionNo = Regex("^\\s*(?:第\\s*)?[0-9０-９]{1,4}\\s*[、.．:：题]\\s*(?![0-9０-９])")

    fun sameQuestion(a: ScreenQuestion, b: ScreenQuestion): Boolean {
        val sa = normalizeStem(a.stem)
        val sb = normalizeStem(b.stem)
        if (sa.isEmpty() || sb.isEmpty()) return false
        val oa = a.options.map { Nlp.norm(it.text) }.filter { it.isNotEmpty() }
        val ob = b.options.map { Nlp.norm(it.text) }.filter { it.isNotEmpty() }
        if (!stemsEquivalent(sa, sb, oa + ob)) return false
        // 同题干但选项完全不同的题（题库里单选/多选共用题干的改编题）视为不同题；
        // OCR 噪声造成的一个选项缺失/乱码仍按同题处理。
        if (oa.size >= 2 && ob.size >= 2) {
            val matched = oa.count { x -> ob.any { y -> optionEquivalent(x, y) } }
            val ratio = matched.toFloat() / maxOf(oa.size, ob.size)
            if (ratio < OPTION_OVERLAP_MIN) return false
        }
        return true
    }

    /**
     * OCR 偶尔会把某个选项的字母（例如 A）漏掉，并把该选项文字并进题干。
     * 这时只比较题干会把同一道多选题误判成新题，进而重置会话、反复触发自动点击。
     * 在常规相似度/包含覆盖度之外，额外允许“较短题干 + 匹配任一选项的尾部”视为同一题干。
     */
    private fun stemsEquivalent(sa: String, sb: String, options: List<String>): Boolean {
        if (sa == sb) return true
        val sim = TextSim.similarity(sa.take(100), sb.take(100))
        val contained = sa.contains(sb) || sb.contains(sa)
        val coverage = if (contained) {
            minOf(sa.length, sb.length).toFloat() / maxOf(sa.length, sb.length).toFloat()
        } else {
            0f
        }
        if (sim >= STEM_SIMILARITY || (contained && coverage >= STEM_CONTAINMENT_COVERAGE)) return true

        val short = if (sa.length <= sb.length) sa else sb
        val long = if (sa.length <= sb.length) sb else sa
        if (short.length < 4 || !long.startsWith(short)) return false
        val extra = long.removePrefix(short)
        if (extra.isEmpty()) return true
        return options.any { option ->
            option.length >= 4 && (
                extra.contains(option) ||
                    option.contains(extra) ||
                    optionEquivalent(extra, option)
                )
        }
    }

    private fun normalizeStem(raw: String): String =
        Nlp.norm(leadingQuestionNo.replace(raw.trim(), ""))

    private fun optionEquivalent(a: String, b: String): Boolean {
        if (a == b) return true
        val ja = Nlp.judgeKey(a)
        val jb = Nlp.judgeKey(b)
        if (ja.isNotEmpty() || jb.isNotEmpty()) return ja.isNotEmpty() && ja == jb
        if (a.isEmpty() || b.isEmpty()) return false
        val coverage = minOf(a.length, b.length).toFloat() / maxOf(a.length, b.length).toFloat()
        if (coverage < 0.6f) return false
        return TextSim.similarity(a.take(80), b.take(80)) >= 0.78f
    }
}
