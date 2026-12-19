package com.meadow.tools.domain

import android.graphics.Rect
import com.meadow.tools.core.Nlp
import com.meadow.tools.ocr.TextBlock
import com.meadow.tools.ocr.TextLine

/**
 * Converts raw OCR blocks into a structured question, including option bounds for highlighting.
 *
 * 关键点（针对真实题库 App 的“已答题”状态）：答题后选项字母圆圈会被 ✓/✕ 图标替换，
 * OCR 往往读不到 ✓（只剩文本）、把红色 ✕ 读成独立的 "X"，导致选项行没有字母。
 * 解析器按版面几何重建选项行：
 *  - 先折叠题干预览/页面装饰行（编辑、正确答案、统计等）；
 *  - 独立的图标/孤立字母 OCR 行并入同一水平带的文本行；
 *  - 用“行间距明显大于行高”识别选项行（含无字母行与折行续行）；
 *  - 最后按视觉顺序 A/B/C/D 统一分配字母（有显式字母的行以其为准，缺字母行按
 *    相邻显式字母或出现顺序补齐），因此不会因为前面某行漏识别而整体错位。
 */
object QuestionParser {
    private val optionLine = Regex("^([A-Ha-h])\\s*(?:[.、.:：)）\\-]|\\s)\\s*(.*)$")
    private val optionMarker = Regex("(?<![A-Za-z0-9])([A-Ha-h])\\s*[.、.:：)）\\-]\\s*")
    /**
     * 页面装饰/说明性文本。整行丢弃（contains 匹配）。
     * 参考真机安规题库 App：题型徽章+题号、编辑、正确答案X 您选择X、本人作答、正确率、
     * 全站作答、试题详解、原解析、本题暂无解析、考友笔记、写笔记、纠错、会员横幅等。
     */
    private val junkLine = Regex(
        "正确答案|您选择|本人作答|全站作答|正确率|试题详解|原解析|本题暂无解析|考友笔记|写笔记|开通会员|立即开通|精编题库|易错题|精简题|助力同学|分享笔记|已做题|限时|倒计时"
    )
    /** 行首“单选12、/多选 8、/判断 11、”这类题型徽章+题号前缀。 */
    private val badgePrefix = Regex("^(单选题|多选题|判断题|填空题|简答题|单选|多选|判断|填空|简答)\\s*([0-9]{1,3}|[一二三四五六七八九十百]{1,4})\\s*[、.．:：]?\\s*")
    /** 行首独立题号（如“97、依据…”；避免吞掉“1.5倍”这类小数）。 */
    private val leadingQuestionNo = Regex("^\\s*(?:第\\s*)?[0-9０-９]{1,4}\\s*[、.．:：题]\\s*(?![0-9０-９])")
    /** 新选项行相对上一行所需的最小垂直间距（以行高计）；折行续行靠后处理自适应合并。 */
    private const val NEW_OPTION_GAP_FACTOR = 0.6f
    /** 无显式字母时，开启选项块的间距需明显大于题干行距（0.9×行高）。 */
    private const val FIRST_OPTION_GAP_FACTOR = 0.9f
    private const val WRAP_MERGE_LINEHEIGHT_MAX = 1.5f
    private const val WRAP_MERGE_RELATIVE_MAX = 0.65f
    private const val STEM_LINE_CONTINUE_FACTOR = 1.0f
    private val badgeOnly = Regex("^(单选题|多选题|判断题|填空题|简答题|单选|多选|判断|填空|简答)$")
    /** 整行都是空白/按钮/进度之类的噪声行。 */
    private val noise = Regex(
        "^([0-9]{1,3}\\s*[/／]\\s*[0-9]{1,3}|[0-9]{1,3}\\s*[.．]\\s*[0-9]{1,3}|[0-9]{1,4}\\s*%|[0-9]{1,4}\\s*ms|[0-9]{1,4}\\s*s|第\\s*[0-9一二三四五六七八九十百千]{1,5}\\s*题|共\\s*[0-9]{1,5}\\s*题|上一题|下一题|上一个|下一个|交卷|提交|确定|取消|重做|收藏|笔记|错题|已掌握|限时|倒计时|计时|时间|满分|看答案|返回|搜索|编辑|纠错|难度)$",
        RegexOption.IGNORE_CASE
    )
    /**
     * 选中选项行开头的勾/圈/叉符号。字母圆圈被替换为图标后 OCR 读不出字母：
     * 常见输出 ✓/√/✔/✕ 或把图标读成拉丁 “V”/“X”/罗马数字 “Ⅴ”。
     */
    private val optionBullet = Regex("^(?:[✓√✔●○◎◯⭕✕×✗Ⅴ]\\s*|[VXvx]\\s+)")
    /** 单独一行的图标或选项字母（会在解析前并入右侧同一水平带的文本行）。 */
    private val iconOnly = Regex("^[✓√✔●○◎◯⭕✕×✗VⅤXxA-Ha-h]$")
    /** 顶部“答题/背题/语音”切换标签（不是题干/选项内容）。 */
    private val topTabLine = Regex("^(?:答题|背题|语音)(?:\\s*(?:答题|背题|语音))*$")
    /** 底部/中部操作按钮或答题卡等 UI 行；遇到它及其后续行不应再当作选项。 */
    private val footerButton = Regex("^(?:提交答案|提交|全选|上一题|下一题|上一个|下一个|收藏|分享|纠错|笔记|答题卡|已做题|查看解析|重做|看答案|分享笔记|考友笔记)$")
    /** 底部栏常被 OCR 拆出的独立进度/收藏/组合按钮行（如 “X 30/1173”“☆”“上一题 下一题”）。 */
    private val footerProgress = Regex("^[XxKkⅩ×]?\\s*\\d{1,4}\\s*[/／]\\s*\\d{1,4}$")
    private val footerStars = Regex("^[☆★]+$")
    private val footerCombo = Regex(
        "^(?:上一题|下一题|提交答案|提交|答题卡|分享|收藏|已做题|写笔记|考友笔记|全选)" +
            "(?:\\s*(?:上一题|下一题|提交答案|提交|答题卡|分享|收藏|已做题|写笔记|考友笔记|全选))*$"
    )
    /** 作答后解析页的强反馈标记（仅出现在点完选项后的答案/解析界面）。 */
    private val feedbackStrong = Regex("您选择|本人作答|全站作答|试题详解|本题暂无解析|回答正确|回答错误|答案解析|题目解析")
    private val feedbackContext = Regex("正确率|作答|纠错|解析|得分|成绩")
    private val stemKeywords = Regex("下列|以下|正确|错误|属于|是指|什么|哪|如何|为何|是否|应该|不应|必须|可以")
    private val questionType = Regex("(单选题|多选题|判断题|填空题|简答题|单选|多选|判断|填空|简答)")
    private val timeNoise = Regex(
        "(剩余|倒计时|已用|已用时|用时|考试剩余|答题剩余|考试时间|答题时间|距离交卷|时间)[:：]?\\s*\\d{0,3}(:\\d{2})?:?\\d{0,2}"
    )
    private val clockNoise = Regex("\\d{1,2}:\\d{2}(:\\d{2})?")
    private val progressNoise = Regex("\\d{1,3}\\s*[/／]\\s*\\d{1,3}")
    private val questionNoise = Regex("第\\s*\\d{1,4}\\s*题|共\\s*\\d{1,4}\\s*题")

    private data class OcrRow(
        var text: String,
        val bounds: Rect,
        /** 该行以题型徽章/题号开头（真实题目起始，用来裁掉顶部 UI 噪声）。 */
        val stemStart: Boolean = false
    )
    private data class RawOption(var text: String, val bounds: Rect, val explicitLetter: Char?)

    fun ocrText(blocks: List<TextBlock>): String {
        return blocks.sortedWith(compareBy({ it.bounds.top / 8 }, { it.bounds.left }))
            .joinToString(" ") { it.text.trim() }
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun parse(blocks: List<TextBlock>, rawOcr: String = ocrText(blocks)): ScreenQuestion {
        // 1) Flatten lines in reading order.
        val rawRows = ArrayList<OcrRow>()
        for (block in blocks.sortedWith(compareBy({ it.bounds.top / 8 }, { it.bounds.left }))) {
            val lines = if (block.isVertical) block.lines.sortedByDescending { it.bounds.left }
            else block.lines.sortedBy { it.bounds.top }
            for (line in lines) {
                val t = line.text.trim()
                if (t.isNotEmpty()) rawRows.add(OcrRow(t, Rect(line.bounds)))
            }
        }
        rawRows.sortWith(compareBy({ it.bounds.top }, { it.bounds.left }))

        // 1.5) Drop tiny OCR fragments that lie entirely inside another line's box
        //      (e.g. a stray “人” duplicate inside a long stem line). They otherwise
        //      poison the previous-line bounds used for gap detection.
        val dedupedRows = ArrayList<OcrRow>(rawRows.size)
        for (row in rawRows) {
            if (row.text.length <= 2) {
                val ghost = rawRows.any { other ->
                    other !== row &&
                        other.bounds.top <= row.bounds.top && other.bounds.bottom >= row.bounds.bottom &&
                        other.bounds.left <= row.bounds.left && other.bounds.right >= row.bounds.right &&
                        other.bounds.height() >= row.bounds.height() * 2
                }
                if (ghost) continue
            }
            dedupedRows.add(row)
        }

        // 2) Merge standalone icon/marker OCR rows (a red ✕ read as "X", a lone "A"…)
        //    into the text row on the same visual line.
        val textRows = ArrayList<OcrRow>()
        val iconRows = ArrayList<OcrRow>()
        for (row in dedupedRows) {
            if (iconOnly.matches(row.text)) iconRows.add(row) else textRows.add(row)
        }
        for (icon in iconRows) {
            var best = -1
            var bestDist = Int.MAX_VALUE
            for (i in textRows.indices) {
                val row = textRows[i]
                val overlaps = row.bounds.top <= icon.bounds.bottom && icon.bounds.top <= row.bounds.bottom
                if (!overlaps || row.bounds.left < icon.bounds.left) continue
                val dist = kotlin.math.abs(centerY(row.bounds) - centerY(icon.bounds))
                if (dist < bestDist) {
                    bestDist = dist
                    best = i
                }
            }
            if (best >= 0) {
                val row = textRows[best]
                row.text = icon.text + " " + row.text
                row.bounds.union(icon.bounds)
            }
        }

        // 3) Clean: drop page chrome / stat lines, split off the inline “编辑” button.
        val rows = ArrayList<OcrRow>()
        var pendingStemStart = false
        var detectedType = ""
        fun normalizeType(raw: String): String = when {
            raw.contains("多选") -> "多选题"
            raw.contains("判断") -> "判断题"
            raw.contains("单选") -> "单选题"
            raw.contains("填空") -> "填空题"
            raw.contains("简答") -> "简答题"
            else -> raw
        }
        fun addClean(piece: String, bounds: Rect) {
            var s = piece.trim()
            if (s.isEmpty()) return
            if (junkLine.containsMatchIn(s)) return
            if (topTabLine.matches(s)) return
            if (badgeOnly.matches(s)) {
                if (detectedType.isEmpty()) detectedType = normalizeType(s)
                pendingStemStart = true
                return
            }
            var start = pendingStemStart
            if (badgePrefix.containsMatchIn(s)) {
                start = true
                if (detectedType.isEmpty()) {
                    badgePrefix.find(s)?.groupValues?.getOrNull(1)?.let { detectedType = normalizeType(it) }
                }
            }
            s = badgePrefix.replace(s, "").trim()
            if (s.isEmpty()) {
                if (start) pendingStemStart = true
                return
            }
            if (leadingQuestionNo.containsMatchIn(s)) start = true
            s = leadingQuestionNo.replace(s, "").trim()
            if (s.isEmpty()) {
                if (start) pendingStemStart = true
                return
            }
            if (noise.matches(s)) return
            pendingStemStart = false
            rows.add(OcrRow(s, Rect(bounds), stemStart = start))
        }
        for (row in textRows) {
            val t = row.text.trim()
            if (t.isEmpty()) continue
            // 底部操作栏必须保留为截断哨兵再停止：旧逻辑把这些行当 noise/junk 直接丢弃，
            // 之后的 ☆ / X 30/1173 / 分享 / 收藏 会被当成选项 E/F，撑大 maxGap，导致
            // 部分答题应用缺字母选项（如 C 写成无字母行）被 mergeWrappedOptions 误并进上一个选项。
            if (isFooterStopLine(t)) {
                rows.add(OcrRow(t, Rect(row.bounds)))
                break
            }
            if (junkLine.containsMatchIn(t)) continue
            val editIdx = t.indexOf("编辑")
            if (editIdx >= 0) {
                val before = t.substring(0, editIdx)
                val after = t.substring(editIdx + 2)
                if (before.isNotBlank()) addClean(before, subRect(row.bounds, t.length, 0, editIdx))
                if (after.isNotBlank()) addClean(after, subRect(row.bounds, t.length, editIdx + 2, t.length))
            } else {
                addClean(t, row.bounds)
            }
        }
        if (rows.isEmpty()) {
            return ScreenQuestion("", emptyList(), "", rawOcr, fingerprint("", emptyList(), rawOcr))
        }

        // 3.5) 从底部操作区截断：提交答案/上一题/下一题/答题卡等及其后续行不再参与题干/选项。
        // “提交答案”常与“全选”同一行，解析循环会在先识别的“全选”处截断，
        // 因此按钮位置必须从截断前的原始行里取，供自动点击在无障碍节点缺失时兜底。
        val submitBounds = dedupedRows.firstOrNull {
            it.text.replace(Regex("\\s+"), "").contains("提交答案")
        }?.bounds?.let { Rect(it) }
        val footerIndex = rows.indexOfFirst { isFooterBoundary(it.text) }
        val contentRows = if (footerIndex > 0) rows.subList(0, footerIndex) else rows

        // 3.6) 从第一个“题号/题型徽章”行开始解析，直接丢掉顶部标签、图标、状态栏 OCR 噪声。
        //      “答题 背题 语音”/图标、计时/交卷/题型等都在这里被裁掉。
        val anchorIndex = contentRows.indexOfFirst { it.stemStart }
        val parseRows = if (anchorIndex > 0) contentRows.subList(anchorIndex, contentRows.size) else contentRows
        val hadAnchor = anchorIndex >= 0

        // 4) Walk rows: stem → option block. Options are detected by explicit letter,
        //    bullet icon, or a clear vertical gap from the previous row.
        val stemRows = ArrayList<OcrRow>()
        val rawOptions = ArrayList<RawOption>()
        var optionsStarted = false
        var lastRowBounds: Rect? = null
        var lastOptionIndex = -1

        fun addStem(text: String, bounds: Rect) {
            val cleaned = timeNoise.replace(text, " ").trim()
            if (cleaned.isNotEmpty()) stemRows.add(OcrRow(cleaned, Rect(bounds)))
        }

        fun startsOptionLine(text: String): Boolean {
            val markers = optionMarker.findAll(text).toList()
            if (markers.size >= 2) return true
            val m = optionLine.find(text)
            if (m != null && m.groupValues[2].isNotBlank()) return true
            val b = optionBullet.find(text)
            return b != null && text.substring(b.range.last + 1).isNotBlank()
        }

        fun recordOption(text: String, bounds: Rect, explicitLetter: Char?) {
            rawOptions.add(RawOption(text, Rect(bounds), explicitLetter))
            optionsStarted = true
            lastOptionIndex = rawOptions.size - 1
        }

        for ((idx, row) in parseRows.withIndex()) {
            val text = row.text

            // (a) Several options glued into one OCR line.
            val markers = optionMarker.findAll(text).toList()
            if (markers.size >= 2) {
                val prefix = text.substring(0, markers.first().range.first).trim()
                if (prefix.isNotEmpty() && !optionsStarted && prefix.any { it.isLetterOrDigit() } && !noise.matches(prefix)) {
                    addStem(prefix, row.bounds)
                }
                markers.forEachIndexed { index, marker ->
                    val letter = marker.groupValues[1].uppercase().firstOrNull() ?: return@forEachIndexed
                    val start = marker.range.last + 1
                    val end = if (index + 1 < markers.size) markers[index + 1].range.first else text.length
                    val rest = text.substring(start.coerceAtMost(text.length), end.coerceAtMost(text.length)).trim()
                    if (rest.isNotEmpty()) {
                        val bounds = subRect(row.bounds, text.length, marker.range.first, end)
                        recordOption(rest, bounds, letter)
                    }
                }
                lastRowBounds = row.bounds
                continue
            }

            // (b) Explicit option letter, e.g. "C 齐备" / "A. 规范".
            val m = optionLine.find(text)
            val explicitLetter = m?.groupValues?.getOrNull(1)?.uppercase()?.firstOrNull()
            val explicitRest = m?.groupValues?.getOrNull(2)?.trim().orEmpty()
            if (m != null && explicitLetter != null && explicitRest.isNotEmpty()) {
                val prefix = text.substring(0, m.range.first).trim()
                if (prefix.isNotEmpty() && !optionsStarted && prefix.any { it.isLetterOrDigit() } && !noise.matches(prefix)) {
                    addStem(prefix, row.bounds)
                }
                val bounds = if (m.range.first > 0) subRect(row.bounds, text.length, m.range.first, text.length) else Rect(row.bounds)
                recordOption(explicitRest, bounds, explicitLetter)
                lastRowBounds = row.bounds
                continue
            }

            // (c) Bullet icon prefix on the row (✓/✕/V/X …), letter unknown.
            val bullet = optionBullet.find(text)
            if (bullet != null) {
                val rest = text.substring(bullet.range.last + 1).trim()
                if (rest.isNotEmpty()) {
                    val bounds = subRect(row.bounds, text.length, bullet.range.last + 1, text.length)
                    recordOption(rest, bounds, null)
                    lastRowBounds = row.bounds
                    continue
                }
            }

            // (d) Plain text: stem line, new (icon-hidden) option row, or wrapped continuation.
            val prevBounds = lastRowBounds
            val baseH = maxOf(
                row.bounds.height().coerceAtLeast(1),
                prevBounds?.height()?.coerceAtLeast(1) ?: 1
            )
            val gap = if (prevBounds != null) row.bounds.top - prevBounds.bottom else Int.MIN_VALUE
            val bigGap = prevBounds != null && gap >= optionGapThreshold(baseH)
            val firstGap = prevBounds != null && gap >= firstOptionGapThreshold(baseH)
            val short = text.length <= 40
            val stemEnded = endsWithStemPunctuation(stemRows.lastOrNull()?.text)
            if (!optionsStarted) {
                // 无显式字母时判断当前行是否开启选项块：
                //  - 与上一行间距必须达到“选项间距”（0.9×行高），大于普通题干行距；
                //  - 且当前行短文本，并满足：上一题干以标点收尾 / 下一行是显式选项 /
                //    下一行间距本身也像选项间距。
                // 这样题干最后一句（如“权拒绝（）。”）不会被当成无字母选项 A，
                // 顶部噪声行也因锚点裁剪不会混进题干。
                val nextStartsOption = idx + 1 < parseRows.size && startsOptionLine(parseRows[idx + 1].text)
                val nextGap = if (idx + 1 < parseRows.size) {
                    parseRows[idx + 1].bounds.top - row.bounds.bottom
                } else {
                    Int.MIN_VALUE
                }
                val nextSeparatedLikeOption = nextGap >= firstOptionGapThreshold(baseH)
                val optionCandidate = firstGap && short &&
                    (stemEnded || nextStartsOption || nextSeparatedLikeOption)
                if (optionCandidate) {
                    recordOption(text, row.bounds, null)
                } else {
                    addStem(text, row.bounds)
                }
            } else {
                // 选项块开始后，明显间距的下一行先按新选项（可能缺字母圆圈）记录；
                // 不限制长度，避免超过 40 字的无字母选项被直接并进上一个选项。
                // 真正的折行续行由 mergeWrappedOptions 按较小行距/相对间距合并回去。
                if (bigGap) {
                    recordOption(text, row.bounds, null)
                } else if (lastOptionIndex >= 0) {
                    // Wrapped option text continues on this line.
                    val prev = rawOptions[lastOptionIndex]
                    val union = Rect(prev.bounds)
                    union.union(row.bounds)
                    rawOptions[lastOptionIndex] = RawOption((prev.text + " " + text).trim(), union, prev.explicitLetter)
                } else {
                    addStem(text, row.bounds)
                }
            }
            lastRowBounds = row.bounds
        }

        val options = assignLetters(mergeWrappedOptions(rawOptions))
        val finalStemRows = finalizeStemRows(stemRows, hadAnchor)
        val stem = finalStemRows.joinToString(" ") { it.text }
            .replace(Regex("\\s+"), " ")
            .trim()
            .let { badgePrefix.replace(it, "").trim() }
            .let { stripQuestionNumber(it) }
        val optionText = options.joinToString(" ") { "${it.letter}. ${it.text}" }
        val fullText = (stem + " " + optionText).trim()
        // 整段 OCR 文本（已去顶部标签/底部按钮）：题库文档匹配不依赖题干/选项切分是否正确。
        val matchText = parseRows.joinToString(" ") { it.text }
            .replace(Regex("\\s+"), " ")
            .trim()
        return ScreenQuestion(
            stem = stem,
            options = options,
            fullText = fullText,
            rawOcr = rawOcr,
            fingerprint = fingerprint(stem, options, rawOcr),
            matchText = matchText,
            questionType = detectedType.ifBlank {
                if (options.size == 2 && options.all { Nlp.judgeKey(Nlp.norm(it.text)).isNotEmpty() }) "判断题" else ""
            },
            submitButtonBounds = submitBounds
        )
    }

    /** 精确识别底部栏/工具栏起始行；与 [isFooterBoundary] 的包含匹配分开，避免题干提到“上一题”被截断。 */
    internal fun isFooterStopLine(text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty()) return false
        return footerButton.matches(s) || footerProgress.matches(s) || footerStars.matches(s) || footerCombo.matches(s)
    }

    /**
     * 作答后页面（部分答题应用会显示“正确答案X 您选择X”“本人作答…正确率…”“试题详解”等）。
     * 识别到时应保留当前答案并等翻页，不能把解析页当新题重新作答。
     */
    internal fun hasAnswerFeedback(rawOcr: String): Boolean {
        val compact = rawOcr.replace(Regex("\\s+"), "")
        if (compact.isEmpty()) return false
        if (feedbackStrong.containsMatchIn(compact)) return true
        return compact.contains("正确答案") && feedbackContext.containsMatchIn(compact)
    }

    private fun isFooterBoundary(text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty()) return false
        if (isFooterStopLine(s)) return true
        return s.contains("提交答案") || s.contains("上一题") || s.contains("下一题") ||
            s.contains("答题卡") || s.contains("已做题") || s.contains("分享笔记")
    }

    /**
     * 从 OCR 原始文本识别作答反馈页；与底部截断共用解析后的 rawOcr 文本。
     */
    internal fun isAnsweredFeedback(blocks: List<TextBlock>): Boolean = hasAnswerFeedback(ocrText(blocks))

    /**
     * 没有题号锚点时兜底：只保留紧贴选项前的连续段落，并去掉段首短标签/图标碎片。
     * 有题号锚点时 stemRows 已从题号行开始，直接保留（避免误裁分段题干）。
     */
    private fun finalizeStemRows(rows: List<OcrRow>, hadAnchor: Boolean): List<OcrRow> {
        if (rows.isEmpty()) return rows
        var start = 0
        if (!hadAnchor) {
            var tailStart = rows.size - 1
            while (tailStart > 0) {
                val prev = rows[tailStart - 1]
                val cur = rows[tailStart]
                val gap = cur.bounds.top - prev.bounds.bottom
                val lineH = maxOf(cur.bounds.height(), prev.bounds.height()).coerceAtLeast(1)
                if (gap <= (lineH * STEM_LINE_CONTINUE_FACTOR).toInt()) tailStart-- else break
            }
            start = tailStart
        }
        var i = start
        while (i < rows.size - 1 && !isStemLike(rows[i].text)) i++
        return rows.subList(i, rows.size)
    }

    private fun isStemLike(text: String): Boolean {
        if (Nlp.norm(text).length >= 8) return true
        if (text.any { it in "，。？！；：、（）()?" }) return true
        return stemKeywords.containsMatchIn(text)
    }

    /**
     * 合并被切开的折行选项。0.6×行高的选项识别对“行距≈1.25×行高”的答题应用是
     * 正确的，但会把“选项内折行（≈1.0×行高）与选项间距（≈3×行高）”拆成
     * 6–7 个选项。这里在识别之后按间距聚类做一次合并：
     *  - 只有下一行没有显式字母时才可能是续行；
     *  - 间距同时 ≤1.5×行高 且 ≤0.65×本轮相邻选项最大间距 → 合并（折行）；
     *  - 部分答题应用正常选项间距 ≈1.26×行高且所有间距差不多，最大间距的 0.65 倍
     *    仍小于实际间距，不会被误合并。
     */
    private fun mergeWrappedOptions(input: List<RawOption>): List<RawOption> {
        if (input.size < 2) return input
        val list = input.toMutableList()
        while (list.size >= 2) {
            val heights = list.map { it.bounds.height().coerceAtLeast(1) }.sorted()
            val lineHeight = heights[heights.size / 2]
            val maxGap = (0 until list.size - 1).maxOfOrNull { i ->
                maxOf(0, list[i + 1].bounds.top - list[i].bounds.bottom)
            } ?: 0
            var merged = false
            for (i in 0 until list.size - 1) {
                val gap = maxOf(0, list[i + 1].bounds.top - list[i].bounds.bottom)
                if (!shouldMergeWrappedGap(gap, lineHeight, maxGap, list[i + 1].explicitLetter != null)) continue
                val prev = list[i]
                val next = list[i + 1]
                val union = Rect(prev.bounds)
                union.union(next.bounds)
                list[i] = RawOption((prev.text + " " + next.text).trim(), union, prev.explicitLetter)
                list.removeAt(i + 1)
                merged = true
                break
            }
            if (!merged) break
        }
        return list
    }

    /** Visible for unit tests: whether a gap likely joins a wrapped continuation row. */
    internal fun shouldMergeWrappedGap(
        gap: Int,
        lineHeight: Int,
        maxGap: Int,
        nextHasExplicitLetter: Boolean
    ): Boolean {
        if (nextHasExplicitLetter || gap <= 0 || maxGap <= 0) return false
        val lineLimit = (lineHeight.coerceAtLeast(1) * WRAP_MERGE_LINEHEIGHT_MAX).toInt()
        val relativeLimit = (maxGap * WRAP_MERGE_RELATIVE_MAX).toInt()
        return gap <= minOf(lineLimit, relativeLimit)
    }

    /**
     * Assigns option letters in visual order. Explicit OCR letters win; missing letters are
     * derived from the nearest explicit letter after (backwards) or before (forwards), so a
     * missed first option row no longer shifts every later option by one.
     */
    private fun assignLetters(rawOptions: List<RawOption>): List<ScreenOption> {
        if (rawOptions.isEmpty()) return emptyList()
        val letters = inferLetters(rawOptions.map { it.explicitLetter })
        val seen = HashSet<Char>()
        val out = ArrayList<ScreenOption>(rawOptions.size)
        for (i in rawOptions.indices) {
            val letter = letters[i] ?: continue
            if (!seen.add(letter)) continue
            out.add(ScreenOption(letter, rawOptions[i].text, rawOptions[i].bounds))
        }
        return out
    }

    /** Pure letter-sequence inference from per-row explicit letters (null = no letter recognized). */
    internal fun inferLetters(explicit: List<Char?>): List<Char?> {
        if (explicit.isEmpty()) return emptyList()
        val letters = arrayOfNulls<Char>(explicit.size)
        for (i in explicit.indices) {
            val e = explicit[i]
            if (e != null && e in 'A'..'H') letters[i] = e
        }
        for (i in explicit.indices) {
            if (letters[i] != null) continue
            val nextExplicit = (i + 1 until explicit.size).firstOrNull { explicit[it] != null }
            if (nextExplicit != null) {
                val c = (explicit[nextExplicit]!!.code - (nextExplicit - i)).toChar()
                if (c in 'A'..'H') {
                    letters[i] = c
                    continue
                }
            }
            val prev = (i - 1 downTo 0).firstOrNull { letters[it] != null }
            if (prev != null) {
                val c = (letters[prev]!!.code + (i - prev)).toChar()
                if (c in 'A'..'H') {
                    letters[i] = c
                    continue
                }
            }
            val fallback = ('A'.code + i).toChar()
            if (fallback in 'A'..'H') letters[i] = fallback
        }
        return letters.toList()
    }

    /** Visible for unit tests: strips a leading exam question number like “97、” but not “1.5倍”. */
    internal fun stripQuestionNumber(stem: String): String =
        leadingQuestionNo.replace(stem, "").trim()

    /** Visible for unit tests: minimal vertical gap (px) that starts a new plain option row. */
    internal fun optionGapThreshold(lineHeight: Int): Int =
        (lineHeight.coerceAtLeast(1) * NEW_OPTION_GAP_FACTOR).toInt()

    /** Visible for unit tests: gap required to open the option block without explicit letters. */
    internal fun firstOptionGapThreshold(lineHeight: Int): Int =
        (lineHeight.coerceAtLeast(1) * FIRST_OPTION_GAP_FACTOR).toInt()

    private fun endsWithStemPunctuation(s: String?): Boolean {
        if (s.isNullOrBlank()) return false
        val t = s.trimEnd()
        return t.endsWith("。") || t.endsWith("？") || t.endsWith("?") || t.endsWith("！") || t.endsWith("!") ||
            t.endsWith("）") || t.endsWith(")") || t.endsWith("：") || t.endsWith(":") || t.endsWith("；") || t.endsWith(";")
    }

    private fun centerY(r: Rect): Int = (r.top + r.bottom) / 2

    private fun subRect(b: Rect, textLength: Int, start: Int, end: Int): Rect {
        val len = textLength.coerceAtLeast(1)
        val left = (b.left + b.width() * start / len).coerceIn(b.left, b.right)
        val right = (b.left + b.width() * end / len).coerceIn(left, b.right)
        return Rect(left, b.top, right, b.bottom)
    }

    /** Builds a ScreenQuestion from a trusted structured extraction (for example an AI vision result). */
    fun fromExtracted(
        stem: String,
        options: List<ScreenOption>,
        rawText: String = ""
    ): ScreenQuestion {
        val cleanStem = stem.trim().replace(Regex("\\s+"), " ")
        val cleanOptions = options.mapNotNull { option ->
            val text = option.text.trim().replace(Regex("\\s+"), " ")
            if (text.isEmpty()) null else option.copy(text = text)
        }.distinctBy { it.letter }.sortedBy { it.letter }
        val optionText = cleanOptions.joinToString(" ") { "${it.letter}. ${it.text}" }
        val fullText = (cleanStem + " " + optionText).trim()
        return ScreenQuestion(
            stem = cleanStem,
            options = cleanOptions,
            fullText = fullText,
            rawOcr = rawText.ifBlank { fullText },
            fingerprint = fingerprint(cleanStem, cleanOptions, rawText),
            matchText = fullText
        )
    }

    fun isQuestionLike(question: ScreenQuestion): Boolean {
        if (question.options.size >= 2 && question.stem.length >= 4) return true
        val text = question.stem.ifBlank { question.rawOcr }
        if (text.length < 4) return false
        if (question.options.size >= 1 && (questionType.containsMatchIn(text) || text.contains("（") || text.contains("("))) return true
        if (questionType.containsMatchIn(text)) return true
        if (Regex("[（(]\\s*[）)]").containsMatchIn(text)) return true
        if (text.contains("___") || text.contains("____")) return true
        return false
    }

    /** Visible for tests: split OCR text such as "A.绝缘B.接地C.短路" without parsing blocks. */
    fun splitGluedOptions(text: String): List<Pair<Char, String>> {
        val markers = optionMarker.findAll(text).toList()
        if (markers.size < 2) return emptyList()
        val result = ArrayList<Pair<Char, String>>()
        markers.forEachIndexed { index, marker ->
            val letter = marker.groupValues[1].uppercase().firstOrNull() ?: return@forEachIndexed
            val start = (marker.range.last + 1).coerceAtMost(text.length)
            val end = (if (index + 1 < markers.size) markers[index + 1].range.first else text.length)
                .coerceAtMost(text.length)
            val rest = text.substring(start, end).trim()
            if (rest.isNotEmpty()) result.add(letter to rest)
        }
        return result
    }

    private fun fingerprint(stem: String, options: List<ScreenOption>, rawOcr: String): String {
        val raw = if (stem.isNotBlank() || options.isNotEmpty()) {
            stem + " " + options.joinToString(" ") { it.text }
        } else {
            rawOcr
        }
        var text = raw
        text = timeNoise.replace(text, " ")
        text = clockNoise.replace(text, " ")
        text = progressNoise.replace(text, " ")
        text = questionNoise.replace(text, " ")
        val normalized = Nlp.norm(text)
        return normalized.take(EngineTuning.MAX_FINGERPRINT_CHARS)
    }
}
