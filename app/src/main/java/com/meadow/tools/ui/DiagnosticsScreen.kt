package com.meadow.tools.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meadow.tools.AppGraph
import com.meadow.tools.BuildConfig
import com.meadow.tools.core.Logs
import com.meadow.tools.ocr.OcrModels
import com.meadow.tools.runtime.EngineRuntime
import com.meadow.tools.ui.theme.BackTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logs by Logs.lines.collectAsStateWithLifecycle()
    val engine by EngineRuntime.state.collectAsStateWithLifecycle()
    val accessibility by EngineRuntime.accessibilityConnected.collectAsStateWithLifecycle()
    val index by AppGraph.search.info.collectAsStateWithLifecycle()
    val catalog by AppGraph.catalog.state.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxSize()) {
        BackTopBar(title = "诊断", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoRow("版本", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    InfoRow("无障碍", if (accessibility) "已连接" else "未连接")
                    InfoRow("引擎", if (engine.running) "运行中" else "已停止")
                    InfoRow("OCR", if (OcrModels.ready()) "就绪" else "未就绪")
                    InfoRow("题库", "${index.bankQuestions} 题")
                    InfoRow("课件", "${index.courseChunks} 段")
                    InfoRow("模型目录", when (val state = catalog) {
                        is com.meadow.tools.data.CatalogState.Ready -> "${state.providers.size} 个服务"
                        is com.meadow.tools.data.CatalogState.Loading -> "加载中"
                        is com.meadow.tools.data.CatalogState.Error -> "加载失败"
                    })
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    scope.launch {
                        AppGraph.search.refreshIfNeeded(force = true)
                        Toast.makeText(context, "索引已刷新", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("重建索引") }
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("diagnostics", logs.joinToString("\n")))
                    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                }) { Text("复制日志") }
                TextButton(onClick = { Logs.clear() }) { Text("清空日志") }
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = logs.takeLast(200).joinToString("\n").ifBlank { "暂无日志" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
