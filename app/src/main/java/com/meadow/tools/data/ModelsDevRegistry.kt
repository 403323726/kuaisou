/** Fetches and caches the models.dev provider and model catalog. */

package com.meadow.tools.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class ModelInfo(
    val id: String,
    val name: String,
    val reasoning: Boolean = false,
    val structuredOutput: Boolean = false,
    val supportsImage: Boolean = false,
    val contextLimit: Int = 0
)

data class ProviderInfo(
    val id: String,
    val name: String,
    val baseUrl: String,
    val docUrl: String = "",
    val apiKeyEnv: String = "",
    val models: List<ModelInfo> = emptyList()
)

sealed interface CatalogState {
    data object Loading : CatalogState
    data class Ready(val providers: List<ProviderInfo>) : CatalogState
    data class Error(val message: String) : CatalogState
}






class ModelsDevRegistry(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()
    
    private val cacheFile = File(context.filesDir, "models_dev_v2.json")
    private val refreshMutex = Mutex()
    private val _state = MutableStateFlow<CatalogState>(CatalogState.Loading)
    val state: StateFlow<CatalogState> = _state

    init {
        scope.launch(Dispatchers.IO) { initialLoad() }
    }

    private suspend fun initialLoad() {
        val cached = readCacheFile()
        if (cached.isNotEmpty()) {
            _state.value = CatalogState.Ready(cached)
        }
        val result = fetch()
        result.onSuccess { providers ->
            writeCacheFile(providers)
            _state.value = CatalogState.Ready(providers)
        }.onFailure { error ->
            if (cached.isEmpty()) {
                _state.value = CatalogState.Error(error.message ?: "目录加载失败")
            }
        }
    }

    suspend fun refresh(): Result<Unit> = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val result = fetch()
            result.onSuccess { providers ->
                writeCacheFile(providers)
                _state.value = CatalogState.Ready(providers)
            }
            result.map { }
        }
    }

    fun providers(): List<ProviderInfo> = (state.value as? CatalogState.Ready)?.providers.orEmpty()
    fun provider(id: String): ProviderInfo? = providers().firstOrNull { it.id == id }
    fun models(id: String): List<ModelInfo> = provider(id)?.models.orEmpty()

    private fun fetch(): Result<List<ProviderInfo>> = runCatching {
        val request = Request.Builder().url(API_URL).get().build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body?.string() ?: error("Empty response")
        }
        parseProviders(body)
    }

    private fun readCacheFile(): List<ProviderInfo> {
        if (!cacheFile.exists()) return emptyList()
        return try {
            parseCached(JSONArray(cacheFile.readText()))
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeCacheFile(providers: List<ProviderInfo>) {
        try {
            val array = JSONArray()
            providers.forEach { p ->
                val models = JSONArray()
                p.models.forEach { m ->
                    models.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("name", m.name)
                            .put("reasoning", m.reasoning)
                            .put("structuredOutput", m.structuredOutput)
                            .put("supportsImage", m.supportsImage)
                            .put("contextLimit", m.contextLimit)
                    )
                }
                array.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("baseUrl", p.baseUrl)
                        .put("docUrl", p.docUrl)
                        .put("apiKeyEnv", p.apiKeyEnv)
                        .put("models", models)
                )
            }
            cacheFile.writeText(array.toString())
        } catch (_: Exception) {
        }
    }

    companion object {
        const val API_URL = "https://models.dev/api.json"
        private val OPENAI_COMPAT_NPM = setOf("@ai-sdk/openai-compatible", "@ai-sdk/openai")
        private val NON_CHAT_KEYWORDS = listOf(
            "embed", "tts", "whisper", "dall-e", "image", "audio", "speech",
            "moderation", "codex", "similarity", "rerank", "transcrib"
        )

         
        fun parseProviders(json: String): List<ProviderInfo> {
            val root = JSONObject(json)
            val result = ArrayList<ProviderInfo>()
            val ids = root.keys()
            while (ids.hasNext()) {
                val id = ids.next()
                val obj = root.optJSONObject(id) ?: continue
                val npm = obj.optString("npm")
                if (npm !in OPENAI_COMPAT_NPM) continue

                val name = obj.optString("name", id)
                val baseUrl = obj.optString("api").ifBlank {
                    if (id == "openai") "https://api.openai.com/v1" else ""
                }
                if (baseUrl.isBlank()) continue
                val env = obj.optJSONArray("env")?.optString(0).orEmpty()

                val modelsObj = obj.optJSONObject("models") ?: JSONObject()
                val models = ArrayList<ModelInfo>()
                val modelKeys = modelsObj.keys()
                while (modelKeys.hasNext()) {
                    val modelId = modelKeys.next()
                    val model = modelsObj.optJSONObject(modelId) ?: continue
                    if (!isChatModel(modelId, model)) continue
                    val contextLimit = model.optJSONObject("limit")?.optInt("context", 0) ?: 0
                    models.add(
                        ModelInfo(
                            id = modelId,
                            name = model.optString("name").ifBlank { modelId },
                            reasoning = model.optBoolean("reasoning", false),
                            structuredOutput = model.optBoolean("structured_output", false),
                            supportsImage = supportsImage(model),
                            contextLimit = contextLimit
                        )
                    )
                }
                models.sortBy { it.id.lowercase() }
                result.add(
                    ProviderInfo(
                        id = id,
                        name = name,
                        baseUrl = baseUrl,
                        docUrl = obj.optString("doc"),
                        apiKeyEnv = env,
                        models = models
                    )
                )
            }
            result.sortBy { it.name.lowercase() }
            return result
        }

        private fun supportsImage(model: JSONObject): Boolean {
            val input = model.optJSONObject("modalities")?.optJSONArray("input") ?: return false
            for (i in 0 until input.length()) {
                if (input.optString(i) == "image") return true
            }
            return false
        }

        private fun isChatModel(id: String, model: JSONObject): Boolean {
            val lower = id.lowercase()
            if (NON_CHAT_KEYWORDS.any { lower.contains(it) }) return false
            val output = model.optJSONObject("modalities")?.optJSONArray("output") ?: return true
            for (i in 0 until output.length()) {
                if (output.optString(i) == "text") return true
            }
            return false
        }

        private fun parseCached(array: JSONArray): List<ProviderInfo> {
            val result = ArrayList<ProviderInfo>()
            for (i in 0 until array.length()) {
                val p = array.optJSONObject(i) ?: continue
                val models = ArrayList<ModelInfo>()
                p.optJSONArray("models")?.let { list ->
                    for (j in 0 until list.length()) {
                        val m = list.optJSONObject(j) ?: continue
                        models.add(
                            ModelInfo(
                                id = m.optString("id"),
                                name = m.optString("name").ifBlank { m.optString("id") },
                                reasoning = m.optBoolean("reasoning", false),
                                structuredOutput = m.optBoolean("structuredOutput", false),
                                supportsImage = m.optBoolean("supportsImage", false),
                                contextLimit = m.optInt("contextLimit", 0)
                            )
                        )
                    }
                }
                val id = p.optString("id")
                if (id.isBlank()) continue
                result.add(
                    ProviderInfo(
                        id = id,
                        name = p.optString("name", id),
                        baseUrl = p.optString("baseUrl"),
                        docUrl = p.optString("docUrl"),
                        apiKeyEnv = p.optString("apiKeyEnv"),
                        models = models
                    )
                )
            }
            return result
        }
    }
}
