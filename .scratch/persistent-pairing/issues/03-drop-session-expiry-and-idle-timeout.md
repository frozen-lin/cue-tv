# 03: 停用会话过期与空闲超时，补上连接心跳

**What to build:** 手机放着一动不动超过 30 秒，连接不再被「连接超时，已关闭」踢掉；电视上长时间不操作之后再拿起手机，页面仍是 connected 状态，不需要重新扫码。

**Blocked by:** 02

**Status:** ready-for-agent

- [ ] 删除 `WebSocketConnectionHandler` 里的 `WS_TIMEOUT_MILLIS` 空闲关闭分支与 `sessionExpired()` 主动踢人
- [ ] `Pong` 帧计入活动时间，避免删掉空闲超时后僵死连接无人清理
- [ ] 手机端 `web/src/api/ws.ts` 补 WS 心跳（周期发送），与指数退避重连配合
- [ ] 保留首帧 5 秒认证超时、4401/1008 不重连的既有行为
- [ ] 单测覆盖：长时间无业务帧连接仍存活、Ping 无回应时连接被清理、认证超时仍然生效

## Comments
