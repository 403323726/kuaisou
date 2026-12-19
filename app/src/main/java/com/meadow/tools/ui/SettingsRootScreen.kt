package com.meadow.tools.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.meadow.tools.AppGraph
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.CatalogState
import com.meadow.tools.data.OverlayAnchor
import com.meadow.tools.data.OverlayContentMode
import com.meadow.tools.ui.theme.SegmentedSettingsItem
import com.meadow.tools.ui.theme.ThemePalette

@Composable
fun SettingsRootScreen(
    settings: AppSettings,
    onNavigate: (SettingsPage) -> Unit
) {
    val catalog by AppGraph.catalog.state.collectAsState()
    val providers = (catalog as? CatalogState.Ready)?.providers.orEmpty()
    val provider = providers.firstOrNull { it.id == settings.currentProviderId }
    val config = settings.configFor(settings.currentProviderId)
    val modelName = config?.modelId?.takeIf { it.isNotBlank() }
    val aiSummary = when {
        settings.currentProviderId.isBlank() -> "未配置"
        else -> listOfNotNull(provider?.name ?: settings.currentProviderId, modelName).joinToString(" · ")
    }

    val displaySummary = buildString {
        append(
            when (settings.displayMode) {
                com.meadow.tools.domain.DisplayMode.OVERLAY -> "覆盖层"
                com.meadow.tools.domain.DisplayMode.FLOATING_WINDOW -> "悬浮窗"
                com.meadow.tools.domain.DisplayMode.OFF -> "关闭"
            }
        )
        if (settings.displayMode == com.meadow.tools.domain.DisplayMode.OVERLAY) {
            append(" · ")
            append(
                when (settings.overlay.content) {
                    OverlayContentMode.LETTERS -> "仅字母"
                    OverlayContentMode.LETTERS_AND_TEXT -> "字母+选项文字"
                }
            )
        }
    }
    val themeSummary = listOfNotNull(
        when (settings.themeMode) {
            com.meadow.tools.ui.theme.ThemeMode.LIGHT -> "浅色"
            com.meadow.tools.ui.theme.ThemeMode.DARK -> "深色"
            else -> "自动"
        },
        settings.themePalette.takeIf { it != ThemePalette.SYSTEM }?.label ?: "莫奈取色"
    ).joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "设置",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SegmentedSettingsItem(
                title = "大模型",
                icon = Icons.Rounded.Extension,
                summary = aiSummary,
                index = 0,
                count = 6,
                onClick = { onNavigate(SettingsPage.AI) },
                trailing = {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            )
            SegmentedSettingsItem(
                title = "覆盖层与悬浮窗",
                icon = Icons.Rounded.PictureInPictureAlt,
                summary = displaySummary,
                index = 1,
                count = 6,
                onClick = { onNavigate(SettingsPage.DISPLAY) },
                trailing = {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            )
            SegmentedSettingsItem(
                title = "自动点击",
                icon = Icons.Rounded.TouchApp,
                summary = if (settings.autoClickEnabled) "开" else "关",
                index = 2,
                count = 6,
                onClick = { onNavigate(SettingsPage.AUTO_CLICK) },
                trailing = {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            )
            SegmentedSettingsItem(
                title = "主题",
                icon = Icons.Rounded.ColorLens,
                summary = themeSummary,
                index = 3,
                count = 6,
                onClick = { onNavigate(SettingsPage.THEME) },
                trailing = {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            )
            SegmentedSettingsItem(
                title = "诊断",
                icon = Icons.Rounded.BugReport,
                summary = "运行状态与日志",
                index = 4,
                count = 6,
                onClick = { onNavigate(SettingsPage.DIAGNOSTICS) },
                trailing = {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            )
            SegmentedSettingsItem(
                title = "关于",
                icon = Icons.Rounded.Info,
                summary = "应用信息",
                index = 5,
                count = 6,
                onClick = { onNavigate(SettingsPage.ABOUT) },
                trailing = {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            )
        }
    }
}
