# 07: 网页配置 ASR key

**What to build:** 开发者在网页配置页填写腾讯云 SecretId 与 SecretKey，保存后显示「已配置」，刷新后状态保留；接口只返回脱敏摘要，不暴露明文密钥。

**Blocked by:** None（可立即开始）

**Status:** resolved

- [x] 网页配置页新增「语音识别」区块，可填写腾讯云 SecretId 与 SecretKey 并保存
- [x] 保存后 key 经 Android Keystore 加密存储，独立单份 AsrConfig（provider 默认 tencent、留扩展），不复用 LLM 多档案机制
- [x] GET /api/asr 返回脱敏配置状态（provider、hasSecretId、hasSecretKey），不含明文
- [x] PUT /api/asr 写入配置，复用现有会话 Cookie 鉴权与 IP 限流
- [x] 刷新页面后配置状态保留
- [x] 测试：core 单测覆盖 AsrConfig 模型 / 加密 / 脱敏；server testApplication 覆盖 GET/PUT 鉴权与脱敏；web Vitest 覆盖配置区块

## Comments

- 2026-11-14：实现完成。core 新增 AsrConfig/AsrSettingsRepository（Keystore 独立别名加密、脱敏与 toString 防泄露）；server 新增 GET/PUT /api/asr（复用 authorizeProtectedRequest/IpRateLimiter，请求体 16KiB 上限）；app SharedPreferencesAsrStore + TvAgentRuntime 装配；web 新增「语音识别」区块、api/asr.ts、store 与单测，E2E fake-server 同步。提交 2e6ab6f、a230571、285e1d6、ef858a2；合并 a2ed1f4。验证：core/server/app JVM 测试与 web Vitest 全绿。
