# 11: 插件工厂提供播放编排端口

**Type:** grilling
**Status:** resolved
**Blocked by:** 09

## Question

工单 02 决定 server 侧改为依赖 `PlaybackOrchestratorPort` 接口，但 `PlaybackOrchestrator` 仍在 `TvAgentRuntime` 装配时 `new`。ADR-0009 的终态是「新增应用只加插件、不改通用层」，因此播放编排器也应由插件提供（与工具、知识并列）。

需拍板的决策点：

1. `TvAppPlugin` 是否新增工厂方法（如 `playbackOrchestratorPort(...): PlaybackOrchestratorPort?`），由插件提供播放编排？
2. 若是，工厂方法的签名与依赖（是否需要 `device`、`searchGateway`、`clock`、`targetPackageName`）如何设计？
3. `TvAgentRuntime` 是否改为从 `activePlugin` 取 port，取不到则为 null（不再自己 `new`）？

## 背景

这是工单 02 的「终点」选项，预研建议留在 02 之后。依赖工单 09（TvAgentRuntime 装配拆分与 core 边界），因为工厂签名会影响装配方式与 `TvAppPlugin` 接口形状。

## Answer

### 决策（2026-11-14）

1. **`TvAppPlugin` 新增工厂方法**（Q1 a）：`playbackOrchestratorPort(deps): PlaybackOrchestratorPort?`，由插件提供播放编排（返回 null 表示该插件无播放能力）。
2. **工厂签名**（Q2 a）：接收 `PlaybackDependencies(device, searchGateway, clock, targetPackageName)` context，插件用它构造 port。
3. **`TvAgentRuntime` 改动**（Q3 a）：从 `activePlugin?.playbackOrchestratorPort(deps)` 取 port，取不到则 null；删除 `new PlaybackOrchestrator`。

### 影响

- 破坏性：中。触及 `TvAppPlugin`、`TvBoxPlugin`、`TvAgentRuntime` 装配。
- ADR-0009 终态：新增应用插件自带播放编排，通用层零改动。
- 与工单 09 的 `buildSearchAndPlayback` 工厂协同：工厂从 `activePlugin` 取 port。
