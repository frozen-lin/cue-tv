# 03 预研：通用层工具语义脱钩

> 只调研、不解决。对应工单 `.scratch/system-design-refactor/issues/03-tool-semantics-decoupling.md`。
> 所有行号基于本次提交（HEAD = 57a1874）。

## 事实核实

### 3.1 缓存录制/回放对工具名的硬编码

`TaskCacheRecorder`（`core/src/main/kotlin/com/ohmytv/core/cache/TaskCacheRecorder.kt`）：

- `:26` `IGNORED_TOOLS = setOf("observe", "screenshot", "media_state")` — 通用工具，可保留。
- `:27` `TERMINAL_TOOLS = setOf("finish", "fail", "ask_user")` — 通用工具，可保留。
- `:28` `NODE_TOOLS = setOf("tap", "set_text")` — 通用工具，可保留。
- `:29` `PLAY_TOOLS = setOf("play", "switch_source")` — **插件专属**，tvbox 贡献（`core/src/main/kotlin/com/ohmytv/core/apps/tvbox/tools/PlayTool.kt:24`、`SwitchSourceTool.kt:23`）。

PLAY_TOOLS 在 `buildArguments` 中被用到三处：
- `:186` 过滤 `cardNodeId`（旧观测树路径回放会失效，要重新搜索）。
- `:218-222` 强制补 `episode = "{{episode}}"` 占位。
- `:223-229` 当原步骤只有 `cardNodeId` 时，补 `keyword = "{{title}}"`。

`AgentLoopCache.saveSuccessfulTrajectory`（`core/src/main/kotlin/com/ohmytv/core/agent/AgentLoopCache.kt:109-110`）：

```
val needsDefaultEpisode = taskIntent.variables["episode"] == null &&
    trajectory.any { it.toolName == "play" || it.toolName == "switch_source" }
```

第二处硬编码：`toolName == "play" || "switch_source"`。

### 3.2 工具目录双定义点

- `AgentToolCatalog.commonSpecs`（`core/src/main/kotlin/com/ohmytv/core/agent/tools/AgentToolCatalog.kt:47`）：通用规格列表。
- `AgentToolCatalog.specsFor(context)`（`AgentToolCatalog.kt:55-56`）：通用 + 激活插件。
- `AgentToolSchema.tools`（`core/src/main/kotlin/com/ohmytv/core/agent/AgentToolSchema.kt:15`）：`= AgentToolCatalog.commonSpecs`，只是引用转发。
- `AgentToolSchema.names`（`AgentToolSchema.kt:17`）：从 `tools` 派生。

生产消费点：
- `AgentTools.specs`（`core/src/main/kotlin/com/ohmytv/core/agent/AgentTools.kt:52-53`）：`= AgentToolCatalog.specsFor(context)`，包含插件。
- `AgentExecutor.decide(tools = ...)` 默认参数（`core/src/main/kotlin/com/ohmytv/core/agent/AgentExecutor.kt:53`）：`= AgentToolSchema.tools`，**只含通用规格**。

调用链：`AgentLoop` 在第 156 行 new AgentExecutor，第 367 行 `executor.decide(task, state, observation, mediaState, tools.specs)` — **生产路径传入了 `tools.specs`（含插件）**。所以 AgentLoop 路径当前不会漏插件工具。

但 `AgentExecutor` 的默认参数仍然是 `AgentToolSchema.tools`：任何新增/未来调用方漏传 tools，会静默退化为「只有通用工具」。这是工单指出的真实风险点，但目前生产链路未触发。

### 3.3 AgentToolSchema 的全部消费点

`Grep` 结果（生产 + 测试）：

生产：
- `core/src/main/kotlin/com/ohmytv/core/agent/AgentExecutor.kt:53` — 默认参数。

测试：
- `core/src/test/kotlin/com/ohmytv/core/agent/AgentPromptsTest.kt:34,52,71,84,243,264` — 提示词测试需要通用工具列表。
- `core/src/test/kotlin/com/ohmytv/core/agent/AgentToolSchemaTest.kt:15,31` — 校验 names/tools。
- `core/src/test/kotlin/com/ohmytv/core/agent/tools/AgentToolCatalogTest.kt:22,25` — 校验 `AgentToolCatalog.commonSpecs == AgentToolSchema.tools`。

`AgentToolSchema` 没有独立逻辑，只是一个静态访问入口。

### 3.4 插件工具定义现状

`AgentToolDefinition`（`core/src/main/kotlin/com/ohmytv/core/agent/tools/AgentTool.kt:24-27`）只有 `spec: LlmTool` 和 `factory: (AgentToolContext) -> AgentTool`，**没有任何能力/语义声明字段**。

`TvAppPlugin.toolDefinitions()`（`core/src/main/kotlin/com/ohmytv/core/apps/TvAppPlugin.kt:27`）只返回定义列表，插件没有机会告诉通用层「我这个工具是起播/换源/选集」。

### 3.5 ADR-0009 中的相关约束

- 决策 3：「`AgentToolSchema` 不再静态全局，`AgentExecutor` 每次任务接收实际工具集。」（`docs/adr/0009-app-plugins.md:26`）
- 后果：「插件标识需纳入缓存环境键，避免跨应用误命中（后续工单）」 — 即工单 10。

ADR 已经决定方向，本工单是把决策落地。

---

## 决策点 1：通用层如何摆脱硬编码插件工具名

### 选项 A：AgentToolDefinition 增加语义标签，插件声明，通用层按标签识别

**改法**：
- `AgentToolDefinition` 增加字段：`val capability: AgentToolCapability = AgentToolCapability.Generic`（枚举：`Generic`、`PlaybackStart`、`PlaybackSwitchSource` 等；或字符串集合）。
- tvbox 插件的 `PlayTool`/`SwitchSourceTool` 在 `TvBoxPlugin.toolDefinitions()` 中标注对应能力。
- `TaskCacheRecorder` 不再硬编码 `PLAY_TOOLS`，改为接收一个 `Set<String>`（当前轨迹里被标记为 PlaybackStart/SwitchSource 的工具名集合），由 `AgentLoop` 通过 `AgentTools`/catalog 计算后传入。
- `AgentLoopCache:110` 同样改为按能力集合判断。

**影响**：
- 触及 `AgentTool.kt`、`AgentToolCatalog.kt`、`TaskCacheRecorder.kt`、`AgentLoopCache.kt`、`AgentLoop.kt`、`AgentTools.kt`、`TvBoxPlugin.kt`。
- 缓存结构本身不变（仍是工具名+参数），只是「哪些工具需要补占位/补 keyword」由声明驱动。
- 新增第二个插件只要给工具打能力标签即可，不改通用层。
- 风险：能力枚举本身是通用层新增概念，未来能力多了会膨胀；需要节制。

**破坏性**：中（公共类型 AgentToolDefinition 增字段、TaskCacheRecorder 函数签名变化，但行为对现有 tvbox 不变）。

### 选项 B：通用层只识别「参数模式」，不识别工具名

**改法**：不写 PLAY_TOOLS，而是按参数名启发：凡是有 `episode` 参数的工具都补 `{{episode}}`；凡是有 `cardNodeId` 参数的工具都过滤该字段。

**影响**：
- 改动最小，只需把 `TaskCacheRecorder.kt:186,218-229` 的 `call.name in PLAY_TOOLS` 换成 `call.arguments.containsKey("episode")` 等参数探测。
- 但语义脆弱：未来某个无关工具恰好有 `episode` 参数会被误套模板。
- `AgentLoopCache:110` 仍需要识别「这次任务是否含起播」来决定是否补默认 episode 变量；参数探测不足以判断（必须看工具语义）。

**破坏性**：低（改动小），但长期不稳定。

### 选项 C：把缓存模板化逻辑整体下沉到插件

**改法**：
- `TaskCacheRecorder.buildStep` 增加钩子：调用工具的 `cacheTemplate(call, variables): JsonObject?`，由 `AgentTool` 接口提供默认实现（返回 null 表示走通用路径）。
- `AgentLoopCache` 的 needsDefaultEpisode 改为调用插件钩子 `TaskCachePolicy.shouldSupplyDefaultEpisode(terminal, trajectory)`。
- 通用层完全不识别播放语义。

**影响**：
- `AgentTool` 接口扩张；新增 `TaskCachePolicy` 接口；tvbox 提供实现。
- 缓存语义彻底归插件，符合 ADR-0009「知识归插件」精神的最彻底版本。
- 改动面最大：AgentTool、AgentToolCatalog、TaskCacheRecorder、AgentLoopCache、AgentLoop 都要改。

**破坏性**：高。

### 推荐：选项 A

理由：
- 选项 B 太脆弱，选项 C 步子过大；A 是「最小能通」的语义脱钩。
- 与 ADR-0009 决策 1「`toolDefinitions()` 贡献专属工具」自然衔接：能力声明只是定义里多一个字段。
- `AgentToolCapability` 可以先只声明 `PlaybackStart` / `PlaybackSwitchSource` 两个值；其他工具用 `Generic`。未来如果工单 04（危险分类插件化）也引入能力声明，可复用同一枚举/标签位。
- 比选项 C 少一层接口跳板，对测试夹具（`AgentLoopTest`、`AgentLoopCacheTest`）的改动可控。

---

## 决策点 2：工具目录单一来源如何收敛

### 选项 A：保留 AgentToolSchema 作为 commonSpecs 的别名

**改法**：不改。
**影响**：`AgentToolSchema.tools == AgentToolCatalog.commonSpecs` 的转发，本身没有逻辑；但名字误导（看起来是「全部工具」），新调用方容易误用。
**破坏性**：低。

### 选项 B：删除 AgentToolSchema，调用方直接用 AgentToolCatalog.commonSpecs

**改法**：
- 删除 `core/src/main/kotlin/com/ohmytv/core/agent/AgentToolSchema.kt`。
- `AgentExecutor.kt:53` 默认参数改为 `AgentToolCatalog.commonSpecs`（或按决策点 3 一并处理）。
- 测试里 `AgentToolSchema.tools` 全部替换为 `AgentToolCatalog.commonSpecs`；`AgentToolSchema.names` 替换为 `commonSpecs.map { it.name }.toSet()` 或新增 `commonNames`。
- 删除 `AgentToolSchemaTest.kt`，`AgentToolCatalogTest.kt:21-27` 的「目录与 Schema 一致」用例同步删除。

**影响**：
- 触及 1 个生产文件 + 3 个测试文件；改动直接、可一次性完成。
- 概念上消除双定义点，符合 ADR-0009 决策 3。

**破坏性**：低（只删转发壳，不动实际逻辑）。

### 选项 C：AgentToolSchema 改造为按 context 求值的函数入口

**改法**：把 object 改成 `fun toolsFor(context): List<LlmTool>`，等价于 `AgentToolCatalog.specsFor`。
**影响**：仍是双入口；不解决问题。
**破坏性**：低。

### 推荐：选项 B

理由：
- ADR-0009 决策 3 已经明确「AgentToolSchema 不再静态全局」。
- `AgentToolSchema` 当前只是一个转发，没有独立价值；直接删除比保留别名更干净。
- 测试改动是机械替换，风险低。

---

## 决策点 3：AgentExecutor 的 tools 默认参数如何处理

### 选项 A：保留默认参数 = AgentToolCatalog.commonSpecs

**改法**：决策点 2 选 B 后顺手把默认参数改为 commonSpecs。
**影响**：默认参数仍在，未来调用方漏传仍只拿到通用工具；插件工具静默丢失的风险还在。
**破坏性**：低，但没解决根本问题。

### 选项 B：去掉默认参数，强制调用方传入

**改法**：
- `AgentExecutor.decide` 签名改为 `tools: List<LlmTool>`（无默认值）。
- `AgentLoop.kt:367` 已经显式传 `tools.specs`，无需改。
- 测试 `AgentExecutorTest.kt` 中所有 `AgentExecutor(llm, agentConfig())` 后的 `decide(...)` 调用需补 tools 参数；具体需查看每个用例（至少 9 处 `AgentExecutor(` 调用，每个用例的 decide 都要补）。

**影响**：
- 编译期强制：任何调用方漏传 tools 会报错，不再有静默丢失。
- 触及 `AgentExecutor.kt:53`、`AgentExecutorTest.kt` 多处。
- 语义清晰：Executor 不知道自己有哪些工具，必须由外部给。

**破坏性**：中（公共方法签名变化，测试需批量改）。

### 选项 C：AgentExecutor 构造时注入 tools 提供者，decide 不再接收 tools

**改法**：
- `AgentExecutor` 构造参数增加 `toolsProvider: () -> List<LlmTool>` 或 `tools: List<LlmTool>`。
- `decide` 不再接 tools 参数。
- `AgentLoop` 在 new AgentExecutor 时把 `tools.specs` 传入。

**影响**：
- 把「每次 decide 传 tools」改为「构造时传一次」，更内聚。
- `AgentLoop` 当前是「先 new AgentExecutor 再 new AgentTools」（`AgentLoop.kt:156-176`），需要交换顺序或让 AgentExecutor 接受 lambda 延迟求值。
- 改动面比 B 略大（要调整 AgentLoop 装配顺序）。

**破坏性**：中。

### 推荐：选项 B

理由：
- 最小改动解决「漏传无编译错误」这个具体痛点。
- 选项 C 更优雅，但会牵动 AgentLoop 的装配顺序，对本工单的核心目标（脱钩）收益不大；可以留到工单 06「AgentLoop 拆分」时一并考虑。
- 选项 A 没解决问题，排除。

---

## 与相邻工单的边界

- 工单 04「危险分类插件化」如果引入工具能力声明，本工单选项 A 的 `AgentToolCapability` 可与它共用同一份标签枚举；建议本工单先落地最小集，后续合并。
- 工单 06「AgentLoop 拆分」会重排 AgentExecutor 的装配点；本工单选 B 避免与之重叠。
- 工单 10「缓存环境纳入插件 ID」处理缓存键，本工单处理缓存值（步骤模板化），两者正交。
