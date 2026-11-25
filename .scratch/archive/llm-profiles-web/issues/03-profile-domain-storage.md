# 03: 配置档案领域模型与加密存储

**What to build:** 把 core 的单份 `LlmSettings` 改成多份配置档案：档案模型、仓库、每份 Key 独立加密、生效档案唯一、本地端点空 Key 规则，并适配 TV 运行时。

**Blocked by:** 无（可立即开始）

**Status:** resolved

- [x] `LlmProfile`、`ProfileRepository`、`ProfileStore` 接口与实现。
- [x] 每份 API Key 独立 AES-256-GCM 加密；对外摘要不含明文。
- [x] 同一时间只有一份生效档案；删除生效档案自动切换到列表第一份。
- [x] 本地端点允许空 Key；云端端点强制非空。
- [x] 端点 scheme/host/port 变化时，不允许复用旧 Key。
- [x] 不做旧配置迁移；首次启动清理旧的单份配置键。
- [x] `TvAgentRuntime` 读取生效档案；没有档案时 Agent 不可用。
- [x] core 单测覆盖仓库、加密、切换、删除、校验；覆盖率达标。

## Comments

- 2026-11-08：实现完成。core 新增 `LlmProfile`、`ProfileRepository`、`ProfileStore`、`DefaultProfileRepository` 和 `ProfileBackedSettingsRepository`；app 新增 `SharedPreferencesProfileStore` 与 `EncryptedProfileRepository`，每份 Key 独立 AES-256-GCM 加密。已覆盖生效唯一、删除回退、本地空 Key、端点 authority 变化不复用 Key、旧键清理、运行时读取生效档案。
- 验证：`./gradlew test` 通过；core 行覆盖率 89.5%，新增 settings 类行覆盖率均不低于 87.5%；app 新增存储类行覆盖率 95.8% / 100%。Android Keystore 实现仍由既有 Android 胶水层提供，JVM 单测用假 cipher 覆盖仓库逻辑。
- 审查修复：本地端点空 Key 现在可以真正构造 LLM 客户端（空 Key 不发送 Authorization 头）；单条密文损坏只清理该条，全部失败才重置 Keystore 密钥；损坏快照先备份原始数据；Key 复用规则统一到 `LlmApiKeyResolver`；配置接口将档案校验错误映射为 400。

### 2026-11-08 集成收尾

- 分支 `ticket/03-profile-domain-storage`（`7c8561d`）已合入集成分支，合并提交 `90489d1`。
- `./gradlew test` 与 `./gradlew :app:assembleDebug` 通过；core 行覆盖率 89.5%，新增档案与存储类均 100%。
- 未做真机验证（电视正在使用）。
