# AGENTS.md

本文件适用于本仓库（Android 应用「读屏搜题」，包名 `com.meadow.tools`，仓库 `403323726/kuaisou`）内的所有代码与文档修改。

## 工作原则

- 先阅读现有实现再修改，保持最小、可审查的 diff。
- 除非用户明确要求，不要执行 `git commit`、`git push`、创建或删除 Release/tag。
- 只修改仓库目录内的文件；仓库外的临时资料、历史备份和反编译目录不要删除或改写，除非用户明确要求。
- 不打印或提交任何密钥、Token、Git 凭据、真实设备标识或私人数据。
- 临时文件放在仓库外或系统临时目录，并在任务结束后清理；不要提交到 Git。

## 项目概览

- 应用：读屏搜题 / `com.meadow.tools`，Android 11+（`minSdk = 30`），`compileSdk = 37`。
- 技术栈：Kotlin 2.2、Jetpack Compose、Material 3 Expressive、ONNX Runtime（端侧 PP-OCRv5）、DataStore、SQLite、OkHttp、PDFBox-Android。
- 当前版本：`1.6.36` / `versionCode 48`。版本号定义在 `app/build.gradle.kts`；关于页读取 `BuildConfig` 显示。
- 构建变体：release 的包名为 `com.meadow.tools`、版本名为 `1.6.36`；debug 的包名为 `com.meadow.tools.debug`、版本名为 `1.6.36-debug`。两者可同时安装。
- 核心流程：`EngineService` 协调截屏 → OCR → 题干解析 → 题库/课件检索 → 可选 AI → 悬浮窗/覆盖层/自动点击展示与操作。

## 目录与职责

```text
app/src/main/java/com/meadow/tools/
├── core/       帧签名、OCR 区域、文本相似度、日志等基础能力
├── domain/     题目解析、题库/课件检索、回答路由与题目一致性
├── data/       本地存储、导入导出、AI 客户端、设置与模型目录
├── ocr/        PP-OCRv5 推理与后处理
├── runtime/    引擎 UI 状态与运行状态
├── service/    无障碍截屏、引擎服务、悬浮窗、覆盖层、裁剪与自动点击
├── ui/         工作台、知识库、设置、诊断、关于及主题组件
├── AppGraph.kt 依赖容器
├── MainActivity.kt
└── MeadowApp.kt
```

- 单元测试在 `app/src/test/kotlin/`；调试入口在 `app/src/debug/`。
- 公开截图在 `docs/images/`，由根目录 `README.md` 引用。
- `app/src/main/assets/models/` 下的 `det_v5.onnx`、`rec_v5.onnx`、`dict.txt` 是 OCR 必需资源，不要删除或随意重命名。

## 构建、测试与验证

环境要求：

- JDK 17
- Android SDK：`compileSdk = 37`、`build-tools` 可用
- 仓库自带 Gradle Wrapper（Gradle 9.4.1）

在仓库根目录执行（先按本机环境设置 `JAVA_HOME`、`ANDROID_HOME`）。

```powershell
# 完整单元测试
.\gradlew.bat :app:testDebugUnitTest --console=plain

# 构建调试 APK
.\gradlew.bat :app:assembleDebug --console=plain

# 构建签名 release APK（需要本地 keystore.properties）
.\gradlew.bat :app:assembleRelease --console=plain
```

Linux / macOS 使用 `./gradlew`。当前测试基线是 **18 个测试套件、104 个测试全部通过**；新增或修改逻辑时请补充回归测试并保持全部通过。

- 修改 Compose UI 后，除了编译，还要构建 APK 并在模拟器或真机上手动打开受影响页面确认布局、文字和交互。
- 若改动了界面，请更新 `docs/images/` 中对应的截图，并确认 `README.md` 的图文仍然准确。
- `gradlew :app:lintDebug` 目前有 2 个既有 Error（`NewApi`：`AccessibilityService.takeScreenshotOfWindow` 需要 API 34 版本保护；`LocalContextConfigurationRead`：`WorkbenchScreen` 的 Configuration 读取方式）和约 91 个 Warning。不要把它们误判为本次改动引入；新增的 Lint 问题仍应处理。
- `gradle.properties` 中的 `android.overridePathCheck=true` 和 `app/build.gradle.kts` 中为 AGP 9 内置 kotlinc 配置的测试 classpath 是当前构建所必需的，不要移除。

## 产品与代码约定

- 保持发布包名 `com.meadow.tools`、debug 包名 `com.meadow.tools.debug`、应用显示名「读屏搜题」和无障碍服务组件名稳定；修改会导致已安装版本无法覆盖升级或无障碍授权失效。debug 的 `versionNameSuffix = "-debug"` 与 `applicationIdSuffix = ".debug"` 是刻意配置，不要移除。
- 用户界面使用现有 Compose/Material 3 Expressive 组件与主题；设置列表优先复用 `ui/theme/Components.kt` 中的 `SegmentedSettingsItem` 等组件，不要另起一套样式。
- 新设置项必须考虑 `SettingsCodec` / 旧存档迁移的兼容性；数据库变更必须提供迁移或兼容读取逻辑。
- 不改动现有 API Key 加密、权限申请和前台服务行为，除非任务明确要求；涉及安全与隐私的改动要说明影响。
- 识别与检索效果依赖真实 OCR 数据和题库匹配逻辑。修改解析、评分、题型校验时，优先补充可复现的合成单元测试，不要用真实题库数据作为测试夹具。
- 应用版本发布时同步修改 `versionName` 与 `versionCode`，并检查 README / Release 说明。
- release 使用本地固定 keystore 签名：`app/build.gradle.kts` 从被忽略的 `keystore.properties` 读取签名配置，密钥文件位于被忽略的 `keystore/`。不要提交 `keystore.properties`、`keystore/` 或任何 `.p12` / `.jks` / `.keystore`；丢失该 keystore 会导致后续版本无法覆盖安装，必须备份。不要擅自重新生成或更换 release keystore，除非用户明确要求。缺少 `keystore.properties` 时 release 会退回未签名构建。

## 仓库内容边界

- 不要在源码、测试、README、截图或资源中加入其他应用的名称、反编译/解包内容、真实题库数据或真实用户截图。
- 不要在 README 或文档中写内部调试路径、设备序列号、个人账号信息和临时验证记录。
- 测试数据必须是合成的；当前 `BankMatchRegressionTest` 使用的是合成题库，不要再引入外部 TSV/题库文件。
- 不提交 APK、`.aab`、`build/`、`.gradle/`、`.kotlin/`、`.idea/`、`local.properties`、`keystore.properties`、`keystore/`、keystore、日志或其他本地产物；这些应在 `.gitignore` 中保持忽略状态。
- 大文件不入库：ONNX 模型是少数例外（由 Git 直接跟踪）；不要在 Git 中再添加新的二进制大文件或 APK。
- `README.md` 保持公开可读、以中文为主，包含下载入口、构建方式与实际界面截图；不要写内部事故记录或版本恢复过程。

## 批量编辑安全（必须遵守）

此前发生过一次严重事故：在清理注释时，PowerShell 把嵌套数组展开成了字符串，`.Replace($pair[0], $pair[1])` 变成了**按单个字符全文件替换**，一次性误改了 10 个 Kotlin 源文件（含多个核心文件）。

因此：

- 禁止使用 PowerShell 的嵌套数组、未经验证的通配符或 `.Replace` 对源码做批量替换。
- 批量修改必须使用 Python 脚本、编辑器或专用工具，显式使用 UTF-8，路径与替换映射逐条列出，并在写入前备份或依赖 Git 工作树保护。
- 执行任何批量修改前先确认 `git status` 干净；执行后必须检查 `git diff`、运行单元测试，并在必要时做模拟器 UI 验证。不要只看脚本返回成功。
- 不要把恢复脚本、反编译结果、编译后的 class、临时截图或恢复用 zip 放入仓库。
- 不要为了让输出或注释“看起来统一”而进行大范围重写；不要修改与任务无关的文件。

## 发布流程（仅在用户明确要求时）

1. 确认工作树干净，测试全部通过。
2. 更新 `app/build.gradle.kts` 的 `versionName` / `versionCode`，必要时更新 README 与截图。
3. 构建调试 APK 并在真机/模拟器确认启动和关键页面正常。
4. 提交并推送对应源码，创建 `vX.Y.Z` tag 与 GitHub Release；分别上传 debug 与 release APK（共两个资产），并核对 SHA-256。debug 资产需带 `.debug` 包名与 `-debug` 版本后缀，release 资产需使用 release keystore 签名。
5. APK 只作为 Release 附件，不进入 Git。不要改写已经发布的 tag；如需修复，发布新版本。
