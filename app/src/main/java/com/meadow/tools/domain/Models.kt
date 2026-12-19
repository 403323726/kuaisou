package com.meadow.tools.domain

import android.graphics.Rect
import com.meadow.tools.data.Question

enum class AnswerSource { QUESTION_BANK, COURSEWARE }
enum class DisplayMode { OVERLAY, FLOATING_WINDOW, OFF }
enum class AnswerOrigin { LOCAL_BANK, COURSEWARE_AI, AI_FALLBACK }

enum class EngineStatus {
    STOPPED, WAITING, READING, MATCHING, AI_PENDING, ANSWERED, NO_MATCH, BLOCKED, ERROR
}

data class ScreenOption(
    val letter: Char,
    val text: String,
    val bounds: Rect?
)

data class ScreenQuestion(
    val stem: String,
    val options: List<ScreenOption>,
    val fullText: String,
    val rawOcr: String,
    val fingerprint: String,
    /**
     * 整段 OCR 文本（去顶部标签/底部按钮，不依赖题干/选项切分是否正确）。
     * 本地题库匹配优先用它与题库全文（题干+选项）做覆盖度匹配，避免解析抖动导致漏题。
     */
    val matchText: String = "",
    /**
     * 页面题型徽章（单选题/多选题/判断题/…）。题干里会剥掉徽章，但 AI 兜底必须知道
     * 多选还是单选，否则模型会把多选题当单选只回一个字母。
     */
    val questionType: String = "",
    /** OCR 识别到的“提交答案”按钮位置（屏幕坐标），用作无障碍节点缺失时的点击兜底。 */
    val submitButtonBounds: Rect? = null
)

data class SolveRequest(
    val sessionId: Long,
    val generation: Long,
    val question: ScreenQuestion,
    val source: AnswerSource
)

sealed interface SolveOutcome {
    val request: SolveRequest

    data class Hit(
        override val request: SolveRequest,
        val origin: AnswerOrigin,
        val letters: String,
        val texts: List<String>,
        val confidence: Float,
        val reason: String? = null,
        val providerName: String? = null,
        val modelName: String? = null,
        /** 本地题库命中时的原题（题干/选项逐字正确），悬浮窗/工作台用它渲染题目。 */
        val library: Question? = null
    ) : SolveOutcome

    data class Miss(
        override val request: SolveRequest,
        val reason: String
    ) : SolveOutcome

    data class Error(
        override val request: SolveRequest,
        val reason: String
    ) : SolveOutcome
}

/** The only display payload consumed by the two presentation paths and the workbench answer card. */
data class AnswerPresentation(
    val sessionId: Long,
    val generation: Long,
    val source: AnswerSource,
    val origin: AnswerOrigin,
    val letters: String,
    val texts: List<String>,
    val stem: String,
    val options: List<ScreenOption>,
    val confidence: Float,
    val reason: String? = null,
    val providerName: String? = null,
    val modelName: String? = null,
    /** 题库命中时的原题干/选项（比屏幕 OCR 更完整正确）；展示层优先用它。 */
    val libraryStem: String? = null,
    val libraryOptions: List<ScreenOption> = emptyList(),
    /** 页面上的“提交答案”按钮位置（多选提交）；由 OCR 坐标兜底使用。 */
    val submitButtonBounds: Rect? = null,
    /**
     * 题库原始答案（如 "ACD" / "对" / "错"）。题库命中时展示的黄色答案字母与紫色高亮
     * 必须统一来自题库答案与题库选项，屏幕 OCR 映射只用于屏幕选项高亮/自动点击。
     */
    val libraryAnswer: String = ""
)

/** An answer chosen against the current screen's option layout. */
data class MappedAnswer(
    val letters: String,
    val texts: List<String>
)
