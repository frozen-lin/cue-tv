# 10: 缓存环境键纳入插件 id

**Type:** grilling
**Status:** resolved
## Question

`UiFingerprint.environment`（`core/cache/UiFingerprint.kt:52-63`）只用 targetPackageName + version + fingerprint，未含插件 id。ADR-0009 后果节自曝「插件标识需纳入缓存环境键（后续工单）」。跨应用误命中风险仍存在。

需拍板的决策点：

1. 环境键是否纳入插件 id（或等价的插件身份标识）？
2. 纳入后对既有缓存的影响与迁移方式。

## 背景

低优先、ADR 已自曝的待办项。依赖工单 01 的「身份知识归插件」结论：插件 id 从何而来需在 01 确定。

## Answer

### 决策（2026-11-14）

1. **环境键纳入插件 id**（Q1 a）：`TaskCacheEnvironment` 增 `pluginId` 字段（来源 `TvAppPlugin.id`）；`UiFingerprint.environment` 接收 `pluginId` 参数；`matches` 增 `pluginId` 比较。
2. **迁移方式**（Q2 a）：直接加字段；旧缓存因环境键变化自动失效（匹配 miss），无需数据迁移；旧缓存文件被新缓存覆盖或忽略。

### 影响

- 破坏性：低。`TaskCacheModels.kt`、`UiFingerprint.kt`、`TaskCacheMatcher`/`DefaultTaskCache` 相关测试。
- 跨应用误命中风险消除。
