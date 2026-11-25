# 预研：AgentLoop 状态机拆分（工单 06）

> 状态：预研笔记，只调研、不解决、不关闭工单、不改 Status。
> 范围：`core/src/main/kotlin/com/ohmytv/core/agent/AgentLoop.kt` 及相关类。

## 1. execute() 单函数的阶段/职责（按代码顺序）

`AgentLoop.execute()` 定义在 `AgentLoop.kt:131-672`，约 540 行。全文 795 行（含 `run()` 审计包装与 14 个辅助函数/常量）。

### 1.1 前置校验（AgentLoop.kt:132-150）

- 132-133：取 `limits`、建 `steps` 进度列表。
- 134-139：空指令 / 超长指令（`MAX_INSTRUCTION_LENGTH=1000`）返回 `INVALID_REQUEST`。
- 140-150：`device.status()` 不可用或 `capabilities.observe=false` 时返回 `DEVICE_UNAVAILABLE`。

### 1.2 依赖装配（AgentLoop.kt:152-176）

- 152-153：`startedAt` / `deadline`。
- 154：`AgentMemory(limits)`。
- 155：`AgentPlanner`。
- 156-162：`AgentExecutor`。
- 163：`AgentReflector`。
- 164：`AgentNotetaker`。
- 165-176：`AgentTools`（注入 device/search/playback/vision/questionGate/activePlugin，插件工具入口在此）。

### 1.3 可变执行上下文初始化（AgentLoop.kt:178-214）

- 178-185：`observation` / `mediaState` / `state` / `pendingRecovery` / `popupCloser` / `popupCloseCount`。
- 187-193：`executionPath=SLOW_PATH`、`cacheEnabled`、`taskIntent`（`TaskIntentExtractor.extract`）。
- 194-211：`environment`（`TaskCacheEnvironment`，基于首次 `safeObserve()` + `UiFingerprint.environment`）。
- 212-214：`trajectory` / `cacheable` / `dangerousEncountered`。

### 1.4 快路径尝试（AgentLoop.kt:216-272）

- 216-233：调用 `tryReplayCachedTask`（已抽到 `AgentLoopCache.kt:34`）。
- 235：`Miss` 继续慢路径。
- 237-242：`Hit` 置 `FAST_PATH_HIT`、`emit` 后直接返回。
- 244-270：`Fallback` 置 `FAST_PATH_FALLBACK`、发进度、`safeObserve()` 重新观测，失败返回 `DEVICE_UNAVAILABLE`。

### 1.5 慢路径主循环 `while(true)`（AgentLoop.kt:276-671）

- 277-291：循环守卫——取消 / 总超时 / `maxSteps` / `consecutiveNoChange` / `consecutiveFailure`。
- 293-341：白名单弹窗关闭（`popupCloser.closeIfPresent` + `recordStep` + `POPUP_CLOSED` 审计 + `emit` + `continue`）。
- 343-359：规划（`planner.plan`，LLM 异常映射，`state.copy(plan=...)`）。
- 361-375：决策（`pendingRecovery` 优先，否则 `executor.decide`）。
- 377-418：无效动作（`AgentDecision.Invalid` 记录 + 审计 + `emit` + `continue`）。
- 420-422：取消检查。
- 424-434：`tap`(nodeId) / `set_text` 缺观测时补 `safeObserve` 并 `continue`。
- 436-490：危险分类 + 确认门——`DangerousActionClassifier.classify`、`dangerousEncountered=true`、`cacheable=false`、`confirmDangerousAction`，拒绝/超时走记录 + 审计 + `emit` + `continue`。
- 492-494：取消检查。
- 496-515：缓存轨迹记录（`TaskCacheRecorder.isIgnored/isTerminal/buildStep`，含敏感参数/无观测则 `cacheable=false`）。
- 517-533：工具执行（`withTimeoutOrNull` 限时 + `ACTION` 审计）。
- 534-593：终止处理——`Finish`（537-576：`emit` + `saveSuccessfulTrajectory` + 构造 `AgentResult`）、`Fail`（578-591）。
- 595-627：动作后观测 + 反思（`launchWithoutObservation` 特殊分支；`reflector.reflect`）。
- 628-636：`!result.success || outcome!=A` 时 `cacheable=false`；`outcome==A` 时 `notetaker.take`。
- 637-651：`memory.recordStep`（更新连续失败/无变化/笔记/`needsReplan`）。
- 652-656：`memory.recordObservation` 并更新 `observation`。
- 657-659：`outcome==B && !isBackAction` 时 `pendingRecovery=BACK_RECOVERY`。
- 660-670：`emit` 进度。

### 1.6 辅助函数与常量（AgentLoop.kt:674-794）

- 674-717：`confirmDangerousAction`（签名去重 + 审计 CONFIRM_REQUEST/RESULT + 门调用异常转 DENIED）。
- 719-726：`isBackAction`。
- 728-735：`needsObservation`。
- 737-743：`cancellationRequested`。
- 745-751 / 753-759：`safeObserve` / `safeMediaState`。
- 761-767：`emit`（补 `path`）。
- 769-781：`llmFailure` / `failure` / `cancelled` / `redact`（转发到 `AgentLoopResults.kt`）。
- 783-794：`companion object` 常量（`MAX_INSTRUCTION_LENGTH`、`MAX_POPUP_CLOSES`、`LAUNCH_APP_NAME`、`BACK_RECOVERY`）。

### 1.7 已拆出的先例

- `AgentLoopCache.kt`：`tryReplayCachedTask`（34-83）、`saveSuccessfulTrajectory`（89-141）、`CacheAttempt`（17-26）。
- `AgentLoopResults.kt`：`agentFailure` / `agentCancelled` / `agentLlmFailure` / `redactAgentText`。
- 领域已组件化：`AgentPlanner` / `AgentExecutor` / `AgentReflector` / `AgentNotetaker` / `AgentMemory` / `DangerousActionClassifier` / `PopupClassifier` / `PopupCloser` / `AgentTools` 各自独立成类。

结论：真正「烂」的不是 LLM 调用或工具执行——那些已经抽走了——而是**主循环里内联的阶段编排逻辑（弹窗记录、危险拒绝分支、缓存记录、终止构造、反思后处理）**，以及**十几个共享的可变局部变量**（`observation`/`mediaState`/`state`/`pendingRecovery`/`popupCloseCount`/`trajectory`/`cacheable`/`dangerousEncountered`）。这些变量在 400 行循环里被反复读写，是拆分的主要障碍。

## 2. 事实澄清：god-class 与「新增应用不改通用层」

工单背景称 god-class 是「新增应用不改通用层」的物理障碍。从代码看此判断需要修正：

- 插件工具的注入点已经解耦：`AgentTools` 通过 `activePlugin` 注入（`AgentTools.kt:33-34`），工具规格由 `AgentToolCatalog.specsFor(context)` 自动生成（`AgentTools.kt:52-53`）；`AgentLoop` 只在构造时把 `activePlugin` 传给 `AgentTools`（`AgentLoop.kt:175`）与 `AgentExecutor`（`AgentLoop.kt:161`）。
- 因此「新增应用插件」目前**不需要**改动 `execute()` 主循环；真正的痛点是可维护性与可测试性——540 行单函数让危险确认门、反思恢复、缓存记录等分支只能靠 580 行的整循环集成测试（`AgentLoopTest.kt`）覆盖，无法独立单测。

## 3. 拆分方案

### 方案 A：按快/慢路径横向拆分（顶层拆三层）

- 拆成：`AgentLoop`（薄装配 + `run()` 审计 + `executionPath` 协调）、`AgentFastPath`（前置校验 + `environment` 构建 + `tryReplayCachedTask` 分发 Hit/Fallback）、`AgentSlowPath`（主循环）。
- 新增共享类型：`AgentExecutionContext`（把 1.3 的十几个可变变量打包成一个类，`FastPath` 产出、`SlowPath` 消费）。
- 接口：`FastPath.attempt(task, limits, status, context): FastPathOutcome`（sealed：`Miss`/`Hit(result)`/`Fallback`，Fallback 时由 FastPath 内部重新观测）；`SlowPath.run(context): AgentResult`。
- 影响：`AgentLoop.execute()` 缩到约 40-60 行的分发骨架；但 `AgentSlowPath.run` 仍是约 400 行的单函数，除非继续套用方案 B。
- 破坏性：**中**。需要抽取 `AgentExecutionContext`，`run()` 里 `executionPath` / `taskStartLogged` 的审计补记逻辑（`AgentLoop.kt:71-106`）要在三层间协调。
- 可测试性收益：**中**。快路径仍依赖 `AgentLoopCacheTest.kt`（434 行）覆盖；慢路径仍是集成式大循环，新增的只有「装配/分发」层可测。

### 方案 B：按职责组件化（纵向提取阶段处理器，主循环变薄）

- 拆成（每个 100-200 行）：
  - `AgentExecutionContext`：持有 `observation`/`mediaState`/`state`/`pendingRecovery`/`popupCloseCount`/`trajectory`/`cacheable`/`dangerousEncountered`/`steps`，暴露纯函数式的 `recordStep`/`recordObservation` 转发。
  - `LoopGuard`（纯函数）：把 277-291 的五个守卫抽成 `check(cancelled, deadline, state, limits): GuardDecision`（Continue / Cancel / 各超限 failure）。
  - `PopupCloseStep`：包装 293-341 的 `closeIfPresent` + `recordStep` + 审计 + `emit`。
  - `DangerGate`：包装 436-490 的 `classify` + `confirmDangerousAction` + 拒绝/超时记录（约 55 行内联逻辑），返回 `Approved` / `Denied(result)`。
  - `TrajectoryRecorder`：包装 496-515 的 `TaskCacheRecorder` 调用与 `cacheable` 决策。
  - `TerminalBuilder`：包装 534-593 的 Finish/Fail 结果构造 + `saveSuccessfulTrajectory`。
  - `StepPostProcessor`：包装 595-659 的反思 + 笔记 + `recordStep` + `recordObservation` + `pendingRecovery` 设置。
- 接口：每个 handler 一个类/一组顶层函数，输入 `AgentExecutionContext`，返回 `StepOutcome`（sealed：`Continue` / `Result(AgentResult)`）。主循环只保留守卫判断 + 顺序调用。
- 影响：`execute()` 主循环降到约 60-100 行（守卫 + 阶段调用 + 终止）；每个 handler 独立可单测。插件新增仍不碰主循环（已由 `AgentTools` 解耦）。
- 破坏性：**中偏高**（比 A 高）。因为要把大量内联的 `state=...`、审计、`emit` 从主循环搬进 handler；但语义不变，可逐段迁移、每段单独提交，`AgentLoopTest.kt`（580 行）作为安全网全程绿灯。
- 可测试性收益：**高**。当前只能靠整循环覆盖的 `DangerGate`（拒绝/超时/签名去重/含危险轨迹永不缓存）与 `StepPostProcessor`（反思 B 恢复、笔记合并、连续失败计数）可独立单测。

### 方案 C：显式状态机

- 拆成：状态枚举 `AgentPhase { PREPARE, FAST_PATH, POPUP, PLAN, DECIDE, CLASSIFY, CONFIRM, EXECUTE, REFLECT, TERMINAL }` + 转移表 + 每状态一个 handler（即方案 B 的 handler 加上显式状态与事件模型）。
- 影响：快/慢路径、恢复（`pendingRecovery`）、回退、连续失败等转移显式化，可穷举转移覆盖；但引入状态机框架与 Kotlin 协程 `suspend` 的转移表需要磨合，`while(true)` + `continue` 的隐式转移（`AgentLoop.kt:339/416/433/488`）要改写成显式状态返回，改动面最大。
- 破坏性：**高**。收益（转移可穷举）对当前规模不成比例；建议作为方案 B 落地后、若出现更多插件特有控制流时的下一步。
- 可测试性收益：**高**（转移表可穷举），但实现成本最高。

## 4. 推荐

**推荐方案 B（按职责组件化），并先把方案 A 的「快路径顶层拆 + `AgentExecutionContext` 抽取」作为第一步。**

理由：

1. 与项目既有先例一致：`AgentLoopCache.kt` / `AgentLoopResults.kt` 已经用「顶层函数 + sealed 结果」把横向切片抽走，方案 B 是同构的纵向延展；`AGENTS.md` 的 200-400 行/文件约定要求每个 handler 落在该区间，方案 B 天然满足，方案 C 的状态机框架反而会制造一个新的大文件。
2. 破坏性可控：所有 handler 语义与现状等价，迁移可逐段提交（先 `DangerGate`，再 `TerminalBuilder`，再 `StepPostProcessor`），`AgentLoopTest.kt` 的 580 行集成测试全程可跑，作为防回归安全网。
3. 可测试性收益最大：危险确认门、反思恢复、缓存轨迹记录这三个目前被 540 行吞掉的分支是测试覆盖最弱、行为最微妙的地方（审计事件、签名去重、`cacheable` 的多个失效点），独立成组件后可各自单测。
4. 明确不选 C 的原因：当前慢路径的转移其实很线性（循环内只有 `continue` 与 `return`，没有复杂互跳），显式状态机的额外建模成本换不来对应收益；若未来插件要注入「循环内新增阶段」，方案 B 的 handler 注册表（类似 `AgentToolRegistry` 的模式）同样能解决，无需完整状态机。

落地顺序建议（供后续工单参考，不在本预研执行）：

1. 抽 `AgentExecutionContext`，把 178-214 的共享可变变量收进一个类（纯重构，不改变行为）。
2. 顶层拆快路径（方案 A 第一步），`execute()` 变为「准备 + 快路径 + 慢路径」三段。
3. 逐段提取 `LoopGuard` → `DangerGate` → `PopupCloseStep` → `TrajectoryRecorder` → `TerminalBuilder` → `StepPostProcessor`。
4. 每步为对应 handler 补独立单测，复用 `testkit` 的 `FakeLlm` / `ScriptedDeviceGateway` / `FakeClock`。

## 5. 关键 file:line 证据索引

- 主循环守卫：`AgentLoop.kt:277-291`
- 弹窗关闭内联段：`AgentLoop.kt:293-341`
- 危险分类 + 确认门内联段：`AgentLoop.kt:436-490`
- 缓存轨迹记录内联段：`AgentLoop.kt:496-515`
- 终止构造内联段：`AgentLoop.kt:534-593`
- 反思/笔记/恢复内联段：`AgentLoop.kt:595-659`
- 确认门辅助函数：`AgentLoop.kt:674-717`
- 已拆先例：`AgentLoopCache.kt:34-83`（快路径）、`AgentLoopCache.kt:89-141`（存轨迹）、`AgentLoopResults.kt:8-50`（结果/错误构造）
- 插件注入点（说明「新增应用不改通用层」已成立）：`AgentTools.kt:33-34`、`AgentTools.kt:52-53`、`AgentLoop.kt:175`
- 集成测试安全网：`core/src/test/kotlin/com/ohmytv/core/agent/AgentLoopTest.kt`（580 行，27 个用例）
