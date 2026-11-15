# 01: 已配对设备的持久化存储

**What to build:** `core` 里有一套纯 JVM 的已配对设备模型与上限淘汰策略，`app` 里把它落盘到 Keystore 加密文件；重启进程后读回来，设备名、凭据、最近连接序号都还在，第 11 台进来时最久未连接的那台被移除。

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] `core` 新增 `PairedDevice`（设备 ID、设备名、凭据哈希、最近连接序号、配对时间）与 `PairedDeviceStore` 接口
- [ ] `core` 新增纯逻辑的 `PairedDeviceRegistry`：容量 10、`touch` 分配单调递增序号、超限时被移除的是序号最小的那台
- [ ] 序号单调递增且与真实时间无关，时钟回拨或电视长期断电不影响淘汰顺序
- [ ] `testkit` 提供内存实现，JVM 测试可断言淘汰结果
- [ ] `app` 提供 Keystore 加密实现，照抄 `app/src/main/kotlin/com/ohmytv/agent/settings/EncryptedProfileRepository.kt` 的模式，磁盘上不出现明文
- [ ] 单测覆盖：超限淘汰、重复 `touch` 提升优先级、移除后重新配对、反序列化后序号保持递增

## Comments
