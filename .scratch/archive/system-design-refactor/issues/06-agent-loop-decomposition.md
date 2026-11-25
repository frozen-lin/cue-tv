# 06: AgentLoop 状态机拆分

**Type:** grilling
**Status:** resolved

## Question

`AgentLoop`（`core/agent/AgentLoop.kt`，全文 795 行）的 `execute()` 单函数约 540 行（131–672），内联了缓存查找、白名单弹窗关闭、规划、决策、危险动作分类、确认门、执行、重新观测、Reflector、记忆更新、缓存记录、审计、进度上报。状态机（快/慢路径、恢复、回退、连续失败）集中在一个可变执行上下文里。

需拍板的决策点：

1. 拆分的边界是什么：按「快/慢路径」「危险分类/确认门/Reflector/记忆」抽成独立组件，还是显式状态机？
2. 拆到多细，兼顾 `AGENTS.md` 的 200–400 行/文件约定与 `AgentLoopCache`/`AgentLoopResults` 已拆出的先例？
3. 拆分后哪些段落可以独立单测？

## 背景

god-class 是「新增应用不改通用层」的物理障碍：新插件工具要插进 540 行单函数里。可维护性与可测试性双损，且逼近项目自设 800 行上限。

## Answer

### 决策（2026-11-14）

1. **按职责组件化拆分**（Q1 b）：抽 `AgentExecutionContext`（收拢 `178-214` 的共享可变变量），主循环逐段提取 `LoopGuard`（`277-291` 守卫）、`DangerGate`（`436-490` 危险分类+确认门）、`PopupCloseStep`（`293-341`）、`TrajectoryRecorder`（`496-515`）、`TerminalBuilder`（`534-593`）、`StepPostProcessor`（`595-659`）。每个 handler 落在 200-400 行、可独立单测。
2. **落地顺序**（Q2 a）：(1) 抽 `AgentExecutionContext`（纯重构，不改行为）；(2) 顶层拆快路径；(3) 逐段提取 handler；(4) 每步补独立单测（复用 `testkit`）。`AgentLoopTest.kt` 作为安全网。
3. **事实澄清**：插件注入已通过 `AgentTools.activePlugin` 解耦（`AgentTools.kt:33-34`、`AgentLoop.kt:175`），新增应用插件不需要改 `execute()`；本工单价值是可维护性/可测试性，不是通用化。

### 影响

- 破坏性：中偏高。语义等价，可逐段提交，`AgentLoopTest`（580 行）全程绿灯。
- 不选显式状态机（方案 C）：当前慢路径转移线性，显式状态机收益不成比例。

## Comments

### 2026-11-17 追加：评估「引入 Koog 框架」

复评是否引入 JetBrains/koog（JVM agent 框架）替换手写编排：

- 现状：`core/agent/` 已按本工单拆为 26 文件 3549 行，`AgentLoop.kt` 主循环 383 行，领域逻辑均已抽为独立组件。
- 结论：不引入。Koog 的 graph/strategy 本质是显式状态机，与本工单「不用显式状态机」的结论冲突；其 planner/RAG/MCP/Ktor 集成均为 beta，且无法覆盖危险确认门、脱敏、快路径、双通道网关等领域逻辑。
- 若后续「不优雅」指向领域逻辑与循环耦合，解法是继续抽领域组件，而非换框架。
