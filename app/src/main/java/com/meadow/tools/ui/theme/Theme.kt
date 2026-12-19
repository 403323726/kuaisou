package com.meadow.tools.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val MeadowTypography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )
)

/**
 * App theme. In-app screens pass the persisted [themeMode]/[palette] from settings; overlay
 * windows (floating window/overlay) call with defaults so they keep following the system.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MeadowTheme(
    themeMode: String = ThemeMode.SYSTEM,
    palette: ThemePalette = ThemePalette.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme = resolvePaletteColorScheme(context, palette, dark)
    MaterialExpressiveTheme(
        colorScheme = scheme,
        typography = MeadowTypography,
        content = content
    )
}
