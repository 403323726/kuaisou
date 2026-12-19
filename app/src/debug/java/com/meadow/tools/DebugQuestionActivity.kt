package com.meadow.tools

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.meadow.tools.core.Logs
import com.meadow.tools.data.NextButtonTarget
import com.meadow.tools.data.OcrRegionSetting
import com.meadow.tools.data.Option
import com.meadow.tools.data.ProviderConfig
import com.meadow.tools.data.Question
import com.meadow.tools.data.VisionMode
import com.meadow.tools.domain.AnswerSource
import com.meadow.tools.domain.DisplayMode
import com.meadow.tools.service.EngineService
import com.meadow.tools.service.ForegroundTracker
import kotlinx.coroutines.runBlocking

/**
 * Debug-only fixture screen for end-to-end OCR / bank / overlay verification.
 * Launch with: adb shell am start -n com.meadow.tools.debug/com.meadow.tools.DebugQuestionActivity --ez start_engine true
 */
class DebugQuestionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 夹具页面不是 MainActivity：主动登记，避免引擎把本应用页面当作“自己的 UI”跳过。
        ForegroundTracker.recordSelfActivity(DebugQuestionActivity::class.java.name)
        val mockAi = intent.getBooleanExtra("mock_ai", false)
        val visionTest = intent.getBooleanExtra("vision_test", false)
        val fallbackTest = intent.getBooleanExtra("fallback_test", false)
        val shortAnswerTest = intent.getBooleanExtra("short_answer", false)
        val examTest = intent.getBooleanExtra("exam_test", false)
        val autoClickTest = intent.getBooleanExtra("auto_click_test", false)
        val similarPagesTest = intent.getBooleanExtra("similar_pages_test", false)
        val clearOcrRegionOnly = intent.getBooleanExtra("clear_ocr_region_only", false)
        val showSoundQuestion = mockAi || visionTest || fallbackTest
        if (clearOcrRegionOnly) {
            runBlocking { AppGraph.settings.setOcrRegion(null) }
            finish()
            return
        }
        if (autoClickTest) {
            setupAutoClickTest()
            return
        }
        if (similarPagesTest) {
            setupSimilarPagesTest()
            return
        }
        seedDebugBank()
        if (shortAnswerTest) seedShortAnswerBank()
        if (examTest) seedExamBank()
        if (visionTest || fallbackTest) seedVisionBank()
        if (mockAi || visionTest || fallbackTest) seedMockAi(visionTest, fallbackTest)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(150), dp(28), dp(24))
        }
        if (examTest) {
            // 模拟安规题库 App：题型徽章+题号、“编辑”按钮、无字母的绿色选中行、统计杂行。
            root.addView(text("单选14、依据线路安规，作业人员应具备必要的安全生产知识，特别要学会()", 26f, Color.BLACK)
                .apply { gravity = Gravity.START; setPadding(0, dp(18), 0, dp(20)) })
            root.addView(option("A 创伤急救"))
            root.addView(option("B 溺水急救"))
            root.addView(option("✓ 触电急救"))
            root.addView(option("D 高空急救"))
            root.addView(text("正确答案 C 您选择 C", 22f, Color.parseColor("#2E7D32"))
                .apply { gravity = Gravity.START; setPadding(0, dp(20), 0, dp(8)) })
            root.addView(text("本人作答：1次 正确率：100.0%", 20f, Color.GRAY)
                .apply { gravity = Gravity.START; setPadding(0, dp(4), 0, dp(4)) })
            root.addView(text("全站作答：288292次 正确率：98.28%", 20f, Color.GRAY)
                .apply { gravity = Gravity.START })
            setContentView(root)
            if (intent.getBooleanExtra("start_engine", false)) {
                startEngineDelayed()
            }
            return
        }
        if (shortAnswerTest) {
            runBlocking { AppGraph.settings.setOcrRegion(null) }
            root.addView(text("简答题", 22f, Color.parseColor("#666666")))
            root.addView(
                text("中华人民共和国成立于哪一年？", 30f, Color.BLACK)
                    .apply { setPadding(0, dp(22), 0, dp(26)) }
            )
            setContentView(root)
            if (intent.getBooleanExtra("start_engine", false)) {
                startEngineDelayed()
            }
            return
        }
        root.addView(text("单选题", 22f, Color.parseColor("#666666")))
        root.addView(
            text(
                if (showSoundQuestion) "下列关于声音传播的说法正确的是？" else "以下哪项属于保护接地方式？",
                30f,
                Color.BLACK
            ).apply { setPadding(0, dp(22), 0, dp(26)) }
        )
        if (showSoundQuestion) {
            root.addView(option("A. 声音在真空中传播更快"))
            root.addView(option("B. 声音在空气中不能传播"))
            root.addView(option("C. 声音在钢铁中传播比在空气中快"))
        } else {
            root.addView(option("A. 绝缘"))
            root.addView(option("B. 接地"))
            root.addView(option("C. 短路"))
        }
        setContentView(root)
        if (intent.getBooleanExtra("start_engine", false)) {
            startEngineDelayed()
        }
    }

    /** onCreate 时 activity 可能尚未进入 resumed 状态，立即启动前台服务偶发被系统忽略；
     *  统一延迟启动。 */
    private fun startEngineDelayed() {
        Handler(Looper.getMainLooper()).postDelayed({ EngineService.start(this) }, 600L)
    }

    /**
     * 自动点击端到端夹具（--ez auto_click_test true --ez start_engine true）：
     * 模拟答题 App 的可点击选项行 + “下一题”按钮，按钮坐标自动写入 nextButton 设置；
     * 引擎命中题库后应依次：点正确选项（B）→ 点下一题 → 进入第二题 → 再点 B。
     * 点击结果写入 Logs（标签 DebugFixture），用 `run-as ... cat files/engine.log` 查看。
     */
    private fun setupAutoClickTest() {
        val hash = "debug-autoclick-v1"
        if (!AppGraph.db.fileHashExists("bank", hash)) {
            val q1 = Question(
                id = 0, libId = 0, qtype = "单选题",
                stem = "自动点击测试第一题：以下哪项属于保护接地方式？",
                options = listOf(Option('A', "绝缘"), Option('B', "接地"), Option('C', "短路")),
                answerNorm = "B", rawAnswer = "B", row = 1
            )
            val q2 = Question(
                id = 0, libId = 0, qtype = "单选题",
                stem = "自动点击测试第二题：以下哪项属于工作接地？",
                options = listOf(Option('A', "保护接地"), Option('B', "工作接地"), Option('C', "重复接地")),
                answerNorm = "B", rawAnswer = "B", row = 2
            )
            AppGraph.db.importBank("自动点击调试题库", "debug-autoclick.csv", hash, listOf(q1, q2))
        }
        runBlocking {
            AppGraph.settings.setOcrRegion(null)
            AppGraph.settings.setAnswerSource(AnswerSource.QUESTION_BANK)
            AppGraph.settings.setBankAiFallback(false)
            // OFF keeps overlay windows out of the way; engine still resolves and auto-clicks.
            AppGraph.settings.setDisplayMode(DisplayMode.OFF)
            AppGraph.settings.setAutoClick(true)
            AppGraph.settings.setAutoClickGoNext(true)
        }
        // Debug fixture is our own package; mark it as a non-MainActivity screen so the
        // AutoClick self check allows clicks here (real MainActivity screens are still blocked).
        ForegroundTracker.recordSelfActivity(DebugQuestionActivity::class.java.name)
        val questions = listOf(
            Triple(
                "自动点击测试第一题：以下哪项属于保护接地方式？",
                listOf("A" to "绝缘", "B" to "接地", "C" to "短路"),
                0
            ),
            Triple(
                "自动点击测试第二题：以下哪项属于工作接地？",
                listOf("A" to "保护接地", "B" to "工作接地", "C" to "重复接地"),
                1
            )
        )
        var current = 0
        val ignoreFirstNext = intent.getBooleanExtra("ignore_first_next", false)
        var skippedFirstNext = false
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(28), dp(150), dp(28), dp(24))
        }
        lateinit var nextButton: Button
        fun showQuestion(index: Int) {
            current = index
            root.removeAllViews()
            val (stem, options, _) = questions[index]
            root.addView(text("单选题", 22f, Color.parseColor("#666666")).apply { gravity = Gravity.START })
            root.addView(text(stem, 30f, Color.BLACK).apply {
                gravity = Gravity.START
                setPadding(0, dp(20), 0, dp(28))
            })
            options.forEach { (letter, content) ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    setPadding(0, dp(16), 0, dp(16))
                    setOnClickListener {
                        Logs.i("DebugFixture", "option_clicked:$letter:$content on q${current + 1}")
                    }
                }
                row.addView(text(letter, 28f, Color.parseColor("#666666")).apply {
                    gravity = Gravity.CENTER
                    width = dp(56)
                })
                row.addView(text(content, 30f, Color.BLACK).apply { gravity = Gravity.START })
                root.addView(row)
            }
            root.addView(View(this), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            nextButton = Button(this).apply {
                text = "下一题"
                textSize = 22f
                setOnClickListener {
                    Logs.i("DebugFixture", "next_clicked on q${current + 1}")
                    // 模拟卡顿时首次点击被吞：用于验证 AutoClick 的下一页补点。
                    if (ignoreFirstNext && !skippedFirstNext) {
                        skippedFirstNext = true
                        Logs.i("DebugFixture", "next_click_ignored_once on q${current + 1}")
                        return@setOnClickListener
                    }
                    if (current + 1 < questions.size) showQuestion(current + 1)
                }
            }
            root.addView(nextButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)))
        }
        showQuestion(0)
        setContentView(root)
        nextButton.post {
            val loc = IntArray(2)
            nextButton.getLocationOnScreen(loc)
            val bounds = getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
            val xRatio = (loc[0] + nextButton.width / 2f) / bounds.width()
            val yRatio = (loc[1] + nextButton.height / 2f) / bounds.height()
            runBlocking {
                AppGraph.settings.setNextButton(NextButtonTarget(xRatio, yRatio, packageName))
            }
            Logs.i("DebugFixture", "next_button calibrated at $xRatio,$yRatio (${loc[0]},${loc[1]} ${nextButton.width}x${nextButton.height})")
            if (intent.getBooleanExtra("start_engine", false)) {
                EngineService.start(this)
            }
        }
    }

    private fun seedMockAi(visionTest: Boolean, fallbackTest: Boolean) {
        runBlocking {
            AppGraph.settings.updateProviderConfig(
                ProviderConfig(
                    providerId = "CUSTOM",
                    apiKey = "test-key",
                    modelId = "mock-model",
                    baseUrl = "http://127.0.0.1:18080/v1",
                    supportsImage = true
                )
            )
            AppGraph.settings.setCurrentProvider("CUSTOM")
            AppGraph.settings.setAnswerSource(AnswerSource.QUESTION_BANK)
            AppGraph.settings.setBankAiFallback(!(visionTest || fallbackTest))
            AppGraph.settings.setDisplayMode(DisplayMode.OVERLAY)
            AppGraph.settings.setVisionMode(
                when {
                    visionTest -> VisionMode.ALWAYS
                    fallbackTest -> VisionMode.OCR_FALLBACK
                    else -> VisionMode.OFF
                }
            )
            if (fallbackTest) {
                // OCR deliberately reads a blank region; vision sees the full app window.
                AppGraph.settings.setOcrRegion(OcrRegionSetting(0, 1700, 200, 1800, 1080, 2400, 1))
            } else {
                // Avoid inheriting a manual scan region from another test/session.
                AppGraph.settings.setOcrRegion(null)
            }
        }
    }

    private fun seedExamBank() {
        val hash = "debug-exam-v1"
        if (AppGraph.db.fileHashExists("bank", hash)) return
        val question = Question(
            id = 0,
            libId = 0,
            qtype = "单选题",
            stem = "依据线路安规，作业人员应具备必要的安全生产知识，特别要学会()",
            options = listOf(
                Option('A', "创伤急救"),
                Option('B', "溺水急救"),
                Option('C', "触电急救"),
                Option('D', "高空急救")
            ),
            answerNorm = "C",
            rawAnswer = "C",
            row = 1
        )
        AppGraph.db.importBank("安规调试题库", "debug-exam.csv", hash, listOf(question))
    }

    private fun seedShortAnswerBank() {
        val hash = "debug-short-answer-v1"
        if (AppGraph.db.fileHashExists("bank", hash)) return
        val question = Question(
            id = 0,
            libId = 0,
            qtype = "简答题",
            stem = "中华人民共和国成立于哪一年？",
            options = emptyList(),
            answerNorm = "1949年",
            rawAnswer = "1949年",
            row = 1
        )
        AppGraph.db.importBank("简答调试题库", "debug-short-answer.csv", hash, listOf(question))
    }

    private fun seedVisionBank() {        val hash = "debug-vision-v1"
        if (AppGraph.db.fileHashExists("bank", hash)) return
        val question = Question(
            id = 0,
            libId = 0,
            qtype = "单选题",
            stem = "下列关于声音传播的说法正确的是？",
            options = listOf(
                Option('A', "声音在真空中传播更快"),
                Option('B', "声音在空气中不能传播"),
                Option('C', "声音在钢铁中传播比在空气中快")
            ),
            answerNorm = "C",
            rawAnswer = "C",
            row = 1
        )
        AppGraph.db.importBank("视觉调试题库", "debug-vision.csv", hash, listOf(question))
    }

    /**
     * Regression fixture for the "only first question is read" bug: several nearly identical
     * white exam pages where only question/option text changes. Launch with
     * `--ez similar_pages_test true --ez start_engine true`, then tap 下一题 on each page;
     * engine.log should show a new question for every page without restarting the engine.
     */
    private fun setupSimilarPagesTest() {
        data class FixtureQ(val stem: String, val options: List<String>, val answer: String)
        val questions = listOf(
            FixtureQ(
                "依据配电安规，作业现场的生产条件和安全设施等应符合有关标准、规范的要求，工作人员的（）应合格、齐备。",
                listOf("个人工器具", "服装", "劳动防护用品", "作业保护"),
                "C"
            ),
            FixtureQ(
                "依据配电安规，作业人员应具备必要的安全生产知识，学会紧急救护法，特别要学会（）。",
                listOf("创伤急救", "溺水急救", "触电急救", "高空急救"),
                "C"
            ),
            FixtureQ(
                "依据配电安规，各类作业人员应被告知其作业现场和工作岗位存在的危险因素、防范措施及（）。",
                listOf("事故紧急处理措施", "紧急救护措施", "应急预案", "逃生方法"),
                "A"
            )
        )
        val hash = "debug-similar-pages-v1"
        if (!AppGraph.db.fileHashExists("bank", hash)) {
            val bank = questions.mapIndexed { index, q ->
                Question(
                    id = 0, libId = 0, qtype = "单选题",
                    stem = q.stem,
                    options = q.options.mapIndexed { i, s -> Option(('A' + i), s) },
                    answerNorm = q.answer, rawAnswer = q.answer, row = index + 1
                )
            }
            AppGraph.db.importBank("相似页面调试题库", "debug-similar-pages.csv", hash, bank)
        }
        runBlocking {
            AppGraph.settings.setOcrRegion(null)
            AppGraph.settings.setAnswerSource(AnswerSource.QUESTION_BANK)
            AppGraph.settings.setBankAiFallback(false)
            AppGraph.settings.setVisionMode(VisionMode.OFF)
            // No overlay windows and no auto-click: we switch pages manually via 下一题.
            AppGraph.settings.setDisplayMode(DisplayMode.OFF)
            AppGraph.settings.setAutoClick(false)
            AppGraph.settings.setAutoClickGoNext(false)
        }
        ForegroundTracker.recordSelfActivity(DebugQuestionActivity::class.java.name)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(28), dp(150), dp(28), dp(24))
        }
        fun showQuestion(index: Int) {
            root.removeAllViews()
            val q = questions[index]
            root.addView(text("单选题", 20f, Color.parseColor("#666666")).apply { gravity = Gravity.START })
            root.addView(text(q.stem, 26f, Color.BLACK).apply {
                gravity = Gravity.START
                setPadding(0, dp(18), 0, dp(20))
            })
            q.options.forEachIndexed { i, content ->
                root.addView(text("${('A' + i)} $content", 26f, Color.BLACK).apply {
                    gravity = Gravity.START
                    setPadding(0, dp(12), 0, dp(12))
                })
            }
            root.addView(View(this), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            val nextButton = Button(this).apply {
                text = "下一题"
                textSize = 22f
                setOnClickListener {
                    Logs.i("DebugFixture", "similar_next_clicked on page ${index + 1}")
                    if (index + 1 < questions.size) showQuestion(index + 1)
                }
            }
            root.addView(nextButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)))
            Logs.i("DebugFixture", "similar_page_shown:${index + 1}")
        }
        showQuestion(0)
        setContentView(root)
        if (intent.getBooleanExtra("start_engine", false)) {
            Handler(Looper.getMainLooper()).postDelayed({ EngineService.start(this) }, 600L)
        }
    }

    private fun seedDebugBank() {
        val hash = "debug-question-v1"
        if (AppGraph.db.fileHashExists("bank", hash)) return
        val question = Question(
            id = 0,
            libId = 0,
            qtype = "单选题",
            stem = "以下哪项属于保护接地方式？",
            options = listOf(
                Option('A', "绝缘"),
                Option('B', "接地"),
                Option('C', "短路")
            ),
            answerNorm = "B",
            rawAnswer = "B",
            row = 1
        )
        AppGraph.db.importBank("调试题库", "debug-question.csv", hash, listOf(question))
    }

    private fun text(value: String, size: Float, color: Int): TextView = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun option(value: String): TextView = text(value, 28f, Color.BLACK).apply {
        gravity = Gravity.START
        setPadding(0, dp(14), 0, dp(14))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
