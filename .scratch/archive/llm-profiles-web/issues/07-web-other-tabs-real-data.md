# 07: 控制、设备、日志页接真实数据

**What to build:** 把控制、设备和日志三个 Tab 从 mock 数据换成现有的 WebSocket 与 HTTP 接口，保持业务行为不变，只调整表现层与信息架构。

**Blocked by:** 02（前端构建接入）

**Status:** resolved

- [ ] 控制页发送、搜索、播放和 Agent 步骤接现有协议。
- [ ] 设备页状态、遥控、截图、UI dump 和媒体状态接现有协议。
- [ ] 日志页接消息记录。
- [ ] 断线与重连提示；空、加载、错误状态齐全。
- [ ] 不改变发送、搜索、播放、Agent 和设备控制的业务行为。

## Comments

- 暂无。

### 2026-11-08 集成收尾

- 分支 `ticket/07-web-other-tabs`（`201c29e`）已合入集成分支，合并提交 `a5b1830`。
- 验证：前端 72 条 Vitest、`npm run build`、`./gradlew :server:test`、`./gradlew :app:assembleDebug` 全部通过。
- 配置 Tab 仍为 mock，等待工单 06；未做真机验证（电视正在使用）。
