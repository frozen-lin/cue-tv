# 01: 补验归档时未完成的真机场景

**What to build:** 按 `.scratch/tv-real-device-followup/spec.md` 的 9 项清单，在真实电视上补验，并把结果回填到 `docs/REAL-DEVICE-VERIFICATION.md`。

**Blocked by:** 无（依赖真实使用中遇到对应场景）

**Status:** ready-for-human

- [ ] 坏源黑屏后不自动换源：失败提示明确说明未自动换源，`attemptedSources` 为空，不点击其他来源。
- [ ] VIP/登录源跳过：不点击购买或登录按钮。
- [ ] 广告/更新/评分弹窗：只点击白名单按钮。
- [ ] 确认层“允许”路径：后台或画中画时焦点正确，允许后只执行一次。
- [ ] 快进：确认影视仓快进方式，更新网页“待验证”标记。
- [ ] Wi-Fi/IP 变化：二维码和访问地址自动更新。
- [ ] 远程搜索 9978 不可用：回退到 UI 搜索并起播。
- [ ] 缓存失效：影视仓版本或 UI 指纹变化后回到慢路径。
- [ ] 模型不支持工具调用：JSON 回退或返回 `LLM_TOOL_CALL_UNSUPPORTED`。
- [ ] 画中画状态重新打开应用：退出画中画并显示全屏二维码页，手机连接不中断。
- [x] 画中画边框：透明窗口不出现可见边框或白色二维码残影。
- [ ] 确认进行中重新打开应用：待确认操作保持拒绝，不被误放行。

## Comments

### 2026-11-08 创建

从 `.scratch/tv-voice-agent/issues/12-e2e-hardening.md` 的归档说明拆出。MVP 主流程已通过真机验证，本工单只覆盖归档时无法触发或未验证成功的场景。

### 2026-11-15 第 1 项调整

黑屏判定在真机存在误报，经决策暂时停用自动换源（见 `.scratch/disable-source-fallback/spec.md`）。第 1 项由「验证自动换源成功」改为「验证不自动换源并给出可操作提示」。

### 2026-11-15 第 11 项通过

在 MiTV-MTEQ0 对照验证：旧版进入画中画时 PiP 区域出现浅灰白块（467/14400 白色像素），新版（提交 `1edd606`，延迟一帧进入）完全透出底层画面（0 白色像素）。

### 2026-11-15 关联多品牌兼容 feature

真机补验中遇到品牌/型号差异（保活、无障碍入口、Shizuku）时，按 `.scratch/multi-brand-compat/compatibility-matrix.md` 记录，规格见 `.scratch/multi-brand-compat/spec.md`。本工单保持 `ready-for-human`，不因文档工单完成而关闭。

### 2026-11-15 第 1 项回退为待补验

代码决策已完成（自动换源停用、失败提示与 `attemptedSources` 口径已在实现与单测中固定），但真机补验尚未发生，`docs/REAL-DEVICE-VERIFICATION.md` 的 B7/B8 仍为「部分、未触发」，故第 1 项取消勾选，待人工真机执行后回填。
