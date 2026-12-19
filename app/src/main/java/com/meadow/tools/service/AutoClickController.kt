package com.meadow.tools.service

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.meadow.tools.AppGraph
import com.meadow.tools.core.Logs
import com.meadow.tools.core.Nlp
import com.meadow.tools.domain.AnswerMapper
import com.meadow.tools.domain.AnswerPresentation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Optional auto-answer executor. It is deliberately conservative:
 *  - runs only when autoClickEnabled and the foreground app is not our own MainActivity UI;
 *  - option targets prefer visible accessibility text nodes (exact text first, then contains),
 *    with OCR option bounds as a coordinate-tap fallback;
 *  - "next" is only tapped when the calibrated target package is in the foreground, so a stale
 *    calibration never fires blind taps in another app;
 *  - one session never triggers more than one plan.
 */
class AutoClickController(private val scope: CoroutineScope) {
    private var lastSessionId = -1L
    private var job: Job? = null

    fun onAnswer(answer: AnswerPresentation) {
        val settings = AppGraph.settings.settings.value
        if (!settings.autoClickEnabled) return
        if (lastSessionId == answer.sessionId) return
        lastSessionId = answer.sessionId
        job?.cancel()
        job = scope.launch { execute(answer, settings) }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    private data class ClickTarget(val text: String, val bounds: Rect?, val letter: Char?)
    private data class RootState(val digest: Int, val feedback: Boolean)

    private suspend fun execute(answer: AnswerPresentation, settings: com.meadow.tools.data.AppSettings) {
        val service = CaptureAccessibilityService.instance ?: run {
            Logs.w("AutoClick", "no accessibility service")
            return
        }
        val rootPackage = withContext(Dispatchers.Main) { service.root()?.packageName?.toString() }
        if (rootPackage == null) {
            Logs.w("AutoClick", "no root node")
            return
        }
        val selfPkg = AppGraph.appContext.packageName
        val selfUi = rootPackage == selfPkg && ForegroundTracker.isSelfUiScreen(selfPkg)
        if (rootPackage == "com.android.systemui" || selfUi) {
            Logs.w("AutoClick", "foreground is self/systemui: $rootPackage")
            return
        }

        // A calibration is tied to the app it was measured in. Only the "next" tap depends on
        // it; clicking the answer option works in any foreground answering app.
        val target = settings.nextButton
        val canTapNext = target != null && rootPackage == target.packageName
        if (target != null && !canTapNext) {
            Logs.w(
                "AutoClick",
                "next coords calibrated for ${target.packageName}, foreground=$rootPackage; options only"
            )
        }

        // 没有任何 OCR 选项时不点击：长案例题题干占满屏幕、选项在首屏外时，
        // 按答案文本在整棵无障碍树里找节点会命中题干里的同名人名/词句并误点，
        // 或者点不到选项却继续翻页把这道题漏答。保留悬浮答案，等用户下滑看到选项。
        if (answer.options.isEmpty()) {
            Logs.w("AutoClick", "no OCR options; skip click/next to avoid clicking stem or skipping question")
            return
        }
        val targets = buildClickTargets(answer)
        if (targets.isEmpty()) {
            Logs.w("AutoClick", "no clickable option matched the answer")
            return
        }
        for (clickTarget in targets) {
            if (!AppGraph.settings.settings.value.autoClickEnabled) return
            val clicked = clickOption(service, clickTarget)
            if (!clicked) {
                Logs.w(
                    "AutoClick",
                    "option click unavailable: ${clickTarget.letter ?: "?"}:${clickTarget.text.take(24)}"
                )
                return
            }
            Logs.i(
                "AutoClick",
                "clicked option ${clickTarget.letter ?: "?"}: ${clickTarget.text.take(24)}"
            )
            delay(if (targets.size > 1) 200 else 120)
        }
        delay(220)
        // Best-effort verification: many exam apps draw the selection without exposing
        // isSelected/isChecked on accessibility nodes, so a negative result here must not
        // block the "next" tap.
        val confirmed = withContext(Dispatchers.Main) {
            targets.any { isOptionSelected(service, it.text) }
        }
        Logs.i("AutoClick", "selection verify: ${if (confirmed) "confirmed" else "node state unavailable, proceeding"}")

        if (!settings.autoClickGoNext) return
        if (target == null) {
            Logs.w("AutoClick", "next skipped: not calibrated")
            return
        }
        if (!canTapNext) {
            Logs.w(
                "AutoClick",
                "next skipped: calibrated for ${target.packageName}, foreground is $rootPackage"
            )
            return
        }
        if (!AppGraph.settings.settings.value.autoClickEnabled) return
        // 部分答题应用 点选选项后会异步展开“正确答案/您选择/解析”并重排选项；先等页面
        // 文本稳定再取基线，避免把解析页出现误判成“下一题已翻页”，导致同一题被重复作答。
        var before = awaitPostAnswerSettled(service)
        if (!AppGraph.settings.settings.value.autoClickEnabled) return
        // 部分答题应用的多选题选完所有选项后，还要点上方的“提交答案”才真正判定并出现下一题。
        // 只在页面确实有该按钮时点击；没有该按钮的应用保持原流程。
        if (clickSubmitAnswer(service, answer)) {
            Logs.i("AutoClick", "clicked submit answer")
            before = awaitPostAnswerSettled(service)
            if (!AppGraph.settings.settings.value.autoClickEnabled) return
        }
        val wm = AppGraph.appContext.getSystemService(android.view.WindowManager::class.java)
        val bounds = wm.currentWindowMetrics.bounds
        val x = target.xRatio * bounds.width()
        val y = target.yRatio * bounds.height()

        // 延迟卡顿兜底：点“下一题”后如果页面文本在 4 秒内完全没变，最多再点一次；
        // 点之前复核开关、前台包名和页面摘要，避免在别的 App 里误点或把已翻页的题再跳一题。
        // 只有“文本已变且当前不是作答解析页”才算已翻页；如果只是解析页刚刷出来，
        // 需要再点一次“下一题”，不能当作新题已到。
        var attempt = 1
        while (attempt <= NEXT_TAP_MAX_ATTEMPTS) {
            if (attempt > 1) {
                val latest = AppGraph.settings.settings.value
                if (!latest.autoClickEnabled || !latest.autoClickGoNext) {
                    Logs.w("AutoClick", "next retry cancelled: auto-click/go-next disabled")
                    return
                }
                val currentPkg = withContext(Dispatchers.Main) { service.root()?.packageName?.toString() }
                if (currentPkg != target.packageName) {
                    Logs.w("AutoClick", "next retry skipped: foreground is $currentPkg")
                    return
                }
                val nowState = readRootState(service)
                if (nowState.digest != before && !nowState.feedback) {
                    Logs.i("AutoClick", "next page verified before retry")
                    return
                }
                if (nowState.digest != before && nowState.feedback) {
                    Logs.i("AutoClick", "answer feedback appeared before retry; retrying next tap")
                }
            }

            val tapped = tapAt(service, x, y)
            Logs.i(
                "AutoClick",
                "tapped next at ${target.xRatio},${target.yRatio} ok=$tapped" +
                    if (attempt > 1) " (retry $attempt/$NEXT_TAP_MAX_ATTEMPTS)" else ""
            )
            if (!tapped) {
                // 手势回执失败时无法确认系统是否已接收触摸，不做盲目补点。
                Logs.w("AutoClick", "next tap dispatch unconfirmed; skip retry")
                return
            }
            if (awaitNextPageChange(service, before)) {
                Logs.i(
                    "AutoClick",
                    if (attempt > 1) "next page verified (retry $attempt)" else "next page verified"
                )
                return
            }
            if (before == 0) {
                Logs.w("AutoClick", "next page not verified (no readable page text; skip retry)")
                return
            }
            if (attempt >= NEXT_TAP_MAX_ATTEMPTS) {
                Logs.w("AutoClick", "next page not verified after $attempt attempts")
                return
            }
            Logs.w(
                "AutoClick",
                "next page not verified after ${NEXT_VERIFY_TIMEOUT_MS}ms; retrying next tap (" +
                    "${attempt + 1}/$NEXT_TAP_MAX_ATTEMPTS)"
            )
            attempt++
        }
    }

    /**
     * 点选选项后等待页面文本稳定：最少等 [SETTLE_MIN_MS]，连续 [SETTLE_QUIET_MS] 无变化
     * 才返回最新摘要，最长 [SETTLE_MAX_MS]。解析页出现时摘要会变，从而把安静计时重置。
     */
    private suspend fun awaitPostAnswerSettled(service: CaptureAccessibilityService): Int {
        val start = SystemClock.elapsedRealtime()
        var last = readRootState(service).digest
        var lastChange = start
        while (true) {
            delay(SETTLE_POLL_MS)
            val now = SystemClock.elapsedRealtime()
            val digest = readRootState(service).digest
            if (digest != last) {
                last = digest
                lastChange = now
            }
            if (now - start >= SETTLE_MIN_MS && now - lastChange >= SETTLE_QUIET_MS) return last
            if (now - start >= SETTLE_MAX_MS) return last
        }
    }

    /**
     * 等到页面文本摘要变化或超时；解析页（仍带“正确答案/您选择/解析”等反馈）不算翻页。
     * 期间全部在可取消协程里，新题/停用会取消重试。
     */
    private suspend fun awaitNextPageChange(service: CaptureAccessibilityService, before: Int): Boolean {
        val deadline = SystemClock.elapsedRealtime() + NEXT_VERIFY_TIMEOUT_MS
        while (true) {
            delay(NEXT_VERIFY_POLL_MS)
            val now = readRootState(service)
            if (now.digest != before && !now.feedback) return true
            if (SystemClock.elapsedRealtime() >= deadline) return false
        }
    }

    private suspend fun readRootState(service: CaptureAccessibilityService): RootState =
        withContext(Dispatchers.Main) { rootState(service) }

    private companion object {
        /** 下一题点击的最多尝试次数（首次 + 最多一次补点）。 */
        const val NEXT_TAP_MAX_ATTEMPTS = 2

        /** 点击后等待页面文本摘要变化的最长时间；器等页面加载完成再决定是否补点。 */
        const val NEXT_VERIFY_TIMEOUT_MS = 4000L
        const val NEXT_VERIFY_POLL_MS = 200L

        /** 点选项后的最短等待/安静窗口/轮询/上限（覆盖解析页异步展开）。 */
        const val SETTLE_MIN_MS = 900L
        const val SETTLE_QUIET_MS = 350L
        const val SETTLE_POLL_MS = 100L
        const val SETTLE_MAX_MS = 2200L

        /** 无障碍树中的作答反馈标记（与 OCR 反馈页识别保持同一组语义）。 */
        val FEEDBACK_STRONG = arrayOf(
            "您选择", "本人作答", "全站作答", "试题详解", "本题暂无解析", "回答正确", "回答错误", "答案解析", "题目解析"
        )
        val FEEDBACK_CONTEXT = arrayOf("正确率", "作答", "纠错", "解析", "得分", "成绩")
    }

    /**
     * 正确答案的点击目标。优先使用答案文本（题库原题文本 / AI 映射后的选项文本），
     * 并把字母对应的屏幕 OCR 选项 bounds 作为备用坐标；兼容：
     *  - 题库字母锚定但屏幕 OCR 乱码（文本来自题库，bounds 来自同字母选项）；
     *  - 题库文本答案（判断题“对/错”）映射到屏幕“正确/错误”；
     *  - AI 兜底返回字母/文本。
     */
    private fun buildClickTargets(answer: AnswerPresentation): List<ClickTarget> {
        val out = ArrayList<ClickTarget>()
        val seen = HashSet<String>()
        fun add(text: String, bounds: Rect?, letter: Char?) {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return
            val key = Nlp.norm(trimmed)
            if (key.isEmpty() || !seen.add(key)) return
            out.add(ClickTarget(trimmed, bounds, letter))
        }
        val options = answer.options
        val aligned = answer.letters.length == answer.texts.size
        answer.texts.forEachIndexed { index, text ->
            if (text.isBlank()) return@forEachIndexed
            val letter = if (aligned) answer.letters.getOrNull(index) else null
            val byText = options.firstOrNull { AnswerMapper.exactlyEqual(text, it.text) }
                ?: options.firstOrNull { AnswerMapper.semanticallyEqual(text, it.text) }
            val byLetter = letter?.let { l -> options.firstOrNull { it.letter == l } }
            val option = byText ?: byLetter
            add(text, option?.bounds, letter ?: option?.letter)
        }
        if (answer.texts.isEmpty() && answer.letters.isNotBlank()) {
            for (option in options) {
                if (option.letter in answer.letters) add(option.text, option.bounds, option.letter)
            }
        }
        return out
    }

    private suspend fun clickOption(service: CaptureAccessibilityService, target: ClickTarget): Boolean {
        if (clickNodeByText(service, target.text)) return true
        val bounds = target.bounds
        if (bounds != null && !bounds.isEmpty) {
            return tapAt(service, bounds.exactCenterX(), bounds.exactCenterY())
        }
        return false
    }

    /**
     * Clicks a visible accessibility node whose text matches [rawText]. Exact matches win over
     * "contains" matches (a stem containing the answer word such as “正确的做法是” must not
     * shadow the actual option), and visible nodes win over preloaded neighbour pages.
     */
    private suspend fun clickNodeByText(service: CaptureAccessibilityService, rawText: String): Boolean =
        withContext(Dispatchers.Main) {
            val root = service.root() ?: return@withContext false
            val target = Nlp.norm(rawText)
            if (target.isEmpty()) return@withContext false
            data class Candidate(
                val node: AccessibilityNodeInfo,
                val exact: Boolean,
                val visible: Boolean,
                val coverage: Float
            )
            val candidates = ArrayList<Candidate>()
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 2200) {
                val node = queue.removeFirst()
                visited++
                val own = Nlp.norm(node.text?.toString().orEmpty())
                val combined = Nlp.norm(
                    node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty()
                )
                val exact = own == target || combined == target
                // OCR 缺字母时可能把两个选项并成一条答案文本；此时按覆盖率优先选
                // 与答案文本重叠最多的实际选项节点，避免总点到遍历在前的错误子串。
                val looseText = if (exact) null else listOf(own, combined)
                    .filter { it.isNotEmpty() && (it.contains(target) || target.contains(it)) }
                    .minByOrNull { it.length }
                if (exact || looseText != null) {
                    val visible = runCatching { node.isVisibleToUser }.getOrDefault(true)
                    val coverage = if (exact) 1f else {
                        val m = looseText!!.length
                        minOf(m, target.length).toFloat() / maxOf(m, target.length)
                    }
                    candidates.add(Candidate(node, exact, visible, coverage))
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
            }
            if (candidates.isEmpty()) return@withContext false
            candidates.sortWith(
                compareByDescending<Candidate> { it.exact }
                    .thenByDescending { it.visible }
                    .thenByDescending { it.coverage }
            )
            for (c in candidates) {
                if (service.clickNodeOrAncestor(c.node)) return@withContext true
            }
            false
        }

    /**
     * 点击答题页上的“提交答案”（部分答题应用的多选题需要）。优先用无障碍树中的完全匹配节点，
     * 找不到时用 OCR 识别到的按钮位置兜底；没有该按钮的应用直接返回 false。
     */
    private suspend fun clickSubmitAnswer(
        service: CaptureAccessibilityService,
        answer: AnswerPresentation
    ): Boolean {
        if (clickNodeByExactText(service, "提交答案")) return true
        val bounds = answer.submitButtonBounds
        if (bounds != null && !bounds.isEmpty) {
            return tapAt(service, bounds.exactCenterX(), bounds.exactCenterY())
        }
        return false
    }

    private suspend fun clickNodeByExactText(
        service: CaptureAccessibilityService,
        rawText: String
    ): Boolean = withContext(Dispatchers.Main) {
        val root = service.root() ?: return@withContext false
        val target = Nlp.norm(rawText)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 2200) {
            val node = queue.removeFirst()
            visited++
            val own = Nlp.norm(node.text?.toString().orEmpty())
            val combined = Nlp.norm(
                node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty()
            )
            val visible = runCatching { node.isVisibleToUser }.getOrDefault(true)
            val enabled = runCatching { node.isEnabled }.getOrDefault(true)
            if (visible && enabled && (own == target || combined == target)) {
                if (service.clickNodeOrAncestor(node)) return@withContext true
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        false
    }

    private suspend fun tapAt(service: CaptureAccessibilityService, x: Float, y: Float): Boolean {
        // 悬浮窗本身可触摸（拖动/展开/收起）；若目标坐标正好被它盖住，注入的坐标手势
        // 会落在悬浮窗上只把窗收起，答题 App 收不到点击，页面仍停当前题。只对这次
        // 被覆盖的点击临时把悬浮窗设成 FLAG_NOT_TOUCHABLE，手势完成后恢复，避免
        // 视觉闪烁或丢失展开状态；未覆盖时完全不改窗口状态。
        val covered = EngineService.isFloatingWindowCovering(x, y)
        if (covered) {
            Logs.i(
                "AutoClick",
                "tap at ${x.toInt()},${y.toInt()} covered by floating panel; temporary touch-through"
            )
            withContext(Dispatchers.Main) { EngineService.setFloatingWindowTouchThrough(true) }
            delay(60L)
        }
        return try {
            withTimeoutOrNull(1500L) {
                suspendCancellableCoroutine { cont ->
                    service.tap(x, y) { ok ->
                        if (cont.isActive) cont.resume(ok)
                    }
                }
            } ?: false
        } finally {
            if (covered) {
                withContext(NonCancellable + Dispatchers.Main) {
                    EngineService.setFloatingWindowTouchThrough(false)
                }
            }
        }
    }

    private fun isOptionSelected(service: CaptureAccessibilityService, text: String): Boolean {
        val root = service.root() ?: return false
        val node = findBestTextNode(root, text) ?: return false
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 4) {
            if (current.isSelected || current.isChecked) return true
            current = current.parent
            depth++
        }
        return false
    }

    private fun findBestTextNode(root: AccessibilityNodeInfo, targetText: String): AccessibilityNodeInfo? {
        val target = Nlp.norm(targetText)
        if (target.length < 2) return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var best: AccessibilityNodeInfo? = null
        var bestScore = -1
        while (queue.isNotEmpty() && visited < 2000) {
            val node = queue.removeFirst()
            visited++
            val text = Nlp.norm(node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty())
            if (text.isNotEmpty()) {
                val exact = text == target
                val loose = !exact && (text.contains(target) || target.contains(text))
                if (exact || loose) {
                    val visible = runCatching { node.isVisibleToUser }.getOrDefault(true)
                    val score = (if (exact) 2 else 0) + (if (visible) 1 else 0)
                    if (score > bestScore) {
                        bestScore = score
                        best = node
                    }
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return best
    }

    /**
     * 遍历一次无障碍树，返回文本摘要（翻页判定）和是否处于“作答反馈/解析页”。
     * 解析页会出现“正确答案…您选择… / 本人作答 / 试题详解”，此时文本虽变化但并非下一题。
     */
    private fun rootState(service: CaptureAccessibilityService): RootState {
        val root = service.root() ?: return RootState(0, false)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val digestText = StringBuilder()
        val feedbackText = StringBuilder()
        var visited = 0
        while (queue.isNotEmpty() && visited < 1500) {
            val node = queue.removeFirst()
            visited++
            val t = node.text?.toString()
            val d = node.contentDescription?.toString()
            if (!t.isNullOrBlank()) digestText.append(t)
            // 反馈标记只统计用户当前可见的节点：部分答题应用的 ViewPager/WebView 无障碍树里
            // 可能残留上一题解析页的隐藏节点，若一起统计会导致永远判为“仍在解析页”。
            if (!t.isNullOrBlank() || !d.isNullOrBlank()) {
                val visible = runCatching { node.isVisibleToUser }.getOrDefault(true)
                if (visible) {
                    if (!t.isNullOrBlank()) feedbackText.append(t)
                    if (!d.isNullOrBlank()) feedbackText.append(d)
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        val compact = feedbackText.toString().replace(Regex("\\s+"), "")
        val feedback = FEEDBACK_STRONG.any { compact.contains(it) } ||
            (compact.contains("正确答案") && FEEDBACK_CONTEXT.any { compact.contains(it) })
        return RootState(digestText.toString().hashCode(), feedback)
    }
}
