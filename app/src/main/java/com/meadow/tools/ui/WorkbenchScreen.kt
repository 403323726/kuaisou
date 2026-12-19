package com.meadow.tools.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meadow.tools.AppGraph
import com.meadow.tools.R
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.OcrRegionSetting
import com.meadow.tools.domain.AnswerMapper
import com.meadow.tools.domain.AnswerOrigin
import com.meadow.tools.domain.AnswerPresentation
import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.domain.DisplayMode
import com.meadow.tools.domain.EngineStatus
import com.meadow.tools.runtime.EngineRuntime
import com.meadow.tools.service.EngineService
import com.meadow.tools.service.StageActions
import com.meadow.tools.ui.theme.ChoiceOption
import com.meadow.tools.ui.theme.ExpressivePrimaryButton
import com.meadow.tools.ui.theme.SingleChoiceRow
import com.meadow.tools.ui.theme.SmallExpressiveButton
import kotlinx.coroutines.launch

private fun statusLabel(status: EngineStatus): String = when (status) {
    EngineStatus.STOPPED -> "已停止"
    EngineStatus.WAITING -> "等待题目"
    EngineStatus.READING -> "读屏中"
    EngineStatus.MATCHING -> "本地匹配"
    EngineStatus.AI_PENDING -> "AI 解答中"
    EngineStatus.ANSWERED -> "已找到答案"
    EngineStatus.NO_MATCH -> "未命中"
    EngineStatus.BLOCKED -> "当前页面受限"
    EngineStatus.ERROR -> "出错了"
}

private fun notificationGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@Composable
fun WorkbenchScreen(
    settings: AppSettings,
    onOpenLibrary: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine by EngineRuntime.state.collectAsStateWithLifecycle()
    val accessibility by EngineRuntime.accessibilityConnected.collectAsStateWithLifecycle()
    val index by AppGraph.search.info.collectAsStateWithLifecycle()
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var notificationsGranted by remember { mutableStateOf(notificationGranted(context)) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> notificationsGranted = granted }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = Settings.canDrawOverlays(context)
                notificationsGranted = notificationGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val needsOverlay = settings.displayMode != DisplayMode.OFF && !overlayGranted
    val needsPermission = !accessibility || needsOverlay || !notificationsGranted

    fun openAccessibility() {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openOverlayPermission() {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        )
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
            text = "工作台",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        StatusCard(
            engine = engine,
            accessibility = accessibility,
            overlayGranted = overlayGranted,
            displayMode = settings.displayMode,
            onStartOrStop = {
                when {
                    engine.running -> EngineService.stop(context)
                    !accessibility -> openAccessibility()
                    needsOverlay -> openOverlayPermission()
                    else -> {
                        EngineService.start(context)
                        // Remind once at the right moment: scan region is best set before answering.
                        if (settings.ocrRegion == null) {
                            Toast.makeText(
                                context,
                                "开始读屏后，点开悬浮窗里的“扫描范围”框选题目区域",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            },
            onSelectRegion = {
                if (!Settings.canDrawOverlays(context)) {
                    Toast.makeText(context, "请先开启悬浮层权限", Toast.LENGTH_SHORT).show()
                    openOverlayPermission()
                } else {
                    val existing = settings.ocrRegion?.rect()
                    val started = StageActions.startRegionSelection(context, existing, onConfirmed = { rect ->
                        val wm = context.getSystemService(WindowManager::class.java)
                        val bounds = wm.currentWindowMetrics.bounds
                        val region = OcrRegionSetting(
                            left = rect.left,
                            top = rect.top,
                            right = rect.right,
                            bottom = rect.bottom,
                            screenWidth = bounds.width(),
                            screenHeight = bounds.height(),
                            rotation = context.resources.configuration.orientation
                        )
                        scope.launch { AppGraph.settings.setOcrRegion(region) }
                    })
                    if (!started) {
                        Toast.makeText(context, "请先开启悬浮层权限", Toast.LENGTH_SHORT).show()
                        openOverlayPermission()
                    }
                }
            },
            hasRegion = settings.ocrRegion != null
        )

        if (needsPermission) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (!accessibility) {
                        PermissionRow("无障碍服务") { SmallExpressiveButton("开启", { openAccessibility() }) }
                    }
                    if (needsOverlay) {
                        PermissionRow("悬浮层权限") { SmallExpressiveButton("开启", { openOverlayPermission() }) }
                    }
                    if (!notificationsGranted) {
                        PermissionRow("通知权限") {
                            SmallExpressiveButton("开启", {
                                if (Build.VERSION.SDK_INT >= 33) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            })
                        }
                    }
                }
            }
        }

        WorkbenchSectionCard(title = "答题源") {
            SingleChoiceRow(
                options = listOf(
                    ChoiceOption(AnswerSource.QUESTION_BANK, "题库"),
                    ChoiceOption(AnswerSource.COURSEWARE, "课件")
                ),
                selected = settings.answerSource,
                onSelect = { source -> scope.launch { AppGraph.settings.setAnswerSource(source) } }
            )
        }

        WorkbenchSectionCard(title = "显示方式") {
            SingleChoiceRow(
                options = listOf(
                    ChoiceOption(DisplayMode.OVERLAY, "覆盖层"),
                    ChoiceOption(DisplayMode.FLOATING_WINDOW, "悬浮窗"),
                    ChoiceOption(DisplayMode.OFF, "关闭")
                ),
                selected = settings.displayMode,
                onSelect = { mode -> scope.launch { AppGraph.settings.setDisplayMode(mode) } }
            )
        }

        if (index.ready) {
            val empty = when (settings.answerSource) {
                AnswerSource.QUESTION_BANK -> index.bankQuestions == 0
                AnswerSource.COURSEWARE -> index.courseChunks == 0
            }
            if (empty) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (settings.answerSource == AnswerSource.QUESTION_BANK) "未导入题库" else "未导入课件",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenLibrary) { Text("导入") }
                    }
                }
            }
        }

        engine.answer?.let { answer ->
            WorkbenchAnswerCard(answer)
        }
    }
}

@Composable
private fun StatusCard(
    engine: com.meadow.tools.runtime.EngineUiState,
    accessibility: Boolean,
    overlayGranted: Boolean,
    displayMode: DisplayMode,
    onStartOrStop: () -> Unit,
    onSelectRegion: () -> Unit,
    hasRegion: Boolean
) {
    val hasAnswer = engine.answer != null
    val scheme = MaterialTheme.colorScheme
    val container = when {
        hasAnswer -> scheme.tertiaryContainer
        engine.running -> scheme.secondaryContainer
        else -> lerp(scheme.surfaceContainerHigh, scheme.secondaryContainer, 0.62f)
    }
    val content = if (hasAnswer) scheme.onTertiaryContainer else scheme.onSecondaryContainer
    val buttonColors = if (hasAnswer) {
        ButtonDefaults.buttonColors(
            containerColor = scheme.onTertiaryContainer,
            contentColor = scheme.tertiaryContainer
        )
    } else {
        ButtonDefaults.buttonColors(
            containerColor = scheme.onSecondaryContainer,
            contentColor = scheme.secondaryContainer
        )
    }
    val busy = engine.status == EngineStatus.READING || engine.status == EngineStatus.MATCHING || engine.status == EngineStatus.AI_PENDING

    Surface(shape = RoundedCornerShape(28.dp), color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
        ) {
            Image(
                painter = painterResource(R.drawable.ic_workbench_hero_decor),
                contentDescription = null,
                colorFilter = ColorFilter.tint(content.copy(alpha = 0.12f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-8).dp, y = 8.dp)
                    .size(60.dp)
            )
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = content)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = statusLabel(engine.status),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = content
                    )
                }
                if (!engine.note.isNullOrBlank()) {
                    Text(
                        text = engine.note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = content.copy(alpha = 0.78f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                val label = when {
                    engine.running -> "停止读屏"
                    !accessibility -> "开启无障碍"
                    displayMode != DisplayMode.OFF && !overlayGranted -> "开启悬浮层权限"
                    else -> "开始读屏"
                }
                ExpressivePrimaryButton(
                    text = label,
                    onClick = onStartOrStop,
                    modifier = Modifier.fillMaxWidth(),
                    icon = if (engine.running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    colors = buttonColors
                )
                if (engine.running && !hasRegion) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "尚未设置扫描范围，正在整屏识别。建议先框选题目区域。",
                            style = MaterialTheme.typography.bodySmall,
                            color = content.copy(alpha = 0.85f),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onSelectRegion) {
                            Text("设置范围", color = content)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchSectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            content()
        }
    }
}

@Composable
private fun PermissionRow(label: String, action: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        action()
    }
}

@Composable
private fun WorkbenchAnswerCard(answer: AnswerPresentation) {
    val source = when (answer.origin) {
        AnswerOrigin.LOCAL_BANK -> "本地题库"
        AnswerOrigin.COURSEWARE_AI -> "课件"
        AnswerOrigin.AI_FALLBACK -> "AI 兜底"
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = source,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            // 题库命中时优先显示题库原题（与悬浮窗一致）。
            val displayStem = answer.libraryStem?.takeIf { it.isNotBlank() } ?: answer.stem
            val displayOptions = answer.libraryOptions.ifEmpty { answer.options }
            if (displayStem.isNotBlank()) {
                Text(
                    text = displayStem,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
            val displayLetters = AnswerMapper.displayAnswerLetters(answer)
            if (displayLetters.isNotBlank()) {
                Text(
                    text = displayLetters,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            } else {
                Text(
                    text = AnswerMapper.displayAnswerText(answer),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            if (displayOptions.isNotEmpty()) {
                val correctLetters = AnswerMapper.highlightOptionLetters(displayOptions, answer)
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    displayOptions.forEach { option ->
                        val correct = option.letter in correctLetters
                        Surface(
                            // MD3E option chips: selected = capsule, unselected = rounded rect.
                            shape = if (correct) RoundedCornerShape(50) else RoundedCornerShape(12.dp),
                            color = if (correct) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            border = if (correct) null else androidx.compose.foundation.BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (correct) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = "${option.letter}. ${option.text}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (correct) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (correct) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else if (answer.texts.isNotEmpty()) {
                Text(
                    text = answer.texts.joinToString(" / "),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            answer.modelName?.takeIf { it.isNotBlank() }?.let { model ->
                Text(
                    text = "$source · $model",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
    }
}
