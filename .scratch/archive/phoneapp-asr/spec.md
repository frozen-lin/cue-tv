Status: ready-for-agent

# 手机 App 可配置语音识别（ASR）规格

## Problem Statement

用户在国产 Android 手机上，无法通过手机 App 的语音按钮进行语音识别：手机 App 依赖系统语音引擎（RecognizerIntent），在国产 ROM 上无处理器或授权失败（实测小米 HyperOS 无 Activity 处理器，讯飞引擎报「系统语音需要授权…似乎出错了呢」）。结果手机 App 相对网页端没有差异化价值——它本应提供「扫码配对 + 一键语音输入」，现在语音这条路走不通。

## Solution

手机 App 内置可配置语音识别，主路径为「可配置 ASR」：默认接腾讯云一句话识别（HTTP 一次性），开发者在网页端配置腾讯云 SecretId + SecretKey（BYOK，应用不内置任何 key）。用户按住语音按钮说话（按住录音、松手结束），手机原生录音（AudioRecord，PCM 16kHz 16bit 单声道，30 秒上限）经原生 HTTP POST 上传到 TV 端 `/api/asr`，TV 端复用现有 LLM 客户端 / Keystore 加密 / 配置路由体系转发腾讯云，同步返回文字注入网页输入框，走与手动输入相同的 Agent 链路。未配置 key 时，提示引导用户改用输入法语音键（不自动弹软键盘）。

## User Stories

1. 作为家庭用户，我想按住手机 App 的语音按钮说「搜索庆余年并播放第一集」，松手后文字自动填入网页输入框，这样我可以免打字控制电视。
2. 作为家庭用户，我想语音识别出的文字跟手动输入走完全相同的任务链路，这样语音与打字行为一致、结果可预期。
3. 作为开发者，我想在网页端配置页填写腾讯云 SecretId 与 SecretKey，这样语音识别走我自己的腾讯云账号、使用每月免费额度。
4. 作为开发者，我想 ASR key 用 Android Keystore 加密存储、接口只返回脱敏摘要（不返回明文），这样密钥不泄露。
5. 作为开发者，我想 ASR 配置是独立单份配置（不与 LLM 多档案耦合）、并预留 provider 字段，这样未来接讯飞 / 百度等厂商不必重写配置层。
6. 作为家庭用户，我想在未配置 ASR key 时点击语音按钮得到明确提示（「请先在网页端配置 ASR，也可使用输入法语音键」），这样我知道该怎么做。
7. 作为家庭用户，我想说话时间太短（不足 0.3 秒，误触）时看到「太短」提示而不是进入识别，这样我知道重新说。
8. 作为家庭用户，我想录音超过 30 秒时自动结束并识别，这样我不会因为忘记松手而一直录音。
9. 作为家庭用户，我想识别失败时看到重试入口，这样我可以重新说一次。
10. 作为家庭用户，我想识别进行中误触语音按钮不会重复触发识别，这样不会浪费额度或产生错乱。
11. 作为家庭用户，我想按住说话时按钮有「录音中」的明确视觉反馈，松手后进入「识别中」，这样我知道当前状态。
12. 作为开发者，我想 `/api/asr` 仅允许私有网段 / 回环访问、复用现有会话 Cookie 鉴权与 IP 限流，这样音频上传不会暴露到公网。
13. 作为开发者，我想音频上传与识别请求被限流、超限返回结构化错误，这样避免刷接口。
14. 作为开发者，我想识别调用失败时返回不泄露腾讯云密钥 / 令牌的结构化错误，这样排障时不暴露敏感信息。
15. 作为开发者，我想 `/api/asr` 是「手机 App 不新增服务端接口」约束的唯一例外，这样架构决策有据可依。

## Implementation Decisions

- 模块划分：core（AsrClient、AsrConfig、录音状态机）、server（/api/asr 路由）、app（AsrConfig 的 Keystore 加密存储与装配）、phoneapp（AudioRecord 录音 + 原生 HTTP POST）、web（配置区块 + 前端 API）。
- AsrConfig 领域模型：provider（默认 tencent，留扩展）、secretId、secretKey；独立单份配置，不复用 LLM 多档案 / active 机制；复用现有 ProfileCipher（Keystore）加密 SecretKey。
- 腾讯云一句话识别：HTTP 一次性，音频 PCM 16kHz 16bit 单声道，时长上限 30 秒（腾讯云限 60 秒内）。
- 接口契约：POST /api/asr（multipart/form-data 音频，同步返回文字）；GET /api/asr（返回脱敏配置状态，如 hasSecretKey、provider）；PUT /api/asr（写入 SecretId / SecretKey）。
- 鉴权与安全：复用 authorizeProtectedRequest（会话 Cookie）、IpRateLimiter、Origin 端口校验；SecretKey 不进日志 / 响应 / 审计，复用 SensitiveTextRedactor 纪律。
- 手机录音发送：原生 AudioRecord 采集 PCM，松手后原生 HTTP POST /api/asr，会话 Cookie 从 CookieManager 读取附到请求头，不经 WebView。
- 录音状态机（来自交互原型，决策部分）：
  - 状态：idle | recording | recognizing | success | failed | tooShort
  - start()：非 recording / recognizing 时进入 recording（重置时长）
  - stop()：recording 且时长 < 0.3s 进入 tooShort；否则进入 recognizing
  - tick(delta)：recording 时累加时长，达 30s 自动 stop
  - recognizeDone(ok)：recognizing 进入 success / failed
- 未配置降级：ASR 未配置时，手机语音按钮提示引导用输入法语音键，不自动弹软键盘。

## Testing Decisions

- 测试只验外部行为（接口契约、状态流转、脱敏、鉴权），不验内部实现细节。
- 三层 seam：server 的 Ktor testApplication（最高，覆盖 /api/asr 全链路）；core 的纯逻辑单测（AsrClient 签名 / 请求构造、AsrConfig 模型、录音状态机）；web 的 Vitest（配置区块与前端 API）。
- phoneapp 的 AudioRecord / 原生 POST 属 Android 胶水层，不进 JVM 覆盖；可测的录音时长状态机抽到 core 用纯 JVM 测。
- 先例：server 见 ProfileRoutesTest（离线夹具 + 假依赖）；core 见 LlmConfigTesterTest / LlmProfileTest；web 见 profiles.test.ts。

## Out of Scope

- 离线 / 端侧 ASR（Vosk、Sherpa 等）。
- 需企业资质才能开通的 ASR SDK 接入。
- 流式实时转写（边说边出字）。
- v1 多厂商 key 切换（仅腾讯云，provider 字段留扩展）。
- 自托管 faster-whisper。
- 手机 App 重写界面 / 变成原生业务 App（保持 WebView 壳）。

## Further Notes

- 隐私：录音内容经 TV 端转发至腾讯云，属隐私敏感路径，需在界面与文档中明示。
- 免费额度：腾讯云一句话识别每月 5000 次（超量约 0.0024 元 / 次），落地前在控制台核对当日额度。
- 交互原型：.scratch/phoneapp-asr/proto/voice-interaction-prototype.html（throwaway）。
- 相关 ADR：ADR-0004《手机 App 内置可配置语音识别（ASR）》；AGENTS.md 约束已更新（/api/asr 为唯一例外）。
