# 09: TvAgentRuntime 装配拆分与纯逻辑下沉边界

**Type:** grilling
**Status:** resolved

## Question

`TvAgentRuntime.initialize`（`app/.../TvAgentRuntime.kt:124-286`）约 160 行单函数装配，且存在重复逻辑：

- DEBUG 白名单判断在 config getter（`:100-107`）与 initialize（`:162-167`）各写一遍；
- 目标应用版本查询（`:387-389`，用 deprecated `getPackageInfo`）与 `AndroidAppPackageProvider`（`settings/AndroidAppPackageProvider.kt:13-27`）重复，而 detection 已拿到 versionName。

另有纯 JVM 逻辑留在 app：`ConfirmationStateMachine`、`PipFullscreenPolicy`、`NetworkAddress`、`QrCode.qrPixelMatrix`（均无 android import，`PipFullscreenPolicy` 注释自称纯逻辑却 internal 于 app）。

需拍板的决策点：

1. 装配是否按「存储/检测/网关/编排」拆成多个 `buildXxx(...)` 工厂，便于测试与复用？
2. 重复的 DEBUG 白名单与版本查询逻辑如何收敛到单一入口？
3. 「什么算纯逻辑、何时下沉 core」是否用 ADR 固化边界，避免同类逻辑在 core 与 app 之间反复漂移？

## 背景

装配是纯 wiring，可拆成小工厂；重复逻辑是纯逻辑漂移源。边界规则目前靠直觉，建议固化。

## Answer

### 决策（2026-11-14）

1. **按层拆私有工厂方法**（Q1 a）：抽 `buildProfileRepository(context)`、`buildTargetConfig(appContext, pm)`、`buildDeviceGateways(appContext, config, monitor)`、`buildSearchAndPlayback(config, composite)`、`buildController(...)` 等；`initialize` 只保留顺序调用与字段赋值，从 163 行降到约 40-60 行。
2. **DEBUG 白名单与版本查询收敛**（Q2 a）：抽 `debugExtraLaunchPackages()` 单一入口（`config` getter 与 initialize 共用）；`:256` 改为 `activePlugin?.versionName ?: detection?.versionName`，删除 `:387-389` deprecated 回退。
3. **ADR-0010 + 下沉纯逻辑**（Q3 b）：写 ADR-0010 固化「纯逻辑判据」（无 android import、无 Android 框架类型、可 JVM 单测、不依赖 Context/设备/网络回调）；下沉 `ConfirmationStateMachine` → `core/agent/confirmation/`、`NetworkAddress` → `core/net/`、`QrCode` 拆 `QrCodeMatrix`（core，加 zxing）+ `QrCodeBitmap`（app）；`PipFullscreenPolicy` 留 app（Android UI 策略）；同步迁移测试到 core。
4. **事实修正**：`QrCode.kt` 文件级含 `android.graphics.Bitmap` import，工单「均无 android import」不成立；版本查询实为 4 处重复（含 `AndroidRuntimeStatusProvider.kt:51`）。

### 影响

- 破坏性：低-中。1A 纯重排；2A 删一个私有函数；3B 移动文件、迁移测试、改 build.gradle（core 加 zxing）。
- 落地顺序：2A → 1A → ADR-0010 + 下沉。

### 遗留

- `AndroidRuntimeStatusProvider.kt:51` 每次 snapshot 重新检测（且与 initialize 结果可能不一致），具象为工单 13。
