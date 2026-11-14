# 02: 无障碍启用按方式拆分实现

**What to build:** 把 `SettingsAccessibilityEnabler` 拆成 `DirectSecureSettingsEnabler`、`ShizukuAccessibilityEnabler`、`ManualGuidanceEnabler`，由运行时按 `canWrite → Shizuku ready → Manual` 选择。

**Blocked by:** 无

**Status:** ready-for-agent

- [ ] 新增 `DirectSecureSettingsEnabler`：写安全设置并等待服务连接。
- [ ] 新增 `ShizukuAccessibilityEnabler`：经 Shizuku 写安全设置并等待服务连接。
- [ ] 新增 `ManualGuidanceEnabler`：返回 `Failure` 与 adb 授权指引。
- [ ] 新增选择器（尽量纯逻辑）：按 `canWrite` / Shizuku ready 选择实现，放在 `core` 或 `app` 支撑层。
- [ ] `TvAgentRuntime` 装配改为注入选择后的 enabler。
- [ ] 测试：三种条件下的选择顺序与失败指引。
- [ ] 删除或合并旧 `SettingsAccessibilityEnabler`。

## Comments

### 2026-11-15 创建

保留 `AccessibilityEnabler` 接口与 `AccessibilityEnableResult.method`；选择逻辑尽量纯函数化以便单测。
