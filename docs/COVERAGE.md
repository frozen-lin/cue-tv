# 覆盖率报告

日期：2026-11-14（系统设计重构后）

## 命令

```bash
./gradlew :core:jacocoTestReport :server:jacocoTestReport
./gradlew :app:jacocoTestReport
```

报告位置：

- core：`core/build/reports/jacoco/test/html/index.html`
- server：`server/build/reports/jacoco/test/html/index.html`
- app：`app/build/reports/jacoco/jacocoTestReport/html/index.html`

## 测试数量（2026-11-14）

| 模块 | 测试数 | 失败 | 错误 | 跳过 |
| --- | --- | --- | --- | --- |
| core | 807 | 0 | 0 | 0 |
| server | 236 | 0 | 0 | 0 |
| protocol | 4 | 0 | 0 | 0 |
| app | 109 | 0 | 0 | 0 |

以上均为 JVM 单元测试，不包含仪器测试或真机测试。

## 数字（2026-11-14）

| 模块 | 行覆盖 | 指令覆盖 | 分支覆盖 |
| --- | --- | --- | --- |
| core | 7225/8003 = **90.3%** | 53013/61106 = 86.8% | 3698/5312 = 69.6% |
| server | 2047/2301 = **89.0%** | 14265/19516 = 73.1% | 901/1344 = 67.0% |
| core + server | 9272/10304 = **90.0%** | 67278/80622 = 83.4% | 4599/6656 = 69.1% |
| app（排除胶水层与装配根后） | 500/834 = **60.0%** | 2724/5204 = 52.3% | 285/486 = 58.6% |

## 历史记录

### 2026-11-08（工单 08 复测，重构前）

| 模块 | 测试数 | 行覆盖 |
| --- | --- | --- |
| core | 657 | 6508/7254 = 89.7% |
| server | 206 | 1959/2214 = 88.5% |
| app | 未重跑 | 486/953 = 51.0%（排除胶水层） |

### 2026-11-08（工单 03-07 基线）

| 模块 | 测试数 | 行覆盖 |
| --- | --- | --- |
| core | 543 | 5855/6580 = 89.0% |
| server | 157 | 1630/1845 = 88.3% |
| app | 87 | 486/953 = 51.0%（排除胶水层） |

## 排除项

### app 模块

`app` 的 JaCoCo 报告排除 Android 胶水层，避免把无法在 JVM 单测中执行的生命周期与装配代码算入逻辑覆盖率。排除规则使用不带点的通配符，确保同时覆盖 Kotlin 生成的 `$Companion` 与 lambda 内部类：

- `MainActivity`、`SettingsActivity`、`ConfirmationActivity`。
- `TvAgentService`、`BootCompletedReceiver`、`TvAccessibilityService`。
- `ConfirmationPanelView`、`AccessibilityOverlayConfirmationUi`、`FallbackConfirmationUi`、`AndroidTvConfirmationUi`。
- `TvAgentRuntime`：装配根只做 wiring，依赖 `Context`、`PackageManager` 与系统服务，属于胶水层；工单 09 已把其中的纯逻辑下沉到 core。
- `MainActivity` 的「已配对设备」区域与「取消任务」入口：只负责把 `buildPairedDeviceList`、`buildLocalCancelEntry` 的结果塞进控件，判定逻辑已在 server/app 的纯函数里，随 `MainActivity` 一起排除。
- 生成类 `R`、`BuildConfig`。

排除后 app 行覆盖为 60.0%，达到规格中 app 逻辑层 50% 的目标。

### core / server

core 与 server 未排除生产类；测试本身不计入覆盖率。

### 持久配对与多设备连接新增模块

本次改动新增或改写的模块仍按上面的口径统计，未新增任何排除项：

- `core/pairing/`：`PairedDeviceStore`、`PairedDeviceRegistry`、`DeviceCredential`、`PairingUrl` 由 core JVM 测试覆盖（`PairedDeviceRegistryTest`、`PairedDeviceAuthenticationTest`、`PairingUrlTest`、`InMemoryPairedDeviceStore` 夹具），计入 core 行覆盖。`PairingTokenStore` 的行为由 server 的 `PairingTokenStoreTest` 覆盖，那份测试不计入 core 的行覆盖。
- `core/session/DeviceConnectionRegistry`：设备级连接表，由 `DeviceConnectionRegistryTest` 覆盖。
- `server` 侧的 `TvAgentController` 配对/连接/任务槽逻辑、`DeviceAgentTask`、`DeviceTaskSlot`、`buildLocalCancelEntry`：由 `TvAgentControllerTest`、`DeviceTaskScopeTest`、`LocalCancelEntryTest`、`TvAgentServerTest`、`OfflineE2E*` 覆盖，计入 server 行覆盖。
- `app/ui/PairedDeviceList`：纯函数，计入 app 逻辑覆盖率（不在排除清单里），由 `PairedDeviceListTest` 覆盖。

本次收尾修复没有重跑覆盖率报告，数字仍按 2026-11-14 基线口径，不额外声明新数字。

## 未覆盖部分

app 中仍未覆盖的主要是依赖 Android 框架、无法在纯 JVM 单测中执行的适配层：

- `ShizukuStatusMonitor`、`ShizukuShellRunner`、`ShizukuProcessHandle`、`AndroidVolumeReader`。
- `NetworkAddressMonitor` 的 `ConnectivityManager` 回调（IP 变化判定逻辑已下沉 `core/net/IpChangeTracker`）。
- `AndroidKeystoreSettingsCipher`、`AndroidAppPackageProvider`。
- `AndroidAccessibilityNode`、`ServiceAccessibilitySession`。
- `BitmapBlackScreenDetector` 的 `BitmapFactory` 解码路径、`QrCodeBitmap.generate` 的 Bitmap 包装。
- `AndroidRuntimeStatusProvider` 的 Android `Context` 构造函数。

这些类需要 Robolectric、仪器测试或真机才能执行；本次约束禁止设备操作，因此未纳入 JVM 覆盖率目标。原属 app 的纯逻辑已下沉到 core：`ConfirmationStateMachine`、`NetworkAddress`、`QrCodeMatrix`，由 core 测试覆盖。

## 结论

- core：行覆盖 90.3%，达到 85% 目标。
- server：行覆盖 89.0%，达到 85% 目标。
- core + server：行覆盖 90.0%，达到总体 80% 目标。
- app：排除 Activity/Service/Receiver/UI 胶水层与装配根后行覆盖 60.0%，达到 50% 目标。不应把该数字表述为模块整体覆盖率。
- core + server 分支覆盖为 69.1%，低于行覆盖；本规格以行覆盖率作为验收指标，分支覆盖作为后续改进项。

## 后续项

1. 电视恢复后补充真机/仪器测试，覆盖 Activity、Service、Shizuku 通道、Keystore 和网络监听。
2. 在允许模拟器的 CI 环境中引入 Robolectric，提升 app 胶水层覆盖率。
3. 针对分支覆盖较低的类补充边界测试，重点包括确认门、换源超时和配置错误路径。
