# 01: 目标应用身份知识的单一真源

**Type:** grilling
**Status:** resolved

## Question

影视仓的「身份知识」——包名候选（`com.huawei.himovceie` 等）与远程搜索端口（9978）——目前在通用层/装配层重复 4 处：

- `TargetAppDetector.DEFAULT_CANDIDATES`（`core/settings/TargetAppDetector.kt:32-36`）硬编码三个包名；
- `TvAgentConfig.targetPackageName` / `remoteSearchPort`（`server/TvAgentConfig.kt:19-22`）再存一份包名与端口，注释仍写「工单 11 会改为运行时发现」但运行时发现已实现；
- `TvAgentRuntime`（`app/.../TvAgentRuntime.kt:68`）取 `DEFAULT_CANDIDATES.first()` 作默认目标包，且在 `:146-159` 同时调用 `AppPluginRegistry.detectActive` 与 `TargetAppDetector.detect` 再合并结果；
- `TvBoxPlugin.packageCandidates`（`core/apps/tvbox/TvBoxPlugin.kt:24`）反向 import 通用层的 `TargetAppDetector.DEFAULT_CANDIDATES` 来定义自己的身份。

需拍板的决策点：

1. 包名候选 + 搜索端口的单一真源是否落在 `TvAppPlugin`（由 `TvBoxPlugin` 自持），通用层不再持有？
2. `TargetAppDetector` 是退化为「纯遍历候选 + PackageManager 查询」的无应用知识工具，还是直接删除、只留 `AppPluginRegistry.detectActive` 作为唯一检测入口？
3. `TvAgentConfig` 是否移除包名/端口默认值，改为运行时从激活插件注入？
4. 两套目标检测机制（`TargetAppDetector.detect` vs `AppPluginRegistry.detectActive`）是否合一？

## 背景

ADR-0009 已定方向「包名知识属于插件」。本工单把这个方向落到身份知识（包名 + 搜索端口）的完整收编，并决定 `TargetAppDetector` 的去留。这是 A 组「知识泄漏」的根因工单，其余工单（02、04、05、10）部分依赖它的结论。

## Answer

### 决策（2026-11-13）

1. **身份知识真源 = 激活的 TvAppPlugin**：包名候选与搜索端口的唯一真源归插件，通用层/配置层不再持有。
2. **删除 TargetAppDetector**：检测统一到 `AppPluginRegistry.detectActive`；`TvBoxPlugin` 自带候选包名（不再反向依赖 `TargetAppDetector.DEFAULT_CANDIDATES`）；`TvAgentRuntime` 只调 `detectActive`，未命中即显式降级为「无目标应用」。检测文案能力并入 `AppPluginRegistry` 返回或状态层。
3. **TvAgentConfig 移除包名/端口默认值**：`targetPackageName`/`remoteSearchPort` 改为可空/0 默认，装配时从激活插件注入；未检测到插件时显式降级，不回退到写死值。
4. **搜索端口纳入 TvAppPlugin contract**：新增搜索端口（能力）声明，由插件提供；`DefaultSearchBaseUrlProvider` 改为消费插件声明。

### 影响

- 破坏性：中。涉及 `core/settings`、`core/apps`、`server/TvAgentConfig`、`app/TvAgentRuntime` 装配、`TvBoxPlugin`。
- 下游：工单 02（播放抽象）、04（危险分类器）、05（敏感字段）、10（缓存环境键，已解除阻塞）依赖此结论。
- 遗留 fog：危险语义（04）、敏感字段（05）、工具语义（03）是否也统一进 `TvAppPlugin` contract，还是各自独立注入——待这些工单落地后定。
