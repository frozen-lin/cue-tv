# ADR-0010：纯逻辑下沉 core 的判据

Status: accepted

## 背景

`app` 模块里混有纯 JVM 逻辑：`ConfirmationStateMachine`（确认状态机）、
`NetworkAddress`（局域网地址枚举）、`QrCode` 的矩阵生成。它们不依赖 Android
框架，却因放在 `app` 而无法被 `core`/`server` 复用，也无法用 JVM 单测完整覆盖。
同类逻辑在 `core` 与 `app` 之间反复漂移，需要一条明确判据，而不是靠直觉判断。

## 决策

同时满足以下条件的逻辑必须放在 `core`（必要时放 `server`），不得留在 `app`：

1. 不 import `android.*`，不使用 Android 框架类型；
2. 不依赖 `Context`、设备网关实例、网络回调或 Android 生命周期；
3. 可以用 JVM 单测（`kotlin-test` 加假实现）完整覆盖；
4. 输入输出都是普通 Kotlin/Java 类型或已定义的 `core` 模型。

不满足任一条的 Android UI 策略、无障碍/Shizuku 胶水、Activity/Service 留在 `app`。
`PipFullscreenPolicy` 虽自称纯逻辑，但语义与 Activity 生命周期强相关，暂留 `app`。

## 后果

- `ConfirmationStateMachine` 下沉 `core/agent/confirmation/`，测试迁到 `core`。
- `NetworkAddress` 下沉 `core/net/`，测试迁到 `core`。
- `QrCode` 拆为 `core/net/QrCodeMatrix`（矩阵生成，`core` 引入 zxing）与
  `app/QrCodeBitmap`（Bitmap 包装）；矩阵与 Bitmap 各自可测。
- 下沉后的逻辑可被 `server` 与 `app` 共用，JVM 覆盖率提升；`app` 只保留
  Android 胶水与 UI 策略。

## 考虑过的选项

- 维持现状：逻辑继续漂移，`core` 无法复用，测试被迫依赖 Android 框架。
- 全部下沉：Android UI 策略也会被误下沉，失去与生命周期同步的便利。
