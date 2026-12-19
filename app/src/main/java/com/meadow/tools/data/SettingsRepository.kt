package com.meadow.tools.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.domain.DisplayMode
import com.meadow.tools.ui.theme.ThemeMode
import com.meadow.tools.ui.theme.ThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private val Context.meadowSettingsStore by preferencesDataStore(name = "meadow_settings")

class SettingsRepository(
    private val context: Context,
    scope: CoroutineScope
) {
    private val settingKey = stringPreferencesKey("settings_json")
    private val legacy: SharedPreferences = context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    private val migrationFlags: SharedPreferences = context.getSharedPreferences("meadow_migration", Context.MODE_PRIVATE)

    val settings: StateFlow<AppSettings> = context.meadowSettingsStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            prefs[settingKey]?.let { SettingsCodec.decode(it, SecretCipher::decrypt) } ?: AppSettings()
        }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    init {
        scope.launch(Dispatchers.IO) { migrateLegacyIfNeeded() }
    }

    private suspend fun migrateLegacyIfNeeded() {
        if (migrationFlags.getBoolean("legacy_imported_v2", false)) return
        val migrated = LegacySettingsMigration.read(legacy)
        if (migrated != null) {
            val current = context.meadowSettingsStore.data.first()[settingKey]
            if (current == null) {
                context.meadowSettingsStore.edit { prefs ->
                    prefs[settingKey] = SettingsCodec.encode(migrated, SecretCipher::encrypt)
                }
            }
        }
        migrationFlags.edit().putBoolean("legacy_imported_v2", true).apply()
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        withContext(Dispatchers.IO) {
            try {
                context.meadowSettingsStore.edit { prefs ->
                    val current = prefs[settingKey]?.let {
                        SettingsCodec.decode(it, SecretCipher::decrypt)
                    } ?: AppSettings()
                    prefs[settingKey] = SettingsCodec.encode(transform(current), SecretCipher::encrypt)
                }
            } catch (e: Exception) {
                com.meadow.tools.core.Logs.w("Settings", "update failed: ${e.message}")
                throw e
            }
        }
    }

    suspend fun setAnswerSource(source: AnswerSource) = update { it.copy(answerSource = source) }
    suspend fun setDisplayMode(mode: DisplayMode) = update { it.copy(displayMode = mode) }
    suspend fun setBankAiFallback(enabled: Boolean) = update { it.copy(bankAiFallback = enabled) }
    suspend fun setVisionMode(mode: VisionMode) = update { it.copy(visionMode = mode) }
    suspend fun setThemeMode(mode: String) = update {
        it.copy(themeMode = if (mode == ThemeMode.LIGHT || mode == ThemeMode.DARK) mode else ThemeMode.SYSTEM)
    }
    suspend fun setThemePalette(palette: ThemePalette) = update { it.copy(themePalette = palette) }
    suspend fun setCoursewareOcrImages(enabled: Boolean) = update {
        it.copy(coursewareOcrImages = enabled)
    }
    suspend fun setFloatTextSize(sizeSp: Float) = update {
        it.copy(floatTextSizeSp = sizeSp.coerceIn(9f, 40f))
    }
    suspend fun setFloatTextColor(color: Int) = update { it.copy(floatTextColor = color) }
    suspend fun setFloatTextAlpha(alpha: Float) = update {
        it.copy(floatTextAlpha = alpha.coerceIn(0f, 1f))
    }
    suspend fun setFloatBackgroundColor(color: Int) = update { it.copy(floatBackgroundColor = color) }
    suspend fun setFloatBackgroundAlpha(alpha: Float) = update {
        it.copy(floatPanelAlpha = alpha.coerceIn(0f, 1f))
    }
    suspend fun setFloatKeepHighlightColor(enabled: Boolean) = update {
        it.copy(floatKeepHighlightColor = enabled)
    }
    suspend fun setOverlay(config: OverlayConfig) = update { it.copy(overlay = config) }
    suspend fun setOcrRegion(region: OcrRegionSetting?) = update { it.copy(ocrRegion = region) }
    suspend fun setAutoClick(enabled: Boolean) = update { it.copy(autoClickEnabled = enabled) }
    suspend fun setAutoClickGoNext(enabled: Boolean) = update { it.copy(autoClickGoNext = enabled) }
    suspend fun setNextButton(target: NextButtonTarget?) = update { it.copy(nextButton = target) }
    suspend fun setFloatingPosition(xRatio: Float, yRatio: Float) = update {
        it.copy(floatingXRatio = xRatio.coerceIn(0f, 1f), floatingYRatio = yRatio.coerceIn(0f, 1f))
    }

    suspend fun setCurrentProvider(providerId: String) {
        update { current ->
            if (current.configFor(providerId) != null) {
                current.copy(currentProviderId = providerId)
            } else {
                current.copy(
                    currentProviderId = providerId,
                    providerConfigs = current.providerConfigs + ProviderConfig(providerId = providerId)
                )
            }
        }
    }

    suspend fun updateProviderConfig(config: ProviderConfig) {
        update { current ->
            val next = current.providerConfigs.filter { it.providerId != config.providerId } + config
            current.copy(providerConfigs = next)
        }
    }

    suspend fun toggleStarred(providerId: String) {
        update { current ->
            val stars = current.starredProviderIds.toMutableList()
            if (providerId in stars) stars.remove(providerId) else stars.add(providerId)
            current.copy(starredProviderIds = stars)
        }
    }
}

/** One-shot migration from the old SharedPreferences("cfg") model. */
object LegacySettingsMigration {
    fun read(prefs: SharedPreferences): AppSettings? {
        val hasOldConfig = prefs.contains("ovShowMode") || prefs.contains("llmBase") ||
            prefs.contains("llmKey") || prefs.contains("answerMode") || prefs.contains("ocrRegionEnabled")
        if (!hasOldConfig) return null

        val overlay = OverlayConfig(
            content = if (prefs.getString("ovShowMode", "text") == "letter") {
                OverlayContentMode.LETTERS
            } else {
                OverlayContentMode.LETTERS_AND_TEXT
            },
            anchor = when (prefs.getString("ovAnchor", "follow")) {
                "topRight" -> OverlayAnchor.TOP_RIGHT
                "bottom" -> OverlayAnchor.BOTTOM
                "custom" -> OverlayAnchor.CUSTOM
                else -> OverlayAnchor.FOLLOW_OPTION
            },
            customX = prefs.getInt("ovCustomX", 80),
            customY = prefs.getInt("ovCustomY", 300),
            stickToOption = prefs.getBoolean("ovFollowOption", true),
            fontSizeSp = prefs.getFloat("ovFontSp", 15f),
            textColor = prefs.getInt("ovTextColor", 0xFFFFFFFF.toInt()),
            textAlpha = prefs.getFloat("ovTextAlpha", 1f),
            backgroundColor = prefs.getInt("ovBgColor", 0xFF141821.toInt()),
            backgroundAlpha = if (prefs.contains("ovBgAlpha")) {
                prefs.getFloat("ovBgAlpha", 0.82f)
            } else {
                prefs.getFloat("ovAlpha", 0.82f)
            },
            autoHideSeconds = (prefs.getLong("ovAutoHideMs", 8000L) / 1000L).toInt().coerceIn(1, 30),
            minConfidence = prefs.getFloat("ovMinConf", 0.45f)
        )

        val region = if (prefs.getBoolean("ocrRegionEnabled", false)) {
            val screenW = prefs.getInt("ocrRegionScreenW", 0)
            val screenH = prefs.getInt("ocrRegionScreenH", 0)
            if (screenW > 0 && screenH > 0) {
                OcrRegionSetting(
                    left = prefs.getInt("ocrRegionLeft", 0),
                    top = prefs.getInt("ocrRegionTop", 0),
                    right = prefs.getInt("ocrRegionRight", 0),
                    bottom = prefs.getInt("ocrRegionBottom", 0),
                    screenWidth = screenW,
                    screenHeight = screenH,
                    rotation = prefs.getInt("ocrRegionRotation", 0)
                )
            } else null
        } else null

        val base = prefs.getString("llmBase", "") ?: ""
        val key = prefs.getString("llmKey", "") ?: ""
        val model = prefs.getString("llmModel", "") ?: ""
        var currentProviderId = ""
        val configs = ArrayList<ProviderConfig>()
        if (base.isNotBlank() || key.isNotBlank() || model.isNotBlank()) {
            val providerId = when {
                base.contains("api.deepseek.com", ignoreCase = true) -> "deepseek"
                base.contains("api.openai.com", ignoreCase = true) -> "openai"
                else -> "CUSTOM"
            }
            currentProviderId = providerId
            configs.add(ProviderConfig(providerId = providerId, apiKey = key, modelId = model, baseUrl = base))
        }

        return AppSettings(
            answerSource = if (prefs.getString("answerMode", "bank") == "book") {
                AnswerSource.COURSEWARE
            } else {
                AnswerSource.QUESTION_BANK
            },
            displayMode = DisplayMode.FLOATING_WINDOW,
            bankAiFallback = prefs.getBoolean("networkFallback", true),
            currentProviderId = currentProviderId,
            providerConfigs = configs,
            overlay = overlay,
            ocrRegion = region
        )
    }
}
