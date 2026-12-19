package com.meadow.tools.data

import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.domain.DisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCodecTest {
    @Test
    fun roundTripsAllUserVisibleSettings() {
        val overlay = OverlayConfig(
            content = OverlayContentMode.LETTERS,
            anchor = OverlayAnchor.CUSTOM,
            customX = 123,
            customY = 456,
            stickToOption = false,
            fontSizeSp = 22f,
            textColor = 0xFFAABBCC.toInt(),
            textAlpha = 0.7f,
            backgroundColor = 0xFF112233.toInt(),
            backgroundAlpha = 0.4f,
            autoHideSeconds = 12,
            minConfidence = 0.33f
        )
        val settings = AppSettings(
            answerSource = AnswerSource.COURSEWARE,
            displayMode = DisplayMode.FLOATING_WINDOW,
            bankAiFallback = false,
            visionMode = VisionMode.ALWAYS,
            currentProviderId = "CUSTOM",
            providerConfigs = listOf(ProviderConfig("CUSTOM", "enc-key", "vision-model", "http://127.0.0.1:18080/v1", supportsImage = true)),
            starredProviderIds = listOf("deepseek", "xiaomi"),
            overlay = overlay,
            autoClickEnabled = true,
            autoClickGoNext = true,
            floatingXRatio = 0.2f,
            floatingYRatio = 0.3f,
            nextButton = NextButtonTarget(0.25f, 0.9f, "com.example.exam"),
            ocrRegion = OcrRegionSetting(0, 100, 500, 900, 1080, 2400, 1),
            floatTextSizeSp = 22f,
            floatTextColor = 0xFFEEDDCC.toInt(),
            floatTextAlpha = 0.45f,
            floatBackgroundColor = 0xFF223344.toInt(),
            // 0% 不透明度必须允许并完整往返。
            floatPanelAlpha = 0f,
            floatKeepHighlightColor = true
        )
        val encoded = SettingsCodec.encode(settings) { it }
        val decoded = SettingsCodec.decode(encoded) { it }
        assertEquals(settings, decoded)
    }

    @Test
    fun defaultsToFloatingWindowAndBankSource() {
        val decoded = SettingsCodec.decode(null) { it }
        assertEquals(DisplayMode.FLOATING_WINDOW, decoded.displayMode)
        assertEquals(AnswerSource.QUESTION_BANK, decoded.answerSource)
        assertEquals(VisionMode.OFF, decoded.visionMode)
        assertTrue(decoded.bankAiFallback)
        assertEquals(0.45f, decoded.overlay.minConfidence, 0.01f)
    }

    @Test
    fun invalidJsonFallsBackToDefaults() {
        val decoded = SettingsCodec.decode("{broken") { it }
        assertEquals(DisplayMode.FLOATING_WINDOW, decoded.displayMode)
    }

    @Test
    fun migratesLegacyFloatTextScaleToSpAndKeepsPanelOpacity() {
        val legacy = """{"floatPanelAlpha":0.6,"floatTextScale":1.25,"displayMode":"FLOATING_WINDOW"}"""
        val decoded = SettingsCodec.decode(legacy) { it }
        assertEquals(17.5f, decoded.floatTextSizeSp, 0.01f)
        assertEquals(0.6f, decoded.floatPanelAlpha, 0.001f)
        assertEquals(0xFFF2F2F2.toInt(), decoded.floatTextColor)
        assertEquals(1f, decoded.floatTextAlpha, 0.001f)
        assertEquals(0xFF101418.toInt(), decoded.floatBackgroundColor)
        // v1.6.5 起旧存档也一次性迁移为默认开启彩色高亮。
        assertTrue(decoded.floatKeepHighlightColor)
    }

    @Test
    fun explicitHighlightOffSurvivesRoundTripAfterDefaultMigration() {
        val off = AppSettings(floatKeepHighlightColor = false)
        val decoded = SettingsCodec.decode(SettingsCodec.encode(off) { it }) { it }
        assertEquals(false, decoded.floatKeepHighlightColor)
    }

    @Test
    fun allowsFullZeroToOneHundredOpacityRange() {
        val zero = SettingsCodec.decode("""{"floatPanelAlpha":0.0}""") { it }
        val full = SettingsCodec.decode("""{"floatPanelAlpha":1.0}""") { it }
        assertEquals(0f, zero.floatPanelAlpha, 0.0001f)
        assertEquals(1f, full.floatPanelAlpha, 0.0001f)
    }
}
