package com.meadow.tools.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meadow.tools.AppGraph
import com.meadow.tools.R
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.BankImportPreview
import com.meadow.tools.data.BankManualImport
import com.meadow.tools.data.BankSourceFile
import com.meadow.tools.data.ImportSummary
import com.meadow.tools.data.Lib
import com.meadow.tools.data.SheetData
import com.meadow.tools.data.XlsxWriter
import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.ui.theme.ChoiceOption
import com.meadow.tools.ui.theme.ExpressivePrimaryButton
import com.meadow.tools.ui.theme.SegmentedSettingsItem
import com.meadow.tools.ui.theme.SingleChoiceRow
import com.meadow.tools.ui.theme.SmallExpressiveButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings: AppSettings by AppGraph.settings.settings.collectAsStateWithLifecycle()
    var segment by remember { mutableStateOf(AnswerSource.QUESTION_BANK) }
    var importKind by remember { mutableStateOf(AnswerSource.QUESTION_BANK) }
    var libs by remember { mutableStateOf<List<Lib>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var importMessage by remember { mutableStateOf<String?>(null) }
    var importFraction by remember { mutableStateOf<Float?>(null) }
    var previewLib by remember { mutableStateOf<Lib?>(null) }
    var previewQuestions by remember { mutableStateOf<List<com.meadow.tools.data.Question>>(emptyList()) }
    var pendingDelete by remember { mutableStateOf<Lib?>(null) }
    var pendingSheetSource by remember { mutableStateOf<BankSourceFile?>(null) }
    var bankPreview by remember { mutableStateOf<BankImportPreview?>(null) }
    var exportTarget by remember { mutableStateOf<Lib?>(null) }
    var importChoiceDialog by remember { mutableStateOf(false) }
    var manualBankImport by remember { mutableStateOf(false) }

    fun refresh() { refreshTick++ }

    fun beginBankConversion(source: BankSourceFile, sheet: SheetData) {
        val config = AppGraph.currentAiConfig(AppGraph.settings.settings.value)
        if (config == null) {
            Toast.makeText(context, "请先在设置中配置大模型", Toast.LENGTH_LONG).show()
            return
        }
        importing = true
        importMessage = "准备 AI 转换"
        importFraction = null
        scope.launch {
            val result = AppGraph.bankImporter.convert(source, sheet, config) { p, f ->
                scope.launch {
                    importMessage = p
                    if (f != null) importFraction = f.coerceIn(0f, 1f)
                }
            }
            importing = false
            importMessage = null
            importFraction = null
            if (result.preview != null) {
                bankPreview = result.preview
            } else {
                Toast.makeText(context, result.error ?: "AI 转换失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun beginManualBankConversion(source: BankSourceFile, sheet: SheetData) {
        importing = true
        importMessage = "本地解析表格"
        importFraction = null
        scope.launch {
            val result = AppGraph.bankImporter.convertManual(source, sheet)
            importing = false
            importMessage = null
            importFraction = null
            if (result.preview != null) {
                bankPreview = result.preview
            } else {
                Toast.makeText(context, result.error ?: "手动解析失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || importing) return@rememberLauncherForActivityResult
        val kind = importKind
        if (kind == AnswerSource.QUESTION_BANK) {
            val manual = manualBankImport
            if (!manual && AppGraph.currentAiConfig(AppGraph.settings.settings.value) == null) {
                Toast.makeText(context, "请先在“设置 → 大模型”配置模型", Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }
            importing = true
            importMessage = "读取表格"
            importFraction = null
            scope.launch {
                val read = AppGraph.bankImporter.readFile(uri)
                importing = false
                importMessage = null
                importFraction = null
                val source = read.file
                if (source == null) {
                    Toast.makeText(context, read.error ?: "表格读取失败", Toast.LENGTH_LONG).show()
                } else if (source.sheets.size == 1) {
                    val sheet = source.sheets.first()
                    if (manual) beginManualBankConversion(source, sheet) else beginBankConversion(source, sheet)
                } else {
                    pendingSheetSource = source
                }
            }
        } else {
            importing = true
            importMessage = "导入中"
            importFraction = null
            val ocrImages = AppGraph.settings.settings.value.coursewareOcrImages
            scope.launch {
                val summary: ImportSummary = AppGraph.importManager.importCourseware(
                    uri,
                    ocrImages = ocrImages
                ) { p, f ->
                    scope.launch {
                        importMessage = p
                        importFraction = f?.coerceIn(0f, 1f)
                    }
                }
                AppGraph.search.refreshIfNeeded(force = true)
                importing = false
                importMessage = null
                importFraction = null
                Toast.makeText(context, summary.message, Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(XlsxWriter.MIME)
    ) { uri: Uri? ->
        val lib = exportTarget
        exportTarget = null
        if (uri == null || lib == null) return@rememberLauncherForActivityResult
        exporting = true
        scope.launch {
            val result = AppGraph.bankImporter.exportBank(lib.id, uri)
            exporting = false
            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
        }
    }

    val demoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(XlsxWriter.MIME)
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val demo = BankManualImport.demo()
                    val bytes = XlsxWriter.write(demo.headers, demo.rows, "题库导入示例")
                    val out = context.contentResolver.openOutputStream(uri, "w") ?: return@runCatching false
                    out.use { it.write(bytes) }
                    true
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                if (saved) "Demo 示例已保存" else "Demo 示例保存失败",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun startBankPicker(manual: Boolean) {
        manualBankImport = manual
        importKind = AnswerSource.QUESTION_BANK
        importChoiceDialog = false
        picker.launch(arrayOf("*/*"))
    }

    LaunchedEffect(segment, refreshTick) {
        val kind = if (segment == AnswerSource.QUESTION_BANK) "bank" else "book"
        libs = withContext(Dispatchers.IO) { AppGraph.db.listLibs(kind) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "知识库",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        SingleChoiceRow(
            options = listOf(
                ChoiceOption(AnswerSource.QUESTION_BANK, "题库"),
                ChoiceOption(AnswerSource.COURSEWARE, "课件")
            ),
            selected = segment,
            onSelect = { segment = it }
        )
        LibraryFormatCard(
            segment = segment,
            ocrImages = settings.coursewareOcrImages,
            onToggleOcrImages = { on ->
                scope.launch { AppGraph.settings.setCoursewareOcrImages(on) }
            }
        )
        ExpressivePrimaryButton(
            text = if (segment == AnswerSource.QUESTION_BANK) "导入题库" else "导入课件",
            onClick = {
                if (segment == AnswerSource.QUESTION_BANK) {
                    importChoiceDialog = true
                } else {
                    importKind = segment
                    manualBankImport = false
                    picker.launch(arrayOf("*/*"))
                }
            },
            enabled = !importing && !exporting,
            modifier = Modifier.fillMaxWidth()
        )
        if (importing) {
            val fraction = importFraction
            if (fraction != null) {
                LinearWavyProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                importMessage?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
                fraction?.let {
                    Text(
                        "${(it.coerceIn(0f, 1f) * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (libs.isEmpty()) {
            Text(
                text = if (segment == AnswerSource.QUESTION_BANK) "未导入题库" else "未导入课件",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                libs.forEachIndexed { index, lib ->
                    SegmentedSettingsItem(
                        title = lib.name,
                        summary = lib.statText,
                        index = index,
                        count = libs.size,
                        onClick = {
                            previewLib = lib
                            previewQuestions = emptyList()
                            if (lib.kind == "bank") {
                                scope.launch {
                                    previewQuestions = withContext(Dispatchers.IO) {
                                        AppGraph.db.preview(lib.id, 12)
                                    }
                                }
                            }
                        },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = lib.enabled,
                                    onCheckedChange = { on ->
                                        scope.launch {
                                            withContext(Dispatchers.IO) { AppGraph.db.setEnabled(lib.id, on) }
                                            AppGraph.search.refreshIfNeeded(force = true)
                                            refresh()
                                        }
                                    }
                                )
                                if (lib.kind == "bank") {
                                    IconButton(
                                        onClick = {
                                            exportTarget = lib
                                            exportLauncher.launch(exportFileName(lib.name))
                                        },
                                        enabled = !importing && !exporting
                                    ) {
                                        Icon(Icons.Outlined.FileDownload, contentDescription = "导出题库")
                                    }
                                }
                                IconButton(onClick = { pendingDelete = lib }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "删除")
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (importChoiceDialog) {
        val aiReady = AppGraph.currentAiConfig(settings) != null
        // 中和两张卡片的视觉重量：AI 偏浅的 secondaryContainer 稍微加深，
        // 手动偏深的 tertiaryContainer 向对话框底色退 30%。
        val aiCardColor = lerp(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            0.04f
        )
        val manualCardColor = lerp(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            0.30f
        )
        AlertDialog(
            onDismissRequest = { importChoiceDialog = false },
            title = { Text("导入题库") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 500.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        onClick = { if (aiReady) startBankPicker(false) },
                        enabled = aiReady,
                        shape = RoundedCornerShape(28.dp),
                        color = aiCardColor,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val aiContent = MaterialTheme.colorScheme.onSecondaryContainer
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(28.dp))
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_import_ai_decor),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(aiContent.copy(alpha = 0.09f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-12).dp, y = 12.dp)
                                    .size(88.dp)
                            )
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "AI 导入",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (aiReady) aiContent else aiContent.copy(alpha = 0.62f),
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!aiReady) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                                        ) {
                                            Text(
                                                "未配置",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                    }
                                }
                                Text(
                                    if (aiReady) {
                                        "用已配置的大模型自动识别表头并整理题库。"
                                    } else {
                                        "需先在“设置 → 大模型”配置并选择可用模型。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (aiReady) {
                                        aiContent.copy(alpha = 0.8f)
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                                if (aiReady) {
                                    Text(
                                        "点击此卡片选择 .xlsx / .csv 文件 →",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = aiContent
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = manualCardColor,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val manualContent = MaterialTheme.colorScheme.onTertiaryContainer
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(28.dp))
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_import_manual_decor),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(manualContent.copy(alpha = 0.09f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-12).dp, y = 12.dp)
                                    .size(88.dp)
                            )
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "手动导入",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = manualContent
                                )
                                Text(
                                    "格式要求",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = manualContent
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    LibraryFormatPill("支持 .xlsx/.csv")
                                    LibraryFormatPill("不支持 .xls")
                                }
                                LibraryFormatRule("表头", "题干、答案；选填选项A…选项H（2–8 个，A 起连续）")
                                LibraryFormatRule("答案", "单选/多选填 A、AB；判断填 对/错；简答填文本、选项留空")
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = { demoLauncher.launch("题库导入示例.xlsx") },
                                        colors = ButtonDefaults.textButtonColors(contentColor = manualContent)
                                    ) {
                                        Text("下载 Demo 示例")
                                    }
                                    SmallExpressiveButton(
                                        text = "选择文件",
                                        onClick = { startBankPicker(true) }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    pendingSheetSource?.let { source ->
        AlertDialog(
            onDismissRequest = { pendingSheetSource = null },
            title = { Text("选择工作表") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    source.sheets.forEach { sheet ->
                        val rowCount = sheet.rows.count { row -> row.any { it.isNotBlank() } }
                        TextButton(
                            onClick = {
                                pendingSheetSource = null
                                if (manualBankImport) {
                                    beginManualBankConversion(source, sheet)
                                } else {
                                    beginBankConversion(source, sheet)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${sheet.name}（$rowCount 行）", modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingSheetSource = null }) { Text("取消") }
            }
        )
    }

    bankPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = { if (!importing) bankPreview = null },
            title = { Text("导入预览") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "${preview.questions.size} 题 · 跳过 ${preview.skipped.size} 行 · 源表 ${preview.sourceRowCount} 行",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "${preview.sheetName} · ${preview.providerName}/${preview.modelName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    preview.warnings.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    preview.questions.take(6).forEach { q ->
                        Text(
                            "第${q.row}行 · ${q.qtype}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(q.stem, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "答案：${q.answerNorm.ifBlank { q.rawAnswer }}",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    if (preview.questions.size > 6) {
                        Text("另有 ${preview.questions.size - 6} 题未展开", style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.skipped.isNotEmpty()) {
                        Text(
                            "跳过明细",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        preview.skipped.take(8).forEach {
                            Text(
                                "第${it.sourceRow}行：${it.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (preview.skipped.size > 8) {
                            Text("另有 ${preview.skipped.size - 8} 行", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !importing,
                    onClick = {
                        val p = preview
                        scope.launch {
                            importing = true
                            importMessage = "写入题库"
                            importFraction = null
                            val summary = AppGraph.bankImporter.commit(p)
                            importing = false
                            importMessage = null
                            importFraction = null
                            Toast.makeText(context, summary.message, Toast.LENGTH_LONG).show()
                            if (summary.success) {
                                bankPreview = null
                                AppGraph.search.refreshIfNeeded(force = true)
                                refresh()
                            }
                        }
                    }
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(enabled = !importing, onClick = { bankPreview = null }) { Text("取消") }
            }
        )
    }

    previewLib?.let { lib ->
        AlertDialog(
            onDismissRequest = { previewLib = null },
            title = { Text(lib.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(lib.statText, style = MaterialTheme.typography.bodySmall)
                    previewQuestions.forEach { q ->
                        Column {
                            Text(q.stem, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "答案：${q.answerNorm.ifBlank { q.rawAnswer }}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { previewLib = null }) { Text("关闭") }
            }
        )
    }

    pendingDelete?.let { lib ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除 ${lib.name}") },
            text = { Text(if (lib.kind == "bank") "将删除该题库" else "将删除该课件") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        withContext(Dispatchers.IO) { AppGraph.db.deleteLibrary(lib.id) }
                        AppGraph.search.refreshIfNeeded(force = true)
                        refresh()
                    }
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

private fun exportFileName(name: String): String {
    val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "题库" }.take(60)
    return if (cleaned.endsWith(".xlsx", ignoreCase = true)) cleaned else "$cleaned.xlsx"
}

@Composable
private fun LibraryFormatPill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun LibraryFormatRule(label: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
        ) {
            Text(
                label,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Text(
            text,
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.86f)
        )
    }
}

/** Format-support card, scoped to the selected segment. */
@Composable
private fun LibraryFormatCard(
    segment: AnswerSource,
    ocrImages: Boolean,
    onToggleOcrImages: (Boolean) -> Unit
) {
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (segment == AnswerSource.QUESTION_BANK) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.TableChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "题库",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            "支持 .xlsx / .csv；不支持 .xls。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Book,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "课件",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            "支持 TXT / MD / DOCX / PDF。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "导入时识别课件内的图片文字",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = ocrImages, onCheckedChange = onToggleOcrImages)
                }
            }
        }
    }
}
