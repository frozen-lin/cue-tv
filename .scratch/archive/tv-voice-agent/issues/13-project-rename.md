# 13: 项目改名：on-my-tv-agent 改为 oh-my-tv-agent

**What to build:** 修正项目命名笔误，把仓库目录、`rootProject.name`、Kotlin 包名和 `applicationId` 统一为 `oh-my-tv-agent` / `com.ohmytv.*`。

**Blocked by:** 无（但必须在当前并行实现智能体结束后执行，避免和其正在写的文件冲突）

**执行顺序:** 本轮 01/02 的修复提交完成后立即执行，先于 03/05 等下一波工单。

**Status:** resolved

- [x] `settings.gradle.kts` 的 `rootProject.name` 改为 `oh-my-tv-agent`
- [x] 会话退出后重命名仓库目录：`Rename-Item F:\ai-projects\on-my-tv-agent oh-my-tv-agent`
- [x] 包名与 applicationId 从 `com.onmytv.*` 改为 `com.ohmytv.*`，并移动源码目录
- [x] 全量 JVM 测试、两个 APK 构建、假影视仓真机仪器测试全部通过
- [x] 卸载电视上的旧包 `com.onmytv.agent` 与 `com.onmytv.mockapp`
- [x] `grep -ri "onmytv\|on-my-tv-agent"` 确认无残留（仅本工单自身的描述除外）

## Comments

- 2026-11-07：已记录为跨会话待办，并写入记忆索引；目录改名需在会话退出后执行。
- 2026-11-07：包名与源码目录已改为 `com.ohmytv.*`，两个 `applicationId` 同步更新；server 43 个测试、testkit 6 个测试、mockapp 真机仪器测试 8/8 全部通过；改名后的 `com.ohmytv.agent` 在真机完成二维码配对与 WebSocket 文本回显；电视上只保留 `com.ohmytv.agent`。
- 2026-11-07：仓库目录已由 `on-my-tv-agent` 改为 `oh-my-tv-agent`，工单全部完成。旧构建缓存中的路径引用已通过 `gradlew clean` 清除。

### 2026-11-08 最终收尾

- 当前仓库路径、`rootProject.name`、Kotlin 包名与 `applicationId` 均为 `oh-my-tv-agent` / `com.ohmytv.*`；`grep -ri "onmytv\|on-my-tv-agent"` 无残留（本工单描述除外）。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过；`:app:assembleDebug` 成功。
- 状态：完成。
