# 预研：DeviceGateway 接口收窄与路由/观测单一真源（工单 07）

> 状态：预研笔记，只调研、不解决、不关闭工单、不改 Status。
> 范围：`core/.../device/`、`core/.../agent/`、`server/.../commands/`、`docs/adr/0001|0007|0008`。
> 标尺：通用化（新增第二个目标应用是否要改通用层）。破坏性按高/中/低标注。

## 1. 事实概述

### 1.1 DeviceGateway 接口宽度

接口定义在 `core/src/main/kotlin/com/ohmytv/core/device/DeviceGateway.kt:128-176`，共 **11 个声明方法**（工单表述为「10 个」，实际含 `waitFor` 与带默认实现的 `dumpUi`）：

| 方法 | 位置 | 无障碍实现 | Shizuku 实现 |
| --- | --- | --- | --- |
| `status()` | `DeviceGateway.kt:130` | 支持 | 支持 |
| `launchApp` | `:132` | 支持 | 支持 |
| `observe` | `:134` | 支持 | 支持（复用 dumpUi） |
| `dumpUi` | `:140`（默认 = `observe()`） | 支持 | 支持 |
| `tap` | `:145` | 支持 | 支持 |
| `setText` | `:158` | 支持 | **返回 error**（`ShizukuDeviceGateway.kt:171`） |
| `pressKey` | `:167` | 仅 BACK/HOME（`AccessibilityDeviceGateway.kt:209-213`） | 支持 |
| `swipe` | `:169` | 支持 | 支持 |
| `screenshot` | `:171` | **返回 error**（`AccessibilityDeviceGateway.kt:253-254`） | 支持 |
| `mediaState` | `:173` | **返回 UNKNOWN**（`AccessibilityDeviceGateway.kt:256-257`） | 支持 |
| `waitFor` | `:175` | `delay` | `delay` |

能力差异确实用「运行时返回 error / UNKNOWN」表达，而不是类型系统或能力声明表达。`DeviceCapabilities`（`DeviceGateway.kt:98-108`）有 9 个布尔位，但接口方法不引用它。

### 1.2 CompositeDeviceGateway 的重复路由模式

`CompositeDeviceGateway.kt` 每个动作方法都重复同一套谓词与守卫：

- `protectedFailure()?.let { return it }`：`tap`（`:170`）、`setText`（`:235`）、`pressKey`（`:270`）、`swipe`（`:283`）、`screenshot`（`:292`）。
- `accessibilityReady()`（`:158-160`，= `available && observe`）：`launchApp`（`:105`）、`observeWithFallback`（`:122`）、坐标 `tap`（`:176`）、`swipe`（`:285`）。
- `shizukuReady()`（`:311-313`）：`observeWithFallback`（`:128`、`:143`）、`tap`（`:185`、`:208`）、`setText` 提交（`:256`）、`pressKey`（`:275`）、`swipe`（`:286`）、`screenshot`（`:293`）、`mediaState`（`:301`）。
- `accessibility.status().available`（不要求 observe）：`setText`（`:236`）、`pressKey` BACK/HOME（`:272`）。

**路由谓词与 `status()` 的 `DeviceCapabilities` 是两套逻辑，且谓词按方法各选各的**：

- `launchApp` 路由看的是 `observe` 能力（`:105` → `:158-160`），而 `status()` 上报 `launchApp = capabilities.launchApp`（`:72`、`:51`）。语义错位：只要无障碍 `available && observe` 为真，即使 `launchApp` 能力未来被关掉，路由仍走无障碍。
- `swipe` 路由同样看 `observe`（`:285`），不看 `capabilities.swipe`（`:76`）。
- 坐标 `tap` 路由看 `observe`（`:176`），不看 `capabilities.tap`（`:70`）。
- `screenshot`/`mediaState` 只看 `shizukuReady()`（`:293`、`:301`），与 `status()` 的 `screenshot=false`/`mediaState=false`（`:73-74`）一致，但这是巧合而非派生。
- `accessibilityReady()` / `shizukuReady()` 每次重新调用 `status()`（`:158-160`、`:311-313`），与 `status()` 已产出的快照可能不一致（两次独立 binder/会话查询）。

结论：不是「重复」本身最贵，而是**每个方法的可用性判据与对外的能力声明没有共同来源**，新增能力或调整降级策略时必须逐方法改，且测试要逐方法锁（`CompositeDeviceGatewayTest.kt` 32 个用例，其中 20+ 个在锁路由结果）。

### 1.3 lastObservation 隐式状态与 AgentLoop observation 的双份真相

工单说「双份真相」，实际是**三份**，用途各不相同：

1. `CompositeDeviceGateway.lastObservation` / `lastObservationChannel`（`CompositeDeviceGateway.kt:21-28`，写入 `:154`、`:389-395`；读取 `:199`、`:205`）：`tap(nodeId)` 的**路由与过期校验真源**。
2. `AgentLoop.observation`（`AgentLoop.kt:180`，透传 `AgentLoop.kt:520` `tools.execute(call, observation ?: Observation())`；`needsObservation` 判定 `:729-735`）：**LLM 决策与工具节点校验真源**。`TapTool` 用它查节点（`TapTool.kt:32`），`CompositeDeviceGateway.tap` 又用自己的 `lastObservation` 查一次（`:201`）。
3. `DeviceCommandHandler.lastObservation`（`DeviceCommandHandler.kt:46-48`，写入 `:102`、`:284`；读取 `WebSocketConnectionHandler.kt:458`）：**手机直控危险动作分类真源**。

三者通过 `CompositeDeviceGateway.observe()` 间接同步，但存在分叉路径：

- `AgentLoop` 的 `observation` 可来自 `result.observation`（`AgentLoop.kt:614`）或 `popupResult.observation`（`:299`），未必经过 `Composite.observe()`，因此 `Composite.lastObservation` 可能落后于 AgentLoop 的当前界面。
- `DeviceCommandHandler` 只记录自己 `observe`/`dumpUi` 的结果（`:99-105`、`:282-287`），与 AgentLoop 的观测互不知情；直控 `tap` 的 nodeId 路由用的是 `Composite.lastObservation`，危险分类用的是 `DeviceCommandHandler.lastObservation`，两者可能不同步。
- `Composite.lastObservation` 只在 `error == null` 时更新（`:154`），而 `AgentLoop` 在动作后失败时用 `observation?.copy(error = ...)`（`:616`）保留旧节点，语义不同。

### 1.4 AgentToolContext.lastPlayback 可变共享状态

- 定义：`core/src/main/kotlin/com/ohmytv/core/agent/tools/AgentToolContext.kt:33` `var lastPlayback: PlaybackResult? = null`。
- 写入：`core/src/main/kotlin/com/ohmytv/core/apps/tvbox/tools/PlaybackStartOperation.kt:47` `context.lastPlayback = result`，由 `PlayTool`（`TvBoxPlugin.kt:38`）与 `SwitchSourceTool`（`TvBoxPlugin.kt:40`）共用。
- 读取：`AgentToolCatalog.kt:42` `FinishTool { it.lastPlayback }` → `FinishTool.kt:30` `lastPlayback()`，用于补全 `title/source/episode/mediaState`（`FinishTool.kt:31-33`、`:46`、`:53`）。

这是典型的**工具间隐式时序耦合**：`finish` 的正确性依赖此前是否执行过 `play`/`switch_source`，且执行顺序由 LLM 决定；`AgentToolContext` 的注释（`:13-18`）已承认这是共享状态，但没有所有权与更新时机约束。`AgentToolResult`（`AgentModels.kt:183-191`）只回传 `observation`/`mediaState`/`terminal`，不回传 `PlaybackResult`，所以工具无法通过结果链显式传递，只能写共享变量。

## 2. 决策点 1：接口是否按能力收窄/拆分

### 选项 1A：保持单一 `DeviceGateway`，把「不支持」改为结构化能力结果

- 改法：接口方法不变；`DeviceCapabilities` 作为唯一能力真源；不支持的动作返回 `ActionResult(unsupported=true, reason=...)`（新增结构化字段，而不是裸 `error` 字符串）；消费方先查 `status().capabilities` 再调用。
- 影响：`DeviceGateway.kt`、`ActionResult`、`CompositeDeviceGateway` 路由、`DeviceCommandHandler` 的错误映射；测试断言错误文本的地方需要调整。
- 破坏性：**低**。不改接口签名，不改协议，`testkit` 假实现无需重写。

### 选项 1B：按 ISP 拆成能力子接口，`DeviceGateway` 作为组合门面继承

- 改法：定义 `Observer`、`Tapper`、`TextInput`、`KeyInjector`、`AppLauncher`、`Gesturer`、`Screenshotter`、`MediaStateReader`；`DeviceGateway : Observer, Tapper, ...`；`AccessibilityDeviceGateway` 只实现前几项，`ShizukuDeviceGateway` 实现其余；消费方按窄接口依赖。
- 影响：接口文件拆分；`CompositeDeviceGateway` 构造函数可改为注入窄接口；`FakeDeviceGateway`、`ScriptedDeviceGateway`、`SearchTestDoubles`、`PlaybackFixtures`、`AgentTestFixtures`、`CompositeDeviceGatewayTest` 内部假类（共 6+ 处实现）要么实现全量要么改为抽象基类；`server` 与 `core` 的 30+ 处 `DeviceGateway` 参数类型可保持不变（仍用全量）。
- 破坏性：**高**。当前只有 `CompositeDeviceGateway` 一个「全量」实现，拆接口的收益（消费方只依赖所需能力）在单实现下不成立；主要成本是测试替身与装配改写。

### 选项 1C：保留接口，但把能力差异上移到 `status()`，动作方法对不支持的能力直接抛/返回固定错误

- 改法：与 1A 类似，但不新增结构化字段，仅文档化「调用前必须查 capabilities」；复合网关对不支持组合返回明确错误。
- 影响：最小，但把责任推给调用方，容易漏检。
- 破坏性：**低**。

**推荐 1A**。理由：工单指出的「胖接口 + 运行时 error」本质是**能力表达方式**问题，不是接口方法数量问题。在只有一个组合实现、且 `server`/`core` 消费方都需要全量能力的情况下，1B 的 ISP 收益低于其改写成本，且与「通用化」标尺无关（新增第二个目标应用不会改变通道能力矩阵）。1A 用 `DeviceCapabilities` 作为唯一真源、把错误结构化，能消除「易漂移」的根因，改动可控。

## 3. 决策点 2：路由决策与 DeviceCapabilities 如何收敛为单一真源

### 选项 2A：路由谓词从 `status().capabilities` 派生（推荐）

- 改法：`CompositeDeviceGateway` 内部新增纯函数 `route(action): DeviceChannel`，输入为一次性快照的 `DeviceStatus`/`DeviceCapabilities`，输出通道；`launchApp` 看 `launchApp` 位、`swipe` 看 `swipe` 位、`tap` 看 `tap` 位、`setText` 看 `setText` 位、`pressKey` 按 key 与 `pressKey` 位、`screenshot`/`mediaState` 看对应位。`status()` 的 `DeviceCapabilities` 成为唯一定义，删除 `accessibilityReady()`/`shizukuReady()` 的逐方法重算。
- 影响：`CompositeDeviceGateway.kt` 路由段重写；`CompositeDeviceGatewayTest` 的路由用例需改为断言「能力位 → 通道」；需保证无障碍-only 时 `capabilities.launchApp/swipe/tap` 与 Shizuku-ready 时的位一致（当前 `status()` 已按通道设置，见 `:41-51`、`:67-77`）。
- 破坏性：**中**。不改接口、不改协议；行为等价时测试应全绿，但需要一次「能力位 vs 路由」的等价性核对。

### 选项 2B：引入集中 `ChannelRouter`/`RoutingPolicy` 对象

- 改法：把 ADR-0001/0007/0008 的路由规则（观测优先无障碍、点击跟随观测来源、BACK/HOME 优先无障碍、方向键/截图/媒体走 Shizuku）写成一张声明式表（动作 → 优先通道 → 回退通道），`CompositeDeviceGateway` 只查表。
- 影响：新增一个类；`status()` 与路由共用该表；可读性最好，但多一层间接。
- 破坏性：**中**。与 2A 相比更彻底，但当前规则数量有限，可能过度设计。

### 选项 2C：保持现状，用测试锁定路由

- 改法：不改代码，把 32 个路由用例作为回归防线。
- 影响：零改动，但漂移风险保留（新增能力时仍需逐方法改）。
- 破坏性：**低**。

**推荐 2A**。理由：它直接消除「两套逻辑」——`DeviceCapabilities` 已经是对外契约（`DeviceStatusDto` 暴露给网页），让内部路由从同一份契约派生，是唯一真源的最小实现。2B 在只有 9 个能力位、约 6 条规则时属于过度抽象。2C 不解决工单问题。

注意：2A 落地后，`accessibilityReady()` 这类「available && observe」的隐式谓词应被删除，否则真源仍不唯一。

## 4. 决策点 3：tap(nodeId) 是否改为显式传参

### 选项 3A：`tap` 增加 `source: DeviceChannel?` 参数（观测源显式传参）

- 改法：`DeviceGateway.tap(..., source: DeviceChannel? = null)`；`TapTool` 把 `AgentLoop` 当前观测的来源传入；`CompositeDeviceGateway.tap` 用 `source` 选通道，不再读 `lastObservationChannel`。协议层若要支持直控显式来源，需在 `ClientMessage.Device` 增加字段（属工单 08 协议范畴）。
- 影响：`DeviceGateway.kt`、`CompositeDeviceGateway.kt`、`TapTool.kt`、`SetTextTool`（同类问题）、`DeviceCommandHandler.kt`；`FakeDeviceGateway` 的 `DeviceAction.Tap` 需加字段；`CompositeDeviceGatewayTest` 的 `观测与点击路由到最近一次观测来源` 等用例改写。
- 破坏性：**中**。core 接口签名变化波及所有实现与测试；协议字段变化是额外破坏。
- ADR 冲突：**与 ADR-0007 冲突**。ADR-0007「点击会路由到最近一次观测的来源通道」（`docs/adr/0007-accessibility-first-observation.md:9`）明确以「最近一次观测」为机制。改为显式传参后，来源由调用方提供，需修订 ADR-0007 的 Consequences 表述（安全边界「跨通道 nodeId 拒绝」可保留）。

### 选项 3B：`tap` 增加 `expectedObservation: Observation?` 参数（传观测快照而非通道）

- 改法：调用方把当前观测快照传入，`CompositeDeviceGateway` 用快照校验 nodeId 并推断来源（快照需带 source 元数据）。协议层可不改 channel 字段，直控仍走隐式。
- 影响：`Observation` 需增加来源元数据（或在 `Observation` 包装类中携带）；`TapTool` 已持有 `observation`，可直接传；`DeviceCommandHandler` 直控仍用 `Composite.lastObservation`。
- 破坏性：**中**。比 3A 多改 `Observation` 模型，但避免协议 channel 字段；同时消除 AgentLoop 与 Composite 的节点校验双份真相（二者共用同一快照）。
- ADR 冲突：**弱冲突**。ADR-0007 的「最近一次成功观测」变为「调用方提供的观测快照」，安全边界不变，但表述需更新。

### 选项 3C：保持隐式，但把三份观测真相合并为一份

- 改法：`CompositeDeviceGateway` 提供唯一的 `observe()` 作为真源；`AgentLoop` 不再自持 `observation`，改为每次从 `Composite` 读取；`DeviceCommandHandler` 不再自持 `lastObservation`，危险分类时调 `Composite` 的观测快照接口。
- 影响：`AgentLoop` 主循环改造（`:180`、`:520`、`:614` 等）；`DeviceCommandHandler` 与 `WebSocketConnectionHandler.kt:458`；会引入额外观测调用或需要 `Composite` 暴露「最近一次观测快照」只读接口。
- 破坏性：**中**。比 3A/3B 更动主循环，且 `AgentLoop` 的 `observation` 还承担「动作后界面」语义（`:614-617`），合并需重新设计。

**推荐 3B（观测快照）或 3A（显式 source）二选一，优先 3B**。理由：工单的核心是「隐式状态双份真相」，3B 让调用方显式提供观测，既消除 `AgentLoop.observation` 与 `Composite.lastObservation` 的分叉，又保留 ADR-0007 的安全边界（快照校验 nodeId）。3A 更直接但把「通道」这个内部实现细节泄漏到接口签名，且必须改协议才能覆盖直控路径；3B 只改 core 模型，协议可暂不动。3C 改动面最大且与工单 06（AgentLoop 拆分）耦合，不宜在本工单单独推进。

若选 3B，需明确：`Observation` 增加 `source: DeviceChannel?` 或包装为 `SourcedObservation`，否则 `Composite` 无法从快照推断路由通道。

## 5. 决策点 4：lastPlayback 是否改为显式依赖

### 选项 4A：工具结果回传 + AgentLoop 持有（显式数据流）

- 改法：`AgentToolResult` 增加 `playback: PlaybackResult?` 字段（`AgentModels.kt:183-191`）；`PlaybackStartOperation` 把它放进结果而非写 `context.lastPlayback`；`AgentLoop` 用局部变量 `lastPlayback` 接收，并通过 `AgentToolContext` 的 `val lastPlayback: () -> PlaybackResult?`（现状已是 lambda，`AgentToolCatalog.kt:42`）暴露给 `FinishTool`。
- 影响：`AgentToolResult`、`PlaybackStartOperation`、`AgentLoop`、`AgentToolContext`（`var` 改 `val` lambda）、`FinishTool` 构造；测试中断言 `context.lastPlayback` 的地方改写。
- 破坏性：**低-中**。数据流从「工具写共享变量」变为「工具返回结果、循环持有」，时序耦合被显式化；`FinishTool` 的读取方式不变（仍走 lambda），但写入方唯一化。

### 选项 4B：把 `lastPlayback` 提升为 `AgentState` 的一部分

- 改法：`PlaybackResult` 写入 `AgentState`（`AgentLoop` 的记忆），`FinishTool` 通过 context lambda 读 `state.lastPlayback`。
- 影响：`AgentState`/`AgentMemory` 需新增字段与记录逻辑；工具仍不直接持有 state，需由 `AgentLoop` 在 `recordStep` 时更新。
- 破坏性：**中**。比 4A 更重，但语义最清晰（播放结果是任务状态的一部分）；与工单 06 的「状态集中」方向一致。

### 选项 4C：保持现状，仅文档化时序约束

- 改法：在 `AgentToolContext` 注释中明确「`play`/`switch_source` 必须先于 `finish`」，并加断言。
- 影响：最小，但隐式耦合保留。
- 破坏性：**低**。

**推荐 4A**。理由：它用最小的模型改动消除「工具间隐式写读」——`PlaybackStartOperation` 不再拥有共享可变状态，`AgentLoop` 成为 `PlaybackResult` 的唯一持有者，`FinishTool` 的依赖方向（读循环持有的状态）变得显式。4B 语义更好但把播放结果塞进记忆模型，可能引入持久化/缓存语义问题（`AgentState` 会被 `recordObservation` 等路径复制），需谨慎。4C 不满足工单「消除工具间可变共享状态」的要求。

## 6. 推荐汇总与 ADR 对齐

| 决策点 | 推荐 | 破坏性 | 与 ADR 关系 |
| --- | --- | --- | --- |
| 1 接口收窄 | 1A：单接口 + 能力真源 + 结构化不支持 | 低 | 不冲突；ADR-0001 的「混合通道」结论不变 |
| 2 路由单一真源 | 2A：路由从 `DeviceCapabilities` 派生 | 中 | 与 ADR-0007/0008 的通道优先级一致，只是把规则收敛到能力位 |
| 3 tap 显式传参 | 3B：传观测快照（含 source 元数据） | 中 | **需修订 ADR-0007**（路由机制表述），安全边界保留 |
| 4 lastPlayback | 4A：工具结果回传 + AgentLoop 持有 | 低-中 | 不冲突 |

### 与 ADR 的明确冲突点

1. **ADR-0007（`docs/adr/0007-accessibility-first-observation.md:9`）**：原文「点击会路由到最近一次观测的来源通道」是隐式状态机制。选 3B/3A 后，来源由调用方显式提供，必须修订该句为「点击使用调用方提供的观测快照（含来源）校验并路由」，否则 ADR 与实现漂移。
2. **ADR-0008（`docs/adr/0008-accessibility-first-actions.md:5-6`）**：其「无障碍不可用时这些动作回退 Shizuku」的回退规则，在 2A 落地后应由 `DeviceCapabilities` 派生，ADR 结论不变，但实现描述需同步。
3. **ADR-0001（`docs/adr/0001-shizuku-accessibility-hybrid.md:5`）**：混合通道的顶层决策不变；1A 只是把能力差异表达结构化，不改变「Shizuku 主 + 无障碍辅助」的定位。

### 落地顺序建议（供后续工单参考，本工单不实施）

1. 先做 2A（路由单一真源）与 1A（结构化不支持），二者互为前提，改动集中在 `CompositeDeviceGateway`，测试可同步锁。
2. 再做 4A（lastPlayback 显式化），独立于设备通道，风险低。
3. 最后做 3B（观测快照），需改 `Observation` 模型与 ADR-0007，并与工单 08（协议单一真源）协调是否暴露 source 字段。

## 7. 证据索引

- 接口：`core/src/main/kotlin/com/ohmytv/core/device/DeviceGateway.kt:128-176`
- 能力模型：`DeviceGateway.kt:98-108`（`DeviceCapabilities`）、`:110-122`（`DeviceStatus`）
- 组合网关状态：`CompositeDeviceGateway.kt:21-28`
- 组合网关路由：`:104-109`（launchApp）、`:121-149`（observeWithFallback）、`:158-160`（accessibilityReady）、`:162-225`（tap）、`:227-267`（setText）、`:269-280`（pressKey）、`:282-289`（swipe）、`:291-305`（screenshot/mediaState）、`:311-313`（shizukuReady）、`:389-395`（rememberObservationSource）
- Shizuku 不支持 setText：`ShizukuDeviceGateway.kt:163-171`
- 无障碍不支持 screenshot/mediaState：`AccessibilityDeviceGateway.kt:253-257`
- 无障碍 pressKey 限制：`AccessibilityDeviceGateway.kt:204-213`
- AgentLoop observation：`AgentLoop.kt:180`、`:520`、`:614-617`、`:729-735`
- DeviceCommandHandler 第三份观测：`DeviceCommandHandler.kt:46-48`、`:99-105`、`:282-287`；消费 `WebSocketConnectionHandler.kt:458`
- TapTool 双份节点校验：`TapTool.kt:32-39`
- lastPlayback：`AgentToolContext.kt:33`；写入 `PlaybackStartOperation.kt:47`；读取 `AgentToolCatalog.kt:42`、`FinishTool.kt:30-33`
- AgentToolResult 模型：`AgentModels.kt:183-191`
- ADR：`docs/adr/0001-shizuku-accessibility-hybrid.md`、`docs/adr/0007-accessibility-first-observation.md:9-12`、`docs/adr/0008-accessibility-first-actions.md:5-13`
- 路由测试：`core/src/test/kotlin/com/ohmytv/core/device/CompositeDeviceGatewayTest.kt`（32 个 `@Test`）
