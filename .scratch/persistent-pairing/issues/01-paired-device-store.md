# 01: 已配对设备的持久化存储

**What to build:** `core` 里有一套纯 JVM 的已配对设备模型与上限淘汰策略，`app` 里把它落盘到 Keystore 加密文件；重启进程后读回来，设备名、凭据、最近连接序号都还在，第 11 台进来时最久未连接的那台被移除。

**Blocked by:** None (can start immediately)

**Status:** resolved

- [x] `core` 新增 `PairedDevice`（设备 ID、设备名、凭据哈希、最近连接序号、配对时间）与 `PairedDeviceStore` 接口
- [x] `core` 新增纯逻辑的 `PairedDeviceRegistry`：容量 10、`touch` 分配单调递增序号、超限时被移除的是序号最小的那台
- [x] 序号单调递增且与真实时间无关，时钟回拨或电视长期断电不影响淘汰顺序
- [x] `testkit` 提供内存实现，JVM 测试可断言淘汰结果
- [x] `app` 提供 Keystore 加密实现，照抄 `app/src/main/kotlin/com/ohmytv/agent/settings/EncryptedProfileRepository.kt` 的模式，磁盘上不出现明文
- [x] 单测覆盖：超限淘汰、重复 `touch` 提升优先级、移除后重新配对、反序列化后序号保持递增

## Comments

### 2026-11-15

- `core` 新增 `com.ohmytv.core.pairing`：`PairedDevice`（id、name、credentialHash、lastConnectedSeq、pairedAtMillis）、`PairedDeviceStore`（load/save/clear）、`PairedDeviceSnapshot`（devices + lastIssuedSeq）与 `PairedDeviceRegistry`（list/register/touch/remove）。
- `PairedDeviceRegistry` 淘汰只看 `lastConnectedSeq`，`pairedAtMillis` 仅用于展示；`lastIssuedSeq` 随快照落盘，进程重启后序号继续递增，时钟回拨不影响淘汰顺序。
- `testkit` 新增 `InMemoryPairedDeviceStore`，`core` 测试依赖它断言淘汰结果（`core/build.gradle.kts` 补 `testImplementation(project(":testkit"))`）。
- `app` 新增 `EncryptedPairedDeviceStore`：注入 `SettingsStore` 与 `ProfileCipher`，另提供 `SharedPreferences` 构造走 `AndroidKeystoreSettingsCipher`（独立别名 `tv_agent_paired_device`）；磁盘上只有密文，单条解不开时只丢弃该设备。
- 测试：`core` 11 例（超限淘汰、重复 touch、移除后重新配对、重启后序号递增、时钟回拨、重复登记）、`app` 7 例（落盘不含明文、加解密往返、密文损坏只丢一条、损坏 JSON 备份、重启后序号递增）。
- 验证：`./gradlew :core:test :app:testDebugUnitTest` 通过。
- 未做：`TvAgentRuntime` 尚未装配该存储，配对与认证接线属于工单 02。
