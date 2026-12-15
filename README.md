# 提示词优化器 2.1.1

一款原生 Android 提示词优化 App。保留离线模板，在线支持自定义 API 地址、密钥和模型。连接协议可在 OpenAI Chat Completions 与 OpenAI Responses 之间选择；模型目录可直接从兼容服务获取。

## 功能

- 六类场景：通用写作、编程开发、学习辅导、营销文案、数据分析、AI 绘图。
- 三种提示词方向：清晰具体、结构严谨、深度思考。
- 在线 AI 与离线模板切换；在线失败可重新发送、调整配置或切换离线。
- 服务商预设：OpenAI、DeepSeek、OpenRouter、Ollama、本地模型及自定义服务。
- API 协议：OpenAI Chat Completions（`POST /chat/completions`）与 OpenAI Responses（`POST /responses`）；生成请求发送 `stream: true`，解析 SSE 流与完成事件，也兼容返回 JSON 的网关。
- 填入 Base URL 与 API Key 后，点击「获取模型」读取兼容服务的 `GET /models` 目录；可搜索、选择，也可手动填写模型 ID。
- 自定义 API Base URL、模型、API Key、Temperature 与最大输出 tokens。
- API Key 使用 Android Keystore 的不可导出 AES-GCM 密钥加密；密钥按 API 地址绑定。
- 支持无密钥本地模型。HTTP 连接需在 App 中明确确认，建议远程服务使用 HTTPS。
- 四种示例、一键复制、最近 20 条本地历史，可逐条删除、清空及恢复原始输入。
- 原生 Java UI：卡片式 AI 配置、协议切换、连接/获取状态、进场和选择反馈动效。
- 运行时只使用 Android 系统库；无第三方 AI 或加密运行库。

## 配置 AI

1. 在首页点击「模型」，进入 AI Studio 设置页。
2. 选择服务商，或选「自定义兼容 API」。
3. 选择接口协议：Chat Completions 或 Responses。目标服务需实现相应协议。
4. 填 API Base URL。支持服务根地址、版本前缀（如 `/v1`），也能从完整的 Chat Completions、Responses 或 Models 地址推导接口路径。
5. 填 API Key，点击「获取模型」：App 以 Bearer 认证调用 `{API Base URL}/models`，然后可搜索选择返回的模型。也可以手动输入服务商给出的 model ID。
6. 点击「连接测试」，通过后选择「保存并启用 AI」。
7. 在首页点击在线/离线状态标签，可随时切换模式。

API Key 会加密保存在设备上，设置页只显示隐藏状态。更换 Base URL 后，旧密钥不会自动发到新服务地址。没有授权模型目录的服务可以手动填写模型 ID。

| 服务 | 默认 Base URL | 默认模型 | 常见协议 |
|---|---|---|---|
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` | Chat Completions / Responses |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` | Chat Completions |
| OpenRouter | `https://openrouter.ai/api/v1` | `openai/gpt-4o-mini` | Chat Completions |
| Ollama（Android 模拟器） | `http://10.0.2.2:11434/v1` | `qwen2.5:3b` | Chat Completions |
| 自定义服务 | 服务商提供的地址 | 获取或手动填写 | 以服务商支持为准 |

Responses 模型与不同服务商的兼容情况以服务商文档为准。某些模型不接受 Temperature 参数；遇到参数错误时可调整模型或由服务商选择兼容端点。

## 本地 API 联调

项目提供 Python 标准库 Mock 服务，支持认证模型目录、Chat Completions 和 Responses，可在没有外部模型账号时完整演练配置 UI。

1. 在模拟器运行的电脑执行 `python tests/mock_openai.py`（端口 `18765`）。
2. 在 App 选择「自定义兼容 API」，填写 Base URL `http://10.0.2.2:18765/v1`，以及临时测试 Key。
3. 勾选 HTTP 本机/局域网连接确认，点击「获取模型」。Mock 提供 `mock-native-2.0` 与 `mock-native-responses` 两个示例模型，并在请求缺少 `stream: true` 时返回对应的 HTTP 400。
4. 选择模型与对应协议，点击「连接测试」并保存。
5. 输入示例任务并生成，确认本地 AI 结果。Chat 与 Responses 都通过 SSE 返回分块文本；完成后停止 Mock：在运行 Python 的窗口按 `Ctrl+C`。

Android 模拟器通过 `10.0.2.2` 连接宿主电脑；实体手机需将地址换成电脑的局域网地址。Mock 不连接外部 AI，也不记录请求头或密钥。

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

本仓库发布源码和构建说明；API Key 在 App 中填写。设备密钥、`local.properties`、构建缓存、APK 与本地联调材料由 `.gitignore` 排除。

## 2.1.1 更新

- Chat Completions 和 Responses 都发送 `stream: true`，支持要求流式请求的兼容 API。
- 增量解析 SSE，在协议完成事件到达后结束请求；报告断流、长度截断和 Responses incomplete 状态。
- 保留非流式 JSON 回退，支持 UTF-8/BOM、CRLF、注释心跳和多行 data。
- 39 项本地测试通过；Android 14 模拟器完成两种协议的本地 Mock 连接及实际生成验证。

## 许可证

本项目使用 [MIT License](LICENSE)。Gradle Wrapper 等第三方组件遵循其自身许可证，保留其现有声明。

## 版本和环境

- Windows 11、OpenJDK 17、Gradle 8.5 Wrapper、Android Gradle Plugin 8.3.2。
- compile/target SDK 34；最低 Android 8.0（API 26）。
- 应用 ID：`com.sent.promptoptimizer`；版本：`2.1.1`。
- 只申请 `INTERNET` 与 `ACCESS_NETWORK_STATE`；不读取设备存储或联系人。
