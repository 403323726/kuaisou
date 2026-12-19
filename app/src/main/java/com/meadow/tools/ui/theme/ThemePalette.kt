package com.meadow.tools.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** App theme mode codes persisted in settings: "" follows the system, "light"/"dark" force it. */
object ThemeMode {
    const val SYSTEM = ""
    const val LIGHT = "light"
    const val DARK = "dark"
}

/** Seed palettes; SYSTEM = Android 12+ dynamic color (Monet). */
enum class ThemePalette(val label: String) {
    SYSTEM("莫奈取色"),
    TEAL("青色"),
    BLUE("蓝色"),
    PURPLE("紫色"),
    AMBER("琥珀"),
    GREEN("绿色"),
    CYAN("天青"),
    ROSE("玫红"),
    ORANGE("橙色"),
    SLATE("石板灰");

    companion object {
        fun fromName(raw: String?): ThemePalette =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

private data class PaletteSeeds(
    val lightPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightTertiary: Color,
    val lightTertiaryContainer: Color,
    val darkPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkTertiary: Color,
    val darkTertiaryContainer: Color
)

private val FallbackLightScheme = lightColorScheme(
    primary = Color(0xFF1E6551),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFADF0D6),
    onPrimaryContainer = Color(0xFF002116),
    secondary = Color(0xFF4B6359),
    secondaryContainer = Color(0xFFD8E8DD),
    tertiary = Color(0xFF3F6286),
    tertiaryContainer = Color(0xFFD6E4FF),
    surface = Color(0xFFF7FBF7),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F6F1),
    surfaceContainer = Color(0xFFEAF0EB),
    surfaceContainerHigh = Color(0xFFE4EAE5),
    surfaceContainerHighest = Color(0xFFDDE4DF),
    onSurface = Color(0xFF191F1B),
    onSurfaceVariant = Color(0xFF414A44)
)

private val FallbackDarkScheme = darkColorScheme(
    primary = Color(0xFF91D3BA),
    onPrimary = Color(0xFF003829),
    primaryContainer = Color(0xFF00513E),
    onPrimaryContainer = Color(0xFFADF0D6),
    secondary = Color(0xFFB3CCC0),
    secondaryContainer = Color(0xFF334A3F),
    tertiary = Color(0xFFA7CBEF),
    tertiaryContainer = Color(0xFF2B425E),
    surface = Color(0xFF111713),
    surfaceContainerLowest = Color(0xFF0C120E),
    surfaceContainerLow = Color(0xFF191F1B),
    surfaceContainer = Color(0xFF1D241F),
    surfaceContainerHigh = Color(0xFF272E29),
    surfaceContainerHighest = Color(0xFF313934),
    onSurface = Color(0xFFE0E6E1),
    onSurfaceVariant = Color(0xFFBFC9C2)
)

private val PaletteSeedsTable: Map<ThemePalette, PaletteSeeds> = mapOf(
    ThemePalette.TEAL to PaletteSeeds(
        lightPrimary = Color(0xFF1E6551), lightPrimaryContainer = Color(0xFFADF0D6),
        lightTertiary = Color(0xFF3F6286), lightTertiaryContainer = Color(0xFFD6E4FF),
        darkPrimary = Color(0xFF91D3BA), darkPrimaryContainer = Color(0xFF00513E),
        darkTertiary = Color(0xFFA7CBEF), darkTertiaryContainer = Color(0xFF2B425E)
    ),
    ThemePalette.BLUE to PaletteSeeds(
        lightPrimary = Color(0xFF345CA8), lightPrimaryContainer = Color(0xFFD9E2FF),
        lightTertiary = Color(0xFF6C5677), lightTertiaryContainer = Color(0xFFFCDBFE),
        darkPrimary = Color(0xFFABC7FF), darkPrimaryContainer = Color(0xFF194277),
        darkTertiary = Color(0xFFE2BBF6), darkTertiaryContainer = Color(0xFF4B3258)
    ),
    ThemePalette.PURPLE to PaletteSeeds(
        lightPrimary = Color(0xFF7A4BC0), lightPrimaryContainer = Color(0xFFEBDDFF),
        lightTertiary = Color(0xFF71564B), lightTertiaryContainer = Color(0xFFFFDCC4),
        darkPrimary = Color(0xFFD6BAFF), darkPrimaryContainer = Color(0xFF601DA8),
        darkTertiary = Color(0xFFE5BDB9), darkTertiaryContainer = Color(0xFF5C4035)
    ),
    ThemePalette.AMBER to PaletteSeeds(
        lightPrimary = Color(0xFF8A5B00), lightPrimaryContainer = Color(0xFFFFDDB1),
        lightTertiary = Color(0xFF6B5B41), lightTertiaryContainer = Color(0xFFF6DEBE),
        darkPrimary = Color(0xFFFFB94B), darkPrimaryContainer = Color(0xFF6A4200),
        darkTertiary = Color(0xFFD9C3A4), darkTertiaryContainer = Color(0xFF52432F)
    ),
    ThemePalette.GREEN to PaletteSeeds(
        lightPrimary = Color(0xFF3B6939), lightPrimaryContainer = Color(0xFFBCF0B5),
        lightTertiary = Color(0xFF19696B), lightTertiaryContainer = Color(0xFFA9EFF1),
        darkPrimary = Color(0xFFA1D39A), darkPrimaryContainer = Color(0xFF235124),
        darkTertiary = Color(0xFF8DD4D5), darkTertiaryContainer = Color(0xFF004F51)
    ),
    ThemePalette.CYAN to PaletteSeeds(
        lightPrimary = Color(0xFF006A6A), lightPrimaryContainer = Color(0xFF9CF1F1),
        lightTertiary = Color(0xFF4C6077), lightTertiaryContainer = Color(0xFFD4E4F7),
        darkPrimary = Color(0xFF80D5D4), darkPrimaryContainer = Color(0xFF004F4F),
        darkTertiary = Color(0xFFB4C8DF), darkTertiaryContainer = Color(0xFF34474D)
    ),
    ThemePalette.ROSE to PaletteSeeds(
        lightPrimary = Color(0xFFA43752), lightPrimaryContainer = Color(0xFFFFD9DE),
        lightTertiary = Color(0xFF7A5368), lightTertiaryContainer = Color(0xFFFFD7F2),
        darkPrimary = Color(0xFFFFB2BD), darkPrimaryContainer = Color(0xFF862345),
        darkTertiary = Color(0xFFEAB9DC), darkTertiaryContainer = Color(0xFF613B50)
    ),
    ThemePalette.ORANGE to PaletteSeeds(
        lightPrimary = Color(0xFF9A4B21), lightPrimaryContainer = Color(0xFFFFDBCC),
        lightTertiary = Color(0xFF6C562E), lightTertiaryContainer = Color(0xFFF5DFA8),
        darkPrimary = Color(0xFFFFB693), darkPrimaryContainer = Color(0xFF7A3012),
        darkTertiary = Color(0xFFD9C48D), darkTertiaryContainer = Color(0xFF513F1B)
    ),
    ThemePalette.SLATE to PaletteSeeds(
        lightPrimary = Color(0xFF515E71), lightPrimaryContainer = Color(0xFFD7E3F8),
        lightTertiary = Color(0xFF6B5676), lightTertiaryContainer = Color(0xFFF4D9FC),
        darkPrimary = Color(0xFFB9C8E3), darkPrimaryContainer = Color(0xFF39465A),
        darkTertiary = Color(0xFFD8BEE4), darkTertiaryContainer = Color(0xFF533F5E)
    )
)

private fun lerp(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f
)

/** Derives a full light/dark scheme from 4 seed colors (algorithm). */
private fun presetScheme(seeds: PaletteSeeds, darkTheme: Boolean): ColorScheme {
    val base = if (darkTheme) darkColorScheme() else lightColorScheme()
    val primary = if (darkTheme) seeds.darkPrimary else seeds.lightPrimary
    val darkPrimary = seeds.darkPrimary
    val lightPrimary = seeds.lightPrimary
    val primaryContainer = if (darkTheme) seeds.darkPrimaryContainer else seeds.lightPrimaryContainer
    val tertiary = if (darkTheme) seeds.darkTertiary else seeds.lightTertiary
    val tertiaryContainer = if (darkTheme) seeds.darkTertiaryContainer else seeds.lightTertiaryContainer

    val foreground = if (darkTheme) Color(0xFFE5E1E9) else Color(0xFF1B1B1F)
    val surface = lerp(if (darkTheme) Color(0xFF131318) else Color(0xFFFCF8FD), primary, if (darkTheme) 0.02f else 0.028f)
    val secondary = lerp(primary, foreground, 0.32f)
    val secondaryContainer = lerp(surface, primaryContainer, 0.62f)
    val onSecondaryContainer = if (darkTheme) lerp(secondaryContainer, Color.White, 0.86f) else lerp(secondaryContainer, Color.Black, 0.84f)
    val outline = lerp(foreground, surface, 0.52f)
    val outlineVariant = lerp(foreground, surface, if (darkTheme) 0.78f else 0.84f)
    val surfaceContainerLow = lerp(surface, foreground, if (darkTheme) 0.045f else 0.032f)
    val surfaceContainer = lerp(surface, foreground, if (darkTheme) 0.075f else 0.055f)
    val surfaceContainerHigh = lerp(surface, foreground, if (darkTheme) 0.105f else 0.08f)
    val surfaceContainerHighest = lerp(surface, foreground, if (darkTheme) 0.14f else 0.105f)
    val inversePrimary = if (darkTheme) lightPrimary else darkPrimary

    return base.copy(
        primary = primary,
        onPrimary = if (darkTheme) lerp(seeds.darkPrimaryContainer, Color(0xFF131318), 0.82f) else Color.White,
        primaryContainer = primaryContainer,
        onPrimaryContainer = lerp(primaryContainer, foreground, 0.86f),
        inversePrimary = inversePrimary,
        secondary = secondary,
        onSecondary = if (darkTheme) Color(0xFF131318) else Color.White,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = if (darkTheme) Color(0xFF131318) else Color.White,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = lerp(tertiaryContainer, foreground, 0.86f),
        background = surface,
        onBackground = foreground,
        surface = surface,
        onSurface = foreground,
        surfaceVariant = lerp(surface, foreground, 0.14f),
        onSurfaceVariant = lerp(foreground, surface, 0.26f),
        outline = outline,
        outlineVariant = outlineVariant,
        surfaceContainerLowest = lerp(surface, foreground, if (darkTheme) -0.03f else -0.035f),
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        inverseSurface = lerp(foreground, surface, -0.2f),
        inverseOnSurface = if (darkTheme) Color(0xFF131318) else Color(0xFFFDF8FD)
    )
}

fun resolvePaletteColorScheme(
    context: android.content.Context,
    palette: ThemePalette,
    darkTheme: Boolean
): ColorScheme {
    if (palette == ThemePalette.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    if (palette == ThemePalette.SYSTEM || palette == ThemePalette.TEAL) {
        return if (darkTheme) FallbackDarkScheme else FallbackLightScheme
    }
    val seeds = PaletteSeedsTable.getValue(palette)
    return presetScheme(seeds, darkTheme)
}

fun ThemePalette.previewColors(darkTheme: Boolean): Triple<Color, Color, Color> {
    if (this == ThemePalette.SYSTEM) {
        // Monet preview: neutral purple-grey trio approximating dynamic color.
        return if (darkTheme) {
            Triple(Color(0xFFD0BCFF), Color(0xFF4F378B), Color(0xFFCCC2DC))
        } else {
            Triple(Color(0xFF6750A4), Color(0xFFEADDFF), Color(0xFF7D5260))
        }
    }
    val seeds = PaletteSeedsTable.getValue(this)
    return Triple(
        if (darkTheme) seeds.darkPrimary else seeds.lightPrimary,
        if (darkTheme) seeds.darkPrimaryContainer else seeds.lightPrimaryContainer,
        if (darkTheme) seeds.darkTertiaryContainer else seeds.lightTertiaryContainer
    )
}
