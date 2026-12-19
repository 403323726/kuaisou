package com.meadow.tools.data

data class Option(val letter: Char, val text: String)

data class Question(
    val id: Long = 0,
    val libId: Long,
    val qtype: String,
    val stem: String,
    val options: List<Option>,
    val answerNorm: String,
    val rawAnswer: String,
    val row: Int
)

data class Lib(
    val id: Long = 0,
    val name: String,
    val kind: String,
    val fileName: String,
    val enabled: Boolean = true,
    val importedAt: Long = System.currentTimeMillis(),
    val statText: String = ""
)

data class Chunk(
    val id: Long = 0,
    val libId: Long,
    val idx: Int,
    val heading: String,
    val text: String
)

data class QA(
    val stem: String,
    val options: List<Option>,
    val fullText: String
)

data class AnswerHit(
    val letters: String,
    val source: String,
    val confidence: Float,
    val matchedOption: Option? = null,
    val display: String = "",
    val answerTexts: List<String> = emptyList(),
    val bankOptionTexts: List<String> = emptyList(),
    val stem: String = ""
)

object QParse {
    private val optLead = Regex("^([A-Ha-h])[ .、.:：-]*(.*)$", setOf(RegexOption.DOT_MATCHES_ALL))
    private val optSplit = Regex("(?=[A-Ha-h][.、.:：-])")

    fun parseOptions(raw: String?): List<Option> {
        if (raw.isNullOrBlank()) return emptyList()
        val s = raw.replace("\r\n", "|").replace("\n", "|").replace("\r", "|")
        val parts: List<String>
        if (s.contains("|")) {
            parts = s.split("|").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            val sp = s.split(optSplit).map { it.trim() }.filter { it.isNotEmpty() }
            parts = if (sp.size > 1) sp else listOf(s.trim())
        }
        return parts.mapNotNull { toOption(it) }
    }

    private fun toOption(part: String): Option? {
        val t = part.trim()
        if (t.isEmpty()) return null
        val m = optLead.find(t) ?: return null
        val letter = m.groupValues[1][0].uppercaseChar()
        val text = m.groupValues[2].trim().ifEmpty { letter.toString() }
        return Option(letter, text)
    }

    fun normAnswer(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val u = raw.uppercase()
        val sb = StringBuilder()
        for (c in u) if (c in "ABCDEFGH") sb.append(c)
        if (sb.isEmpty()) return raw.trim()
        val seen = LinkedHashSet<Char>()
        for (c in sb.toString()) seen.add(c)
        return seen.joinToString("")
    }
}
