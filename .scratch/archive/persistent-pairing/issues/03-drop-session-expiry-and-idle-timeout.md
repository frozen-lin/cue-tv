# 03: 停用会话过期与空闲超时，补上连接心跳

**What to build:** 手机放着一动不动超过 30 秒，连接不再被「连接超时，已关闭」踢掉；电视上长时间不操作之后再拿起手机，页面仍是 connected 状态，不需要重新扫码。

**Blocked by:** 02

**Status:** resolved

- [x] 删除 `WebSocketConnectionHandler` 里的 `WS_TIMEOUT_MILLIS` 空闲关闭分支与 `sessionExpired()` 主动踢人
- [x] `Pong` 帧计入活动时间，避免删掉空闲超时后僵死连接无人清理
- [x] 手机端 `web/src/api/ws.ts` 补 WS 心跳（周期发送），与指数退避重连配合
- [x] 保留首帧 5 秒认证超时、4401/1008 不重连的既有行为
- [x] 单测覆盖：长时间无业务帧连接仍存活、Ping 无回应时连接被清理、认证超时仍然生效

## Comments

### 2026-11-17

- 删除 `WS_TIMEOUT_MILLIS` 与 `keepAliveLoop` 里的空闲关闭分支：只要还有入站帧就不踢人，「手机放着不动 30 秒被踢」不再出现。
- 心跳改用应用协议，因为 Ktor 的 `DefaultWebSocketSession` 在 `runIncomingProcessor` 里就把原生 `Ping`/`Pong` 帧消耗掉了（`Frame.Pong -> pinger.value?.send(frame)`），`session.incoming` 只给业务帧，服务端在应用层看不到 Pong。协议新增 `ClientMessage.Ping`（`ping`）与 `ServerMessage.Pong`（`pong`），已同步 `web/src/api/protocol.ts`、`protocol/fixtures/protocol-contract.json` 与契约样本。
- 服务端判定：`lastActivityMillis` 改由注入的 `controller.clock` 刷新（任何入站帧，含 `ping`），`keepAliveLoop` 每 `webSocketHeartbeatIntervalMillis`（默认 20 秒）比较一次 `webSocketHeartbeatTimeoutMillis`（默认 60 秒，即 3 个心跳周期），超过即发 `Error("连接心跳超时，已关闭")` 并以 1001 关闭。阈值取 3 个周期是为了容忍浏览器后台定时器被节流一两拍。循环里仍每拍发一帧原生 Ping，只用于暴露 TCP 层断开，不参与判定。
- 手机端 `web/src/api/ws.ts`：连上后每 20 秒发一次 `ping`；任何服务端消息（含 `pong`）刷新最近应答时间，60 秒没有应答就 `close(1001)` 交给既有指数退避重连，避免页面停在假的 connected。`ping/pong` 不进日志与界面（`describeServerMessageForLog` 返回 null，`handleServerMessage` 忽略）。
- `classifyCloseEvent`：删掉已不会出现的 `1008` + 「连接超时」分支，补 `1001` + 心跳文案（可重连）与 `1013`（未认证配额满，可重连）文案；`4401`、`1008` 的「不重连」语义不变。
- 测试：新增 `server/src/test/kotlin/com/ohmytv/server/WebSocketHeartbeatTest.kt`（空闲靠心跳存活、心跳停止被 1001 清理），删掉 02 里按 30 天推进假时钟的旧用例（现在那种推进等价于心跳消失，已由新用例覆盖）；淘汰用例把心跳时限调大，避免假时钟推进干扰淘汰断言；首帧 5 秒认证超时保持原用例。前端 `ws.test.ts` 覆盖周期发送、消息刷新时限、超时主动断开，`protocol.test.ts` 覆盖 1001/1013 分类。
- 验证：`./gradlew :server:test :core:test -PskipWebBuild=true` 通过（server 241、core 873），`./gradlew :app:testDebugUnitTest -PskipWebBuild=true` 通过，`cd web && npm test` 通过（186 例），`npm run build` 通过。
- 未做：Agent 任务作用域（04）、电视端设备列表（05）、配对页设备名表单（06）。E2E 夹具 `web/e2e/fake-server.ts` 不拦截 WebSocket（全仓无 WS mock），因此无需同步。
