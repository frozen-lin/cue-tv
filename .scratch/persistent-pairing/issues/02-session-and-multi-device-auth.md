# 02: 会话与连接分离，多台设备可同时在线

**What to build:** 配对成功后手机拿到长期凭据，Cookie 不再 24 小时过期；第二台手机扫码不再被「已有其他设备正在控制电视」拒绝，两台能同时连上 `/ws`；未认证连接配额随已配对设备数推导，10 台冷启动不会溢出。

**Blocked by:** 01

**Status:** resolved

- [x] `core` 用 `PairedDeviceRegistry` 取代 `SessionStore` 与 `ControlSessionRegistry` 的单会话闸门，删除「不同会话直接拒绝」的分支
- [x] 保留同设备新连接顶替旧连接的行为（原来靠相同 `sessionId`，现在靠相同设备 ID）
- [x] `GET /?pair=` 改为两阶段：先渲染配对页，手机提交设备名后 `POST` 兑换，服务端签发长期凭据并下发 Cookie
- [x] Cookie 不再带 24 小时 `maxAge`，删除 `TvAgentConfig.sessionTtlMillis` 与相关校验
- [x] `UnauthenticatedConnectionLimiter` 的容量改为「已配对设备数 + 2」，不再写死 8
- [x] 设备名参与审计与 `DEVICE_BUSY` 提示的数据来源
- [x] 单测覆盖：两台设备同时连接、同设备第二连接顶替第一连接、满额第 11 台配对触发淘汰并断开被淘汰设备的连接、未认证配额随设备数变化

## Comments

### 2026-11-16

- `core` 新增 `DeviceConnectionRegistry`（设备级连接表：不同设备并发、同设备新连接顶替旧连接）与 `DeviceCredential`（32 字节随机凭据，服务端只存 SHA-256 摘要）；`PairedDeviceRegistry` 补 `find`（只读）与 `authenticate`（认证即提升排序）。`SessionStore`、`ControlSessionRegistry` 与 `SessionStoreTest` 删除。
- 配对两阶段：`GET /?pair=<token>` 只校验令牌并渲染 SPA 外壳（`PairingTokenStore.inspect` 不消费令牌）；新增 `POST /api/pair`，请求 `{token, deviceName}`，成功 200 `{deviceId, deviceName, credential}` 并下发 10 年有效的 HttpOnly `tv_session` Cookie（SameSite=Strict）。失败：400 请求体或设备名不合法，403 令牌无效/过期/已使用，429 触发按 IP 限流。
- 未认证连接配额改为「已配对设备数 + 2」：`UnauthenticatedConnectionLimiter` 容量改成 supplier，`TvAgentController.unauthenticatedConnectionCapacity()` 暴露读数；设备列表缓存延迟到首次使用（app 启动协程里 `refreshPairedDevices()`），避免主线程解密 Keystore。
- 淘汰与移除：第 11 台配对成功时最久未连接的设备被挤出登记簿，服务端按 `DeviceCloseReason.DEVICE_REMOVED`（4401）断开它的连接；同设备新连接顶替时旧连接立刻按 `SUPERSEDED`（1008）关闭。审计新增 `DEVICE_PAIRED` / `DEVICE_REMOVED`，detail 带设备名。
- 会话与任务上下文改用设备 ID：`AgentCommandHandler` 的 `conversationId` 是设备 ID，`agentTurns` 键语义随之改变（淘汰策略未动）；`TvConnectionState` 改为「任一设备在线即 CONNECTED，全部断开才 DISCONNECTED」。
- 给 03/04/05 的接缝：`pairedDevices: StateFlow<List<PairedDevice>>`（设备名 + 最近连接序号）、`revokeDevice(deviceId)`、`deviceForConnection(connectionId)`、`activeDeviceTaskOwner()`；`WS_TIMEOUT_MILLIS` 与空闲关闭保持原样留给 03。
- 未改协议：`ClientMessage.Auth(session)` 字段沿用，承载内容变为长期凭据，`web/src/api/protocol.ts` 与 `web/e2e/fake-server.ts` 无需同步；手机配对页与 `POST /api/pair` 的调用属于工单 06。
- 验证：`./gradlew :core:test :server:test -PskipWebBuild=true` 通过（core 873、server 240），`./gradlew :app:compileDebugKotlin :app:testDebugUnitTest -PskipWebBuild=true` 通过。
- 未做：电视端设备列表与淘汰提示 UI（05）、设备级任务槽（04）、空闲超时与 `WS_TIMEOUT_MILLIS` 删除（03）、手机配对页与「清除本机配对」（06）。

