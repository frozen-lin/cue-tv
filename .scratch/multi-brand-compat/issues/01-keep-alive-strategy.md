# 01: 保活策略接口与状态字段

**What to build:** `core` 定义 `KeepAliveMode` 枚举与 `KeepAliveStrategy` 接口；`app` 提供默认 PiP 策略实现；`RuntimeStatus` 增 `keepAliveMode` 并在装配处填充。前台服务策略本轮只预留枚举。

**Blocked by:** 无

**Status:** ready-for-agent

- [ ] `core/status` 或 `core/device` 新增 `KeepAliveMode` 枚举：`PIP`、`FOREGROUND_SERVICE`、`NONE`。
- [ ] 定义 `KeepAliveStrategy` 接口：`fun mode(): KeepAliveMode`；`ensure` 不进入 `core`。
- [ ] `RuntimeStatus` 增 `keepAliveMode: String?`。
- [ ] `app` 新增 `PipKeepAliveStrategy`，`mode()` 返回 `PIP`，默认装配到 `TvAgentRuntime`。
- [ ] `AndroidRuntimeStatusProvider` 填充 `keepAliveMode`。
- [ ] `core` 单测：枚举与策略默认值/选择逻辑。
- [ ] 按需更新根 `AGENTS.md` 的装配说明。

## Comments

### 2026-11-15 创建

来源：多品牌兼容架构设计。`core` 只持有模式，`ensure` 由 `app` 实现，保持 `core` 不依赖 Android。
