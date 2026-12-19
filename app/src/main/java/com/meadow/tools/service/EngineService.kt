package com.meadow.tools.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import com.meadow.tools.AppGraph
import com.meadow.tools.MainActivity
import com.meadow.tools.R
import com.meadow.tools.core.FrameSignature
import com.meadow.tools.core.FrameSignatures
import com.meadow.tools.core.Logs
import com.meadow.tools.core.OcrRegion
import com.meadow.tools.core.ScreenSig
import com.meadow.tools.data.AiExtractedQuestion
import com.meadow.tools.data.AiRequestConfig
import com.meadow.tools.data.AiSuggestion
import com.meadow.tools.data.AppSettings
import com.meadow.tools.data.OcrRegionSetting
import com.meadow.tools.data.VisionImages
import com.meadow.tools.data.VisionMode
import com.meadow.tools.domain.AnswerMapper
import com.meadow.tools.domain.AiLookup
import com.meadow.tools.domain.AnswerPresentation
import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.domain.BankLookup
import com.meadow.tools.domain.CourseLookup
import com.meadow.tools.domain.DisplayMode
import com.meadow.tools.domain.EngineStatus
import com.meadow.tools.domain.EngineTuning
import com.meadow.tools.domain.QuestionIdentity
import com.meadow.tools.domain.QuestionParser
import com.meadow.tools.domain.ScreenOption
import com.meadow.tools.domain.ScreenQuestion
import com.meadow.tools.domain.SolveOutcome
import com.meadow.tools.domain.SolveRequest
import com.meadow.tools.domain.SolveRouter
import com.meadow.tools.ocr.OcrModels
import com.meadow.tools.ocr.TextBlock
import com.meadow.tools.runtime.EngineRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin foreground-service host around the capture/OCR/solve session.
 * Display paths are presenters; they never perform solving themselves.
 */
class EngineService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private lateinit var overlayManager: OverlayManager
    private lateinit var floatingManager: FloatingWindowManager
    @Volatile private var settings = AppSettings()
    @Volatile private var running = false
    private var loopJob: Job? = null
    private var aiJob: Job? = null
    private var epoch = 0L
    private var currentQuestion: ScreenQuestion? = null
    private var currentAnswer: AnswerPresentation? = null
    private var stableFrames = 0
    private var aiAttempted = false
    private var startedLifecycle = false
    private var setupDone = false
    private val autoClickController = AutoClickController(scope)
    private val floatingExpanded = AtomicBoolean(false)
    @Volatile private var lastWindowScoped: Boolean? = null

    // Vision fallback bookkeeping. Only cycle() mutates these fields; the HTTP job
    // publishes its result into pendingVision and never touches UI/session state directly.
    private var visionJob: Job? = null
    private var visionRequestId = 0L
    private var visionRequestSig: FrameSignature? = null
    @Volatile private var pendingVision: VisionOutcome? = null
    private var visionAttemptSig: FrameSignature? = null
    private var visionAttemptAt = 0L
    private var visionNotice: String? = null
    private var currentSourceIsVision = false
    private var visionSourceSig: FrameSignature? = null
    private var lastAcceptedSig: FrameSignature? = null
    private var screenStableSig: FrameSignature? = null
    private var screenStableCount = 0
    /** 上一次真正执行 OCR 的稳定帧特征；屏未变且已有题目时整轮跳过 OCR（省电核心）。 */
    private var lastOcrSig: FrameSignature? = null
    /** 连续因“画面相同”跳过 OCR 的轮数；超过上限强制重识别一次，避免近似画面换题后永久停读。 */
    private var unchangedOcrSkips = 0
    /** 诊断用：同一画面 OCR 判为非题目只记一次，避免日志刷屏。 */
    private var lastNotLikeSig: FrameSignature? = null

    private data class VisionOutcome(
        val requestId: Long,
        val signature: FrameSignature,
        val result: AiExtractedQuestion
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        overlayManager = OverlayManager(this)
        val initial = AppGraph.settings.settings.value
        floatingManager = FloatingWindowManager(
            ctx = this,
            onClose = {
                Logs.i("UI", "floating window closed")
                scope.launch { AppGraph.settings.setDisplayMode(DisplayMode.OFF) }
            },
            initialXRatio = initial.floatingXRatio,
            initialYRatio = initial.floatingYRatio,
            initialStyle = floatWindowStyle(initial),
            onPositionChanged = { x, y ->
                scope.launch { AppGraph.settings.setFloatingPosition(x, y) }
            },
            onExpandedChanged = { expanded ->
                floatingExpanded.set(expanded)
            },
            onScanRegion = {
                val existing = settings.ocrRegion?.rect()
                StageActions.startRegionSelection(
                    applicationContext,
                    existing,
                    onConfirmed = { rect ->
                        val wm = getSystemService(WindowManager::class.java)
                        val bounds = wm.currentWindowMetrics.bounds
                        val region = OcrRegionSetting(
                            left = rect.left,
                            top = rect.top,
                            right = rect.right,
                            bottom = rect.bottom,
                            screenWidth = bounds.width(),
                            screenHeight = bounds.height(),
                            rotation = resources.configuration.orientation
                        )
                        scope.launch { AppGraph.settings.setOcrRegion(region) }
                    }
                )
            }
        )
        scope.launch {
            AppGraph.settings.settings.collectLatest { newSettings ->
                onSettingsChanged(newSettings)
            }
        }
        scope.launch(Dispatchers.IO) { OcrModels.init(applicationContext) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat()
        if (!running) {
            running = true
            if (!startedLifecycle) {
                startedLifecycle = true
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            EngineRuntime.update {
                it.copy(running = true, status = EngineStatus.WAITING, answer = null, note = null)
            }
            overlayManager.applyConfig(settings.overlay)
            applyDisplayMode()
            startLoop()
        }
        return START_STICKY
    }

    private fun startLoop() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive && running) {
                try {
                    cycle()
                } catch (e: Exception) {
                    Logs.w("Engine", "cycle error: ${e.message}")
                    EngineRuntime.update {
                        it.copy(status = EngineStatus.ERROR, note = e.message ?: "引擎错误")
                    }
                }
                delay(700)
            }
        }
    }

    private fun onSettingsChanged(newSettings: AppSettings) {
        val previous = settings
        settings = newSettings
        if (setupDone && previous.answerSource != newSettings.answerSource) {
            Logs.i("Settings", "source ${previous.answerSource} -> ${newSettings.answerSource}")
        }
        if (setupDone && previous.displayMode != newSettings.displayMode) {
            Logs.i("Settings", "display ${previous.displayMode} -> ${newSettings.displayMode}")
        }
        if (setupDone && previous.visionMode != newSettings.visionMode) {
            Logs.i("Settings", "vision ${previous.visionMode} -> ${newSettings.visionMode}")
        }
        overlayManager.applyConfig(newSettings.overlay)

        if (newSettings.answerSource != previous.answerSource && setupDone) {
            clearVisionState()
            resetSession(clearQuestion = true, status = EngineStatus.MATCHING)
        }
        if (newSettings.visionMode != previous.visionMode && setupDone) {
            clearVisionState()
            resetSession(clearQuestion = true, status = EngineStatus.MATCHING)
        }
        if (newSettings.displayMode != previous.displayMode) {
            if (newSettings.displayMode != DisplayMode.OVERLAY) {
                overlayManager.hide(clearAnswer = false)
            }
            if (newSettings.displayMode != DisplayMode.FLOATING_WINDOW) {
                floatingManager.setVisible(false)
            }
            if (running) applyDisplayMode()
            currentAnswer?.let { answer ->
                if (newSettings.displayMode == DisplayMode.OVERLAY) {
                    val size = screenSize()
                    overlayManager.show(answer, size.first, size.second)
                }
            }
        }
        if (newSettings.displayMode == DisplayMode.OVERLAY && currentAnswer != null) {
            // Re-render immediately when overlay appearance changes.
            if (newSettings.overlay != previous.overlay) {
                val size = screenSize()
                overlayManager.show(currentAnswer!!, size.first, size.second, animate = false)
            }
        }
        if (newSettings.bankAiFallback != previous.bankAiFallback && currentAnswer == null) {
            aiAttempted = false
        }
        if (newSettings.floatPanelAlpha != previous.floatPanelAlpha ||
            newSettings.floatTextSizeSp != previous.floatTextSizeSp ||
            newSettings.floatTextColor != previous.floatTextColor ||
            newSettings.floatTextAlpha != previous.floatTextAlpha ||
            newSettings.floatBackgroundColor != previous.floatBackgroundColor ||
            newSettings.floatKeepHighlightColor != previous.floatKeepHighlightColor
        ) {
            floatingManager.updateStyle(floatWindowStyle(newSettings))
        }
        setupDone = true
    }

    private suspend fun cycle() {
        if (regionSelecting) return
        // Self-foreground guard: when OUR app (workbench/library/settings) is in the
        // foreground the screenshot would contain our own answer cards, which used to be
        // OCR'd as a bogus "question" and mixed junk into the floating panel. Skip and
        // hold a clean waiting state instead.
        if (foregroundIsSelf()) {
            if (currentQuestion != null || currentAnswer != null) {
                resetSession(clearQuestion = true, status = EngineStatus.WAITING, note = "已回到本应用，暂停识别")
            } else {
                EngineRuntime.update { it.copy(status = EngineStatus.WAITING, note = "已回到本应用，暂停识别") }
            }
            return
        }
        // NOTE: the floating panel no longer freezes scanning. On API 34+ the app-window
        // screenshot excludes our own overlay entirely; on the full-screen fallback the
        // panel rect is masked by activeMaskRects(), so expanded state stays live and the
        // question/answer auto-updates on screen changes.
        if (!OcrModels.ready()) {
            EngineRuntime.update { it.copy(status = EngineStatus.WAITING, note = "OCR 准备中") }
            return
        }
        val service = CaptureAccessibilityService.instance
        if (service == null) {
            resetSession(clearQuestion = true, status = EngineStatus.WAITING, note = "未连接无障碍服务")
            return
        }
        // 手机桌面/Launcher：没有题目可识别。旧逻辑会在桌面每 700ms 截图+OCR、未命中后
        // 重置状态，悬浮胶囊在“…”和“搜”之间来回跳。这里直接暂停（不截屏/不 OCR），
        // 已有答案保持显示，没有答案时稳定显示“搜”。
        val foregroundPkg = service.foregroundApplicationPackage()
        if (foregroundPkg != null && ForegroundTracker.isHomePackage(foregroundPkg)) {
            if (currentAnswer == null) {
                val note = "桌面，暂停识别"
                val state = EngineRuntime.state.value
                if (state.status != EngineStatus.WAITING || state.note != note) {
                    EngineRuntime.update { it.copy(status = EngineStatus.WAITING, note = note) }
                }
            }
            return
        }
        // 已有答案时不再每轮把状态翻成 READING（否则悬浮窗/workbench 每秒多次重组），
        // 也避免无意义的 StateFlow 发射与界面重绘。
        if (currentQuestion == null && currentAnswer == null &&
            EngineRuntime.state.value.status != EngineStatus.READING
        ) {
            EngineRuntime.update { it.copy(status = EngineStatus.READING, note = null) }
        }
        val capture = service.capture()
        if (capture.bitmap != null) {
            if (capture.windowScoped != lastWindowScoped) {
                lastWindowScoped = capture.windowScoped
                Logs.i("Engine", "screenshot mode: ${if (capture.windowScoped) "app-window" else "display+mask"}")
            }
        }
        val bitmap = capture.bitmap
        if (bitmap == null) {
            resetSession(clearQuestion = true, status = EngineStatus.WAITING, note = capture.error ?: "截屏失败")
            return
        }

        var maskedBitmap: Bitmap? = null
        var ocrBitmap: Bitmap = bitmap
        try {
            if (!capture.windowScoped && ScreenChecks.likelySecure(bitmap)) {
                resetSession(clearQuestion = true, status = EngineStatus.BLOCKED, note = "当前页面受限，无法读取")
                return
            }
            val maskRects = if (capture.windowScoped) emptyList() else activeMaskRects()
            if (maskRects.isNotEmpty()) {
                val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                if (copy != null) {
                    val canvas = Canvas(copy)
                    val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
                    maskRects.forEach { r -> canvas.drawRect(r, paint) }
                    maskedBitmap = copy
                    ocrBitmap = copy
                }
            }

            // Frame stability is based on the source screen, not on our own masked rectangles.
            val signature = FrameSignatures.fromBitmap(bitmap)
            updateScreenStability(signature)

            // ① 画面与上次 OCR 的稳定帧相同、且已有题目：跳过整轮 OCR（截图+ONNX 识别是
            //    最耗电的部分）。已有答案时只保持展示/悬浮层计时；AI 兜底尚未完成时用
            //    routeQuestion 继续推进稳定帧计数与请求状态，不重新识别。
            val unchangedSinceOcr = lastOcrSig?.let {
                FrameSignatures.same(signature, it, OCR_SAME_FRAME_MAX_DIFF)
            } == true
            if (unchangedSinceOcr && currentQuestion != null &&
                visionRequestSig == null && !currentSourceIsVision &&
                unchangedOcrSkips < MAX_UNCHANGED_OCR_SKIPS
            ) {
                unchangedOcrSkips++
                stableFrames = (stableFrames + 1).coerceAtMost(10)
                routeQuestion(currentQuestion!!, settings)
                return
            }

            // ② 翻页/滚动动画期间（帧还不稳定）不 OCR：翻页过渡帧会同时包含左右两页
            //    的窄条文字，旧逻辑立即当新题识别，产生大量错配/答案跳变/重复刷新。
            if (screenStableCount < OCR_STABLE_FRAMES) {
                if (currentAnswer == null && currentQuestion == null) {
                    EngineRuntime.update { it.copy(status = EngineStatus.WAITING, note = "等待画面稳定") }
                }
                return
            }
            // Only record the skipped-OCR baseline after recognition actually returned;
            // if recognize() throws, the old frame signature must not make the next cycle
            // treat this screen as already OCR'd.
            val blocks = recognize(ocrBitmap)
            lastOcrSig = signature
            unchangedOcrSkips = 0
            val ocrText = QuestionParser.ocrText(blocks)
            // 作答反馈/解析页：选项常变灰、字母圈变 ✓/✕，OCR 出来的“题目”与作答前不同，
            // 但这不是新题。保留当前答案等“下一题”，避免重复点击选项把正确作答改成错题。
            if (QuestionParser.hasAnswerFeedback(ocrText)) {
                val heldAnswer = currentAnswer
                if (currentQuestion != null && heldAnswer != null) {
                    presentStable(heldAnswer)
                } else {
                    EngineRuntime.update { it.copy(status = EngineStatus.WAITING, note = "已作答，等待下一题") }
                }
                return
            }
            val ocrQuestion = QuestionParser.parse(blocks, ocrText)
            val ocrLike = ocrText.isNotEmpty() && QuestionParser.isQuestionLike(ocrQuestion)
            if (!ocrLike && (lastNotLikeSig == null || !FrameSignatures.same(signature, lastNotLikeSig))) {
                lastNotLikeSig = signature
                Logs.i(
                    "Ocr",
                    "not a question: text=${ocrText.take(160)} opts=${ocrQuestion.options.size} stem=${ocrQuestion.stem.take(80)}"
                )
            }
            if (ocrLike) lastNotLikeSig = null
            overlayManager.setAvoidRects(blocks.flatMap { it.lines }.map { Rect(it.bounds) })

            val snapshot = settings
            val aiConfig = AppGraph.currentAiConfig(snapshot)
            val visionReady = snapshot.visionMode != VisionMode.OFF && aiConfig?.supportsImage == true

            // A vision request that belongs to a materially different screen is obsolete.
            if (visionRequestSig != null && !FrameSignatures.same(signature, visionRequestSig)) {
                cancelVisionRequest()
            }

            // A vision-derived question belongs to the previous screen once the frame changes.
            if (currentSourceIsVision && !FrameSignatures.same(signature, visionSourceSig)) {
                resetSession(clearQuestion = true, status = EngineStatus.WAITING)
            }

            // In ALWAYS mode, an OCR-fallback question is also tied to its screen.
            if (snapshot.visionMode == VisionMode.ALWAYS && visionReady &&
                !currentSourceIsVision && currentQuestion != null &&
                !FrameSignatures.same(signature, lastAcceptedSig)
            ) {
                resetSession(clearQuestion = true, status = EngineStatus.WAITING)
            }

            // Consume a completed vision request on this screen. The background job never mutates session state.
            val completed = pendingVision
            if (completed != null) {
                pendingVision = null
                if (completed.requestId == visionRequestId && FrameSignatures.same(signature, completed.signature)) {
                    visionRequestSig = null
                    if (completed.result.isValid) {
                        visionNotice = null
                        val question = buildVisionQuestion(completed.result, ocrQuestion)
                        applyVisionQuestion(question, signature)
                        routeQuestion(question, snapshot)
                        return
                    } else {
                        visionNotice = "AI 识图失败：" + (completed.result.error ?: "模型未返回题目")
                        Logs.w("Vision", visionNotice ?: "AI 识图失败")
                    }
                }
            }

            // Keep a vision-derived question stable while the user is looking at the same screen.
            if (currentSourceIsVision && FrameSignatures.same(signature, visionSourceSig)) {
                val question = currentQuestion
                if (question != null) {
                    val answer = currentAnswer
                    if (answer != null) {
                        presentStable(answer)
                        return
                    }
                    routeQuestion(question, snapshot)
                    return
                }
            }

            // One vision request is in flight for this screen.
            if (visionRequestSig != null && FrameSignatures.same(signature, visionRequestSig)) {
                EngineRuntime.update { it.copy(status = EngineStatus.AI_PENDING, note = "AI 识图中") }
                return
            }

            // OCR no longer sees a question on this screen: clear stale OCR-derived state before deciding about vision.
            if (!currentSourceIsVision && !ocrLike && currentQuestion != null) {
                resetSession(clearQuestion = true, status = EngineStatus.WAITING)
            }

            val needVision = visionReady && when (snapshot.visionMode) {
                VisionMode.ALWAYS -> true
                VisionMode.OCR_FALLBACK -> !ocrLike
                VisionMode.OFF -> false
            }
            if (needVision) {
                if (!isVisionAttempted(signature)) {
                    if (screenStableCount < VISION_STABLE_FRAMES) {
                        EngineRuntime.update { it.copy(status = EngineStatus.WAITING, note = "等待画面稳定") }
                        return
                    }
                    if (!visionCooldownElapsed()) {
                        EngineRuntime.update { it.copy(status = EngineStatus.WAITING, note = "AI 识图稍后重试") }
                        return
                    }
                    val config = aiConfig ?: return
                    launchVision(ocrBitmap, signature, config)
                    return
                } else if (snapshot.visionMode == VisionMode.ALWAYS && ocrLike) {
                    // Vision already failed for this screen; fall through to the local OCR result.
                } else if (snapshot.visionMode == VisionMode.OCR_FALLBACK && ocrLike) {
                    // OCR became usable at the same time; process the local OCR result.
                } else {
                    val note = visionNotice ?: "AI 识图未识别到题目"
                    EngineRuntime.update { it.copy(status = EngineStatus.NO_MATCH, answer = null, note = note) }
                    return
                }
            }

            if (!ocrLike) {
                val note = if (isVisionAttempted(signature)) visionNotice else null
                resetSession(clearQuestion = true, status = EngineStatus.WAITING, note = note)
                return
            }

            val existingQuestion = currentQuestion
            if (existingQuestion == null || !QuestionIdentity.sameQuestion(existingQuestion, ocrQuestion)) {
                val lines = blocks.flatMap { it.lines }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
                Logs.i(
                    "Ocr",
                    "parsed opts=[" + ocrQuestion.options.joinToString("; ") { "${it.letter}:${it.text}" } + "]"
                )
                Logs.i(
                    "Ocr",
                    "raw lines=[" + lines.joinToString(" | ") {
                        "${it.text.trim()}#${it.bounds.left},${it.bounds.top}-${it.bounds.right},${it.bounds.bottom}"
                    } + "]"
                )
            }
            acceptOcrQuestion(ocrQuestion, signature)
            routeQuestion(ocrQuestion, snapshot)
        } finally {
            if (ocrBitmap !== bitmap && !ocrBitmap.isRecycled) ocrBitmap.recycle()
            if (maskedBitmap !== null && maskedBitmap !== ocrBitmap && !maskedBitmap.isRecycled) maskedBitmap.recycle()
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private suspend fun routeQuestion(question: ScreenQuestion, snapshot: AppSettings) {
        val answer = currentAnswer
        if (answer != null) {
            presentStable(answer)
            return
        }
        if (aiAttempted || aiJob?.isActive == true) {
            EngineRuntime.update {
                it.copy(status = if (aiJob?.isActive == true) EngineStatus.AI_PENDING else it.status)
            }
            return
        }

        AppGraph.search.refreshIfNeeded()
        val request = SolveRequest(
            sessionId = epoch,
            generation = epoch,
            question = question,
            source = snapshot.answerSource
        )

        if (snapshot.answerSource == AnswerSource.QUESTION_BANK) {
            val local = AppGraph.search.matchBank(question)
            if (local != null) {
                val outcome = buildRouter(snapshot, AppGraph.currentAiConfig(snapshot))
                    .resolve(request, snapshot)
                acceptOutcome(outcome)
                return
            }
            if (!snapshot.bankAiFallback) {
                EngineRuntime.update {
                    it.copy(status = EngineStatus.NO_MATCH, answer = null, note = "本地未命中")
                }
                return
            }
        }

        val config = AppGraph.currentAiConfig(snapshot)
        if (config == null) {
            EngineRuntime.update {
                it.copy(
                    status = if (snapshot.answerSource == AnswerSource.COURSEWARE) EngineStatus.ERROR else EngineStatus.NO_MATCH,
                    answer = null,
                    note = if (snapshot.answerSource == AnswerSource.COURSEWARE) "未配置模型" else "本地未命中"
                )
            }
            return
        }

        if (stableFrames < EngineTuning.STABLE_FRAMES_FOR_AI) {
            EngineRuntime.update { it.copy(status = EngineStatus.MATCHING, answer = null, note = null) }
            return
        }

        launchAi(request, snapshot, config)
    }

    private fun updateScreenStability(signature: FrameSignature) {
        // 稳定帧判断对小幅动画更宽容；换屏检测仍由上面的严格 same 默认阈值和跳过次数上限兜底。
        if (FrameSignatures.same(
                signature,
                screenStableSig,
                maxChangedRatio = STABILITY_MAX_CHANGED_RATIO
            )
        ) {
            screenStableCount = (screenStableCount + 1).coerceAtMost(20)
        } else {
            screenStableSig = signature
            screenStableCount = 1
            visionNotice = null
        }
    }

    private fun isVisionAttempted(signature: FrameSignature): Boolean =
        FrameSignatures.same(signature, visionAttemptSig)

    private fun visionCooldownElapsed(): Boolean =
        SystemClock.elapsedRealtime() - visionAttemptAt >= VISION_COOLDOWN_MS

    private fun launchVision(bitmap: Bitmap, signature: FrameSignature, config: AiRequestConfig) {
        visionAttemptSig = signature
        visionAttemptAt = SystemClock.elapsedRealtime()
        val jpeg = VisionImages.toJpeg(bitmap)
        if (jpeg == null) {
            visionNotice = "AI 识图截图编码失败"
            EngineRuntime.update {
                it.copy(status = EngineStatus.ERROR, answer = null, note = visionNotice)
            }
            return
        }
        val requestId = ++visionRequestId
        visionJob?.cancel()
        visionJob = null
        pendingVision = null
        visionRequestSig = signature
        resetSession(clearQuestion = true, status = EngineStatus.AI_PENDING, note = "AI 识图中")
        Logs.i("Vision", "request #$requestId size=${jpeg.size}B stable=$screenStableCount")
        visionJob = scope.launch {
            val result = AppGraph.aiClient.extractQuestionFromImage(config, jpeg)
            pendingVision = VisionOutcome(requestId, signature, result)
        }
    }

    private fun cancelVisionRequest() {
        visionJob?.cancel()
        visionJob = null
        visionRequestId++
        visionRequestSig = null
        pendingVision = null
    }

    private fun clearVisionState() {
        visionJob?.cancel()
        visionJob = null
        visionRequestId++
        visionRequestSig = null
        pendingVision = null
        visionAttemptSig = null
        visionAttemptAt = 0L
        visionNotice = null
        currentSourceIsVision = false
        visionSourceSig = null
        lastAcceptedSig = null
        screenStableSig = null
        screenStableCount = 0
    }

    private fun acceptOcrQuestion(question: ScreenQuestion, signature: FrameSignature) {
        val existing = currentQuestion
        val sameQuestion = existing != null && QuestionIdentity.sameQuestion(existing, question)
        if (existing == null || !sameQuestion) {
            resetSession(clearQuestion = true, status = EngineStatus.MATCHING)
            epoch++
            currentQuestion = question
            currentSourceIsVision = false
            visionSourceSig = null
            lastAcceptedSig = signature
            stableFrames = 1
            Logs.i("Engine", "new question: ${question.stem.take(60)} opts=${question.options.size}")
            EngineRuntime.update { it.copy(status = EngineStatus.MATCHING, answer = null, note = null) }
        } else {
            // 同一道题：吸收 OCR 抖动（选项末尾多出 R/0/P、少一个标点等），保留当前答案、
            // 会话和自动点击状态；只更新最新的屏幕选项 bounds/文本供自动点击与覆盖层用。
            currentQuestion = question
            currentSourceIsVision = false
            visionSourceSig = null
            lastAcceptedSig = signature
            stableFrames = (stableFrames + 1).coerceAtMost(10)
        }
    }

    private fun applyVisionQuestion(question: ScreenQuestion, signature: FrameSignature) {
        resetSession(clearQuestion = true, status = EngineStatus.MATCHING)
        epoch++
        currentQuestion = question
        currentSourceIsVision = true
        visionSourceSig = signature
        lastAcceptedSig = signature
        stableFrames = VISION_STABLE_FRAMES.coerceAtLeast(EngineTuning.STABLE_FRAMES_FOR_AI)
        Logs.i("Vision", "question: ${question.stem.take(60)} opts=${question.options.size}")
        EngineRuntime.update { it.copy(status = EngineStatus.MATCHING, answer = null, note = null) }
    }

    private fun buildVisionQuestion(extracted: AiExtractedQuestion, ocrQuestion: ScreenQuestion): ScreenQuestion {
        val options = extracted.options.map { option ->
            val ocrOption = ocrQuestion.options.firstOrNull {
                AnswerMapper.semanticallyEqual(it.text, option.text)
            } ?: ocrQuestion.options.firstOrNull { it.letter == option.letter }
            ScreenOption(option.letter, option.text, ocrOption?.bounds)
        }
        return QuestionParser.fromExtracted(extracted.stem, options, extracted.rawText)
    }

    private suspend fun recognize(bitmap: Bitmap): List<TextBlock> {
        val region = settings.ocrRegion
        val sig = currentScreenSig()
        val crop = OcrRegion.resolve(
            enabled = region != null,
            saved = region?.rect(),
            savedSig = region?.signature(),
            current = sig,
            bitmapW = bitmap.width,
            bitmapH = bitmap.height
        )
        var input = bitmap
        var cropped: Bitmap? = null
        if (crop != null) {
            try {
                cropped = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
                input = cropped
            } catch (_: Exception) {
                input = bitmap
            }
        }
        return try {
            val result = OcrModels.process(input).toMutableList()
            if (crop != null && input !== bitmap) result.forEach { it.offset(crop.left, crop.top) }
            result
        } finally {
            if (input !== bitmap && input.isRecycled.not()) input.recycle()
        }
    }

    private fun buildRouter(snapshot: AppSettings, config: AiRequestConfig?): SolveRouter {
        val bank = BankLookup { q -> AppGraph.search.matchBank(q) }
        val course = CourseLookup { q -> AppGraph.search.searchCourse(q) }
        val ai = object : AiLookup {
            override val isAvailable: Boolean = config != null
            override suspend fun answer(question: ScreenQuestion, context: String?): AiSuggestion {
                val c = config ?: return AiSuggestion(error = "未配置模型")
                return AppGraph.aiClient.answer(c, question, context).copy(
                    providerName = c.providerName,
                    modelName = c.modelName
                )
            }
        }
        return SolveRouter(bank, course, ai)
    }

    private fun launchAi(request: SolveRequest, snapshot: AppSettings, config: AiRequestConfig) {
        aiAttempted = true
        EngineRuntime.update { it.copy(status = EngineStatus.AI_PENDING, answer = null, note = null) }
        val requestedEpoch = epoch
        aiJob = scope.launch {
            val outcome = buildRouter(snapshot, config).resolve(request, snapshot)
            if (epoch != requestedEpoch) return@launch
            acceptOutcome(outcome)
        }
    }

    private fun acceptOutcome(outcome: SolveOutcome) {
        when (outcome) {
            is SolveOutcome.Hit -> {
                val request = outcome.request
                val question = currentQuestion ?: request.question
                val library = outcome.library
                val answer = AnswerPresentation(
                    sessionId = request.sessionId,
                    generation = request.generation,
                    source = request.source,
                    origin = outcome.origin,
                    letters = outcome.letters,
                    texts = outcome.texts,
                    stem = question.stem,
                    options = question.options,
                    confidence = outcome.confidence,
                    reason = outcome.reason,
                    providerName = outcome.providerName,
                    modelName = outcome.modelName,
                    libraryStem = library?.stem,
                    libraryOptions = library?.options?.map { option ->
                        ScreenOption(option.letter, option.text, null)
                    }.orEmpty(),
                    libraryAnswer = library?.answerNorm?.ifBlank { library.rawAnswer }.orEmpty(),
                    submitButtonBounds = question.submitButtonBounds
                )
                currentAnswer = answer
                Logs.i("Engine", "answer ${outcome.origin} letters=${outcome.letters} conf=%.2f".format(outcome.confidence))
                Logs.i(
                    "Engine",
                    "mapping opts=[" + question.options.joinToString("; ") { "${it.letter}:${it.text.take(18)}" } +
                        "] targets=" + outcome.texts.joinToString(" / ") { it.take(18) }
                )
                EngineRuntime.update {
                    it.copy(status = EngineStatus.ANSWERED, answer = answer, note = null)
                }
                showAnswer(answer)
                autoClickController.onAnswer(answer)
            }
            is SolveOutcome.Miss -> {
                Logs.i("Engine", "miss: ${outcome.reason}")
                EngineRuntime.update {
                    it.copy(status = EngineStatus.NO_MATCH, answer = null, note = outcome.reason)
                }
            }
            is SolveOutcome.Error -> {
                Logs.w("Engine", "solve error: ${outcome.reason}")
                EngineRuntime.update {
                    it.copy(status = EngineStatus.ERROR, answer = null, note = outcome.reason)
                }
            }
        }
    }

    private fun showAnswer(answer: AnswerPresentation) {
        when (settings.displayMode) {
            DisplayMode.OVERLAY -> {
                overlayManager.applyConfig(settings.overlay)
                val size = screenSize()
                overlayManager.show(answer, size.first, size.second)
            }
            DisplayMode.FLOATING_WINDOW -> {
                floatingManager.setVisible(true)
            }
            DisplayMode.OFF -> {
                overlayManager.hide(clearAnswer = false)
                floatingManager.setVisible(false)
            }
        }
    }

    private fun presentStable(answer: AnswerPresentation) {
        if (settings.displayMode == DisplayMode.OVERLAY) {
            overlayManager.touch()
        } else if (settings.displayMode == DisplayMode.FLOATING_WINDOW) {
            floatingManager.setVisible(true)
        }
        EngineRuntime.update { it.copy(status = EngineStatus.ANSWERED, answer = answer) }
    }

    private fun applyDisplayMode() {
        when (settings.displayMode) {
            DisplayMode.OVERLAY -> {
                floatingManager.setVisible(false)
                currentAnswer?.let {
                    val size = screenSize()
                    overlayManager.show(it, size.first, size.second)
                }
            }
            DisplayMode.FLOATING_WINDOW -> {
                overlayManager.hide(clearAnswer = false)
                floatingManager.setVisible(running)
            }
            DisplayMode.OFF -> {
                overlayManager.hide(clearAnswer = false)
                floatingManager.setVisible(false)
            }
        }
    }

    private fun resetSession(clearQuestion: Boolean, status: EngineStatus, note: String? = null) {
        epoch++
        aiJob?.cancel()
        aiJob = null
        autoClickController.cancel()
        stableFrames = 0
        aiAttempted = false
        unchangedOcrSkips = 0
        if (clearQuestion) currentQuestion = null
        currentAnswer = null
        currentSourceIsVision = false
        visionSourceSig = null
        lastAcceptedSig = null
        overlayManager.hide(clearAnswer = true)
        EngineRuntime.update { it.copy(status = status, answer = null, note = note) }
    }

    private fun activeMaskRects(): List<Rect> {
        return when (settings.displayMode) {
            DisplayMode.OVERLAY -> listOfNotNull(overlayManager.currentRect())
            DisplayMode.FLOATING_WINDOW -> listOfNotNull(floatingManager.currentRect())
            DisplayMode.OFF -> emptyList()
        }
    }

    private fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = wm.currentWindowMetrics.bounds
        return bounds.width() to bounds.height()
    }

    private fun currentScreenSig(): ScreenSig {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = wm.currentWindowMetrics.bounds
        return ScreenSig(bounds.width(), bounds.height(), resources.configuration.orientation)
    }

    /** True when one of OUR user-facing screens (workbench/library/settings) is foreground;
     *  their answer cards must never be OCR'd. The debug fixture activity stays exempt so
     *  the on-device test flow keeps working. */
    private fun foregroundIsSelf(): Boolean {
        val service = CaptureAccessibilityService.instance ?: return false
        // 看真正的 TYPE_APPLICATION 窗口，而不是 rootInActiveWindow（Toast/输入法会让后者变包名）。
        val appPkg = service.foregroundApplicationPackage() ?: return false
        if (appPkg != packageName) return false
        // 调试夹具 DebugQuestionActivity 是唯一的例外（仅 debug 包、且会主动登记自己）；
        // 其它本应用界面（MainActivity/设置/知识库）即使窗口事件漏记也一律判为自身。
        return ForegroundTracker.currentSelfActivity()?.contains("DebugQuestionActivity") != true
    }

    private fun startForegroundCompat() {
        val stopIntent = Intent(this, EngineService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 2, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this, 1, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, "engine")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("读屏搜题")
            .setContentText("正在运行")
            .setContentIntent(openPending)
            .addAction(0, "停止", stopPending)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onDestroy() {
        running = false
        instance = null
        loopJob?.cancel()
        aiJob?.cancel()
        visionJob?.cancel()
        pendingVision = null
        autoClickController.cancel()
        overlayManager.destroy()
        floatingManager.destroy()
        if (startedLifecycle) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        store.clear()
        EngineRuntime.update {
            it.copy(running = false, status = EngineStatus.STOPPED, answer = null, note = null)
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.meadow.tools.action.STOP_ENGINE"
        private const val VISION_STABLE_FRAMES = 2
        private const val VISION_COOLDOWN_MS = 1500L
        /** 首次 OCR 前的稳定帧数（700ms/轮；避免翻页动画混合帧）。 */
        private const val OCR_STABLE_FRAMES = 2
        /** 判定“屏幕未变化、可跳过 OCR”的帧差阈值（比稳定判定更严格）。 */
        private const val OCR_SAME_FRAME_MAX_DIFF = 3f
        /** 无变化跳过的最大连续次数；到期强制 OCR 一次，保证近似画面换题也能恢复。 */
        private const val MAX_UNCHANGED_OCR_SKIPS = 2
        /** 稳定帧判断允许的局部变化比例（时钟动画/状态栏/光标等）。 */
        private const val STABILITY_MAX_CHANGED_RATIO = 0.04f
        @Volatile private var regionSelecting = false
        @Volatile private var instance: EngineService? = null

        fun setRegionSelecting(selecting: Boolean) {
            regionSelecting = selecting
        }

        /** 选区调整期间暂时隐藏悬浮窗，避免遮挡截图底图；结束后恢复。 */
        fun suspendFloatingWindow() {
            instance?.floatingManager?.setVisible(false)
        }

        fun resumeFloatingWindow() {
            val service = instance ?: return
            if (service.running && service.settings.displayMode == DisplayMode.FLOATING_WINDOW) {
                service.floatingManager.setVisible(true)
            }
        }

        /** 自动点击坐标是否会被当前悬浮窗盖住（仅悬浮窗可触摸；覆盖层本来就是穿透的）。 */
        fun isFloatingWindowCovering(x: Float, y: Float): Boolean =
            instance?.floatingManager?.containsPoint(x, y) == true

        /** 自动点击注入坐标手势期间临时让悬浮窗触摸穿透，结束后恢复。 */
        fun setFloatingWindowTouchThrough(touchThrough: Boolean) {
            instance?.floatingManager?.setTouchThrough(touchThrough)
        }

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, EngineService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, EngineService::class.java))
        }
    }
}

private fun floatWindowStyle(settings: AppSettings) = FloatWindowPanel.Style(
    textSizeSp = settings.floatTextSizeSp,
    textColor = settings.floatTextColor,
    textAlpha = settings.floatTextAlpha,
    backgroundColor = settings.floatBackgroundColor,
    backgroundAlpha = settings.floatPanelAlpha,
    keepHighlightColor = settings.floatKeepHighlightColor
)
