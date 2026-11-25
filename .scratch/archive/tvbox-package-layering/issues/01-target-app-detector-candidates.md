# 01: 清理 TargetAppDetector 中的影视仓包名知识

**What to build:** 把 `core/settings/TargetAppDetector.kt` 里硬编码的影视仓包名候选（`DEFAULT_CANDIDATES`）移到 `TvBoxPlugin`，让 `TargetAppDetector` 变成不依赖具体应用的通用检测器。检测结果文案里的「影视仓」字样也一并中性化，改为由插件显示名注入。

**Blocked by:** 无（可立即开始）

**Status:** resolved

## 背景

上一轮包分层重构（`5615b4e`）把 tvbox 专属实现收编到 `core/apps/tvbox/`，但 `TargetAppDetector` 的包名候选是 tvbox 知识，仍留在通用 `core/settings` 包：

- `TargetAppDetector.DEFAULT_CANDIDATES` 是影视仓三个包名；
- `detect` 的默认参数直接引用它；
- 检测失败/成功文案硬编码「影视仓」；
- `TvBoxPlugin.packageCandidates` 反向依赖 `TargetAppDetector.DEFAULT_CANDIDATES`。

## 验收项

- [x] `TvBoxPlugin` 自己定义包名候选（`PACKAGE_CANDIDATES`），不再引用 `TargetAppDetector.DEFAULT_CANDIDATES`。
- [x] `TargetAppDetector` 已删除；包名候选由 `AppPluginRegistry` 从各插件的 `packageCandidates` 读取（提交 `8bc6285`）。
- [x] 检测文案不再硬编码「影视仓」，统一用插件 `displayName` 注入。
- [x] `grep -r 影视仓 core/src/main/kotlin/com/ohmytv/core/settings/` 无命中。
- [x] `:core:test :server:test :app:testDebugUnitTest` 全部通过。

## 备注

- `AppPackageProvider`、`InstalledApp`、`TargetAppDetection` 是通用抽象，保留在 `core/settings`。
- 与 ADR-0009 的应用插件化方向一致：包名知识属于插件。

## Comments

- 2026-11-11：由包分层重构的残留记录创建，暂不处理。
- 2026-11-15：确认已由 `8bc6285 refactor: 目标应用身份知识归插件` 完成，本工单关闭。`TargetAppDetector` 已删除，`AppPluginRegistry` 成为目标应用身份检测的唯一入口；`core/settings` 无「影视仓」命中，core/server/app 测试通过。
