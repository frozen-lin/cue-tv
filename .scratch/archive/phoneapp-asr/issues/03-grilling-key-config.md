# 密钥与配置模型

Type: grilling
Status: resolved

Blocked by: 02

## Question

确定 ASR key 与配置在 TV 端的建模：独立 AsrProfile（复用 Keystore 加密）还是并入现有 LlmProfile；配置入口放网页端哪个页面（复用 ModelRoutes / ProfileRoutes 模式）；BYOK 未配置时如何优雅降级（回落输入法语音键）。产出：密钥与配置模型决策。

## Answer

决议（2026-11-14，grilling）：

1. 建模：独立单份 AsrConfig（provider + secretId + secretKey，provider 默认 tencent、留扩展），复用现有 Keystore 加密（ProfileCipher 体系），不做多档案 / active 列表。v1 单厂商一份配置。
2. 配置入口：网页端配置页（ConfigView）新增「语音识别」区块，后端新增 /api/asr 单份 GET/PUT，复用现有授权 / 限流 / 会话 Cookie 校验。与 LLM 配置同地。
3. 未填降级：未配置 ASR 时，手机语音按钮提示「请先在网页端配置 ASR，也可使用输入法语音键」，引导用户改用输入法语音键，但不自动弹软键盘。
