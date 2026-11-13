# 系统设计重构实施计划

输入：`map.md` 与 `issues/01..13`。标尺：通用化（新增第二个目标应用不改通用层）。

## 集成分支

`refactor/system-design`（基于 `ae6e066`）。子智能体在独立 worktree 中开发，按波次合并。

## 波次与车道

| 波次 | 车道 | 工单 | 主要文件 |
| --- | --- | --- | --- |
| W1 | P1 | 01、10、13 | `core/apps/**`、`core/settings/TargetAppDetector.kt`、`core/cache/*`、`server/TvAgentConfig.kt`、`app/TvAgentRuntime.kt`、`app/AndroidRuntimeStatusProvider.kt` |
| W1 | B | 06、07 | `core/agent/AgentLoop.kt` 及新拆分文件、`core/device/*`、`core/agent/tools/*`、`server/commands/DeviceCommandHandler.kt`、`docs/adr/0007` |
| W1 | C | 08 | `protocol/**`、`web/src/api/protocol.ts`、`web/src/lib/protocol.ts`、`web/src/stores/connection/messages.ts`、`web/e2e/fake-server.ts` |
| W2 | D | 03、04 | `core/agent/tools/*`、`core/agent/AgentExecutor.kt`、`core/agent/DangerousActionClassifier.kt`、`core/cache/TaskCacheRecorder.kt`、`core/agent/AgentLoopCache.kt`、`core/apps/TvAppPlugin.kt` |
| W2 | E | 02、09 | `core/playback/*`、`core/apps/tvbox/playback/PlaybackOrchestrator.kt`、`server/TvAgentController.kt`、`server/commands/PlaybackCommandHandler.kt`、`server/ws/WebSocketConnectionHandler.kt`、`app/TvAgentRuntime.kt`、`app/confirmation/*`、`app/NetworkAddress.kt`、`app/QrCode.kt`、`docs/adr/0010` |
| W3 | F | 05、11 | `core/device/SensitiveTextRedactor.kt`、新增 `SensitiveFieldRegistry`、`core/status/RuntimeStatus.kt`、`server/commands/SearchCommandHandler.kt`、`core/apps/TvAppPlugin.kt`、`core/apps/tvbox/playback/PlaybackOrchestrator.kt` |
| W3 | G | 12 | `web/views/*`、`web/api/*`、新增插件能力路由、`web/e2e/*` |

## 关键约束

- 一个文件只有一个车道写；跨车道调用点由后一波次车道适配。
- `TvAppPlugin.kt` / `TvBoxPlugin.kt` 由 P1 先定基础契约，后续车道追加。
- `TvAgentRuntime.kt` 由 P1（检测）→ E（装配拆分）→ F（工厂）逐波收敛。
- `AgentLoop.kt` 由 B 独占（06 拆分 + 07 语义）。
- `web/src/api/protocol.ts` 由 C 独占，G 只消费。
- 兼容性：接口新增参数一律带默认值，避免波次内调用点大面积冲突。

## 验证

每波合并后运行 `./gradlew :core:test :server:test :app:testDebugUnitTest` 与 `web` 的 `npm test`、`npm run build`。
