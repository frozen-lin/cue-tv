# 无障碍优先承担高频动作

Status: accepted

ADR-0007 把观测切到无障碍后，按键、启动应用和滑动仍然每次经 Shizuku 起 shell 注入，真机上仍能感知到明显延迟。无障碍通道的 `performGlobalAction`、`startActivity` 和 `dispatchGesture` 都在进程内执行，毫秒级返回。我们决定：返回/主页、启动应用、滑动和坐标点击优先走无障碍；方向键仍由 Shizuku 注入，因为无障碍 API 无法注入任意 keycode；截图和媒体状态仍由 Shizuku 承担，前者需要 API 30+ 的 `takeScreenshot`，后者需要额外的媒体会话权限。

## Consequences

- BACK/HOME、启动应用、滑动和坐标点击从数百毫秒降到毫秒级；纯无障碍模式下也能完成点按和滑动。
- 滑动和坐标点击通过 `GestureDescription` 注入，依赖 API 24+，当前 `minSdk 26` 满足。
- 无障碍不可用时这些动作回退 Shizuku；方向键、截图和媒体状态在 Shizuku 不可用时返回结构化错误。
- 坐标点击不再要求 Shizuku，但受保护界面检查仍然优先于手势派发。
- ADR-0007 中“按键、启动应用、媒体状态和滑动仍由 Shizuku 承担”的结论被本 ADR 部分取代，观测优先的结论不变。

## Considered Options

- 保持 Shizuku 承担所有非观测动作：实现简单，但每次按键和滑动都要等待 shell 注入。
- 完全移除 Shizuku：方向键、截图和媒体状态失去实现基础。
- 无障碍优先 + Shizuku 兜底：兼顾速度与能力覆盖，是当前选择。
