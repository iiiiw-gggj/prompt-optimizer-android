# 提示词优化器 2.3.2

一款原生 Android 提示词优化 App。保留离线模板，在线支持多份独立模型配置。连接协议支持 OpenAI Chat Completions、OpenAI Responses、Anthropic Messages 与 Google Gemini GenerateContent；可从服务商模型目录选择模型。

## 功能

- 六类场景：通用写作、编程开发、学习辅导、营销文案、数据分析、AI 绘图。
- 三种优化方向：清晰具体、结构严谨、分析决策。
- 在线 AI 与离线模板切换；在线失败可重新发送、调整配置或切换离线。
- 服务商预设：OpenAI、DeepSeek、OpenRouter、Ollama、Anthropic、Google Gemini 及自定义服务。
- 填入 Base URL 与 API Key 后，点击「获取模型」读取对应协议的模型目录：OpenAI 兼容服务使用 Bearer，Anthropic 使用 `x-api-key`，Gemini 使用 `x-goog-api-key`。目录支持搜索选择，也可手动填写 model ID。
- API 协议：OpenAI Chat Completions（`POST /chat/completions`）、OpenAI Responses（`POST /responses`）、Anthropic Messages（`POST /v1/messages`）与 Google Gemini GenerateContent（`streamGenerateContent?alt=sse`）；生成优先使用 SSE，也兼容服务返回 JSON。
- 模型配置库：可创建、搜索、切换、编辑、删除多份配置；每份配置分别保存服务商、协议、地址、模型、密钥和生成参数。
- 最大输入上下文按本地文本长度估算并在发包前拦截超限请求；最大输出 tokens 与思考强度按所选协议映射到对应请求参数。
- API Key 使用 Android Keystore 的不可导出 AES-GCM 密钥按配置 ID 加密；升级时自动迁移旧版单配置与密钥。
- 支持无密钥本地模型。HTTP 连接需在 App 中明确确认，建议远程服务使用 HTTPS。
- 四种示例、一键复制、最近 20 条本地历史，可逐条删除、清空及恢复原始输入。
- 原生 Java UI：卡片式 AI 配置、协议切换、连接/获取状态、进场和选择反馈动效。
- 运行时只使用 Android 系统库；无第三方 AI 或加密运行库。

## 配置 AI

1. 在首页点击「模型」，进入 AI Studio 设置页。
2. 选择服务商，或选「自定义兼容 API」。
3. 选择接口协议：Chat Completions、Responses、Anthropic Messages 或 Gemini GenerateContent。目标服务需实现相应协议。
4. 填 API Base URL。支持服务根地址、版本前缀（如 `/v1`、`/v1beta`），也能从常见完整接口地址推导接口路径。
5. 填 API Key 并点击「获取模型」；模型目录会按所选协议添加相应认证头。可以搜索选择返回的模型，也可以手动输入 model ID。
6. 配置最大输入上下文 tokens、最大输出 tokens、思考强度与 Temperature。输入上下文是本机估算预算，超限时请求会在发出前停止；API 协议没有共通的输入长度参数。
7. 点击「连接测试」，通过后选择「保存并启用 AI」。保存后留在设置页，顶部会显示已保存配置和数量；可点选配置，或通过「浏览」按名称、服务商、模型子串搜索，继续创建、编辑和删除。
8. 在首页点击在线/离线状态标签，可在离线模式和已保存模型之间直接切换。

API Key 会按配置 ID 加密保存在设备上，设置页只显示已保存状态。每份配置各自持有密钥；更换某个配置的 Base URL 后，旧密钥不会自动发到新服务地址。没有模型目录的服务可以手动填写模型 ID。

| 服务 | 默认 Base URL | 默认模型 | 常见协议 |
|---|---|---|---|
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` | Chat Completions / Responses |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` | Chat Completions |
| OpenRouter | `https://openrouter.ai/api/v1` | `openai/gpt-4o-mini` | Chat Completions |
| Ollama（Android 模拟器） | `http://10.0.2.2:11434/v1` | `qwen2.5:3b` | Chat Completions |
| Anthropic | `https://api.anthropic.com` | `claude-sonnet-4-5` | Anthropic Messages |
| Google Gemini | `https://generativelanguage.googleapis.com/v1beta` | `gemini-2.5-flash` | Gemini GenerateContent |
| 自定义服务 | 服务商提供的地址 | 获取或手动填写 | 以服务商支持为准 |

Responses 模型与不同服务商的兼容情况以服务商文档为准。某些模型不接受 Temperature 参数；思考强度也受各家模型与 API 版本支持范围影响，遇到参数错误时可调整模型或切换为「自动」。

## 模型参数

每份配置分别保留最大输入上下文（1024–2000000 tokens）、最大输出（32–1048576 tokens）、思考强度与 Temperature。模型服务自身的限制仍以服务商为准。输入上限是对系统提示和用户文本的本机近似估算，不是服务端 tokenizer 的精确计数，也不改变首页现有的 6000 字符输入限制。

| 协议 | 明确选择低/中/高时发送的参数 |
|---|---|
| Chat Completions | `reasoning_effort`，输出上限使用 `max_completion_tokens` |
| Responses | `reasoning.effort`，输出上限使用 `max_output_tokens` |
| Anthropic Messages | Sonnet/Opus 4.6 及后续标准版本名使用 `thinking.type=adaptive` 与 `output_config.effort`；旧版使用 `thinking.type=enabled` 与 `budget_tokens` |
| Gemini GenerateContent | 2.5 文本模型使用 `thinkingBudget`；3/3.1 已适配文本模型使用 `thinkingLevel`，3 Pro 的中档映射为 `HIGH` |

「自动」省略明确推理参数，沿用模型默认行为。手动思考预算低/中/高分别为 1024/4096/8192，最大输出须高于预算。OpenAI 与 Anthropic 在明确开启思考时省略 Temperature，避免模型拒收不兼容参数；未知 Gemini 型号请使用「自动」。

## 本地 API 联调

项目提供 Python 标准库 Mock 服务，支持认证模型目录以及四种 API 协议，可在没有外部模型账号时完整演练设置和生成。

1. 在模拟器运行的电脑执行 `python tests/mock_openai.py`（端口 `18765`）。
2. 在 App 选择「自定义兼容 API」，填写临时测试 Key 并勾选 HTTP 本机/局域网连接确认。
3. Chat、Responses 和 Anthropic 可使用 Base URL `http://10.0.2.2:18765/v1`；Gemini 使用 `http://10.0.2.2:18765/v1beta`。
4. 点击「获取模型」。Chat 提供 `mock-native-2.0`、`mock-native-responses`；Anthropic 提供 `mock-claude`；Gemini 提供 `models/mock-gemini`。选择对应协议和模型后点击「连接测试」并保存。
5. 输入示例任务并生成，确认本地 AI 结果。四种协议均通过本地 SSE 返回分块文本；完成后在运行 Python 的窗口按 `Ctrl+C` 停止 Mock。

Android 模拟器通过 `10.0.2.2` 连接宿主电脑；实体手机需将地址换成电脑的局域网地址。Mock 不连接外部 AI，也不记录密钥或请求内容。

## 构建、测试和安装

需要 JDK 17、Android SDK Platform 34 和 Android Build Tools。项目包含 Gradle 8.5 Wrapper；首次构建会获取固定版本的 Gradle 与 Android Gradle Plugin。

```bash
git clone https://github.com/iiiiw-gggj/prompt-optimizer-android.git
cd prompt-optimizer-android
```

可用 Android Studio 打开项目并配置 Android SDK。命令行构建时，请设置 `JAVA_HOME`、`ANDROID_HOME`，或在本地 `local.properties` 中配置 `sdk.dir`。

Windows PowerShell：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
.\gradlew.bat installDebug
```

macOS / Linux：

```bash
chmod +x gradlew
./gradlew testDebugUnitTest assembleDebug
./gradlew installDebug
```

安装前请连接 Android 设备或启动模拟器。生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

模拟器设备验证使用独立命名的测试偏好数据和虚构 API Key，执行配置升级迁移、密钥隔离、四协议目录/SSE、连接测试按钮、搜索和首页模型切换。先启动上述 Mock，再执行：

```powershell
.\gradlew.bat assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb reverse tcp:18765 tcp:18765
adb shell am instrument -w -r com.sent.promptoptimizer.test/com.sent.promptoptimizer.FeatureSmokeInstrumentation
```

设备验证成功输出包含 `passed=65`、`PASS: 65 device checks` 和 `INSTRUMENTATION_CODE: -1`。Mock 测试覆盖协议实现；真实商业模型账户和服务商额度未参与验证。

本仓库发布源码和构建说明；API Key 在 App 中填写。设备密钥、`local.properties`、构建缓存、APK 与本地联调材料由 `.gitignore` 排除。

## 2.3.2 更新

- 根据使用反馈，将优化方向聚焦为三种：清晰具体（目标与交付物）、结构严谨（步骤与验收）、分析决策（比较与判断）。
- 「分析决策」只在任务确实需要评估、选择、比较或判断时启用，不再让“深度思考”泛化到所有请求。
- 首页使用三张并列卡片，每项有简明适用说明；在线与离线两条生成路径共享相同方向规则。
- 首页输入区支持一键清空，键盘完成键可直接开始优化；在线生成可通过主按钮随时取消。
- 连接测试和模型目录读取都提供可见的取消动作，取消后会立即恢复设置页控件；页面入场动画缩短，减少打开时的等待感。
- 兼容旧版历史标签：步骤、教学、执行类映射到结构严谨；决策、审查、深度思考映射到分析决策；创意/专业类保持清晰具体。
- 本地验证：64 项单元测试通过；Android 14 Pixel 8 完成 65 项设备检查；Debug 构建及 Lint 通过。

## 2.3.0 更新

- 2.3.0 曾试行八种细分方向和两列卡片，现根据使用反馈收敛为三个核心方向。

## 2.2.1 更新

- 修复横竖屏和 Activity 重建后的输入草稿、场景、风格、光标及结果恢复。
- 为横屏输入框设置明确可编辑高度；输入计数、过滤和业务校验统一按 Unicode 码点计算。
- Release 构建关闭明文 HTTP 且不可调试；明文 HTTP 限制为本机和私有网段并要求逐配置确认。
- 历史记录界面说明应用私有存储与未加密属性。

## 许可证

本项目使用 [MIT License](LICENSE)。Gradle Wrapper 等第三方组件遵循其自身许可证，保留其现有声明。

## 版本和环境

- Windows 11、OpenJDK 17、Gradle 8.5 Wrapper、Android Gradle Plugin 8.3.2。
- compile/target SDK 34；最低 Android 8.0（API 26）。
- 应用 ID：`com.sent.promptoptimizer`；版本：`2.3.2`。
- 只申请 `INTERNET` 与 `ACCESS_NETWORK_STATE`；不读取设备存储或联系人。
