# 手机 App 内置可配置语音识别（ASR）

Status: accepted

## 背景

网页录音需要 `getUserMedia` 和安全上下文，自签证书会被 Chrome 阻止；国内 Chrome 的 Web Speech API 依赖不可用的 Google 服务；Android 系统语音引擎（`RecognizerIntent` / `RecognitionService`）在国产 ROM 上无处理器或运行不稳定——实测小米 HyperOS 上 `ACTION_RECOGNIZE_SPEECH` 无 Activity 处理器，系统 ASR（讯飞/小爱引擎）弹「系统语音需要您的授权」后报「似乎出错了呢」。三条现成路径都不可靠。

## 决策

手机 App（phoneapp）内置可配置语音识别，主路径为「可配置 ASR」：

- 默认接腾讯云一句话识别（HTTP 一次性），开发者在网页端配置腾讯云 SecretId + SecretKey（BYOK，应用不内置任何 key）。
- 手机录音（AudioRecord，PCM 16kHz 16bit 单声道，30 秒上限）由原生 HTTP POST 上传到 TV 端 `/api/asr`，TV 端复用现有 LLM 客户端 / Keystore 加密 / 配置路由体系转发腾讯云，同步返回文字注入网页输入框。
- 未配置 ASR key 时，手机语音按钮提示引导用户改用输入法语音键（不自动弹软键盘）。

## 理由

- 国产机上系统语音引擎不可靠，头部 App（微信、高德）均自带 ASR 引擎而非依赖系统。
- 本项目是轻量 TV 遥控 App，不自研 ASR；接国内云服务做 BYOK，腾讯云每月 5000 次免费额度覆盖「自己 + 家人」场景，国内可达、成本可控。
- TV 端中转符合 ADR-0002（云调用在 TV 端），手机保持 WebView 壳，复用现有基建。

## 代价与边界

- 引入 ASR key 配置与 `/api/asr` 服务端接口，这是「手机 App 不新增服务端接口」约束的唯一例外。
- 识别质量依赖腾讯云，仅普通话。
- 录音内容经 TV 端转发至腾讯云，属隐私敏感路径，需在文档与实现中明示。
- 输入法语音键仍是未配置 / 识别失败时的兜底路径。
