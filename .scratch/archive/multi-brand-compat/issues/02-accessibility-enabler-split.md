# 02: 无障碍启用按方式拆分实现

**What to build:** 把 `SettingsAccessibilityEnabler` 拆成 `DirectSecureSettingsEnabler`、`ShizukuAccessibilityEnabler`、`ManualGuidanceEnabler`，由运行时按 `canWrite → Shizuku ready → Manual` 选择。

**Blocked by:** 无

**Status:** resolved

- [x] 新增 `DirectSecureSettingsEnabler`：写安全设置并等待服务连接。
- [x] 新增 `ShizukuAccessibilityEnabler`：经 Shizuku 写安全设置并等待服务连接。
- [x] 新增 `ManualGuidanceEnabler`：返回 `Failure` 与 adb 授权指引。
- [x] 新增选择器（尽量纯逻辑）：按 `canWrite` / Shizuku ready 选择实现，放在 `core` 或 `app` 支撑层。
- [x] `TvAgentRuntime` 装配改为注入选择后的 enabler。
- [x] 测试：三种条件下的选择顺序与失败指引。
- [x] 删除或合并旧 `SettingsAccessibilityEnabler`。

## Comments

### 2026-11-15 创建

保留 `AccessibilityEnabler` 接口与 `AccessibilityEnableResult.method`；选择逻辑尽量纯函数化以便单测。

### 2026-11-15 实现完成

实现提交：`887586d9497a33ccd0f47fad649aae2e098d9044`。选择器 `AccessibilityEnablerSelector` 下沉 `core/status`，app 层新增三个 enabler 与公共等待基类，`TvAgentRuntime` 注入选择后的实例。`:core:test` 与 `:app:testDebugUnitTest` 全部通过。
