# 多品牌型号兼容架构：规格说明

Status: ready-for-agent

## 问题陈述

Cue 目前只在小米 MiTV-MTEQ0（Android 10）真机验证。TV 端系统能力因品牌、型号和系统版本而异：MIUI 拒绝第三方前台服务（需画中画保活），部分小米型号系统设置没有无障碍入口（需 `WRITE_SECURE_SETTINGS` 或 Shizuku 写入）。当前代码没有厂商分支，差异靠运行时能力探测与文档指引，但保活没有策略抽象，无障碍启用实现未按方式拆分，新增品牌时改动点分散。

## 决策

1. 厂商差异用「能力接口 + 运行时探测」隔离，不引入 `Build.MANUFACTURER` / `Build.MODEL` 分支，不引入厂商兼容档案（profile）。
2. 保活：`core` 定义 `KeepAliveStrategy` 接口与 `KeepAliveMode` 枚举（`PIP` / `FOREGROUND_SERVICE` / `NONE`）；策略只暴露 `mode()`，`ensure` 由 app 层实现并持有 Android 引用；`RuntimeStatus` 增 `keepAliveMode` 字段。默认 PiP；前台服务仅预留枚举，本轮不实现。
3. 无障碍启用：按启用方式拆分为 `DirectSecureSettingsEnabler`、`ShizukuAccessibilityEnabler`、`ManualGuidanceEnabler`；运行时按 `canWrite → Shizuku ready → Manual` 三段回退。保留现有 `AccessibilityEnabler` 接口与 `AccessibilityEnableResult.method`。
4. 已知品牌差异记在 `.scratch/multi-brand-compat/compatibility-matrix.md`，不进入代码分支。

## 范围

- `core`：`KeepAliveMode`、`KeepAliveStrategy`、`RuntimeStatus.keepAliveMode`。
- `app`：`PipKeepAliveStrategy`（及后续策略）、三个无障碍 enabler 与选择器、装配与状态填充。
- 文档：兼容矩阵、`docs/DELIVERY.md` 多品牌说明、`GLOSSARY.md` 术语。

## 不包含

- 不实现前台服务保活策略。
- 不按厂商硬编码分支，不引入 profile。
- 不重构设备通道（`CompositeDeviceGateway` 已按能力路由）。
- 不修改目标应用插件层。

## 验收标准

- `core` 可单测 `KeepAliveMode` 与策略选择逻辑，不依赖 Android。
- 默认配置下 `RuntimeStatus.keepAliveMode = "pip"`。
- 无障碍启用在 `canWrite` / Shizuku / Manual 三种条件下走对应实现，失败返回操作指引。
- 兼容矩阵记录小米 MiTV-MTEQ0 实测项，并留有新增品牌条目模板。
- `core` 与 `server` JVM 测试通过。

## 关联文档

- 混合控制通道：`docs/adr/0001-shizuku-accessibility-hybrid.md`
- 设备通道路由：`docs/adr/0007`、`docs/adr/0008`
- 纯逻辑 core 边界：`docs/adr/0010-pure-logic-core-boundary.md`
- 交付与已知限制：`docs/DELIVERY.md`
- 真机记录：`docs/REAL-DEVICE-VERIFICATION.md`
