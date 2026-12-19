package com.meadow.tools.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meadow.tools.AppGraph
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.OverlayAnchor
import com.meadow.tools.data.OverlayConfig
import com.meadow.tools.data.OverlayContentMode
import com.meadow.tools.ui.theme.BackTopBar
import com.meadow.tools.ui.theme.ChoiceOption
import com.meadow.tools.ui.theme.SingleChoiceRow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun OverlaySettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val overlay = settings.overlay
    var colorDialog by remember { mutableStateOf<String?>(null) }

    fun update(transform: (OverlayConfig) -> OverlayConfig) {
        val base = AppGraph.settings.settings.value.overlay
        scope.launch { AppGraph.settings.setOverlay(transform(base)) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BackTopBar(title = "覆盖层", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OverlayPreview(overlay)
            OverlayGroup("显示内容") {
                SingleChoiceRow(
                    options = listOf(
                        ChoiceOption(OverlayContentMode.LETTERS, "仅字母"),
                        ChoiceOption(OverlayContentMode.LETTERS_AND_TEXT, "字母+选项文字")
                    ),
                    selected = overlay.content,
                    onSelect = { mode -> update { it.copy(content = mode) } }
                )
            }
            OverlayGroup("位置") {
                SingleChoiceRow(
                    options = listOf(
                        ChoiceOption(OverlayAnchor.FOLLOW_OPTION, "选项旁"),
                        ChoiceOption(OverlayAnchor.TOP_RIGHT, "右上角"),
                        ChoiceOption(OverlayAnchor.BOTTOM, "底部"),
                        ChoiceOption(OverlayAnchor.CUSTOM, "自定义")
                    ),
                    selected = overlay.anchor,
                    onSelect = { anchor -> update { it.copy(anchor = anchor) } }
                )
                if (overlay.anchor == OverlayAnchor.CUSTOM) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = overlay.customX.toString(),
                            onValueChange = { text -> text.toIntOrNull()?.let { x ->
                                update { it.copy(customX = x.coerceIn(0, 5000)) }
                            } },
                            label = { Text("X") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = overlay.customY.toString(),
                            onValueChange = { text -> text.toIntOrNull()?.let { y ->
                                update { it.copy(customY = y.coerceIn(0, 5000)) }
                            } },
                            label = { Text("Y") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                // “选项旁”始终贴靠当前正确选项；“贴靠选项”开关已移除（字段仅保留用于旧设置兼容）。
            }
            OverlayGroup("文字外观") {
                OverlaySlider(
                    label = "字号",
                    value = overlay.fontSizeSp,
                    range = 9f..40f,
                    valueText = "${overlay.fontSizeSp.roundToInt()}sp",
                    onChange = { value -> update { it.copy(fontSizeSp = value) } }
                )
                ColorSettingRow("文字颜色", overlay.textColor) { colorDialog = "text" }
                OverlaySlider(
                    label = "文字不透明度",
                    value = overlay.textAlpha,
                    range = 0f..1f,
                    valueText = "${(overlay.textAlpha * 100).roundToInt()}%",
                    onChange = { value -> update { it.copy(textAlpha = value) } },
                    steps = 9
                )
            }
            OverlayGroup("背景外观") {
                ColorSettingRow("背景颜色", overlay.backgroundColor) { colorDialog = "background" }
                OverlaySlider(
                    label = "背景不透明度",
                    value = overlay.backgroundAlpha,
                    range = 0f..1f,
                    valueText = "${(overlay.backgroundAlpha * 100).roundToInt()}%",
                    onChange = { value -> update { it.copy(backgroundAlpha = value) } },
                    steps = 9
                )
            }
            OverlayGroup("行为") {
                OverlaySlider(
                    label = "自动隐藏",
                    value = overlay.autoHideSeconds.toFloat(),
                    range = 1f..30f,
                    valueText = "${overlay.autoHideSeconds}s",
                    onChange = { value -> update { it.copy(autoHideSeconds = value.roundToInt().coerceIn(1, 30)) } }
                )
                OverlaySlider(
                    label = "最低置信度",
                    value = overlay.minConfidence,
                    range = 0f..1f,
                    valueText = "%.2f".format(overlay.minConfidence),
                    onChange = { value -> update { it.copy(minConfidence = value) } },
                    steps = 19
                )
            }
        }
    }

    colorDialog?.let { which ->
        val isText = which == "text"
        OverlayColorDialog(
            title = if (isText) "文字颜色" else "背景颜色",
            initialColor = if (isText) overlay.textColor else overlay.backgroundColor,
            onDismiss = { colorDialog = null },
            onConfirm = { color ->
                if (isText) update { it.copy(textColor = color) } else update { it.copy(backgroundColor = color) }
                colorDialog = null
            }
        )
    }
}

@Composable
internal fun OverlayGroup(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
private fun OverlayPreview(config: OverlayConfig) {
    val text = when (config.content) {
        OverlayContentMode.LETTERS -> "B"
        OverlayContentMode.LETTERS_AND_TEXT -> "B  先接接地端"
    }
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    fontSize = config.fontSizeSp.sp,
                    fontWeight = FontWeight.Bold,
                    color = withAlpha(config.textColor, config.textAlpha),
                    modifier = Modifier
                        .background(withAlpha(config.backgroundColor, config.backgroundAlpha), RoundedCornerShape(4.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
internal fun OverlaySlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit,
    supportingText: String? = null,
    steps: Int = 0
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = local.coerceIn(range.start, range.endInclusive),
            onValueChange = { local = it },
            onValueChangeFinished = { onChange(local) },
            valueRange = range,
            steps = steps
        )
        if (!supportingText.isNullOrBlank()) {
            Text(
                supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun ColorSettingRow(label: String, color: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(Color(color or 0xFF000000.toInt()), CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "#%06X".format(color and 0xFFFFFF),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun OverlayColorDialog(
    title: String,
    initialColor: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val opaque = initialColor or 0xFF000000.toInt()
    val initialHsv = remember(opaque) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(opaque, it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }
    val selected = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
    val presets = listOf(
        0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFD54F.toInt(), 0xFF81C784.toInt(),
        0xFF4DD0E1.toInt(), 0xFFE57373.toInt(), 0xFFFFB74D.toInt(), 0xFF64B5F6.toInt()
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .background(Color(selected), RoundedCornerShape(14.dp))
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { preset ->
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .background(Color(preset), CircleShape)
                                .clickable {
                                    val hsv = FloatArray(3)
                                    android.graphics.Color.colorToHSV(preset, hsv)
                                    hue = hsv[0]
                                    saturation = hsv[1]
                                    brightness = hsv[2]
                                }
                        )
                    }
                }
                DialogSlider("色相", hue, 0f..360f) { hue = it }
                DialogSlider("饱和度", saturation, 0f..1f) { saturation = it }
                DialogSlider("明度", brightness, 0f..1f) { brightness = it }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selected) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun DialogSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                if (range.endInclusive <= 1.01f) "%.2f".format(value) else value.roundToInt().toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

internal fun withAlpha(color: Int, alpha: Float): Color {
    val a = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
    return Color((a shl 24) or (color and 0xFFFFFF))
}
