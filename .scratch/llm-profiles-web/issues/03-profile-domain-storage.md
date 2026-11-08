# 03: 配置档案领域模型与加密存储

**What to build:** 把 core 的单份 `LlmSettings` 改成多份配置档案：档案模型、仓库、每份 Key 独立加密、生效档案唯一、本地端点空 Key 规则，并适配 TV 运行时。

**Blocked by:** 无（可立即开始）

**Status:** ready-for-agent

- [ ] `LlmProfile`、`ProfileRepository`、`ProfileStore` 接口与实现。
- [ ] 每份 API Key 独立 AES-256-GCM 加密；对外摘要不含明文。
- [ ] 同一时间只有一份生效档案；删除生效档案自动切换到列表第一份。
- [ ] 本地端点允许空 Key；云端端点强制非空。
- [ ] 端点 scheme/host/port 变化时，不允许复用旧 Key。
- [ ] 不做旧配置迁移；首次启动清理旧的单份配置键。
- [ ] `TvAgentRuntime` 读取生效档案；没有档案时 Agent 不可用。
- [ ] core 单测覆盖仓库、加密、切换、删除、校验；覆盖率达标。

## Comments

- 暂无。
