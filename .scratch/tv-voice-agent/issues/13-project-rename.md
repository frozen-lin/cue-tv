# 13: 项目改名：on-my-tv-agent 改为 oh-my-tv-agent

**What to build:** 修正项目命名笔误，把仓库目录、`rootProject.name`、Kotlin 包名和 `applicationId` 统一为 `oh-my-tv-agent` / `com.ohmytv.*`。

**Blocked by:** 无（但必须在当前并行实现智能体结束后执行，避免和其正在写的文件冲突）

**Status:** ready-for-agent

- [x] `settings.gradle.kts` 的 `rootProject.name` 改为 `oh-my-tv-agent`
- [ ] 会话退出后重命名仓库目录：`Rename-Item F:\ai-projects\on-my-tv-agent oh-my-tv-agent`
- [ ] 包名与 applicationId 从 `com.onmytv.*` 改为 `com.ohmytv.*`，并移动源码目录
- [ ] 全量 JVM 测试、两个 APK 构建、假影视仓真机仪器测试全部通过
- [ ] 卸载电视上的旧包 `com.onmytv.agent` 与 `com.onmytv.mockapp`
- [ ] `grep -ri "onmytv\|on-my-tv-agent"` 确认无残留

## Comments

- 2026-11-07：已记录为跨会话待办，并写入记忆索引；目录改名需在会话退出后执行。
