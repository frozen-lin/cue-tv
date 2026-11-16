# 05: 电视端已配对设备管理

**What to build:** 电视主页二维码页下方列出当前已配对的手机（设备名 + 最近连接时间），每项可单独移除；发生自动淘汰时同一区域显示一条移除记录。列表随配对与移除实时刷新，画中画状态下不展示。

**Blocked by:** 02

**Status:** resolved

- [x] 主页新增已配对设备列表，数据来自 `TvAgentController` 的设备状态流
- [x] 每项提供移除动作，移除后该设备的下一条请求被拒绝并要求重扫
- [x] 满 10 台时新配对成功产生一条「已自动移除最久未连接的『X』」记录，仅展示、不弹窗、不需交互
- [x] 画中画窗口不显示设备列表与二维码（延续现有 PiP 隐藏策略）
- [x] 列表为空时显示引导文案，不留空白区域
- [ ] 真机核对：两台手机配对、移除其一、第 11 台配对触发淘汰，三处 UI 均正确（待真机验证）

## Comments

### 2026-11-19

- 数据来源：`TvAgentController.pairedDevices`（已有）与新增的 `TvAgentController.autoEvictionNotice: StateFlow<AutoEvictionNotice?>`。后者在满额淘汰分支（`redeemPairing` 的 `registration.evicted` 处）写入，名字已经过 `SensitiveTextRedactor`；手动移除不写这条流，新淘汰覆盖旧记录，不落盘。
- 展示逻辑抽成纯函数 `app/.../ui/PairedDeviceList.kt` 的 `buildPairedDeviceList(devices, autoEvictionNotice, zone)`：按 `lastConnectedSeq` 倒序（最近连接在前）、设备名再过一次脱敏器、`pairedAtMillis` 按本地时区格式化为 `MM-dd HH:mm`。`MainActivity` 只负责把字段塞进控件。
- 时间戳口径：`PairedDevice` 里唯一的时间戳是 `pairedAtMillis`（类注释写明「只用于电视端展示，不参与任何判断」），ADR-0011 规定排序键用连接序号而非时间。因此行文案是「设备名 · 配对于 MM-dd HH:mm」，而「最近连接」的信息由排序体现，未给 `PairedDevice` 加新字段。
- UI 结构：设备区域插在主页右侧信息栏底部（`lastTextView` 之后）：区块标题 → 每台设备一行（状态卡片 + 「移除」按钮）→ 最后一条自动淘汰记录。列表为空时只显示引导文案「还没有已配对设备，用手机扫描二维码即可配对」。
- D-pad 路径：「设置与自检」按钮往下 → 第一行的「移除」→ 逐行向下 → 最后一行之后是淘汰记录（不可聚焦）。列表重建时按原行序把焦点放回，移除后焦点落到相邻行；清空后焦点交给「设置与自检」，不留死角。内容未变时不重建，避免刷新抢焦点。
- 移除：`TvAgentController.revokeDevice(deviceId)` 放到 IO 线程（要读写 Keystore 加密文件），吊销后该设备凭据立即失效、连接被 4401 断开，手机侧进入重新扫码流程。
- 画中画：设备区域在 `contentRoot` 内，沿用 `applyPipAppearance` 的 `contentRoot.visibility = INVISIBLE`，PiP 下与二维码一同隐藏，未新增分支。
- 测试：新增 `app/src/test/.../ui/PairedDeviceListTest.kt`（排序、脱敏、时间格式化、空列表、淘汰记录带出）；`TvAgentControllerTest` 补「自动淘汰留下可展示记录」「手动移除不产生记录」「新记录覆盖旧记录」；`TvAgentServerTest` 补「电视端移除设备后它的下一次连接被拒绝」（4401）。
- 验证：`./gradlew :app:testDebugUnitTest :server:test -PskipWebBuild=true` 通过（app 123 例、server 250 例，0 失败）。
- 待真机验证（本机无法执行）：两台手机同时配对后电视主页列表出现两行；点「移除」后该手机下一次请求被 4401 拒绝并提示重扫；第 11 台配对成功后出现「已自动移除最久未连接的『X』」且无弹窗；画中画窗口内看不到设备列表与二维码。
- 未做：手机端远程设备管理与解绑（06）；给 `PairedDevice` 加「最近连接时间戳」（会改动 01 的存储快照格式，本次未纳入）。

### 2026-11-20（收尾修复）

- 行文案改为「设备名 · 配对时间 MM-dd HH:mm」：`PairedDevice` 只有 `pairedAtMillis` 一个时间戳，没有「最近连接时间」可用，所以明确按配对时间措辞，不把配对时间说成最近连接。列表仍按 `lastConnectedSeq` 倒序，「最近连接」的信息由排序体现；要给 `PairedDevice` 加最近连接时间戳需改动 01 的存储快照格式，不在收尾范围内。
- 电视主页新增本地取消入口（`MainActivity` 的「取消任务」按钮）：只在设备级任务槽被占用时出现，走与手机端相同的 `TvAgentController.cancelActiveDeviceTask(canceller = null)`，审计写「电视本地取消」；入口可见性由纯函数 `buildLocalCancelEntry`（`server/.../DeviceTask.kt`）推导，`LocalCancelEntryTest` 与 `TvAgentControllerTest` 覆盖。

### 2026-11-16（真机补验）

- 两台实体手机配对后主页确实出现两行；逐个点「移除」后两行消失、列表回空态，审计有两条 `device_removed`，被移除手机显示「本机已被电视移除，请重新扫码」。
- 第 11 台淘汰用配对接口脚本触发（非 11 部实体手机）：审计记录「设备数量超出上限」，主页出现「已自动移除最久未连接的『X』」；再配第 12 台时被淘汰设备的旧凭据连 `/ws` 得到 4401。
- 仍未做：画中画窗口内设备列表与二维码的视觉核对；11 部实体手机逐个扫码。

### 2026-11-16（UI 改版）

- 主页平铺列表改为单个入口按钮（设备数 + 最近一台配对时间）；新增全屏管理页 `PairedDeviceManagerView`，两列设备卡片、自动淘汰记录置顶，`MainActivity` 从 701 行降到 660 行。
- 移除改为确认弹窗，默认焦点在「取消」；真机核对了入口、管理页、返回键、取消与确认移除五条路径，均通过。
- 管理页挂在主页内容根下，画中画时随之隐藏；这一条只是结构保证，未单独做画中画视觉核对。

