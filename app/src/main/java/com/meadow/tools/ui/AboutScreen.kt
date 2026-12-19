package com.meadow.tools.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.meadow.tools.BuildConfig
import com.meadow.tools.R
import com.meadow.tools.ui.theme.BackTopBar
import com.meadow.tools.ui.theme.SegmentedSettingsItem
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 项目上传后填入完整 GitHub 仓库地址；留空时更新入口只提示尚未公开。 */
private const val GITHUB_REPO_URL = "https://github.com/403323726/kuaisou"

private data class OpenSourceComponent(
    val badge: String,
    val name: String,
    val license: String,
    val description: String
)

private val OPEN_SOURCE_COMPONENTS = listOf(
    OpenSourceComponent("JC", "Jetpack Compose", "Apache 2.0", "UI、Foundation、Runtime 与动画基础"),
    OpenSourceComponent("M3", "Material 3 Expressive", "Apache 2.0", "主题、组件与表达性动效"),
    OpenSourceComponent("MI", "Material Icons", "Apache 2.0", "扩展图标集"),
    OpenSourceComponent("AX", "AndroidX Foundations", "Apache 2.0", "Annotation、Collection、SavedState、Startup 等基础运行时"),
    OpenSourceComponent("AC", "AndroidX Core", "Apache 2.0", "Android 兼容层与 Kotlin 扩展"),
    OpenSourceComponent("AA", "AndroidX Activity", "Apache 2.0", "Compose 页面宿主与返回栈"),
    OpenSourceComponent("AL", "AndroidX Lifecycle", "Apache 2.0", "生命周期、ViewModel 与 Compose 集成"),
    OpenSourceComponent("AD", "AndroidX DataStore", "Apache 2.0", "应用配置持久化"),
    OpenSourceComponent("AG", "AndroidX Graphics Shapes", "Apache 2.0", "Material 3 Expressive 形状与形变"),
    OpenSourceComponent("AW", "AndroidX Window", "Apache 2.0", "窗口与自适应设备形态"),
    OpenSourceComponent("KT", "Kotlin", "Apache 2.0", "Kotlin 标准库与运行时"),
    OpenSourceComponent("KO", "kotlinx.coroutines", "Apache 2.0", "协程与异步任务调度"),
    OpenSourceComponent("KS", "kotlinx.serialization", "Apache 2.0", "序列化基础库"),
    OpenSourceComponent("OK", "OkHttp", "Apache 2.0", "HTTP 网络请求"),
    OpenSourceComponent("OI", "Okio", "Apache 2.0", "I/O 缓冲与流处理"),
    OpenSourceComponent("ON", "ONNX Runtime", "MIT", "端侧 OCR 模型推理"),
    OpenSourceComponent("PDF", "PDFBox-Android", "Apache 2.0", "PDF 文档解析"),
    OpenSourceComponent("SVG", "AndroidSVG", "Apache 2.0", "SVG 解析与渲染"),
    OpenSourceComponent("BC", "Bouncy Castle", "Bouncy Castle License", "PDF 加密与签名支持")
)

@Composable
fun AboutScreen(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        BackTopBar(title = "关于", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AboutHeroCard()
            AboutStatementCard()
            AboutResourcesSection()
        }
    }
}

/**
 * 长方形动态主卡：四层形状以卡片宽度为基准由内向外逐级放大，
 * 最外层允许大部分落在卡片画布之外并被圆角裁切；
 * 应用名称与版本号叠在形状之上，应用图标位于旋转中心。
 */
@Composable
private fun AboutHeroCard() {
    val cardShape = RoundedCornerShape(28.dp)
    Surface(
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(208.dp)
                .clip(cardShape)
        ) {
            AboutLoadingBackdrop(modifier = Modifier.fillMaxSize())
            AboutAppIcon(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(80.dp)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * MD3E 风格的 Cookie9Sided 背景：四层同心叠加，尺寸由内向外明显递增，
 * 最外层最大且大部分在卡片之外；各层缓慢正反向旋转。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AboutLoadingBackdrop(modifier: Modifier = Modifier) {
    val shape = MaterialShapes.Cookie9Sided.toShape()
    val primary = MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "aboutLoader")
    val rotation1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(44000, easing = LinearEasing), RepeatMode.Restart),
        label = "aboutLoaderRotation1"
    )
    val rotation2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(36000, easing = LinearEasing), RepeatMode.Restart),
        label = "aboutLoaderRotation2"
    )
    val rotation3 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(30000, easing = LinearEasing), RepeatMode.Restart),
        label = "aboutLoaderRotation3"
    )
    val rotation4 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "aboutLoaderRotation4"
    )
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val width = maxWidth
        val layers = listOf(
            Triple(width * 1.35f, rotation1, 0.06f),
            Triple(width * 0.88f, -rotation2, 0.08f),
            Triple(width * 0.60f, rotation3, 0.10f),
            Triple(width * 0.36f, -rotation4, 0.125f)
        )
        layers.forEach { (layerSize, angle, alpha) ->
            Box(
                modifier = Modifier
                    .size(layerSize)
                    .graphicsLayer { rotationZ = angle }
                    .clip(shape)
                    .background(primary.copy(alpha = alpha))
            )
        }
    }
}

/**
 * 点按应用图标触发轻微形状变形；正在变形/回弹期间忽略新的点按，
 * 直到复位动画完成才重新接收。
 */
@Composable
private fun AboutAppIcon(modifier: Modifier = Modifier) {
    val corner = remember { Animatable(28f) }
    val scale = remember { Animatable(1f) }
    val rotation = remember { Animatable(0f) }
    val eggActive = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val morphSpec = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = rotation.value
            }
            .clip(RoundedCornerShape(corner.value.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        if (!eggActive.value) {
                            eggActive.value = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            scope.launch {
                                try {
                                    coroutineScope {
                                        launch { corner.animateTo(42f, morphSpec) }
                                        launch { scale.animateTo(1.045f, morphSpec) }
                                        launch { rotation.animateTo(-3f, morphSpec) }
                                    }
                                    delay(550)
                                    coroutineScope {
                                        launch { corner.animateTo(28f, morphSpec) }
                                        launch { scale.animateTo(1f, morphSpec) }
                                        launch { rotation.animateTo(0f, morphSpec) }
                                    }
                                } finally {
                                    eggActive.value = false
                                }
                            }
                        }
                    }
                )
            }
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
    }
}

@Composable
private fun AboutStatementCard() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "statementChevron"
    )
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = "宇宙安全声明",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { rotationZ = chevron }
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "本应用在设备本地完成读屏识别、OCR 与题库匹配；仅当用户主动开启 AI 功能时，必要的题目文本或截图才会发送至用户配置的模型服务。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "本应用仅供学习使用，请勿用于任何违反法律法规或平台规则的用途。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutResourcesSection() {
    var licensesOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SegmentedSettingsItem(
            title = "开源许可",
            icon = Icons.Rounded.Code,
            summary = "第三方组件许可",
            index = 0,
            count = 2,
            onClick = { licensesOpen = true },
            trailing = {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
            }
        )
        SegmentedSettingsItem(
            title = "应用更新",
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.ic_github),
                    contentDescription = "GitHub",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(24.dp)
                )
            },
            summary = "查看项目源码与更新",
            index = 1,
            count = 2,
            onClick = {
                if (GITHUB_REPO_URL.isBlank()) {
                    Toast.makeText(context, "GitHub 仓库尚未公开", Toast.LENGTH_SHORT).show()
                } else {
                    uriHandler.openUri(GITHUB_REPO_URL)
                }
            },
            trailing = {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
            }
        )
    }

    if (licensesOpen) {
        OpenSourceLicenseDialog(onDismiss = { licensesOpen = false })
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OpenSourceLicenseDialog(onDismiss: () -> Unit) {
    val badgeShape = MaterialShapes.Cookie9Sided.toShape()
    val maxListHeight = (LocalConfiguration.current.screenHeightDp * 0.52f).dp
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(badgeShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "开源许可",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalIconButton(
                    onClick = onDismiss,
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxListHeight),
                contentPadding = PaddingValues(top = 2.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(
                    items = OPEN_SOURCE_COMPONENTS,
                    key = { _, component -> component.name }
                ) { _, component ->
                    OpenSourceComponentCard(component)
                }
            }
        },
        confirmButton = {}
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OpenSourceComponentCard(component: OpenSourceComponent) {
    val badgeShape = MaterialShapes.Cookie4Sided.toShape()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(badgeShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = component.badge,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = component.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = component.license,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = component.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
