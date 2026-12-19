package com.meadow.tools.core

object TextSim {
    fun similarity(a: String, b: String): Float {
        val x = a.trim(); val y = b.trim()
        if (x == y) return 1f
        if (x.isEmpty() || y.isEmpty()) return 0f
        val s = if (x.length <= y.length) x else y
        val t = if (x.length <= y.length) y else x
        val n = s.length; val m = t.length
        if (m - n > 40) return ratioLong(s, t)
        var prev = IntArray(n + 1) { it }
        var cur = IntArray(n + 1)
        for (j in 1..m) {
            cur[0] = j
            for (i in 1..n) {
                val cost = if (s[i - 1] == t[j - 1]) 0 else 1
                cur[i] = minOf(prev[i] + 1, cur[i - 1] + 1, prev[i - 1] + cost)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return 1f - prev[n].toFloat() / maxOf(n, m).toFloat()
    }

    private fun ratioLong(s: String, t: String): Float {
        val set = s.toHashSet()
        var hit = 0
        for (c in t) if (c in set) hit++
        return hit.toFloat() / maxOf(s.length, t.length).toFloat()
    }
}

object Nlp {
    fun norm(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            val cc = ch.code
            val c = when {
                cc in 0xFF01..0xFF5E -> (cc - 0xFEE0).toChar()
                cc == 0x3000 -> 0x20.toChar()
                else -> ch
            }
            if (c.isLetterOrDigit()) sb.append(c.lowercaseChar())
        }
        return sb.toString()
    }

    /** 判断题语义归一：正确/是/对 -> Y，错误/否/不对 -> N，其它 -> "" */
    fun judgeKey(s: String): String {
        val n = norm(s)
        return when {
            n == "正确" || n == "对" || n == "是" -> "Y"
            n == "错误" || n == "错" || n == "否" || n == "不对" -> "N"
            else -> ""
        }
    }

    fun bigrams(s: String): Set<String> {
        val n = norm(s)
        val out = HashSet<String>()
        if (n.isEmpty()) return out
        if (n.length == 1) { out.add(n); return out }
        for (i in 0 until n.length - 1) out.add(n.substring(i, i + 2))
        return out
    }
}
