package com.meadow.tools.data

import com.meadow.tools.core.Nlp

/**
 * 手动导入：不调用大模型，按固定表头在本地直接解析表格。
 *
 * 表头行要求：至少包含“题干”“答案”两列；有选项时添加“选项A”…“选项H”
 * （列顺序不限，字母必须从 A 开始连续；2–8 个选项）。数据从表头后的非空行开始，
 * 每行一题；无选项的判断题（答案对/错）与简答题（答案为文本）同样支持。
 * 不符合规则的行由 [BankFormat.validateQuestion] 给出跳过原因，在预览中展示。
 */
object BankManualImport {
    private data class Header(
        val rowIndex: Int,
        val stemCol: Int,
        val answerCol: Int,
        val optionCols: Map<Char, Int>
    )

    fun convert(
        fileName: String,
        fileHash: String,
        sheetName: String,
        rows: List<List<String>>
    ): BankConvertResult {
        val nonEmpty = rows.mapIndexedNotNull { index, cells ->
            val trimmed = cells.map { it.trim() }
            val lastNonEmpty = trimmed.indexOfLast { it.isNotEmpty() }
            if (lastNonEmpty < 0) null else index to trimmed.take(lastNonEmpty + 1)
        }
        val header = findHeader(nonEmpty)
            ?: return BankConvertResult(
                error = "未找到表头：表头行需包含“题干”“答案”，有选项时再加“选项A”…“选项H”（可下载 Demo 示例对照）"
            )
        val dataRows = nonEmpty.filter { it.first > header.rowIndex }
        if (dataRows.isEmpty()) return BankConvertResult(error = "表格中没有题目数据")

        val questions = ArrayList<Question>()
        val skipped = ArrayList<BankImportIssue>()
        for ((index, cells) in dataRows) {
            val rowNumber = index + 1
            val stem = cells.getOrElse(header.stemCol) { "" }
            val answer = cells.getOrElse(header.answerCol) { "" }
            val options = header.optionCols.map { (letter, col) ->
                Option(letter, cells.getOrElse(col) { "" })
            }
            val result = BankFormat.validateQuestion(rowNumber, stem, answer, options)
            val question = result.question
            if (question != null) {
                questions.add(question)
            } else {
                skipped.add(BankImportIssue(rowNumber, result.error ?: "无法转换为规范题目"))
            }
        }
        if (questions.isEmpty()) {
            val firstReason = skipped.firstOrNull()?.let { "（第 ${it.sourceRow} 行：${it.reason}）" } ?: ""
            return BankConvertResult(error = "手动导入没有可导入的有效题目$firstReason；请对照 Demo 示例检查表头与答案格式")
        }

        val warnings = ArrayList<String>()
        val duplicateGroups = questions.groupBy {
            Nlp.norm(it.stem) + "|" + it.options.joinToString("|") { o -> Nlp.norm(o.text) }
        }.filter { it.value.size > 1 }
        if (duplicateGroups.isNotEmpty()) {
            val duplicateRows = duplicateGroups.values.flatten().map { it.row }.sorted().joinToString("、")
            warnings.add("发现重复题目，涉及源表行：$duplicateRows")
        }

        return BankConvertResult(
            preview = BankImportPreview(
                fileName = fileName,
                sheetName = sheetName,
                fileHash = fileHash,
                questions = questions,
                skipped = skipped.sortedBy { it.sourceRow },
                warnings = warnings,
                sourceRowCount = dataRows.size,
                providerName = "手动导入",
                modelName = "本地解析"
            )
        )
    }

    /** 手动导入 Demo（.xlsx）：覆盖单选、多选、带选项判断题、无选项判断题、简答题。 */
    fun demo(): BankExport {
        val headers = BankFormat.headers(4)
        val rows = listOf(
            listOf("以下哪项属于保护接地方式？", "B", "绝缘", "接地", "短路", "断路"),
            listOf("下列属于绝缘安全工器具的是（ ）。", "ABC", "绝缘手套", "验电器", "绝缘靴", "安全帽"),
            listOf("安全工器具使用前应进行检查。", "对", "正确", "错误", "", ""),
            listOf("发现有人触电时，应立即切断电源或使触电者脱离电源。", "对", "", "", "", ""),
            listOf(
                "简述发现有人触电时的处理步骤。",
                "立即切断电源或使触电者脱离电源，再进行急救并拨打急救电话。",
                "", "", "", ""
            )
        )
        return BankExport(headers, rows)
    }

    private fun findHeader(rows: List<Pair<Int, List<String>>>): Header? {
        for ((index, cells) in rows) {
            val stemCol = cells.indexOfFirst { BankFormat.isStemHeader(it) }
            if (stemCol < 0) continue
            val answerCol = cells.indexOfFirst { BankFormat.isAnswerHeader(it) }
            if (answerCol < 0) continue
            val optionCols = sortedMapOf<Char, Int>()
            cells.forEachIndexed { col, cell ->
                BankFormat.optionHeaderLetter(cell)?.let { letter ->
                    if (!optionCols.containsKey(letter)) optionCols[letter] = col
                }
            }
            return Header(index, stemCol, answerCol, optionCols)
        }
        return null
    }
}
