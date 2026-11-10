# 01: 清理 TargetAppDetector 中的影视仓包名知识

**What to build:** 把 `core/settings/TargetAppDetector.kt` 里硬编码的影视仓包名候选（`DEFAULT_CANDIDATES`）移到 `TvBoxPlugin`，让 `TargetAppDetector` 变成不依赖具体应用的通用检测器。检测结果文案里的「影视仓」字样也一并中性化，改为由插件显示名注入。

**Blocked by:** 无（可立即开始）

**Status:** ready-for-agent

## 背景

上一轮包分层重构（`5615b4e`）把 tvbox 专属实现收编到 `core/apps/tvbox/`，但 `TargetAppDetector` 的包名候选是 tvbox 知识，仍留在通用 `core/settings` 包：

- `TargetAppDetector.DEFAULT_CANDIDATES` 是影视仓三个包名；
- `detect` 的默认参数直接引用它；
- 检测失败/成功文案硬编码「影视仓」；
- `TvBoxPlugin.packageCandidates` 反向依赖 `TargetAppDetector.DEFAULT_CANDIDATES`。

## 验收项

- [ ] `TvBoxPlugin` 自己定义包名候选，不再引用 `TargetAppDetector.DEFAULT_CANDIDATES`。
- [ ] `TargetAppDetector.detect` 接收候选列表，不再持有影视仓默认值；调用方（`TvAgentRuntime`、`AndroidRuntimeStatusProvider`）从激活插件或 `AppPluginRegistry` 取候选。
- [ ] 检测文案不再硬编码「影视仓」，改为使用插件显示名或中性描述。
- [ ] `grep -r 影视仓 core/src/main/kotlin/com/ohmytv/core/settings/` 无命中。
- [ ] `:core:test :server:test :app:testDebugUnitTest` 全部通过。

## 备注

- `AppPackageProvider`、`InstalledApp`、`TargetAppDetection` 是通用抽象，保留在 `core/settings`。
- 与 ADR-0009 的应用插件化方向一致：包名知识属于插件。

## Comments

- 2026-11-11：由包分层重构的残留记录创建，暂不处理。
