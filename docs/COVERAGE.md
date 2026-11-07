# 覆盖率报告

日期：2026-11-08

## 命令

```bash
./gradlew :core:jacocoTestReport :server:jacocoTestReport
./gradlew :app:jacocoTestReport
```

报告位置：

- core：`core/build/reports/jacoco/test/html/index.html`
- server：`server/build/reports/jacoco/test/html/index.html`
- app：`app/build/reports/jacoco/jacocoTestReport/html/index.html`

## 测试数量

| 模块 | 测试数 | 失败 | 错误 | 跳过 |
| --- | --- | --- | --- | --- |
| core | 543 | 0 | 0 | 0 |
| server | 157 | 0 | 0 | 0 |
| app | 87 | 0 | 0 | 0 |
| 合计 | 787 | 0 | 0 | 0 |

以上均为 JVM 单元测试，不包含仪器测试或真机测试。

## 数字

| 模块 | 行覆盖 | 指令覆盖 | 分支覆盖 |
| --- | --- | --- | --- |
| core | 5855/6580 = **89.0%** | 43962/51379 = 85.6% | 2982/4438 = 67.2% |
| server | 1630/1845 = **88.3%** | 10443/13865 = 75.3% | 701/1023 = 68.5% |
| core + server | 7485/8425 = **88.8%** | 54405/65244 = 83.4% | 3683/5461 = 67.4% |
| app（排除胶水层后） | 486/953 = **51.0%** | 2881/6110 = 47.2% | 287/558 = 51.4% |

## 排除项

### app 模块

`app` 的 JaCoCo 报告排除 Android 胶水层，避免把无法在 JVM 单测中执行的生命周期代码算入逻辑覆盖率。排除规则使用不带点的通配符，确保同时覆盖 Kotlin 生成的 `$Companion` 与 lambda 内部类：

- `MainActivity`、`SettingsActivity`、`ConfirmationActivity`。
- `TvAgentService`、`BootCompletedReceiver`、`TvAccessibilityService`。
- `ConfirmationPanelView`、`AccessibilityOverlayConfirmationUi`、`FallbackConfirmationUi`、`AndroidTvConfirmationUi`。
- 生成类 `R`、`BuildConfig`。

排除胶水层后，app 行覆盖为 51.0%，达到规格中 app 逻辑层 50% 的目标。

app 中可在 JVM 测试的逻辑类覆盖情况示例：

| 类 | 行覆盖 |
| --- | --- |
| `ConfirmationStateMachine` | 24/25 = 96.0% |
| `UiTreeSnapshotter` | 60/65 = 92.3% |
| `FileAuditLogger` | 53/57 = 93.0% |
| `AccessibilityDeviceGateway` | 140/163 = 85.9% |
| `EncryptedSettingsRepository` | 38/45 = 84.4% |
| `TvConfirmationGate` | 17/21 = 81.0% |
| `QrCode` | 16/20 = 80.0% |
| `NetworkAddress` | 18/24 = 75.0% |
| `SharedPreferencesSettingsStore` | 10/10 = 100% |

### core / server

core 与 server 未排除生产类；测试本身不计入覆盖率。

## 未覆盖部分

app 中仍未覆盖的主要是依赖 Android 框架、无法在纯 JVM 单测中执行的适配层：

- `TvAgentRuntime` 的初始化装配与 `TvAgentService` 生命周期回调。
- `ShizukuStatusMonitor`、`ShizukuShellRunner`、`ShizukuProcessHandle`、`AndroidVolumeReader`。
- `NetworkAddressMonitor` 的 `ConnectivityManager` 回调。
- `AndroidKeystoreSettingsCipher`、`AndroidAppPackageProvider`。
- `AndroidAccessibilityNode`、`ServiceAccessibilitySession`。
- `BitmapBlackScreenDetector` 的 `BitmapFactory` 解码路径、`QrCode.generate` 的 Bitmap 包装。
- `AndroidRuntimeStatusProvider` 的 Android `Context` 构造函数。

这些类需要 Robolectric、仪器测试或真机才能执行；本次约束禁止设备操作，因此未纳入 JVM 覆盖率目标。纯逻辑部分已抽到 `BitmapBlackScreenDetectorKt.averageLuminance`、`QrPixelMatrix`、`AndroidRuntimeStatusProvider` 主构造函数等可测入口，并由 JVM 测试覆盖。

## 结论

- core：行覆盖 89.0%，达到 85% 目标。
- server：行覆盖 88.3%，达到 85% 目标。
- core + server：行覆盖 88.8%，达到总体 80% 目标。
- app：排除 Activity/Service/Receiver/UI 胶水层后行覆盖 51.0%，达到 50% 目标；不应把该数字表述为模块整体覆盖率。包含胶水层时 app 原始行覆盖为 44.6%（486/1090）。
- 分支覆盖整体约 67.4%，低于行覆盖；本规格以行覆盖率作为验收指标，分支覆盖作为后续改进项。

## 后续项

1. 电视恢复后补充真机/仪器测试，覆盖 Activity、Service、Shizuku 通道、Keystore 和网络监听。
2. 在允许模拟器的 CI 环境中引入 Robolectric，提升 app 胶水层覆盖率。
3. 针对分支覆盖较低的类补充边界测试，重点包括确认门、换源超时和配置错误路径。
