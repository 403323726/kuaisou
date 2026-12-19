package com.meadow.tools.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.meadow.tools.data.AppSettings
import com.meadow.tools.ui.theme.BackTopBar
import com.meadow.tools.ui.theme.SegmentedSettingsItem

/** Intermediate page grouping the floating-window and overlay appearance settings. */
@Composable
fun DisplaySettingsScreen(
    settings: AppSettings,
    onNavigate: (SettingsPage) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        BackTopBar(title = "覆盖层与悬浮窗", onBack = { onNavigate(SettingsPage.ROOT) })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SegmentedSettingsItem(
                    title = "悬浮窗",
                    icon = Icons.Rounded.PictureInPictureAlt,
                    summary = "题目悬浮卡片 · 可拖动",
                    index = 0,
                    count = 2,
                    onClick = { onNavigate(SettingsPage.FLOAT_WINDOW) },
                    trailing = {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                    }
                )
                SegmentedSettingsItem(
                    title = "覆盖层",
                    icon = Icons.Rounded.Layers,
                    summary = "跟随正确选项的轻量标注",
                    index = 1,
                    count = 2,
                    onClick = { onNavigate(SettingsPage.OVERLAY) },
                    trailing = {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                    }
                )
            }
        }
    }
}
