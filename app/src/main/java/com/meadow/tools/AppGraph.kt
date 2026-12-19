package com.meadow.tools

import android.content.Context
import com.meadow.tools.data.AiClient
import com.meadow.tools.data.AiRequestConfig
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.BankAiImporter
import com.meadow.tools.data.Db
import com.meadow.tools.data.ImportManager
import com.meadow.tools.data.ModelsDevRegistry
import com.meadow.tools.data.SearchService
import com.meadow.tools.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Small hand-written dependency container; no Hilt/KSP. */
object AppGraph {
    lateinit var appContext: Context
        private set
    lateinit var applicationScope: CoroutineScope
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var db: Db
        private set
    lateinit var catalog: ModelsDevRegistry
        private set
    lateinit var search: SearchService
        private set
    lateinit var importManager: ImportManager
        private set
    lateinit var bankImporter: BankAiImporter
        private set
    val aiClient: AiClient = AiClient()

    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        appContext = context.applicationContext
        applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        db = Db.get(appContext)
        settings = SettingsRepository(appContext, applicationScope)
        catalog = ModelsDevRegistry(appContext, applicationScope)
        search = SearchService(db, applicationScope)
        importManager = ImportManager(appContext, db)
        bankImporter = BankAiImporter(appContext, db, aiClient)
    }

    /** Image input capability from models.dev metadata, or the explicit custom-provider switch. */
    fun modelSupportsImage(settings: AppSettings): Boolean {
        val providerId = settings.currentProviderId.ifBlank { return false }
        val saved = settings.configFor(providerId) ?: return false
        if (providerId == "CUSTOM") return saved.supportsImage && saved.modelId.isNotBlank()
        return catalog.provider(providerId)
            ?.models
            ?.firstOrNull { it.id == saved.modelId }
            ?.supportsImage == true
    }

    /** Returns a usable current AI configuration or null when the selected provider is incomplete. */
    fun currentAiConfig(settings: AppSettings): AiRequestConfig? {
        val providerId = settings.currentProviderId.ifBlank { return null }
        val saved = settings.configFor(providerId) ?: return null
        val provider = catalog.provider(providerId)
        val baseUrl = saved.baseUrl.ifBlank { provider?.baseUrl.orEmpty() }
        val config = AiRequestConfig(
            providerName = provider?.name ?: if (providerId == "CUSTOM") "自定义" else providerId,
            modelName = saved.modelId,
            baseUrl = baseUrl,
            apiKey = saved.apiKey,
            supportsImage = modelSupportsImage(settings)
        )
        return config.takeIf { it.isValid }
    }
}
