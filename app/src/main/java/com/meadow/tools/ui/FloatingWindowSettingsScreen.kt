/** Appearance settings for the floating answer window, with live preview. */

package com.meadow.tools.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meadow.tools.AppGraph
import com.meadow.tools.data.AppSettings
import com.meadow.tools.ui.theme.BackTopBar
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

 
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatingWindowSettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var colorDialog by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        BackTopBar(title = "悬浮窗", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FloatingWindowPreview(settings)

            OverlayGroup("高亮配色") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "彩色高亮",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = settings.floatKeepHighlightColor,
                        onCheckedChange = { enabled ->
                            scope.launch { AppGraph.settings.setFloatKeepHighlightColor(enabled) }
                        }
                    )
                }
            }

            OverlayGroup("文字外观") {
                OverlaySlider(
                    label = "字号",
                    value = settings.floatTextSizeSp,
                    range = 9f..40f,
                    valueText = "${settings.floatTextSizeSp.roundToInt()}sp",
                    onChange = { v -> scope.launch { AppGraph.settings.setFloatTextSize(v) } }
                )
                ColorSettingRow("文字颜色", settings.floatTextColor) { colorDialog = "text" }
                OverlaySlider(
                    label = "文字不透明度",
                    value = settings.floatTextAlpha,
                    range = 0f..1f,
                    valueText = "${(settings.floatTextAlpha * 100).roundToInt()}%",
                    onChange = { v -> scope.launch { AppGraph.settings.setFloatTextAlpha(v) } },
                    steps = 9
                )
            }

            OverlayGroup("背景外观") {
                ColorSettingRow("背景颜色", settings.floatBackgroundColor) { colorDialog = "background" }
                OverlaySlider(
                    label = "背景不透明度",
                    value = settings.floatPanelAlpha,
                    range = 0f..1f,
                    valueText = "${(settings.floatPanelAlpha * 100).roundToInt()}%",
                    onChange = { v -> scope.launch { AppGraph.settings.setFloatBackgroundAlpha(v) } },
                    steps = 9
                )
            }

            OverlayGroup("使用提示") {
                Text(
                    "做题时点击悬浮窗里的“扫描范围”按钮即可框选题目区域；建议把范围框得尽量贴近题目文字，识别更快更准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    colorDialog?.let { which ->
        val isText = which == "text"
        OverlayColorDialog(
            title = if (isText) "文字颜色" else "背景颜色",
            initialColor = if (isText) settings.floatTextColor else settings.floatBackgroundColor,
            onDismiss = { colorDialog = null },
            onConfirm = { color ->
                scope.launch {
                    if (isText) {
                        AppGraph.settings.setFloatTextColor(color)
                    } else {
                        AppGraph.settings.setFloatBackgroundColor(color)
                    }
                }
                colorDialog = null
            }
        )
    }
}











@Composable
private fun FloatingWindowPreview(settings: AppSettings) {
    val keep = settings.floatKeepHighlightColor
    val panelColor = withAlpha(settings.floatBackgroundColor, settings.floatPanelAlpha)
    val textColor = withAlpha(settings.floatTextColor, settings.floatTextAlpha)
    val answerColor = if (keep) withAlpha(0xFFFFD54F.toInt(), settings.floatTextAlpha) else textColor
    val selectedTextColor = if (keep) withAlpha(0xFF21005D.toInt(), settings.floatTextAlpha) else textColor
    val chipColor = if (keep) withAlpha(0xFFFFFFFF.toInt(), 0.15f) else withAlpha(settings.floatTextColor, 0.12f)
    val idleRowColor = if (keep) withAlpha(0xFFFFFFFF.toInt(), 0.10f) else withAlpha(settings.floatTextColor, 0.055f)
    val selectedRowColor = if (keep) {
        withAlpha(0xFFD0BCFF.toInt(), settings.floatPanelAlpha)
    } else {
        withAlpha(settings.floatTextColor, 0.22f)
    }
    val sizeSp = settings.floatTextSizeSp.coerceIn(9f, 40f)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "实时预览",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(panelColor)
                        .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "本地题库",
                            fontSize = 11.sp,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(chipColor)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        PreviewToolbarChip(
                            if (settings.autoClickEnabled) "自动点击：开" else "自动点击：关",
                            textColor,
                            chipColor
                        )
                        Spacer(Modifier.width(6.dp))
                        PreviewToolbarChip("扫描范围", textColor, chipColor)
                        Spacer(Modifier.width(6.dp))
                        PreviewToolbarChip("✕", textColor, chipColor)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "依据线路安规，各类作业人员有权拒绝（ ）。",
                        fontSize = sizeSp.sp,
                        color = textColor,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "答案 AB",
                        fontSize = sizeSp.sp,
                        color = answerColor,
                        fontWeight = FontWeight.Bold,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    PreviewOption(
                        "A. 违章指挥",
                        selectedTextColor,
                        sizeSp,
                        selected = true,
                        backgroundColor = selectedRowColor,
                        topMargin = 3.dp
                    )
                    PreviewOption(
                        "B. 强令冒险作业",
                        selectedTextColor,
                        sizeSp,
                        selected = true,
                        backgroundColor = selectedRowColor,
                        topMargin = 4.dp
                    )
                    PreviewOption(
                        "C. 危险作业",
                        textColor,
                        sizeSp,
                        selected = false,
                        backgroundColor = idleRowColor,
                        topMargin = 4.dp
                    )
                    PreviewOption(
                        "D. 有害工作",
                        textColor,
                        sizeSp,
                        selected = false,
                        backgroundColor = idleRowColor,
                        topMargin = 4.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewToolbarChip(label: String, color: Color, background: Color) {
    Text(
        label,
        fontSize = 11.sp,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun PreviewOption(
    label: String,
    textColor: Color,
    sizeSp: Float,
    selected: Boolean,
    backgroundColor: Color,
    topMargin: Dp = 4.dp
) {
    val shape = if (selected) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 8.dp, bottomEnd = 20.dp, bottomStart = 8.dp)
    } else {
        RoundedCornerShape(16.dp)
    }
    Text(
        label,
        fontSize = sizeSp.sp,
        color = textColor,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topMargin)
            .clip(shape)
            .background(backgroundColor)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
