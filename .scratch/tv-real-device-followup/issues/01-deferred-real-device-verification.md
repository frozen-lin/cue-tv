# 01: 补验归档时未完成的真机场景

**What to build:** 按 `.scratch/tv-real-device-followup/spec.md` 的 9 项清单，在真实电视上补验，并把结果回填到 `docs/REAL-DEVICE-VERIFICATION.md`。

**Blocked by:** 无（依赖真实使用中遇到对应场景）

**Status:** ready-for-human

- [ ] 坏源黑屏后自动换源：`attemptedSources` 出现 `reason=BLACK_SCREEN`，并成功起播下一个来源。
- [ ] VIP/登录源跳过：不点击购买或登录按钮。
- [ ] 广告/更新/评分弹窗：只点击白名单按钮。
- [ ] 确认层“允许”路径：后台或画中画时焦点正确，允许后只执行一次。
- [ ] 快进：确认影视仓快进方式，更新网页“待验证”标记。
- [ ] Wi-Fi/IP 变化：二维码和访问地址自动更新。
- [ ] 远程搜索 9978 不可用：回退到 UI 搜索并起播。
- [ ] 缓存失效：影视仓版本或 UI 指纹变化后回到慢路径。
- [ ] 模型不支持工具调用：JSON 回退或返回 `LLM_TOOL_CALL_UNSUPPORTED`。
- [ ] 画中画状态重新打开应用：退出画中画并显示全屏二维码页，手机连接不中断。
- [ ] 画中画边框：透明窗口不出现可见边框或白色二维码残影。
- [ ] 确认进行中重新打开应用：待确认操作保持拒绝，不被误放行。

## Comments

### 2026-11-08 创建

从 `.scratch/tv-voice-agent/issues/12-e2e-hardening.md` 的归档说明拆出。MVP 主流程已通过真机验证，本工单只覆盖归档时无法触发或未验证成功的场景。
