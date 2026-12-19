package com.meadow.tools.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meadow.tools.AppGraph
import com.meadow.tools.R

enum class MainTab { WORKBENCH, LIBRARY, SETTINGS }
enum class SettingsPage {
    ROOT, AI, DISPLAY, FLOAT_WINDOW, OVERLAY, AUTO_CLICK, THEME, DIAGNOSTICS, ABOUT;

    /** Hierarchy depth for slide direction: root 0 → sections 1 → detail pages 2. */
    fun depth(): Int = when (this) {
        ROOT -> 0
        DISPLAY, AI, AUTO_CLICK, THEME, DIAGNOSTICS, ABOUT -> 1
        FLOAT_WINDOW, OVERLAY -> 2
    }

    /** Hierarchical back: 二级/三级设置页逐级返回，不再直接跳回设置主页。 */
    fun parent(): SettingsPage? = when (this) {
        DISPLAY -> ROOT
        FLOAT_WINDOW, OVERLAY -> DISPLAY
        AI, AUTO_CLICK, THEME, DIAGNOSTICS, ABOUT -> ROOT
        ROOT -> null
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppRoot() {
    val settings by AppGraph.settings.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(MainTab.WORKBENCH) }
    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }

    // 底栏随主内容区滚动方向动画显示/隐藏；切换主标签或设置页面时恢复显示。
    val bottomBarVisible = rememberSaveable { mutableStateOf(true) }
    val scrollAccumulator = remember { mutableFloatStateOf(0f) }
    var bottomBarHeightPx by remember { mutableFloatStateOf(0f) }
    val baseHideThreshold = with(LocalDensity.current) { 12.dp.toPx() }
    // 隐藏底栏会扩大内容视口。若只按很小的位移隐藏，短页面会从“刚好可滚动”变成“完全不可滚动”，
    // 底栏便再也划不出来。阈值必须大于底栏高度，保证隐藏后仍有滚动余量。
    val hideThreshold = maxOf(baseHideThreshold, bottomBarHeightPx + baseHideThreshold)
    val bottomBarScrollConnection = remember(hideThreshold) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val dy = consumed.y
                // 顶部继续下拉时恢复底栏，即使当前内容已经不够滚动。
                if (available.y > 0f && !bottomBarVisible.value) {
                    bottomBarVisible.value = true
                    scrollAccumulator.floatValue = 0f
                }
                // 页面内容向上滚动 / 向下浏览时 dy 为负：隐藏底栏。
                if (dy < 0f) {
                    if (scrollAccumulator.floatValue > 0f) scrollAccumulator.floatValue = 0f
                    scrollAccumulator.floatValue += dy
                    if (scrollAccumulator.floatValue <= -hideThreshold && bottomBarVisible.value) {
                        bottomBarVisible.value = false
                        scrollAccumulator.floatValue = 0f
                    }
                } else if (dy > 0f) {
                    // 页面内容向下滚动 / 向上返回时 dy 为正：显示底栏。
                    if (scrollAccumulator.floatValue < 0f) scrollAccumulator.floatValue = 0f
                    scrollAccumulator.floatValue += dy
                    if (scrollAccumulator.floatValue >= hideThreshold && !bottomBarVisible.value) {
                        bottomBarVisible.value = true
                        scrollAccumulator.floatValue = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(tab, settingsPage) {
        bottomBarVisible.value = true
        scrollAccumulator.floatValue = 0f
    }

    BackHandler(enabled = tab == MainTab.SETTINGS && settingsPage != SettingsPage.ROOT) {
        settingsPage = settingsPage.parent() ?: SettingsPage.ROOT
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            AnimatedVisibility(
                visible = bottomBarVisible.value,
                enter = slideInVertically(
                    animationSpec = tween(260, easing = FastOutSlowInEasing)
                ) { fullHeight -> fullHeight } + expandVertically(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Bottom
                ) + fadeIn(tween(180)),
                exit = slideOutVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing)
                ) { fullHeight -> fullHeight } + shrinkVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Bottom
                ) + fadeOut(tween(140)),
                label = "bottom-bar-visibility"
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            if (size.height > 0) {
                                bottomBarHeightPx = maxOf(bottomBarHeightPx, size.height.toFloat())
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    ShortNavigationBar {
                    ShortNavigationBarItem(
                        selected = tab == MainTab.WORKBENCH,
                        onClick = { tab = MainTab.WORKBENCH },
                        icon = {
                            Icon(
                                painterResource(
                                    if (tab == MainTab.WORKBENCH) R.drawable.ic_nav_home_round_filled
                                    else R.drawable.ic_nav_home_round
                                ),
                                null
                            )
                        },
                        label = { Text("工作台") }
                    )
                    ShortNavigationBarItem(
                        selected = tab == MainTab.LIBRARY,
                        onClick = { tab = MainTab.LIBRARY },
                        icon = {
                            Icon(
                                painterResource(
                                    if (tab == MainTab.LIBRARY) R.drawable.ic_nav_book_round_filled
                                    else R.drawable.ic_nav_book_round
                                ),
                                null
                            )
                        },
                        label = { Text("知识库") }
                    )
                    ShortNavigationBarItem(
                        selected = tab == MainTab.SETTINGS,
                        onClick = {
                            if (tab == MainTab.SETTINGS && settingsPage != SettingsPage.ROOT) {
                                settingsPage = SettingsPage.ROOT
                            } else {
                                tab = MainTab.SETTINGS
                            }
                        },
                        icon = {
                            Icon(
                                painterResource(
                                    if (tab == MainTab.SETTINGS) R.drawable.ic_nav_settings_round_filled
                                    else R.drawable.ic_nav_settings_round
                                ),
                                null
                            )
                        },
                        label = { Text("设置") }
                    )
                }
            }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .nestedScroll(bottomBarScrollConnection)
        ) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    // 工作台(0) → 知识库(1) → 设置(2)：向右切换时新页从右侧滑入，
                    // 反向切换时从左侧滑入；配合淡入淡出，长度 260ms。
                    val forward = targetState.ordinal > initialState.ordinal
                    val enter = slideInHorizontally(
                        animationSpec = tween(280, easing = FastOutSlowInEasing)
                    ) { width -> if (forward) width / 3 else -width / 3 } + fadeIn(tween(220))
                    val exit = slideOutHorizontally(
                        animationSpec = tween(260, easing = FastOutSlowInEasing)
                    ) { width -> if (forward) -width / 3 else width / 3 } + fadeOut(tween(180))
                    enter togetherWith exit
                },
                label = "main-tab-transition",
                modifier = Modifier.fillMaxSize()
            ) { currentTab ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    when (currentTab) {
                        MainTab.WORKBENCH -> WorkbenchScreen(
                            settings = settings,
                            onOpenLibrary = { tab = MainTab.LIBRARY }
                        )
                        MainTab.LIBRARY -> LibraryScreen()
                        MainTab.SETTINGS -> AnimatedContent(
                            targetState = settingsPage,
                            transitionSpec = {
                                // 进入子设置页：新页从右推入、旧页向左退；返回时反向。
                                val forward = targetState.depth() > initialState.depth()
                                val enter = slideInHorizontally(
                                    animationSpec = tween(300, easing = FastOutSlowInEasing)
                                ) { width -> if (forward) width else -width } + fadeIn(tween(220))
                                val exit = slideOutHorizontally(
                                    animationSpec = tween(260, easing = FastOutSlowInEasing)
                                ) { width -> if (forward) -width / 4 else width / 4 } + fadeOut(tween(180))
                                enter togetherWith exit
                            },
                            label = "settings-page-transition",
                            modifier = Modifier.fillMaxSize()
                        ) { page ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface)
                            ) {
                                when (page) {
                                    SettingsPage.ROOT -> SettingsRootScreen(
                                        settings = settings,
                                        onNavigate = { settingsPage = it }
                                    )
                                    SettingsPage.AI -> AiSettingsScreen(
                                        settings = settings,
                                        onBack = { settingsPage = SettingsPage.ROOT }
                                    )
                                    SettingsPage.DISPLAY -> DisplaySettingsScreen(
                                        settings = settings,
                                        onNavigate = { settingsPage = it }
                                    )
                                    SettingsPage.FLOAT_WINDOW -> FloatingWindowSettingsScreen(
                                        settings = settings,
                                        onBack = { settingsPage = SettingsPage.DISPLAY }
                                    )
                                    SettingsPage.OVERLAY -> OverlaySettingsScreen(
                                        settings = settings,
                                        onBack = { settingsPage = SettingsPage.DISPLAY }
                                    )
                                    SettingsPage.THEME -> ThemeSettingsScreen(
                                        settings = settings,
                                        onBack = { settingsPage = SettingsPage.ROOT }
                                    )
                                    SettingsPage.AUTO_CLICK -> AutoClickSettingsScreen(
                                        settings = settings,
                                        onBack = { settingsPage = SettingsPage.ROOT }
                                    )
                                    SettingsPage.DIAGNOSTICS -> DiagnosticsScreen(
                                        onBack = { settingsPage = SettingsPage.ROOT }
                                    )
                                    SettingsPage.ABOUT -> AboutScreen(
                                        onBack = { settingsPage = SettingsPage.ROOT }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
