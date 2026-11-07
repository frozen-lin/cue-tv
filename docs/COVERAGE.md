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

## 数字

| 模块 | 行覆盖 | 指令覆盖 | 分支覆盖 |
| --- | --- | --- | --- |
| core | 5650/6335 = **89.2%** | 42749/49803 = 85.8% | 2857/4234 = 67.5% |
| server | 1474/1678 = **87.8%** | 9520/12930 = 73.6% | 663/981 = 67.6% |
| core + server | 7124/8013 = **88.9%** | 52269/62733 = 83.3% | 3520/5215 = 67.5% |
| app（排除胶水层后） | 354/1052 = **33.7%** | 2001/6764 = 29.6% | 219/606 = 36.1% |

## 排除项

### app 模块

`app` 的 JaCoCo 报告排除了 Android 胶水层，避免把无法在 JVM 单测中执行的生命周期代码算入逻辑覆盖率：

- `MainActivity`、`SettingsActivity`、`ConfirmationActivity`。
- `TvAgentService`、`BootCompletedReceiver`、`TvAccessibilityService`。
- 确认层 View、无障碍 Overlay、全屏确认 UI。
- 生成类 `R`、`BuildConfig`。

app 中可在 JVM 测试的逻辑类覆盖情况示例：

| 类 | 行覆盖 |
| --- | --- |
| `ConfirmationStateMachine` | 24/25 = 96.0% |
| `UiTreeSnapshotter` | 60/65 = 92.3% |
| `FileAuditLogger` | 53/57 = 93.0% |
| `EncryptedSettingsRepository` | 38/45 = 84.4% |
| `AccessibilityDeviceGateway` | 130/159 = 81.8% |
| `TvConfirmationGate` | 13/21 = 61.9% |

### core / server

core 与 server 未排除生产类；测试本身不计入覆盖率。

## 结论

- 核心模块 core：行覆盖 89.2%，达到 85% 目标。
- 核心模块 server：行覆盖 87.8%，达到 85% 目标。
- 核心模块合计：行覆盖 88.9%，达到总体 80% 目标。
- app 模块：排除已列出的胶水层后行覆盖 33.7%，未达到 85%。原因是 app 仍有大量 Shizuku、Keystore、网络监听和运行时装配代码依赖 Android 框架；这些代码需要 Robolectric、仪器测试或真机才能执行，而本次约束禁止设备操作。app 中可 JVM 测试的逻辑类覆盖良好（见上表），但不应把模块整体 33.7% 虚报为达标。
- 分支覆盖整体约 67.5%，低于行覆盖；本规格以行覆盖率作为验收指标，分支覆盖作为后续改进项。

## 后续项

1. 电视恢复后补充真机/仪器测试，覆盖 Activity、Service、Shizuku 通道、Keystore 和网络监听。
2. 在允许模拟器的 CI 环境中引入 Robolectric，提升 app 胶水层覆盖率。
3. 针对分支覆盖较低的类补充边界测试，重点包括确认门、换源超时和配置错误路径。
