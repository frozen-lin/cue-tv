# 03: 通用层工具语义脱钩

**Type:** grilling
**Status:** resolved

## Question

通用层的缓存与工具目录仍依赖插件专属工具名：

- 快路径缓存 `TaskCacheRecorder`（`core/cache/TaskCacheRecorder.kt:26-29`）硬编码 `PLAY_TOOLS={"play","switch_source"}`、`NODE_TOOLS={"tap","set_text"}`；`AgentLoopCache`（`:110`）按 `toolName=="play"||"switch_source"` 补默认剧集占位。
- `AgentExecutor`（`core/agent/AgentExecutor.kt:53`）默认参数仍引用静态 `AgentToolSchema.tools`（`AgentToolSchema.kt:15` 只含 `commonSpecs`），调用方漏传 tools 会静默丢失插件工具（无编译错误）。
- `AgentToolSchema`（静态 common）与 `AgentToolCatalog.specsFor`（含插件）双定义点并存，`AgentExecutor` 与 `AgentTools` 各取一份。

需拍板的决策点：

1. 通用层如何摆脱硬编码插件工具名——是让插件声明「起播/换源」这类领域能力、通用层按能力而非工具名识别，还是其他方案？
2. 工具目录的单一来源如何收敛：是否删除 `AgentToolSchema` 静态全局，统一走 `AgentToolCatalog.specsFor(context)`？
3. `AgentExecutor` 的 tools 默认参数如何处理（强制传参，还是改由目录注入）？

## 背景

违反 ADR-0009「新增应用只加插件、不改通用层」：新插件的起播/换源工具拿不到剧集占位与换源模板。属于未完成的 ADR-0009 迁移残留。

## Answer

### 决策（2026-11-13）

1. **`AgentToolDefinition` 增加能力标签**：新增 `AgentToolCapability`（先含 `PlaybackStart`、`PlaybackSwitchSource`、`Generic`），`AgentToolDefinition` 增 `capability` 字段；`TvBoxPlugin` 的 `PlayTool`/`SwitchSourceTool` 标注对应能力。`TaskCacheRecorder` 与 `AgentLoopCache` 不再硬编码 `PLAY_TOOLS`，改为按能力标签集合识别。
2. **删除 `AgentToolSchema`**：调用方直接用 `AgentToolCatalog.commonSpecs`（通用）或 `specsFor(context)`（含插件）；测试同步替换。
3. **`AgentExecutor.decide` 去掉 `tools` 默认参数**：强制调用方传入，消除漏传静默丢失插件工具的风险。

### 影响

- 破坏性：中。触及 `AgentTool.kt`、`AgentToolCatalog.kt`、`TaskCacheRecorder.kt`、`AgentLoopCache.kt`、`TvBoxPlugin.kt`、`AgentExecutor.kt`、相关测试。
- 与工单 04 协同：`AgentToolCapability` 可与危险分类的能力声明复用同一标签枚举。
- 缓存结构不变（仍是工具名+参数），只是「哪些工具需要补占位/补 keyword」由声明驱动。
