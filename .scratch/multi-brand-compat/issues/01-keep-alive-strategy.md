# 01: 保活策略接口与状态字段

**What to build:** `core` 定义 `KeepAliveMode` 枚举与 `KeepAliveStrategy` 接口；`app` 提供默认 PiP 策略实现；`RuntimeStatus` 增 `keepAliveMode` 并在装配处填充。前台服务策略本轮只预留枚举。

**Blocked by:** 无

**Status:** resolved

- [x] `core/status` 或 `core/device` 新增 `KeepAliveMode` 枚举：`PIP`、`FOREGROUND_SERVICE`、`NONE`。
- [x] 定义 `KeepAliveStrategy` 接口：`fun mode(): KeepAliveMode`；`ensure` 不进入 `core`。
- [x] `RuntimeStatus` 增 `keepAliveMode: String?`。
- [x] `app` 新增 `PipKeepAliveStrategy`，`mode()` 返回 `PIP`，默认装配到 `TvAgentRuntime`。
- [x] `AndroidRuntimeStatusProvider` 填充 `keepAliveMode`。
- [x] `core` 单测：枚举与策略默认值/选择逻辑。
- [x] 按需更新根 `AGENTS.md` 的装配说明。

## Comments

### 2026-11-15 创建

来源：多品牌兼容架构设计。`core` 只持有模式，`ensure` 由 `app` 实现，保持 `core` 不依赖 Android。

### 2026-11-15 实现完成

提交：`7c34595`（`feat: 抽象保活策略并上报 keepAliveMode`）。`core` 新增 `KeepAliveMode`、`KeepAliveStrategy` 与 `keepAliveModeValue`，`RuntimeStatus.keepAliveMode` 默认空；`app` 新增 `PipKeepAliveStrategy` 并在 `TvAgentRuntime` 装配，状态快照填为 `"pip"`。`:core:test` 与 `:app:testDebugUnitTest` 通过。
