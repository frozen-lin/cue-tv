# 04: Agent 任务挂到设备，断线不取消

**What to build:** 手机 A 让电视开始一个任务，随后锁屏断开；电视继续跑完，手机 A 重连后看到进度而不是「任务已取消：连接已断开」；此时手机 B 尝试下新任务得到「电视正在执行『手机 A』的任务」，并且手机 B 或电视本地都能取消该任务。

**Blocked by:** 02

**Status:** resolved

- [x] `agentHandler.start` 与播放任务的作用域从连接改挂设备，连接断开不触发取消
- [x] `TvAgentController.deviceTasks` 的键从 connectionId 改为设备 ID，成为真正的单任务槽
- [x] `DEVICE_BUSY` 文案带占用设备名
- [x] `ClientMessage.Cancel` 对任一已配对连接生效，作用于设备级任务；审计记录取消者设备名
- [x] 危险动作确认请求仍只发给发起连接，电视本地确认并行等待；补一条测试锁死「不广播给其他连接」
- [x] 单测覆盖：断线后任务继续、重连补齐状态、跨设备取消、跨设备确认被拒

## Comments

### 2026-11-18

- 任务作用域新归属：`TvAgentController` 新增 `serviceScope`（`SupervisorJob + Dispatchers.Default`，生命周期等于进程），Agent 与播放任务的协程都挂在它上面；连接作用域只剩直控设备动作（`deviceJobs`）。连接退化为投递通道：`beginDeviceConnection` 多收一个 `send`（原始 `session.send`），`controller.sendToDevice(deviceId, msg)` 按设备解析到「当前连接」再投递，设备离线时静默丢弃。同一设备重连后，仍在跑的任务进度会自然发到新连接，而不只靠重连时的一次 `task_status` 补发。
- 单任务槽：`deviceTasks` 键改为设备 ID，但语义是**整台电视的单任务位**（`acquireDeviceTask` 在槽非空时一律返回 null），所以第二台设备下任务必然拿到 `DEVICE_BUSY`，而不是各跑一个。`DeviceTaskSlot` 同时是取消入口：任务启动后登记取消动作，取消请求早于登记到达时在登记处补执行，避免「没人能停」的窗口。
- 5 处忙碌文案统一走 `controller.deviceBusyMessage()`，带占用设备名（例如「电视正在执行「客厅手机」的任务，请稍后再试」）；设备名在 `deviceName()` 里过 `SensitiveTextRedactor` 后才进协议与审计。
- 取消：`ClientMessage.Cancel` → `controller.cancelActiveDeviceTask(canceller)`，任一已配对连接都能停；`handleCancel` 从连接反查设备名作为 `canceller`，新增 `AuditEventType.TASK_CANCELLED`（`detail` 为「由设备「卧室手机」取消」或「电视本地取消」）。Agent 的 `cancel()` 会先写 `cancelled` 任务状态再取消协程——协程被取消时不会走到结果分支，状态必须在取消侧写；播放取消由 `invokeOnCompletion` 的 `CancellationException` 分支写「播放任务已取消」。
- 吊销交叉态：`revokeDevice` 与满额淘汰共用 `retireDevice`，顺序是「先取消任务 → 断开连接 → 写 `DEVICE_REMOVED` 审计」，审计 detail 追加「已取消进行中的任务」。这条由 `DeviceTaskScopeTest` 的移除用例锁住。
- 确认隔离不变：确认请求仍只经发起设备当前连接的通道发出，`CompositeConfirmationGate` 在电视本地门缺失时直接判拒绝（因此「不广播」的用例必须注入本地确认门才能触发远程请求）。其他设备发 `confirm` 只查自己设备上的任务，拿不到 pending，返回 `NO_PENDING_CONFIRMATION`。
- 协议：`ServerMessage.TaskStatus` 新增可选字段 `ownerDeviceName`（已脱敏），重连时告诉其他设备「谁在跑」；同步 `web/src/api/protocol.ts`、`web/src/stores/connection/messages.ts`（任务卡片前缀「客厅手机」）与 `protocol/fixtures/protocol-contract.json`。`web/e2e/fake-server.ts` 不产出 `task_status`，无需改动。
- 重命名：`AgentCommandHandler` → `DeviceAgentTask`（职责从「连接的命令处理」变成「设备级任务」），确认门与提问门拆到 `commands/ConfirmationGates.kt`。
- 测试：新增 `server/src/test/kotlin/com/ohmytv/server/DeviceTaskScopeTest.kt`（断线续跑+重连补齐状态与设备名、跨设备 `DEVICE_BUSY`、跨设备取消+审计、跨设备确认被拒、移除设备先取消任务）；`PlaybackCommandTest` 的「连接关闭后播放编排被立即取消」改为断言任务槽仍被占用且从未被取消；`TvAgentControllerTest` 跟随 `beginDeviceConnection`/`acquireDeviceTask` 的签名变化。
- 验证：`./gradlew :server:test :core:test -PskipWebBuild=true` 通过（113 个测试类、1119 例、0 失败），`./gradlew :protocol:test -PskipWebBuild=true` 通过，`cd web && npm test` 通过（188 例）、`npx vue-tsc --noEmit` 通过。
- 未做：电视端设备列表（05）、配对页设备名表单（06）。手机在「等待确认」期间断线重连后无法再批准该次确认（请求只发给发起连接），只能等超时拒绝或由电视本地确认，这是 ADR-0011「确认请求不广播」的直接结果，未在本次放宽。
