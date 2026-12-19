package com.meadow.tools.data

import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.domain.DisplayMode
import com.meadow.tools.ui.theme.ThemeMode
import com.meadow.tools.ui.theme.ThemePalette
import org.json.JSONArray
import org.json.JSONObject

/** JSON representation for AppSettings. Callers pass encryption functions so the codec is testable. */
object SettingsCodec {
    fun encode(settings: AppSettings, encrypt: (String) -> String): String {
        val root = JSONObject()
        root.put("answerSource", settings.answerSource.name)
        root.put("displayMode", settings.displayMode.name)
        root.put("bankAiFallback", settings.bankAiFallback)
        root.put("visionMode", settings.visionMode.name)
        root.put("currentProviderId", settings.currentProviderId)
        root.put("starredProviderIds", JSONArray(settings.starredProviderIds))

        val configs = JSONArray()
        settings.providerConfigs.forEach { config ->
            configs.put(
                JSONObject()
                    .put("providerId", config.providerId)
                    .put("modelId", config.modelId)
                    .put("baseUrl", config.baseUrl)
                    .put("supportsImage", config.supportsImage)
                    .put("apiKey", encrypt(config.apiKey))
            )
        }
        root.put("providerConfigs", configs)

        val overlay = settings.overlay
        root.put(
            "overlay",
            JSONObject()
                .put("content", overlay.content.name)
                .put("anchor", overlay.anchor.name)
                .put("customX", overlay.customX)
                .put("customY", overlay.customY)
                .put("stickToOption", overlay.stickToOption)
                .put("fontSizeSp", overlay.fontSizeSp.toDouble())
                .put("textColor", overlay.textColor)
                .put("textAlpha", overlay.textAlpha.toDouble())
                .put("backgroundColor", overlay.backgroundColor)
                .put("backgroundAlpha", overlay.backgroundAlpha.toDouble())
                .put("autoHideSeconds", overlay.autoHideSeconds)
                .put("minConfidence", overlay.minConfidence.toDouble())
        )
        root.put("autoClickEnabled", settings.autoClickEnabled)
        root.put("autoClickGoNext", settings.autoClickGoNext)
        root.put("floatingXRatio", settings.floatingXRatio.toDouble())
        root.put("floatingYRatio", settings.floatingYRatio.toDouble())
        settings.nextButton?.let { target ->
            root.put(
                "nextButton",
                JSONObject()
                    .put("xRatio", target.xRatio.toDouble())
                    .put("yRatio", target.yRatio.toDouble())
                    .put("packageName", target.packageName)
            )
        }
        settings.ocrRegion?.let { region ->
            root.put(
                "ocrRegion",
                JSONObject()
                    .put("left", region.left)
                    .put("top", region.top)
                    .put("right", region.right)
                    .put("bottom", region.bottom)
                    .put("screenWidth", region.screenWidth)
                    .put("screenHeight", region.screenHeight)
                    .put("rotation", region.rotation)
            )
        }
        root.put("themeMode", settings.themeMode)
        root.put("themePalette", settings.themePalette.name)
        root.put("coursewareOcrImages", settings.coursewareOcrImages)
        root.put("floatTextSizeSp", settings.floatTextSizeSp.toDouble())
        root.put("floatTextColor", settings.floatTextColor)
        root.put("floatTextAlpha", settings.floatTextAlpha.toDouble())
        root.put("floatBackgroundColor", settings.floatBackgroundColor)
        root.put("floatPanelAlpha", settings.floatPanelAlpha.toDouble())
        root.put("floatKeepHighlightColor", settings.floatKeepHighlightColor)
        // v1.6.5: 彩色高亮改为默认开启。旧存档没有该标记，解码时一次性切到默认开启，
        // 之后用户手动关闭会带标记正常保留 false。
        root.put("floatHighlightDefaultOnV1", true)
        return root.toString()
    }

    fun decode(json: String?, decrypt: (String) -> String): AppSettings {
        if (json.isNullOrBlank()) return AppSettings()
        return try {
            val root = JSONObject(json)
            val configs = ArrayList<ProviderConfig>()
            root.optJSONArray("providerConfigs")?.let { array ->
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val providerId = item.optString("providerId")
                    if (providerId.isBlank()) continue
                    configs.add(
                        ProviderConfig(
                            providerId = providerId,
                            apiKey = decrypt(item.optString("apiKey")),
                            modelId = item.optString("modelId"),
                            baseUrl = item.optString("baseUrl"),
                            supportsImage = item.optBoolean("supportsImage", false)
                        )
                    )
                }
            }
            val starred = root.optJSONArray("starredProviderIds")?.let { array ->
                (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
            } ?: DEFAULT_STARRED_PROVIDERS

            val overlay = root.optJSONObject("overlay")?.let { o ->
                OverlayConfig(
                    content = enumOr(o.optString("content"), OverlayContentMode.LETTERS_AND_TEXT),
                    anchor = enumOr(o.optString("anchor"), OverlayAnchor.FOLLOW_OPTION),
                    customX = o.optInt("customX", 80),
                    customY = o.optInt("customY", 300),
                    stickToOption = o.optBoolean("stickToOption", true),
                    fontSizeSp = o.optDouble("fontSizeSp", 15.0).toFloat().coerceIn(9f, 40f),
                    textColor = o.optInt("textColor", 0xFFFFFFFF.toInt()),
                    textAlpha = o.optDouble("textAlpha", 1.0).toFloat().coerceIn(0f, 1f),
                    backgroundColor = o.optInt("backgroundColor", 0xFF141821.toInt()),
                    backgroundAlpha = o.optDouble("backgroundAlpha", 0.82).toFloat().coerceIn(0f, 1f),
                    autoHideSeconds = o.optInt("autoHideSeconds", 8).coerceIn(1, 30),
                    minConfidence = o.optDouble("minConfidence", 0.45).toFloat().coerceIn(0f, 1f)
                )
            } ?: OverlayConfig()

            val nextButton = root.optJSONObject("nextButton")?.let { n ->
                val pkg = n.optString("packageName")
                if (pkg.isBlank()) null else NextButtonTarget(
                    xRatio = n.optDouble("xRatio", 0.0).toFloat(),
                    yRatio = n.optDouble("yRatio", 0.0).toFloat(),
                    packageName = pkg
                )
            }
            val ocrRegion = root.optJSONObject("ocrRegion")?.let { o ->
                OcrRegionSetting(
                    left = o.optInt("left"),
                    top = o.optInt("top"),
                    right = o.optInt("right"),
                    bottom = o.optInt("bottom"),
                    screenWidth = o.optInt("screenWidth"),
                    screenHeight = o.optInt("screenHeight"),
                    rotation = o.optInt("rotation")
                ).takeIf { it.screenWidth > 0 && it.screenHeight > 0 }
            }

            AppSettings(
                answerSource = enumOr(root.optString("answerSource"), AnswerSource.QUESTION_BANK),
                displayMode = enumOr(root.optString("displayMode"), DisplayMode.FLOATING_WINDOW),
                bankAiFallback = root.optBoolean("bankAiFallback", true),
                visionMode = enumOr(root.optString("visionMode"), VisionMode.OFF),
                currentProviderId = root.optString("currentProviderId"),
                providerConfigs = configs,
                starredProviderIds = starred,
                overlay = overlay,
                autoClickEnabled = root.optBoolean("autoClickEnabled", false),
                autoClickGoNext = root.optBoolean("autoClickGoNext", false),
                floatingXRatio = root.optDouble("floatingXRatio", 0.62).toFloat().coerceIn(0f, 1f),
                floatingYRatio = root.optDouble("floatingYRatio", 0.14).toFloat().coerceIn(0f, 1f),
                nextButton = nextButton,
                ocrRegion = ocrRegion,
                themeMode = root.optString("themeMode").takeIf { it == ThemeMode.LIGHT || it == ThemeMode.DARK }
                    ?: ThemeMode.SYSTEM,
                themePalette = ThemePalette.fromName(root.optString("themePalette")),
                coursewareOcrImages = root.optBoolean("coursewareOcrImages", false),
                // v1.6.1: floatTextScale（倍数）迁移为 SP（14sp × 旧倍数）；新字段优先。
                floatTextSizeSp = (if (root.has("floatTextSizeSp")) {
                    root.optDouble("floatTextSizeSp", 14.0).toFloat()
                } else {
                    14f * root.optDouble("floatTextScale", 1.0).toFloat()
                }).coerceIn(9f, 40f),
                floatTextColor = root.optInt("floatTextColor", 0xFFF2F2F2.toInt()),
                floatTextAlpha = root.optDouble("floatTextAlpha", 1.0).toFloat().coerceIn(0f, 1f),
                floatBackgroundColor = root.optInt("floatBackgroundColor", 0xFF101418.toInt()),
                floatPanelAlpha = root.optDouble("floatPanelAlpha", 0.95).toFloat().coerceIn(0f, 1f),
                floatKeepHighlightColor = if (root.optBoolean("floatHighlightDefaultOnV1", false)) {
                    root.optBoolean("floatKeepHighlightColor", true)
                } else {
                    true
                }
            )
        } catch (_: Exception) {
            AppSettings()
        }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
