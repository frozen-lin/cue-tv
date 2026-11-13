# 02: server 播放依赖抽象对称

**Type:** grilling
**Status:** resolved

## Question

`TvAgentController`（`server/TvAgentController.kt:23,114`）与 `PlaybackCommandHandler`（`server/commands/PlaybackCommandHandler.kt:11,39`）的构造参数类型是具体的 `PlaybackOrchestrator`，而同层的 `SearchGateway` 走的是 `core/search` 通用接口。抽象不对称：搜索用接口、播放用具体类。

需拍板的决策点：

1. server 公开面是否改为依赖 `PlaybackRunner`（`core/playback` 接口）而非具体 `PlaybackOrchestrator`？
2. `PlaybackRunner` 接口是否足以覆盖命令层所需（选卡、选集、起播、换源、取消）？若不够，缺口是什么？
3. `PlaybackOrchestrator` 是否只在 `TvAgentRuntime` 装配时构造、以接口注入？

## 背景

违反「server 不依赖应用专属实现」。新增第二个应用插件时，若其播放编排不是 `PlaybackOrchestrator`，server 命令层就要改。与 ADR-0009 的应用插件化方向一致。

## Answer

### 决策（2026-11-13）

1. **新增宽接口 `PlaybackOrchestratorPort`**（`core/playback`）：方法集为 `play(request, cachedSearch, isActive, onProgress): PlaybackResult`。命令层依赖它。
2. **`PlaybackRunner` 保留作 Agent 窄接口**（`play(request, isActive)`）；`PlaybackOrchestrator` 实现两者。
3. **`TvAgentController` 不再持有具体类**：删掉 `playbackOrchestrator: PlaybackOrchestrator?` 参数，改持有 `PlaybackOrchestratorPort?`（宽接口）+ 保留 `playbackRunner: PlaybackRunner?`（窄接口）；`playbackRunner` 缺省时从 port 包装。
4. **`PlaybackCommandHandler` 改依赖 `PlaybackOrchestratorPort`**。
5. **`PlaybackOrchestrator` 仍在 `TvAgentRuntime` 装配时构造，以接口注入**。

### 范围边界

- 本工单只做 server 侧对称化，不做「插件工厂提供 `PlaybackOrchestratorPort`」（那是 ADR-0009 终态，会连带改 `TvAppPlugin` 接口形状），留后续工单 11（blocked by 09）。

### 影响

- 破坏性：中。触及 `TvAgentController`、`PlaybackCommandHandler`、`WebSocketConnectionHandler`、`TvAgentRuntime` 装配、server 测试。
- 新增：`core/playback/PlaybackOrchestratorPort.kt`。
- 与 `SearchGateway` 的抽象对称：搜索用接口，播放也用接口。
