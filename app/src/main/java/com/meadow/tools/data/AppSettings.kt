package com.meadow.tools.data

import com.meadow.tools.core.IntRect
import com.meadow.tools.core.ScreenSig
import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.domain.DisplayMode
import com.meadow.tools.ui.theme.ThemeMode
import com.meadow.tools.ui.theme.ThemePalette

/** How the optional AI vision extractor participates in question recognition. */
enum class VisionMode { OFF, OCR_FALLBACK, ALWAYS }

enum class OverlayContentMode { LETTERS, LETTERS_AND_TEXT }

enum class OverlayAnchor { FOLLOW_OPTION, TOP_RIGHT, BOTTOM, CUSTOM }

data class OverlayConfig(
    val content: OverlayContentMode = OverlayContentMode.LETTERS_AND_TEXT,
    val anchor: OverlayAnchor = OverlayAnchor.FOLLOW_OPTION,
    val customX: Int = 80,
    val customY: Int = 300,
    /** 旧版开关字段，仅为旧设置 JSON 兼容保留；“选项旁”模式现在始终贴靠正确选项。 */
    val stickToOption: Boolean = true,
    val fontSizeSp: Float = 15f,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val textAlpha: Float = 1f,
    val backgroundColor: Int = 0xFF141821.toInt(),
    val backgroundAlpha: Float = 0.82f,
    val autoHideSeconds: Int = 8,
    val minConfidence: Float = 0.45f
)

data class OcrRegionSetting(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val screenWidth: Int,
    val screenHeight: Int,
    val rotation: Int
) {
    fun rect(): IntRect = IntRect(left, top, right, bottom)
    fun signature(): ScreenSig = ScreenSig(screenWidth, screenHeight, rotation)
}

/** x/y are normalized to 0..1 of the current display. */
data class NextButtonTarget(
    val xRatio: Float,
    val yRatio: Float,
    val packageName: String
)

data class ProviderConfig(
    val providerId: String,
    val apiKey: String = "",
    val modelId: String = "",
    val baseUrl: String = "",
    /** Used only for custom OpenAI-compatible services; catalog models use models.dev metadata. */
    val supportsImage: Boolean = false
)

val DEFAULT_STARRED_PROVIDERS = listOf(
    "openai", "github-copilot", "deepseek", "xiaomi", "moonshotai"
)

data class AppSettings(
    val answerSource: AnswerSource = AnswerSource.QUESTION_BANK,
    val displayMode: DisplayMode = DisplayMode.FLOATING_WINDOW,
    val bankAiFallback: Boolean = true,
    val visionMode: VisionMode = VisionMode.OFF,
    val currentProviderId: String = "",
    val providerConfigs: List<ProviderConfig> = emptyList(),
    val starredProviderIds: List<String> = DEFAULT_STARRED_PROVIDERS,
    val overlay: OverlayConfig = OverlayConfig(),
    val autoClickEnabled: Boolean = false,
    val autoClickGoNext: Boolean = false,
    val floatingXRatio: Float = 0.62f,
    val floatingYRatio: Float = 0.14f,
    val nextButton: NextButtonTarget? = null,
    val ocrRegion: OcrRegionSetting? = null,
    /** App-internal theme only; overlay windows keep following the system. */
    val themeMode: String = ThemeMode.SYSTEM,
    val themePalette: ThemePalette = ThemePalette.SYSTEM,
    /** Courseware import: OCR text inside DOCX embedded images (off by default, slower). */
    val coursewareOcrImages: Boolean = false,
    /**
     * 悬浮窗外观（与覆盖层设置一致，颜色字段为 RGB，实际效果由颜色 × 不透明度决定）。
     *  - floatTextSizeSp：题干、选项、答案行统一字号（SP），不再使用倍数；
     *  - floatTextColor / floatTextAlpha：文字颜色与不透明度（0..1）；
     *  - floatBackgroundColor / floatPanelAlpha：面板背景颜色与不透明度（0..1，0 全透明，1 不透明）。
     */
    val floatTextSizeSp: Float = 14f,
    val floatTextColor: Int = 0xFFF2F2F2.toInt(),
    val floatTextAlpha: Float = 1f,
    val floatBackgroundColor: Int = 0xFF101418.toInt(),
    val floatPanelAlpha: Float = 0.95f,
    /**
     * 彩色高亮：答案行/折叠字母黄色、选中选项紫色底（底色不透明度跟随面板背景，
     * 选中文字深紫）。关闭时全部文字使用所选文字颜色，选中项用同色高亮底。默认开启。
     */
    val floatKeepHighlightColor: Boolean = true
) {
    fun configFor(providerId: String): ProviderConfig? = providerConfigs.firstOrNull { it.providerId == providerId }
}
