package com.meadow.tools.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.meadow.tools.AppGraph
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.NextButtonTarget
import com.meadow.tools.service.ForegroundTracker
import com.meadow.tools.service.TapCalibration
import com.meadow.tools.ui.theme.BackTopBar
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoClickSettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize()) {
        BackTopBar(title = "自动点击", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自动点击", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.autoClickEnabled,
                        onCheckedChange = { on ->
                            scope.launch { AppGraph.settings.setAutoClick(on) }
                        }
                    )
                }
            }

            if (settings.autoClickEnabled) {
                // "点击答案后进入下一题" card with the target app integrated below a divider.
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "点击答案后进入下一题",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = settings.autoClickGoNext,
                                enabled = settings.nextButton != null,
                                onCheckedChange = { on ->
                                    scope.launch { AppGraph.settings.setAutoClickGoNext(on) }
                                }
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                        TargetAppRow(
                            packageName = settings.nextButton?.packageName,
                            onCalibrate = {
                                TapCalibration.start(
                                    context,
                                    onPicked = { x, y, packageName ->
                                        scope.launch {
                                            AppGraph.settings.setNextButton(
                                                NextButtonTarget(x, y, packageName)
                                            )
                                            Toast.makeText(context, "已校准", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onError = { message ->
                                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        )
                        if (settings.nextButton != null) {
                            Text(
                                "下一题位置已校准",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            val targetPkg = settings.nextButton.packageName
                            val latest = remember(targetPkg, settings.autoClickEnabled) {
                                ForegroundTracker.recentCandidates(context.packageName).firstOrNull()
                            }
                            if (latest != null && latest != targetPkg) {
                                Text(
                                    "最近使用的应用是「${appLabelOf(context, latest)}」（$latest），与当前校准目标不一致；" +
                                        "自动点“下一题”只在目标 App 内生效，请点“校准下一题位置”重新校准。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            } else {
                                Text(
                                    "自动点击答案在任意做题 App 生效；自动点“下一题”仅在已校准的目标 App 内生效。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                }

                // How-to card.
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("如何校准“下一题”位置", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "1. 先在目标做题 App 里停留一次（App 会自动记住上一个前台应用）；\n" +
                                "2. 回到这里点“校准下一题位置”，系统会自动切回目标 App；\n" +
                                "3. 直接点击目标 App 里“下一题”按钮所在的位置；\n" +
                                "4. 校准成功后，本页会显示“下一题位置已校准”，并可以打开“点击答案后进入下一题”。\n" +
                                "提示：目标 App 界面变化（如弹窗、换布局）后需要重新校准。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetAppRow(
    packageName: String?,
    onCalibrate: () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (packageName.isNullOrBlank()) {
            Text(
                "目标 App：未校准",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
        } else {
            val appLabel = remember(packageName) { appLabelOf(context, packageName) }
            val icon = remember(packageName) {
                runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            }
            if (icon != null) {
                IconFromDrawable(icon, Modifier.size(34.dp))
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    appLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        TextButton(onClick = onCalibrate) {
            Text("校准下一题位置")
        }
    }
}

private fun appLabelOf(context: Context, packageName: String): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
}.getOrDefault(packageName)

@Composable
private fun IconFromDrawable(drawable: Drawable, modifier: Modifier = Modifier) {
    val bmp = remember(drawable) {
        runCatching {
            val w = drawable.intrinsicWidth.coerceIn(1, 256)
            val h = drawable.intrinsicHeight.coerceIn(1, 256)
            android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                val canvas = android.graphics.Canvas(b)
                drawable.setBounds(0, 0, w, h)
                drawable.draw(canvas)
            }
        }.getOrNull()
    }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            modifier = modifier
        )
    } else {
        androidx.compose.foundation.layout.Box(
            modifier = modifier.background(Color.Transparent)
        )
    }
}
