# 多品牌型号兼容架构

## Destination

产出一份 TV 端系统差异的兼容架构设计与分步工单，标尺是「能力接口 + 运行时探测」：新增一个品牌/型号不改通用层，尽量只新增一个策略实现或补一条文档矩阵。只规划，不落地实现代码。

## Notes

- 领域：Android TV 语音代理。模块依赖方向 `protocol ← core ← server ← app`，不得反转；`core` 不依赖 Android。
- 每次解决工单应 consult 的技能：grilling、domain-modeling。
- 关键 ADR：0001（Shizuku + 无障碍混合）、0007/0008（设备通道路由）、0009（应用插件化）、0010（纯逻辑 core 边界）。
- 标尺：能力接口 + 运行时探测，不硬编码 `Build.MANUFACTURER` / `Build.MODEL`。
- 现状：代码无厂商分支；无障碍已有 `AccessibilityEnabler` 接口与两段式实现；保活只有纯逻辑 `PipFullscreenPolicy`；真机仅小米 MiTV-MTEQ0（Android 10）验证。

## Decisions so far

- [保活能力抽象](issues/01-keep-alive-strategy.md): core 定义 `KeepAliveStrategy.mode()` 与 `KeepAliveMode`（PIP / FOREGROUND_SERVICE / NONE）；`ensure` 由 app 策略实现；`RuntimeStatus` 增 `keepAliveMode`；默认 PiP，前台服务仅预留枚举暂不实现。
- [无障碍启用按方式拆分](issues/02-accessibility-enabler-split.md): 拆 `DirectSecureSettingsEnabler` / `ShizukuAccessibilityEnabler` / `ManualGuidanceEnabler`，运行时 `canWrite → Shizuku ready → Manual` 三段回退。
- [兼容矩阵与文档](issues/03-compatibility-matrix-and-docs.md): 维护 `compatibility-matrix.md`，记录品牌/型号、Android 版本、保活、无障碍入口、Shizuku 等；同步 `docs/DELIVERY.md` 与术语。

## Not yet specified

（空：全部 fog 已 graduate 成工单。）

## 实施状态

已完成（2026-11-15，集成分支 `spec/parallel-integration`）。工单 01/02/03 均 `resolved`：保活策略抽象、无障碍启用三段回退、兼容矩阵与文档。代码审查修复提交 `dc48444`：新增 `SelectingAccessibilityEnabler` 使每次启用重新判定，`keepAliveMode` 同步到 `RuntimeStatusDto` 与网页协议。真机补验见 `.scratch/tv-real-device-followup/issues/01-deferred-real-device-verification.md`（ready-for-human）。
