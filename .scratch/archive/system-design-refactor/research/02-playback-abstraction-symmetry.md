# 02 预研：server 播放依赖抽象对称

> 只调研、不解决。对应工单 `.scratch/system-design-refactor/issues/02-playback-abstraction-symmetry.md`。
> 所有行号基于本次提交（HEAD = 57a1874）。

## 事实核实

### 2.1 server 公开面当前形态

`TvAgentController` 同时持有两个播放相关参数：

- `val playbackOrchestrator: PlaybackOrchestrator?` — 具体类，类型为 `com.ohmytv.core.apps.tvbox.playback.PlaybackOrchestrator`（`server/src/main/kotlin/com/ohmytv/server/TvAgentController.kt:114`）。
- `playbackRunner: PlaybackRunner?` — 接口，类型为 `com.ohmytv.core.playback.PlaybackRunner`（`TvAgentController.kt:116`）。

兜底逻辑：`playbackRunner` 缺省时用 `playbackOrchestrator` 自动包装成一个 `PlaybackRunner`（`TvAgentController.kt:157-162`）。

`WebSocketConnectionHandler` 装配 `PlaybackCommandHandler` 时只消费 `controller.playbackOrchestrator`（`server/src/main/kotlin/com/ohmytv/server/ws/WebSocketConnectionHandler.kt:74-78`），并不消费 `controller.playbackRunner`。

`AgentCommandHandler` 把 `controller.playbackRunner` 喂给 `AgentLoop`（`server/src/main/kotlin/com/ohmytv/server/commands/AgentCommandHandler.kt:209`）。

### 2.2 PlaybackCommandHandler 实际用到的方法

`PlaybackCommandHandler` 构造参数类型是 `PlaybackOrchestrator?`（`server/src/main/kotlin/com/ohmytv/server/commands/PlaybackCommandHandler.kt:39`），整个文件只用到它的一个方法：

```
orchestrator.play(request, cachedSearch, isActive, onProgress)
```

调用点：`PlaybackCommandHandler.kt:125`。除此之外，Handler 其他逻辑（按键映射、媒体状态轮询、限流、DTO 映射）都走 `DeviceGateway` 与 `core/playback` 模型，完全不依赖 `PlaybackOrchestrator` 的其他内部能力。

`PlaybackOrchestrator.play` 的签名（`core/src/main/kotlin/com/ohmytv/core/apps/tvbox/playback/PlaybackOrchestrator.kt:49-55`）：

```
suspend fun play(
    request: PlaybackRequest,
    cachedSearch: SearchOutcome? = null,
    isActive: () -> Boolean = { true },
    onProgress: suspend (PlaybackProgress) -> Unit = {},
): PlaybackResult
```

### 2.3 PlaybackRunner 接口覆盖面

`PlaybackRunner` 是 fun interface，只有一个方法（`core/src/main/kotlin/com/ohmytv/core/playback/PlaybackRunner.kt:9-14`）：

```
suspend fun play(request: PlaybackRequest, isActive: () -> Boolean): PlaybackResult
```

与 `PlaybackOrchestrator.play` 相比缺口明确：

| 参数 | 用途 | PlaybackRunner 是否覆盖 |
| --- | --- | --- |
| `cachedSearch: SearchOutcome?` | 复用最近一次搜索，避免重复搜索；`PlaybackCommandHandler.play` 由 `controller.latestSearch(keyword)` / `latestSearchAny()` 提供 | 否 |
| `onProgress: suspend (PlaybackProgress) -> Unit` | 中途推送 `PlaybackStep.SEARCHING / SELECTING_CARD / OPENING_DETAIL / SELECTING_EPISODE / STARTING / VERIFYING / PLAYING / FULLSCREEN / SWITCHING_SOURCE / DONE` 进度事件到 WebSocket | 否 |

也就是说：**PlaybackRunner 接口本身不足以覆盖命令层需求**。它的当前定位只是 Agent 慢路径用的窄接口（注释也写明「Agent 调用确定性起播编排的窄接口」，`PlaybackRunner.kt:3-7`）。

### 2.4 TvAgentRuntime 装配点

`TvAgentRuntime` 在装配时先构造具体 `PlaybackOrchestrator`，再以具体类型传入 controller（`app/src/main/kotlin/com/ohmytv/agent/TvAgentRuntime.kt:217-222` 和 `:248-268`）：

```
val playbackOrchestrator = PlaybackOrchestrator(...)
controllerRef = TvAgentController(
    ...,
    playbackOrchestrator = playbackOrchestrator,
    ...
)
```

runtime 不把 orchestrator 保存为字段，controller 是唯一持有者；这与工单目标「只在 runtime 装配、以接口注入」兼容。

### 2.5 对比：SearchGateway 的对称面

`SearchGateway` 是接口（`core/src/main/kotlin/com/ohmytv/core/search/SearchGateway.kt:59-61`），controller 与 `SearchCommandHandler` 都只依赖接口。影视仓的 `RemoteThenUiSearchGateway` 在 `core/apps/tvbox/search/` 下实现该接口。播放侧目前没有与之对称的「宽接口」。

---

## 决策点 1：server 公开面是否改为依赖 PlaybackRunner

### 选项 A：保留双参数，把 PlaybackRunner 扩成含进度/缓存的宽接口

**改法**：
- `PlaybackRunner` 扩成 interface（保留 fun interface 会破坏 fun interface 语义），方法签名升级为 `play(request, cachedSearch, isActive, onProgress)`。
- `TvAgentController` 移除 `playbackOrchestrator` 参数，只留 `playbackRunner`；兜底包装代码删除。
- `PlaybackCommandHandler` 的 `orchestrator: PlaybackOrchestrator?` 改为 `runner: PlaybackRunner?`。
- `TvAgentRuntime` 把 orchestrator 包成 PlaybackRunner 后注入。

**影响**：
- 触及 `TvAgentController.kt:114,116,157-162`、`PlaybackCommandHandler.kt:39,125`、`WebSocketConnectionHandler.kt:74-78`、`TvAgentRuntime.kt:217-222,254`。
- 触 server 测试：`PlaybackCommandTest.kt:165,501`、`SourceFallbackCommandTest.kt:87,180`、`OfflineE2ETest.kt:40` 全部按新签名重写。
- core 测试：所有 `AgentTools`/`AgentLoop` 测试若用 lambda 构造 `PlaybackRunner`（fun interface），需改成 object 实现或保留 SAM 桥接。
- ADR-0009 决策 3「AgentToolSchema 不再静态全局」方向一致；本改动落实「播放归插件」。

**破坏性**：高（公共接口签名、构造参数、fun interface 语义都变）。

### 选项 B：新增宽接口 PlaybackOrchestratorPort，PlaybackRunner 保持窄接口

**改法**：
- 在 `core/playback` 新增 `interface PlaybackOrchestratorPort { suspend fun play(request, cachedSearch, isActive, onProgress): PlaybackResult }`。
- `PlaybackOrchestrator` 实现该接口；`PlaybackRunner` 仍是 Agent 用的窄接口。
- `TvAgentController` 持有 `PlaybackOrchestratorPort` 替代具体类；`PlaybackCommandHandler` 改用 `PlaybackOrchestratorPort`。
- `controller.playbackRunner` 兜底从 `PlaybackOrchestratorPort` 包装。

**影响**：
- 新增一个接口文件；改动面与选项 A 类似但不破坏 PlaybackRunner 的 SAM 性质（AgentLoop 测试中的 `PlaybackRunner { ... }` lambda 用法保留）。
- 概念上区分「Agent 用窄接口」与「命令层用宽接口」，语义清晰。
- 缺点：core/playback 下多一个接口，短期内接口数量变多。

**破坏性**：中（不破坏 PlaybackRunner 现有签名与 fun interface，但 server 公开面类型变化）。

### 选项 C：把 PlaybackCommandHandler 需要的两个参数注入 PlaybackRunner 调用点而非接口

**改法**：`PlaybackCommandHandler` 仍持有 `PlaybackOrchestrator?`，但通过函数类型 `suspend (PlaybackRequest, SearchOutcome?, () -> Boolean, suspend (PlaybackProgress) -> Unit) -> PlaybackResult` 接受，runtime 注入时把 orchestrator.play 直接绑定为函数引用。

**影响**：
- 不需要新接口。
- 函数类型做依赖注入可读性差、无法在 IDE 中按接口跳转，背离 Kotlin 工程习惯。
- 失去接口语义，未来加方法不方便。

**破坏性**：中。

### 推荐：选项 B

理由：
- 选项 A 的接口膨胀会让 Agent 测试里的 `PlaybackRunner { request, isActive -> ... }` lambda 全部失效（fun interface 只能有一个抽象方法），改动面会向 core 测试蔓延。
- 选项 B 把「窄接口给 Agent」与「宽接口给命令层」分开，两边各自演进不互相拖累，符合接口隔离原则。
- 与 ADR-0009 的「插件贡献工具 + 通用层依赖接口」方向一致；影视仓 `PlaybackOrchestrator` 实现宽接口后，第二个应用插件只要提供自己的 `PlaybackOrchestratorPort` 实现即可。

---

## 决策点 2：PlaybackRunner 接口是否足以覆盖命令层

### 选项 A：现接口已够（错误假设）

**改法**：无。
**影响**：不可行。`PlaybackCommandHandler` 必须传 `cachedSearch`（用于复用最近一次搜索，`PlaybackCommandHandler.kt:104,125`）和 `onProgress`（用于推送进度到 WebSocket，`PlaybackCommandHandler.kt:106,361-367`）。若强行用现接口，要么丢进度推送（功能回退），要么把进度通过其他途径旁路（破坏抽象）。
**破坏性**：高（功能回退）。

### 选项 B：把 PlaybackRunner 升级为含 cachedSearch + onProgress 的完整签名

**改法**：见决策点 1 选项 A。
**影响**：见决策点 1 选项 A。
**破坏性**：高。

### 选项 C：新增 PlaybackOrchestratorPort（宽接口），保留 PlaybackRunner 不变

**改法**：见决策点 1 选项 B。
**影响**：见决策点 1 选项 B。
**破坏性**：中。

### 推荐：选项 C

理由：决策点 1 推荐 B 的自然推论。命令层真正需要的能力与 Agent 需要的能力不对称，应分别由两个接口承担，而不是强行拉平。

---

## 决策点 3：PlaybackOrchestrator 是否只在 TvAgentRuntime 装配、以接口注入

### 选项 A：保留 controller 持有具体类，仅文档约定「不再扩散」

**改法**：不改代码，仅在 AGENTS.md 加约束。
**影响**：抽象不对称依旧存在，新增插件时仍然要改 server。违反 ADR-0009。
**破坏性**：低。

### 选项 B：controller 只持有 PlaybackOrchestratorPort，runtime 装配

**改法**：
- `TvAgentController` 构造参数把 `playbackOrchestrator: PlaybackOrchestrator?` 换成 `playbackOrchestratorPort: PlaybackOrchestratorPort?`。
- `TvAgentRuntime.kt:217-222` 仍然 new PlaybackOrchestrator（影视仓插件实现），但以 `PlaybackOrchestratorPort` 类型传给 controller。
- `PlaybackCommandHandler` 同步改类型。

**影响**：
- 触及 `TvAgentController.kt:114`、`WebSocketConnectionHandler.kt:74-78`、`TvAgentRuntime.kt:254`、以及 server 测试中所有按具体类构造 controller 的位置。
- `playbackRunner` 兜底包装（`TvAgentController.kt:157-162`）保留，从 port 适配为 runner。
- 影视仓的 `PlaybackOrchestrator` 在 core/apps/tvbox 下 implements PlaybackOrchestratorPort。

**破坏性**：中。

### 选项 C：完全由插件提供 PlaybackOrchestratorPort，runtime 不再 new PlaybackOrchestrator

**改法**：
- `TvAppPlugin` 增加 `fun playbackOrchestrator(context): PlaybackOrchestratorPort?` 工厂方法。
- runtime 从 `activePlugin` 取 port，取不到则为 null。
- runtime 自己不再 new PlaybackOrchestrator。

**影响**：
- 触及 `TvAppPlugin.kt`、`TvBoxPlugin.kt`、`TvAgentRuntime.kt`、`AppPluginRegistry.kt`。
- 把「起播编排器」也变成插件贡献，与工具/知识并列；接口职责扩张。
- 短期改动大；长期看这才是 ADR-0009 终点。

**破坏性**：高。

### 推荐：选项 B（短期）+ 选项 C（终点，列入后续工单）

理由：
- 选项 B 是本工单的最小完整改动，能立即消灭 server 对具体类的依赖。
- 选项 C 是 ADR-0009 终态，但会连带改 `TvAppPlugin` 接口形状、影响 `AgentToolContext.playback` 的注入路径，建议单开工单（或在工单 09「运行时装配与 core 边界」里覆盖）。
- 本工单不预设插件工厂签名，先把 server 侧对称化即可。

---

## 与相邻工单的边界

- 工单 09「运行时装配与 core 边界」会决定 runtime 装配细节，本工单只解决 server 公开面的类型对称。
- 工单 10「缓存环境纳入插件 ID」与本工单无冲突。
- ADR-0009 决策 1「`TvAppPlugin` 接口只含 id/displayName/packageCandidates/guide/toolDefinitions」当前不含 playback 工厂；本工单不改 ADR，如需扩插件接口走新 ADR。
