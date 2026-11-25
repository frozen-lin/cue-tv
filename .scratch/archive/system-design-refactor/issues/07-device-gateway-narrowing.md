# 07: DeviceGateway 接口收窄与路由/观测单一真源

**Type:** grilling
**Status:** resolved

## Question

设备控制通道存在三个叠加的设计问题：

- 胖接口：`DeviceGateway`（`core/device/DeviceGateway.kt:128-176`）10 个方法，能力差异用运行时 error 表达（无障碍的 screenshot/mediaState/方向键、Shizuku 的 setText 都返回 error）。
- 路由重复：`CompositeDeviceGateway` 每个动作方法重复 `accessibilityReady()/shizukuReady()/protectedFailure()`；`launchApp`/`swipe` 用 `accessibilityReady()`（要求 observe 能力）而非精确的 launch/swipe 能力判断；路由决策与 `status()` 里的 `DeviceCapabilities` 是两套逻辑，易漂移。
- 隐式状态双份真相：`CompositeDeviceGateway`（`:21-28`）用 `@Volatile lastObservation/lastObservationChannel` 决定 `tap(nodeId)` 路由；`AgentLoop` 又独立维护 `observation` 变量透传给工具。`AgentToolContext.lastPlayback`（`core/agent/AgentToolContext.kt:33`）同类：`play`/`switch_source` 写入、`FinishTool` 读取补全摘要，工具间隐式时序耦合。

需拍板的决策点：

1. 接口是否按「能力」收窄/拆分，取代单一胖接口 + 运行时 error 的表达方式？
2. 路由决策与 `DeviceCapabilities` 如何收敛为单一真源？
3. `tap(nodeId)` 路由是否从「隐式 lastObservation」改为显式传参（观测源作为参数）？
4. `lastPlayback` 是否改为显式依赖，消除工具间可变共享状态？

## 背景

涉及 ADR-0001/0007/0008 已定的路由规则，但「胖接口 + 逐方法重复 + 隐式状态」是这些 ADR 落地后的可维护性问题，改动需与 ADR 对齐或明确指出冲突。

## Answer

### 决策（2026-11-14）

1. **接口保持单接口 + 结构化能力结果**（Q1 a）：`DeviceGateway` 方法不变；「不支持」改为结构化 `ActionResult(unsupported=true, reason=...)`；`DeviceCapabilities` 作唯一能力真源。
2. **路由谓词从 `status().capabilities` 派生**（Q2 a）：`launchApp`/`swipe`/`tap`/`setText`/`pressKey`/`screenshot`/`mediaState` 各看对应能力位；删除 `accessibilityReady()`/`shizukuReady()` 逐方法重算。
3. **`tap` 改传观测快照**（Q3 b）：`tap` 增加 `expectedObservation: Observation?` 参数；`Observation` 增加 `source: DeviceChannel?` 元数据（或包装为 `SourcedObservation`）；`TapTool` 把 AgentLoop 当前观测传入；`Composite` 用快照校验 nodeId 并推断来源。**需修订 ADR-0007** 的路由机制表述（安全边界保留）。
4. **`lastPlayback` 改为工具结果回传 + AgentLoop 持有**（Q4 a）：`AgentToolResult` 增 `playback` 字段；`PlaybackStartOperation` 放结果而非写 `context.lastPlayback`；`AgentLoop` 局部变量持有；`FinishTool` 通过 context lambda 读。

### 影响

- 破坏性：中。触及 `DeviceGateway`、`ActionResult`、`CompositeDeviceGateway`、`TapTool`、`SetTextTool`、`DeviceCommandHandler`、`AgentToolResult`、`PlaybackStartOperation`、`AgentLoop`、`AgentToolContext`、`FinishTool`、相关测试。
- **ADR 修订**：ADR-0007 的「点击路由到最近一次观测来源通道」改为「点击使用调用方提供的观测快照（含来源）校验并路由」。
- 观测真相从三份收敛：`AgentLoop.observation` 与 `Composite.lastObservation` 通过快照共用；`DeviceCommandHandler` 直控仍用 `Composite.lastObservation`（或后续协调）。
- 落地顺序：2A+1A → 4A → 3B（3B 需与工单 08 协调协议 source 字段）。

### 与工单 08 的协调

3B 的 `Observation.source` 若要在协议层暴露给网页直控，需与工单 08（协议单一真源）协调；core 侧可先落地，协议字段后续。
