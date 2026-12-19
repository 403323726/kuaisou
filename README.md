# 读屏搜题

> 本地优先的 Android 读屏搜题与学习辅助工具：无障碍截屏 + 端侧 OCR + 本地题库/资料库检索，AI 为可选增强。

[![Android](https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Release](https://img.shields.io/badge/release-v1.6.36-2E7D32)](https://github.com/403323726/kuaisou/releases/latest)

**读屏搜题**是一款面向学习与复习场景的 Android 应用。它通过无障碍服务获取屏幕内容，在本机完成 OCR 和题库匹配；可选接入 AI 进行题库未命中时的补充作答、题目识图或课件辅助。应用提供悬浮窗、覆盖层与自动点击等显示/操作方式，并支持题库与课件资料的本地导入。

> 本项目仅供学习、研究与技术交流使用。请在符合所在平台规则与学术诚信要求的前提下使用。

## 界面预览

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/images/workbench.png" width="300" alt="工作台"><br>
      <sub>工作台</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/images/floating-window-settings.png" width="300" alt="悬浮窗外观"><br>
      <sub>悬浮窗外观与实时预览</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/images/theme.png" width="300" alt="主题"><br>
      <sub>主题与配色</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/images/about.png" width="300" alt="关于"><br>
      <sub>关于</sub>
    </td>
  </tr>
</table>

<details>
<summary>更多截图</summary>

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/images/settings.png" width="280" alt="设置"><br>
      <sub>设置首页</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/images/library.png" width="280" alt="知识库"><br>
      <sub>知识库</sub>
    </td>
  </tr>
</table>

</details>

## 功能亮点

- **端侧 OCR**：内置 PP-OCRv5 检测与识别模型，通过 ONNX Runtime 在设备本地完成文字识别。
- **本地题库优先**：整段 OCR 文本与题库“题干 + 选项”全文匹配，支持字符 bigram、覆盖率与题干相似度综合评分；题干被截短或选项折行时仍可回退到文档检索，选项题型矛盾时自动拦截错误候选。
- **本地资料库**：支持导入题库（`.xlsx` / `.csv`）与课件（TXT / MD / DOCX / PDF），课件可选识别文档内嵌图片文字；支持题库导出为 `.xlsx`。
- **AI 可选增强**：可从 models.dev 服务目录选择或自定义 OpenAI 兼容服务；支持题库未命中时的文本作答、课程片段辅助回答，以及仅在需要时启用图片识图。API Key 使用 Android Keystore 加密存储。
- **悬浮窗与覆盖层**：答案卡片支持实时预览、字级/颜色/不透明度调节、彩色高亮、拖动与边缘吸附；屏幕框选支持四角点、四边中点与整体平移；可选覆盖层跟随正确选项或底部展示简答题答案。
- **自动点击（可选，默认关闭）**：在答案出现后自动点选正确选项，并在校准后点击“下一题”；支持无障碍节点匹配与 OCR 坐标回退。
- **变化检测与防重复**：基于 64×64 分区亮度帧签名检测换题，避免同一题反复 OCR 或新题漏识别。
- **界面与主题**：Jetpack Compose + Material 3 Expressive；支持深浅色、动态取色（Android 12+）与预置色板。
- **诊断**：版本与运行状态、OCR/索引统计、日志查看/复制/清空、重建索引。

## 使用方式

1. 从 [Releases](https://github.com/403323726/kuaisou/releases/latest) 下载对应 APK（Android 11 及以上）：
   - **release**：包名 `com.meadow.tools`，版本号 `1.6.36`，release keystore 签名。
   - **debug**：包名 `com.meadow.tools.debug`，版本号 `1.6.36-debug`，debug 签名；可与 release 版同时安装。
2. 首次打开后，按工作台提示依次开启：
   - 无障碍服务「读屏搜题」
   - 悬浮层权限
   - 通知权限（前台服务）
3. 在「知识库」导入题库或课件资料；也可以在「设置 → 大模型」配置可选的大模型服务。
4. 回到工作台，选择答题源（题库 / 课件）与显示方式（覆盖层 / 悬浮窗 / 关闭），点击开始读屏。使用悬浮窗时可从工具栏进入「扫描范围」框选 OCR 区域。

### 导入格式

- **题库**：`.xlsx` / `.csv`，支持手动导入与 AI 辅助转换，也可在应用内下载示例文件。
- **课件**：TXT / MD / DOCX / PDF；PDF 无文字层时可在导入选项中开启图片文字识别。
- **导出**：题库可导出为单工作表 `.xlsx`。

## 技术结构

- **Kotlin 2.2 + Jetpack Compose**：Material 3 Expressive 界面与主题。
- **ONNX Runtime Android**：端侧 PP-OCRv5 检测/识别推理。
- **DataStore + Android Keystore**：设置与敏感配置持久化、API Key 加密。
- **SQLite**：本地题库、资料与索引数据。
- **OkHttp**：模型目录与 AI 服务网络请求。
- **PDFBox-Android / AndroidSVG / Bouncy Castle**：文档解析、SVG 图标与 PDF 加密支持。

### 代码结构

```text
app/src/main/java/com/meadow/tools/
├── core/       帧签名、OCR 区域、文本相似度、日志等基础能力
├── domain/     题目解析、题库/课件检索、回答路由与题目一致性
├── data/       本地存储、题库与课件导入导出、AI 客户端、设置与目录
├── ocr/        PP-OCRv5 模型推理与后处理
├── runtime/    引擎 UI 状态与运行状态
├── service/    无障碍截屏、引擎服务、悬浮窗、覆盖层、裁剪与自动点击
├── ui/         工作台、知识库、设置、诊断、关于及主题组件
├── AppGraph.kt 依赖容器
├── MainActivity.kt
└── MeadowApp.kt
```

## 从源码构建

环境要求：

- JDK 17
- Android SDK：`compileSdk = 37`、`targetSdk = 37`、`minSdk = 30`
- 项目自带 Gradle Wrapper

```bash
git clone https://github.com/403323726/kuaisou.git
cd kuaisou

# 按本机环境设置 JAVA_HOME 与 ANDROID_HOME 后：
./gradlew :app:testDebugUnitTest :app:assembleDebug

# 需要已配置本地 keystore.properties
./gradlew :app:assembleRelease
```

Windows PowerShell 下可使用 `.\gradlew.bat ...`（同样支持 `:app:assembleDebug` 与 `:app:assembleRelease`）。也可以直接用 Android Studio 打开项目根目录。debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，release APK 位于 `app/build/outputs/apk/release/app-release.apk`。

> debug 构建自动使用调试证书，并带 `.debug` 包名与 `-debug` 版本后缀；release 构建读取本地 `keystore.properties` 使用独立 keystore 签名，keystore 与属性文件不会提交到仓库。从旧版 `com.meadow.tools` 调试签名包切换到 release 版时，需要先卸载旧版再安装（建议先导出题库备份）。APK 体积较大，主要来自内置 OCR 模型与 ONNX Runtime。

## 隐私与说明

- 核心的 OCR、题库匹配与课件检索在设备本地完成；本地题库与索引不会自动上传。
- 只有在主动配置并使用 AI 功能时，必要的题目文本、截图或课件片段才会发送到你选择的服务。
- models.dev 模型目录、AI 请求等功能需要网络连接。
- 自动点击依赖无障碍服务模拟操作，仅在你主动开启并完成授权后生效；可随时在系统设置或应用内关闭。
- 实际识别与匹配效果会受截图质量、字体、题型和本地题库覆盖范围影响。

## 第三方组件

本项目使用了 Jetpack Compose、Material 3 Expressive、Material Icons、AndroidX Foundations / Core / Activity / Lifecycle / DataStore / Graphics Shapes / Window、Kotlin、kotlinx.coroutines、kotlinx.serialization、OkHttp、Okio、ONNX Runtime、PDFBox-Android、AndroidSVG 与 Bouncy Castle 等开源组件。完整名称、许可与说明见应用内「设置 → 关于 → 开源许可」。

## 反馈与贡献

- 问题反馈与功能建议：[GitHub Issues](https://github.com/403323726/kuaisou/issues)
- 版本下载：[GitHub Releases](https://github.com/403323726/kuaisou/releases/latest)
- 欢迎提交 Pull Request；提交前请先运行单元测试，并尽量补充对应的回归测试。
