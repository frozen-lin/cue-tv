# 02: 测试夹具：假影视仓与可控设备网关

**What to build:** 一个可安装的假影视仓，模拟真实影视仓的搜索、结果、详情、剧集、假播放器、广告弹窗和 VIP 源；同时提供可控设备网关，让测试可以预设 UI 树、截图和媒体状态，并记录收到的动作原语。

**Blocked by:** 无（可立即开始）

**Status:** resolved

- [x] 假影视仓可以安装并启动，包含搜索框、结果列表、详情页、剧集列表和假播放器。
- [x] 假影视仓可以模拟广告、更新、评分弹窗，以及 VIP/登录源，供换源和安全测试使用。
- [x] 可控设备网关能按测试脚本返回预设 UI 树、截图和媒体状态，并记录收到的动作原语。
- [x] 至少一个使用假影视仓的仪器测试或手动验证脚本通过。

## Comments

- 2026-11-07：实现完成。假影视仓包含首页、结果、详情、播放器四个页面，广告/更新/评分三类弹窗，以及普通/黑屏/VIP/登录四类来源；`ScriptedDeviceGateway` 已加入 testkit。`./gradlew :mockapp:connectedDebugAndroidTest` 在 <TV_IP>:5555 上 2/2 通过，设备已回到桌面。
- 2026-11-07：按代码审查修复播放器按键劫持、结果卡片焦点状态、选源后焦点悬空、文案硬编码与固定 ID 越界；补充 ScriptedDeviceGateway 单元测试与黑屏/VIP/登录/空结果/D-pad 仪器测试。`testkit` 6/6、真机仪器测试 8/8 通过。

### 2026-11-08 最终收尾

- 假影视仓与 `ScriptedDeviceGateway` 已合入集成分支 `spec/tv-voice-agent`；代码审查修复合并于 `a3135cd`。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过，其中 testkit 7 个；`:app:assembleDebug` 成功。
- 真机仪器测试此前 8/8 通过；电视关闭后未再执行 connectedAndroidTest 或任何设备操作。
- 状态：完成。
