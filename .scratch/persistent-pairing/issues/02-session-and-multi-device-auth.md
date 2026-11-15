# 02: 会话与连接分离，多台设备可同时在线

**What to build:** 配对成功后手机拿到长期凭据，Cookie 不再 24 小时过期；第二台手机扫码不再被「已有其他设备正在控制电视」拒绝，两台能同时连上 `/ws`；未认证连接配额随已配对设备数推导，10 台冷启动不会溢出。

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] `core` 用 `PairedDeviceRegistry` 取代 `SessionStore` 与 `ControlSessionRegistry` 的单会话闸门，删除「不同会话直接拒绝」的分支
- [ ] 保留同设备新连接顶替旧连接的行为（原来靠相同 `sessionId`，现在靠相同设备 ID）
- [ ] `GET /?pair=` 改为两阶段：先渲染配对页，手机提交设备名后 `POST` 兑换，服务端签发长期凭据并下发 Cookie
- [ ] Cookie 不再带 24 小时 `maxAge`，删除 `TvAgentConfig.sessionTtlMillis` 与相关校验
- [ ] `UnauthenticatedConnectionLimiter` 的容量改为「已配对设备数 + 2」，不再写死 8
- [ ] 设备名参与审计与 `DEVICE_BUSY` 提示的数据来源
- [ ] 单测覆盖：两台设备同时连接、同设备第二连接顶替第一连接、满额第 11 台配对触发淘汰并断开被淘汰设备的连接、未认证配额随设备数变化

## Comments
