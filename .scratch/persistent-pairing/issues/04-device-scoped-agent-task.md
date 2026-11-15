# 04: Agent 任务挂到设备，断线不取消

**What to build:** 手机 A 让电视开始一个任务，随后锁屏断开；电视继续跑完，手机 A 重连后看到进度而不是「任务已取消：连接已断开」；此时手机 B 尝试下新任务得到「电视正在执行『手机 A』的任务」，并且手机 B 或电视本地都能取消该任务。

**Blocked by:** 02

**Status:** ready-for-agent

- [ ] `agentHandler.start` 与播放任务的作用域从连接改挂设备，连接断开不触发取消
- [ ] `TvAgentController.deviceTasks` 的键从 connectionId 改为设备 ID，成为真正的单任务槽
- [ ] `DEVICE_BUSY` 文案带占用设备名
- [ ] `ClientMessage.Cancel` 对任一已配对连接生效，作用于设备级任务；审计记录取消者设备名
- [ ] 危险动作确认请求仍只发给发起连接，电视本地确认并行等待；补一条测试锁死「不广播给其他连接」
- [ ] 单测覆盖：断线后任务继续、重连补齐状态、跨设备取消、跨设备确认被拒

## Comments
