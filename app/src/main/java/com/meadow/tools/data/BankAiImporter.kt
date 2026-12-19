package com.meadow.tools.data

import android.content.Context
import android.net.Uri
import com.meadow.tools.core.Logs
import com.meadow.tools.core.Nlp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

data class BankSourceFile(
    val fileName: String,
    val fileHash: String,
    val sheets: List<SheetData>
)

data class BankImportIssue(
    val sourceRow: Int,
    val reason: String
)

data class BankImportPreview(
    val fileName: String,
    val sheetName: String,
    val fileHash: String,
    val questions: List<Question>,
    val skipped: List<BankImportIssue>,
    val warnings: List<String>,
    val sourceRowCount: Int,
    val providerName: String,
    val modelName: String
)

data class BankReadResult(val file: BankSourceFile? = null, val error: String? = null)
data class BankConvertResult(val preview: BankImportPreview? = null, val error: String? = null)
data class BankExportResult(val success: Boolean, val message: String)

internal data class SourceRow(val row: Int, val cells: List<String>)
internal data class BankChunk(val rows: List<SourceRow>, val context: List<SourceRow>)
internal data class RawBankItem(
    val sourceRow: Int,
    val skip: Boolean,
    val reason: String? = null,
    val stem: String = "",
    val answer: String = "",
    val options: List<Option> = emptyList()
)

/**
 * AI-driven bank conversion. The sheet is parsed locally; the configured chat model receives
 * row chunks and returns canonical JSON rows; validation, preview, DB commit and XLSX export
 * all happen locally.
 */
class BankAiImporter(
    private val context: Context,
    private val db: Db,
    private val ai: AiClient
) {
    suspend fun readFile(uri: Uri): BankReadResult = withContext(Dispatchers.IO) {
        val bytes = Imports.readBytes(context, uri) ?: return@withContext BankReadResult(error = "无法读取文件")
        val fileName = Imports.importName(context, uri)
        val lowerName = fileName.lowercase()
        if (lowerName.endsWith(".xls")) {
            return@withContext BankReadResult(error = "暂不支持老式 .xls，请先在表格软件中另存为 .xlsx")
        }
        if (!lowerName.endsWith(".xlsx") && !lowerName.endsWith(".csv")) {
            return@withContext BankReadResult(error = "请选择 .xlsx 或 .csv 题库表格")
        }
        val hash = sha256(bytes)
        if (db.fileHashExists("bank", hash)) {
            return@withContext BankReadResult(error = "该文件已导入")
        }
        val sheets = try {
            when {
                lowerName.endsWith(".xlsx") && Imports.isZip(bytes) -> XlsxParser.parse(bytes)
                lowerName.endsWith(".csv") -> listOf(SheetData("Sheet1", CsvParser.parse(Imports.decodeText(bytes))))
                else -> emptyList()
            }
        } catch (e: Exception) {
            Logs.w("BankImport", "parse failed: ${e.message}")
            emptyList()
        }.filter { sheet -> sheet.rows.any { row -> row.any { it.isNotBlank() } } }
        if (sheets.isEmpty()) {
            return@withContext BankReadResult(error = "无法读取题库表格；请使用有效的 .xlsx 或 .csv 文件")
        }
        BankReadResult(BankSourceFile(fileName, hash, sheets))
    }

    private class ChunkFailure(message: String) : Exception(message)

    suspend fun convert(
        source: BankSourceFile,
        sheet: SheetData,
        config: AiRequestConfig,
        progress: (String, Float?) -> Unit = { _, _ -> }
    ): BankConvertResult = withContext(Dispatchers.IO) {
        if (!config.isValid) return@withContext BankConvertResult(error = "请先在“设置 → 大模型”配置可用模型")
        val nonEmpty = sourceRows(sheet.rows)
        if (nonEmpty.isEmpty()) return@withContext BankConvertResult(error = "当前工作表没有数据")
        val chunks = buildChunks(nonEmpty)
        val total = chunks.size
        val workers = minOf(MAX_PARALLEL_CHUNKS, total).coerceAtLeast(1)
        progress("AI 并行转换 0/$total（$workers 路）", 0f)
        val progressLock = Any()
        val collected = try {
            parallelOrdered(
                total = total,
                concurrency = workers,
                onProgress = { done, count ->
                    val fraction = if (count <= 0) 0f else done.toFloat() / count
                    synchronized(progressLock) {
                        progress("AI 转换 $done/$count 完成（$workers 路并行）", fraction)
                    }
                }
            ) { index ->
                val chunk = chunks[index]
                val first = chunk.rows.first().row
                val last = chunk.rows.last().row
                val prompt = BankConversionParser.buildPrompt(chunk, nonEmpty)
                var error: String? = null
                var items: List<RawBankItem>? = null
                for (attempt in 0..1) {
                    try {
                        val content = ai.completeText(
                            config = config,
                            systemPrompt = BankConversionParser.SYSTEM_PROMPT,
                            userPrompt = prompt,
                            temperature = 0.0
                        )
                        val parsed = BankConversionParser.parse(content)
                        items = BankConversionParser.selectChunkRows(parsed, chunk.rows.map { it.row })
                        error = null
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: "模型返回异常"
                        if (attempt == 0) delay(600)
                    }
                }
                items ?: run {
                    Logs.w("BankImport", "chunk $first-$last failed: $error")
                    throw ChunkFailure("第 $first–$last 行转换失败：${error ?: "未知错误"}")
                }
            }.flatten()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChunkFailure) {
            return@withContext BankConvertResult(error = e.message ?: "AI 转换失败")
        } catch (e: Exception) {
            Logs.w("BankImport", "parallel conversion failed: ${e.message}")
            return@withContext BankConvertResult(error = "AI 并行转换失败：${e.message ?: "未知错误"}")
        }
        val questions = ArrayList<Question>()
        val skipped = ArrayList<BankImportIssue>()
        for (item in collected.sortedBy { it.sourceRow }) {
            if (item.skip) {
                skipped.add(BankImportIssue(item.sourceRow, item.reason ?: "AI 判定为非题目行"))
                continue
            }
            val result = BankFormat.validateQuestion(item.sourceRow, item.stem, item.answer, item.options)
            val question = result.question
            if (question != null) {
                questions.add(question)
            } else {
                skipped.add(BankImportIssue(item.sourceRow, result.error ?: "无法转换为规范题目"))
            }
        }
        if (questions.isEmpty()) {
            val firstReason = skipped.firstOrNull()?.let { "（第 ${it.sourceRow} 行：${it.reason}）" } ?: ""
            return@withContext BankConvertResult(error = "AI 转换后没有可导入的有效题目$firstReason")
        }
        val warnings = ArrayList<String>()
        val duplicateGroups = questions.groupBy {
            Nlp.norm(it.stem) + "|" + it.options.joinToString("|") { o -> Nlp.norm(o.text) }
        }.filter { it.value.size > 1 }
        if (duplicateGroups.isNotEmpty()) {
            val duplicateRows = duplicateGroups.values.flatten().map { it.row }.sorted().joinToString("、")
            warnings.add("发现重复题目，涉及源表行：$duplicateRows")
        }
        Logs.i("BankImport", "converted ${questions.size} questions, skipped=${skipped.size}, chunks=${chunks.size}")
        BankConvertResult(
            preview = BankImportPreview(
                fileName = source.fileName,
                sheetName = sheet.name,
                fileHash = source.fileHash,
                questions = questions,
                skipped = skipped.sortedBy { it.sourceRow },
                warnings = warnings,
                sourceRowCount = nonEmpty.size,
                providerName = config.providerName,
                modelName = config.modelName
            )
        )
    }

    /** 手动导入：不调用大模型，按固定表头本地校验并生成与 AI 导入相同的预览。 */
    suspend fun convertManual(source: BankSourceFile, sheet: SheetData): BankConvertResult =
        withContext(Dispatchers.IO) {
            BankManualImport.convert(
                fileName = source.fileName,
                fileHash = source.fileHash,
                sheetName = sheet.name,
                rows = sheet.rows
            )
        }

    suspend fun commit(preview: BankImportPreview): ImportSummary = withContext(Dispatchers.IO) {
        try {
            if (db.fileHashExists("bank", preview.fileHash)) {
                return@withContext ImportSummary(false, "该文件已导入")
            }
            if (preview.questions.isEmpty()) return@withContext ImportSummary(false, "没有可导入的题目")
            val name = preview.fileName.substringBeforeLast('.').ifBlank { preview.fileName }
            val libId = db.importBank(name, preview.fileName, preview.fileHash, preview.questions)
            ImportSummary(true, "已导入 ${preview.questions.size} 题", libId)
        } catch (e: Exception) {
            Logs.w("BankImport", "commit failed: ${e.message}")
            ImportSummary(false, "写入题库失败：${e.message ?: "未知错误"}")
        }
    }

    suspend fun exportBank(libId: Long, output: Uri): BankExportResult = withContext(Dispatchers.IO) {
        try {
            val lib = db.listLibs("bank").firstOrNull { it.id == libId }
                ?: return@withContext BankExportResult(false, "题库不存在")
            val questions = db.questionsForExport(libId)
            if (questions.isEmpty()) return@withContext BankExportResult(false, "题库为空")
            val export = BankFormat.export(questions)
            val bytes = XlsxWriter.write(export.headers, export.rows, lib.name)
            context.contentResolver.openOutputStream(output, "w")?.use { it.write(bytes) }
                ?: return@withContext BankExportResult(false, "无法打开导出文件")
            Logs.i("BankExport", "exported ${questions.size} questions")
            BankExportResult(true, "已导出 ${questions.size} 题")
        } catch (e: Exception) {
            Logs.w("BankExport", "export failed: ${e.message}")
            BankExportResult(false, "导出失败：${e.message ?: "未知错误"}")
        }
    }

    private fun sourceRows(rows: List<List<String>>): List<SourceRow> =
        rows.mapIndexedNotNull { index, cells ->
            val trimmed = cells.map { it.trim() }
            val lastNonEmpty = trimmed.indexOfLast { it.isNotEmpty() }
            if (lastNonEmpty < 0) null else SourceRow(index + 1, trimmed.take(lastNonEmpty + 1))
        }

    private fun buildChunks(rows: List<SourceRow>): List<BankChunk> {
        val groups = ArrayList<List<SourceRow>>()
        var current = ArrayList<SourceRow>()
        var size = 0
        for (row in rows) {
            val len = row.cells.sumOf { it.length + 4 } + 24
            if (current.isNotEmpty() && (current.size >= MAX_CHUNK_ROWS || size + len > MAX_CHUNK_CHARS)) {
                groups.add(current)
                current = ArrayList()
                size = 0
            }
            current.add(row)
            size += len
        }
        if (current.isNotEmpty()) groups.add(current)
        return groups.map { group ->
            val groupIds = group.map { it.row }.toSet()
            val context = rows.filterNot { it.row in groupIds }.take(4)
            BankChunk(group, context)
        }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MAX_CHUNK_ROWS = 35
        const val MAX_CHUNK_CHARS = 6000
        const val MAX_PARALLEL_CHUNKS = 4
    }
}

/**
 * Runs [task] for indices 0 until [total] with at most [concurrency] in flight, invokes
 * [onProgress] as each item finishes, and returns results in index order. Any task failure
 * cancels the remaining work and is rethrown to the caller.
 */
internal suspend fun <T> parallelOrdered(
    total: Int,
    concurrency: Int,
    onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    task: suspend (index: Int) -> T
): List<T> = coroutineScope {
    if (total <= 0) return@coroutineScope emptyList()
    val limit = concurrency.coerceAtLeast(1)
    val permits = Semaphore(limit)
    val finished = AtomicInteger(0)
    val results = arrayOfNulls<Any?>(total)
    val jobs = (0 until total).map { index ->
        async {
            permits.withPermit {
                val value = task(index)
                results[index] = value
                onProgress(finished.incrementAndGet(), total)
                value
            }
        }
    }
    jobs.awaitAll()
    @Suppress("UNCHECKED_CAST")
    (0 until total).map { results[it] as T }
}

/** Pure prompt/response logic for the spreadsheet conversion; unit-testable without Android. */
object BankConversionParser {
    const val SYSTEM_PROMPT =
        "你是严谨的题库表格转换器。严格按照要求把表格行转换为标准题库，只输出 JSON；不要解释，不要输出 markdown。"

    private const val LINE = "\n"

    internal fun parse(content: String): List<RawBankItem> {
        val array = itemsArray(content)
            ?: throw IllegalArgumentException("AI 返回格式无法解析或缺少 items")
        val out = ArrayList<RawBankItem>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: throw IllegalArgumentException("items[$i] 不是对象")
            val rowId = intValue(item, "source_row", "sourceRow", "row", "r")
                ?: throw IllegalArgumentException("items[$i] 缺少 source_row")
            val action = item.optString("action").trim().lowercase()
            val skip = action == "skip" || item.optBoolean("skip", false)
            if (skip) {
                out.add(
                    RawBankItem(
                        sourceRow = rowId,
                        skip = true,
                        reason = item.optString("reason").trim().ifBlank { "AI 判定为非题目行" }
                    )
                )
            } else {
                val options = parseOptions(item.opt("options"))
                out.add(
                    RawBankItem(
                        sourceRow = rowId,
                        skip = false,
                        stem = item.optString("stem").trim(),
                        answer = item.optString("answer").trim(),
                        options = options
                    )
                )
            }
        }
        return out
    }

    /** Accepts the requested {"items":[...]} object, or a plain/fenced top-level items array. */
    private fun itemsArray(content: String): JSONArray? {
        val trimmed = content.trim()
        val unfenced = if (trimmed.startsWith("```")) {
            trimmed.substringAfter('\n', trimmed).substringBeforeLast("```").trim()
        } else {
            trimmed
        }
        if (unfenced.startsWith("[")) {
            runCatching { JSONArray(unfenced) }.getOrNull()?.let { return it }
        }
        val json = AiClient.extractJsonObject(content) ?: return null
        return runCatching { JSONObject(json).optJSONArray("items") }.getOrNull()
    }

    internal fun selectChunkRows(items: List<RawBankItem>, expected: List<Int>): List<RawBankItem> {
        val expectedSet = expected.toSet()
        val inChunk = items.filter { it.sourceRow in expectedSet }
        val grouped = inChunk.groupBy { it.sourceRow }
        val duplicates = grouped.filterValues { it.size > 1 }.keys
        if (duplicates.isNotEmpty()) {
            throw IllegalArgumentException("AI 重复返回行：${duplicates.sorted().joinToString("、")}")
        }
        val missing = expected.filter { it !in grouped }
        if (missing.isNotEmpty()) {
            throw IllegalArgumentException("AI 缺少行：${missing.joinToString("、")}")
        }
        return expected.mapNotNull { grouped[it]?.firstOrNull() }
    }

    internal fun buildPrompt(chunk: BankChunk, allRows: List<SourceRow>): String {
        val rowsJson = rowsJson(chunk.rows)
        val contextJson = rowsJson(chunk.context)
        return buildString {
            append("目标表头固定顺序：题干、答案、选项A、选项B、选项C、选项D")
            append("（选项超过4个时继续用选项E、F…，最多到选项H）。")
            append(LINE)
            append("输出 JSON 结构：")
            append("""{"items":[{"source_row":2,"action":"keep","stem":"原文题干","answer":"B","options":{"A":"原文选项A","B":"原文选项B"}},{"source_row":5,"action":"skip","reason":"答案格式示例"}]}""")
            append(LINE)
            append("规则：")
            append(LINE)
            append("1. 逐字保留题干和选项原文，仅去除首尾空白；不要纠错、改写、翻译、补全或编造。")
            append(LINE)
            append("2. 有选项时 options 的键从 A 开始连续排列（A、B、C…最多 H），每项只写选项文本；answer 使用大写选项字母，多选按字母升序拼接（如 ACD）。")
            append(LINE)
            append("3. 没有选项时不要生成 options；无选项判断题的 answer 统一写“对”或“错”（把 √、×、对、错、正确、错误、Y、N 等按语义转换）。")
            append(LINE)
            append("4. 非题目行（表头、备注、说明、答案格式示例、空白行）返回 action=skip，并在 reason 说明；同题干的格式示例不要当题。")
            append(LINE)
            append("5. 只处理下面 rows 数组中的行；每个 source_row 必须且只能返回一次。context 仅用于理解表头和上下文，不要输出 context 中的行。")
            append(LINE)
            append("6. 无法确定答案或选项时输出 action=skip 并说明原因，不要猜测。")
            append(LINE)
            append("context 行（仅参考，勿输出）：")
            append(contextJson)
            append(LINE)
            append("rows 行（必须逐行转换）：")
            append(rowsJson)
        }
    }

    private fun rowsJson(rows: List<SourceRow>): String {
        val array = JSONArray()
        for (row in rows) {
            array.put(JSONObject().put("r", row.row).put("cells", JSONArray(row.cells)))
        }
        return array.toString()
    }

    private fun parseOptions(raw: Any?): List<Option> {
        val texts = ArrayList<String>()
        when (raw) {
            is JSONObject -> {
                val keys = raw.keys().asSequence().sorted().toList()
                for (key in keys) {
                    val item = raw.opt(key)
                    val text = when (item) {
                        is JSONObject -> item.optString("text").trim()
                        else -> item?.toString()?.trim().orEmpty()
                    }
                    if (text.isNotEmpty()) texts.add(text)
                }
            }
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    val item = raw.opt(i)
                    val text = when (item) {
                        is JSONObject -> item.optString("text").trim()
                        else -> item?.toString()?.trim().orEmpty()
                    }
                    if (text.isNotEmpty()) texts.add(text)
                }
            }
        }
        return texts.take(BankFormat.MAX_OPTIONS).mapIndexed { index, text ->
            Option(('A'.code + index).toChar(), text)
        }
    }

    private fun intValue(obj: JSONObject, vararg keys: String): Int? {
        for (key in keys) {
            if (!obj.has(key)) continue
            val value = obj.opt(key)
            when (value) {
                is Number -> return value.toInt()
                is String -> return value.trim().toIntOrNull()
            }
        }
        return null
    }
}
