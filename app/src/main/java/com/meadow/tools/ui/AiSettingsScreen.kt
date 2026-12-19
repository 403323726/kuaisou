package com.meadow.tools.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meadow.tools.AppGraph
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.CatalogState
import com.meadow.tools.data.ModelInfo
import com.meadow.tools.data.ProviderConfig
import com.meadow.tools.data.ProviderInfo
import com.meadow.tools.data.VisionMode
import com.meadow.tools.ui.theme.BackTopBar
import com.meadow.tools.ui.theme.ChoiceOption
import com.meadow.tools.ui.theme.ProviderLogo
import com.meadow.tools.ui.theme.SingleChoiceRow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AiSettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val catalogState by AppGraph.catalog.state.collectAsState()
    val providers = (catalogState as? CatalogState.Ready)?.providers.orEmpty()

    var providerSheet by remember { mutableStateOf(false) }
    var modelSheet by remember { mutableStateOf(false) }
    var providerQuery by remember { mutableStateOf("") }
    var modelQuery by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var onlyImageModels by remember { mutableStateOf(false) }

    val currentId = settings.currentProviderId
    val currentConfig = settings.configFor(currentId)
    val provider = providers.firstOrNull { it.id == currentId }
    val providerName = when {
        currentId.isBlank() -> "选择服务"
        currentId == "CUSTOM" -> "自定义服务"
        else -> provider?.name ?: currentId
    }
    val modelInfo = provider?.models?.firstOrNull { it.id == currentConfig?.modelId }
    val imageModel = when {
        currentId.isBlank() -> false
        currentId == "CUSTOM" -> currentConfig?.supportsImage == true && !currentConfig?.modelId.isNullOrBlank()
        else -> modelInfo?.supportsImage == true
    }
    val aiConfigReady = AppGraph.currentAiConfig(settings) != null
    val visionReady = imageModel && aiConfigReady
    val visionHint = when {
        currentId.isBlank() -> "请先选择服务与模型"
        currentId == "CUSTOM" && (currentConfig?.modelId.isNullOrBlank() || !imageModel) ->
            "请填写模型并开启“支持图片输入”"
        !imageModel -> "当前模型不支持图片输入"
        !aiConfigReady -> "请补全 API Key、Base URL 等配置"
        else -> null
    }

    // Local text-field drafts. Deriving the field value directly from the DataStore flow made
    // every keystroke race against the async persistence round-trip, which re-emitted stale
    // text and made the cursor jump. Drafts keep typing stable; persistence is best-effort.
    var apiKeyDraft by remember(currentId) { mutableStateOf(currentConfig?.apiKey.orEmpty()) }
    var baseUrlDraft by remember(currentId) { mutableStateOf(currentConfig?.baseUrl.orEmpty()) }
    var modelIdDraft by remember(currentId) { mutableStateOf(currentConfig?.modelId.orEmpty()) }

    fun updateConfig(transform: (ProviderConfig) -> ProviderConfig) {
        scope.launch {
            AppGraph.settings.update { current ->
                val id = current.currentProviderId
                if (id.isBlank()) return@update current
                val cfg = current.configFor(id) ?: ProviderConfig(providerId = id)
                val next = transform(cfg)
                current.copy(
                    providerConfigs = current.providerConfigs.filterNot { it.providerId == id } + next
                )
            }
        }
    }

    fun selectProvider(id: String) {
        providerSheet = false
        val catalogReady = catalogState is CatalogState.Ready
        val catalogProvider = (catalogState as? CatalogState.Ready)?.providers?.firstOrNull { it.id == id }
        scope.launch {
            var autoDisabledVision = false
            AppGraph.settings.update { current ->
                val existing = current.configFor(id)
                val visionOn = current.visionMode != VisionMode.OFF
                val imageModels = catalogProvider?.models?.filter { it.supportsImage }.orEmpty()
                val existingModel = existing?.modelId.orEmpty()
                val existingIsImage = if (id == "CUSTOM") {
                    existing?.supportsImage == true && existingModel.isNotBlank()
                } else {
                    catalogProvider?.models?.firstOrNull { it.id == existingModel }?.supportsImage == true
                }
                val providerHasNoImageModel = visionOn && id != "CUSTOM" && catalogReady &&
                    catalogProvider != null && imageModels.isEmpty()
                val chosenModel = when {
                    visionOn && id != "CUSTOM" && imageModels.isNotEmpty() ->
                        if (existingIsImage) existingModel else imageModels.first().id
                    visionOn && providerHasNoImageModel ->
                        existingModel.ifBlank { catalogProvider?.models?.firstOrNull()?.id.orEmpty() }
                    else -> existingModel.ifBlank { catalogProvider?.models?.firstOrNull()?.id.orEmpty() }
                }
                autoDisabledVision = providerHasNoImageModel
                val baseUrl = if (id == "CUSTOM") {
                    existing?.baseUrl.orEmpty()
                } else {
                    catalogProvider?.baseUrl.orEmpty().ifBlank { existing?.baseUrl.orEmpty() }
                }
                val config = (existing ?: ProviderConfig(providerId = id)).copy(
                    modelId = chosenModel,
                    baseUrl = baseUrl
                )
                current.copy(
                    providerConfigs = current.providerConfigs.filterNot { it.providerId == id } + config,
                    currentProviderId = id,
                    visionMode = if (providerHasNoImageModel) VisionMode.OFF else current.visionMode
                )
            }
            if (autoDisabledVision) {
                Toast.makeText(context, "该服务没有支持图片输入的模型，AI 识图已关闭", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun selectCatalogModel(model: ModelInfo) {
        modelSheet = false
        val visionWasOn = settings.visionMode != VisionMode.OFF
        scope.launch {
            AppGraph.settings.update { current ->
                val providerId = current.currentProviderId
                val configs = current.providerConfigs.map { c ->
                    if (c.providerId == providerId) c.copy(modelId = model.id) else c
                }
                current.copy(
                    providerConfigs = configs,
                    visionMode = if (!model.supportsImage) VisionMode.OFF else current.visionMode
                )
            }
            if (visionWasOn && !model.supportsImage) {
                Toast.makeText(context, "该模型不支持图片输入，AI 识图已关闭", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun setCustomSupportsImage(enabled: Boolean) {
        val visionWasOn = settings.visionMode != VisionMode.OFF
        scope.launch {
            AppGraph.settings.update { current ->
                val configs = current.providerConfigs.map { c ->
                    if (c.providerId == "CUSTOM") c.copy(supportsImage = enabled) else c
                }
                current.copy(
                    providerConfigs = configs,
                    visionMode = if (!enabled) VisionMode.OFF else current.visionMode
                )
            }
            if (!enabled && visionWasOn) {
                Toast.makeText(context, "AI 识图已关闭", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BackTopBar(
            title = "大模型",
            onBack = onBack
        )
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                if (!refreshing) {
                    refreshing = true
                    scope.launch {
                        try {
                            val result = AppGraph.catalog.refresh()
                            result.onFailure {
                                Toast.makeText(context, it.message ?: "目录加载失败", Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            refreshing = false
                        }
                    }
                }
            },
            state = pullState,
            // M3E expressive LoadingIndicator (shape-morphing spinner),
            // instead of the default circular/arrow indicator.
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            },
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { providerSheet = true }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentId.isNotBlank()) {
                        LogoBox(currentId, provider)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(providerName, style = MaterialTheme.typography.titleMedium)
                        val summary = when {
                            currentConfig == null -> null
                            currentConfig.modelId.isBlank() -> null
                            currentId == "CUSTOM" -> currentConfig.modelId
                            else -> modelInfo?.name ?: currentConfig.modelId
                        }
                        if (!summary.isNullOrBlank()) {
                            Text(
                                summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            }

            if (currentId.isNotBlank()) {
                val docUrl = provider?.docUrl.orEmpty()
                if (docUrl.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { uriHandler.openUri(docUrl) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "获取 API Key",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Outlined.OpenInNew,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { key ->
                        apiKeyDraft = key
                        updateConfig { it.copy(apiKey = key) }
                    },
                    label = { Text("API Key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showKey) "隐藏 API Key" else "显示 API Key"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )

                val models = provider?.models.orEmpty()
                if (currentId == "CUSTOM" || models.isEmpty()) {
                    if (currentId == "CUSTOM") {
                        OutlinedTextField(
                            value = baseUrlDraft,
                            onValueChange = { url ->
                                baseUrlDraft = url
                                updateConfig { it.copy(baseUrl = url) }
                            },
                            label = { Text("Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = modelIdDraft,
                        onValueChange = { model ->
                            modelIdDraft = model
                            updateConfig { it.copy(modelId = model) }
                        },
                        label = { Text("模型 ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (currentId == "CUSTOM") {
                        // 与页面其它开关卡片保持同一规格：surfaceContainer 圆角 18dp、无描边、
                        // 单行标题 + 右侧 Switch。
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "支持图片输入",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = currentConfig?.supportsImage == true,
                                    onCheckedChange = { checked -> setCustomSupportsImage(checked) }
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                onlyImageModels = settings.visionMode != VisionMode.OFF
                                modelSheet = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "模型",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    modelInfo?.name ?: currentConfig?.modelId.orEmpty().ifBlank { "选择模型" },
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("题库未命中时使用AI作答", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.bankAiFallback,
                        onCheckedChange = { checked ->
                            scope.launch { AppGraph.settings.setBankAiFallback(checked) }
                        }
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("AI 识图", style = MaterialTheme.typography.titleSmall)
                    SingleChoiceRow(
                        options = listOf(
                            ChoiceOption(VisionMode.OFF, "关闭", weight = 0.8f),
                            ChoiceOption(VisionMode.OCR_FALLBACK, "OCR 异常时", weight = 1.6f),
                            ChoiceOption(VisionMode.ALWAYS, "始终", weight = 0.8f)
                        ),
                        selected = settings.visionMode,
                        enabled = visionReady || settings.visionMode != VisionMode.OFF,
                        onSelect = { mode ->
                            if (mode == VisionMode.OFF || visionReady) {
                                scope.launch { AppGraph.settings.setVisionMode(mode) }
                            }
                        }
                    )
                    if (visionHint != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                visionHint,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (!imageModel && currentId.isNotBlank() && currentId != "CUSTOM" &&
                                provider?.models?.isNotEmpty() == true
                            ) {
                                TextButton(onClick = {
                                    onlyImageModels = true
                                    modelSheet = true
                                }) { Text("选择图片模型") }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (providerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { providerSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text("选择服务", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = providerQuery,
                        onValueChange = { providerQuery = it },
                        placeholder = { Text("搜索服务") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                val query = providerQuery.trim()
                val filtered = if (query.isBlank()) providers else providers.filter {
                    it.name.contains(query, ignoreCase = true) || it.id.contains(query, ignoreCase = true)
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    if (query.isBlank()) {
                        val configuredIds = settings.providerConfigs.filter { it.apiKey.isNotBlank() }.map { it.providerId }
                        if (configuredIds.isNotEmpty()) {
                            item {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    Text(
                                        "已配置",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(configuredIds, key = { it }) { id ->
                                            val p = providers.firstOrNull { it.id == id }
                                            FilterChip(
                                                selected = id == currentId,
                                                onClick = { selectProvider(id) },
                                                label = { Text(providerLabel(id, p)) },
                                                leadingIcon = { LogoBox(id, p, Modifier.size(16.dp)) }
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                }
                            }
                        }
                        val starred = providers.filter { it.id in settings.starredProviderIds }
                        if (starred.isNotEmpty()) {
                            item {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    Text(
                                        "星标",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(starred, key = { it.id }) { p ->
                                            FilterChip(
                                                selected = p.id == currentId,
                                                onClick = { selectProvider(p.id) },
                                                label = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                leadingIcon = { ProviderLogo(p.id, Modifier.size(16.dp)) }
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            "全部服务",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    when (catalogState) {
                        CatalogState.Loading -> item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                        }
                        is CatalogState.Error -> item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    (catalogState as CatalogState.Error).message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                TextButton(onClick = { scope.launch { AppGraph.catalog.refresh() } }) { Text("重试") }
                            }
                        }
                        is CatalogState.Ready -> items(filtered, key = { it.id }) { p ->
                            ProviderRow(
                                provider = p,
                                selected = p.id == currentId,
                                configured = settings.providerConfigs.any { it.providerId == p.id && it.apiKey.isNotBlank() },
                                starred = p.id in settings.starredProviderIds,
                                onSelect = { selectProvider(p.id) },
                                onToggleStar = {
                                    scope.launch { AppGraph.settings.toggleStarred(p.id) }
                                }
                            )
                        }
                    }
                    item {
                        val customMatches = query.isBlank() || "自定义".contains(query, true) || "custom".contains(query, true)
                        if (customMatches) {
                            val selected = currentId == "CUSTOM"
                            ListItem(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 1.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                        else Color.Transparent
                                    )
                                    .clickable { selectProvider("CUSTOM") },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = { LogoBox("CUSTOM", null, Modifier.size(28.dp)) },
                                headlineContent = { Text("自定义服务", style = MaterialTheme.typography.bodyLarge) },
                                trailingContent = {
                                    if (selected) {
                                        Icon(
                                            Icons.Outlined.CheckCircle,
                                            contentDescription = "当前服务",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val models = provider?.models.orEmpty()
    if (modelSheet && models.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { modelSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp)
            ) {
                Text("选择模型", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = modelQuery,
                    onValueChange = { modelQuery = it },
                    placeholder = { Text("搜索模型") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                FilterChip(
                    selected = onlyImageModels,
                    onClick = { onlyImageModels = !onlyImageModels },
                    label = { Text("筛选支持图片输入的模型") }
                )
                Spacer(Modifier.height(4.dp))
                val q = modelQuery.trim()
                val filteredModels = models.filter { model ->
                    (!onlyImageModels || model.supportsImage) &&
                        (q.isBlank() || model.name.contains(q, ignoreCase = true) || model.id.contains(q, ignoreCase = true))
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                    if (filteredModels.isEmpty()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                                Text(
                                    if (onlyImageModels && models.none { it.supportsImage }) "当前服务没有支持图片输入的模型"
                                    else "没有匹配的模型",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (onlyImageModels) {
                                    TextButton(onClick = { onlyImageModels = false }) { Text("查看全部模型") }
                                }
                                if (onlyImageModels && models.none { it.supportsImage }) {
                                    TextButton(onClick = {
                                        modelSheet = false
                                        providerSheet = true
                                    }) { Text("选择其他服务") }
                                }
                            }
                        }
                    }
                    items(filteredModels, key = { it.id }) { model ->
                        val selected = model.id == currentConfig?.modelId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectCatalogModel(model)
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    model.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    model.id,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildList {
                                    if (model.supportsImage) add("支持图片")
                                    if (model.contextLimit > 0) add("上下文 ${formatLimit(model.contextLimit)}")
                                    if (model.reasoning) add("推理")
                                    if (model.structuredOutput) add("结构化输出")
                                }
                                if (meta.isNotEmpty()) {
                                    Text(
                                        meta.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (selected) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun LogoBox(providerId: String, provider: ProviderInfo?, modifier: Modifier = Modifier.size(32.dp)) {
    if (providerId.isBlank()) {
        Box(modifier = modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer))
        return
    }
    if (providerId == "CUSTOM") {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text("自", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    } else {
        if (provider == null) {
            ProviderLogo(providerId, modifier)
        } else {
            ProviderLogo(provider.id, modifier)
        }
    }
}

private fun providerLabel(id: String, provider: ProviderInfo?): String =
    if (id == "CUSTOM") "自定义" else provider?.name ?: id

@Composable
private fun ProviderRow(
    provider: ProviderInfo,
    selected: Boolean,
    configured: Boolean,
    starred: Boolean,
    onSelect: () -> Unit,
    onToggleStar: () -> Unit
) {
    // M3E C4 style: ListItem + transparent container + rounded 8dp selected background
    // + trailing CheckCircle for the current provider. "已配置" lives in supportingContent so
    // it no longer collides visually with the selected-state check icon.
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                else Color.Transparent
            )
            .clickable { onSelect() },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { ProviderLogo(provider.id, Modifier.size(28.dp)) },
        headlineContent = {
            Text(
                provider.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = if (configured) {
            {
                Text(
                    "已配置",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            null
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = "当前服务",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                }
                IconButton(onClick = { onToggleStar() }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        if (starred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (starred) "取消星标" else "加入星标",
                        tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    )
}

private fun formatLimit(limit: Int): String = when {
    limit >= 1_000_000 -> "${limit / 1_000_000}M"
    limit >= 1_000 -> "${limit / 1_000}K"
    else -> limit.toString()
}
