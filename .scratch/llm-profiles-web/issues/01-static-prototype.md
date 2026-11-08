# 01: 静态原型与视觉确认

**What to build:** 在 `web/` 搭 Vue 3 + TypeScript + Vite 8 + Tailwind CSS 4 正式工程，用 mock 适配层跑通四个底部 Tab 和多档案配置流程，确认深色视觉后再接真实接口。

**Blocked by:** 无（可立即开始）

**Status:** resolved

- [x] `web/` 工程可以 `npm run dev`；`npm run build` 和 `vue-tsc --noEmit` 通过。
- [x] 四个 Tab：控制、设备、配置、日志，默认停在控制。
- [x] 控制页：任务输入、搜索、当前任务、Agent 步骤、播放、空面板自动收起。
- [x] 设备页：运行时状态、D-pad、返回/主页/暂停/音量、诊断按钮。
- [x] 配置页：生效档案摘要、其他档案列表、厂商宫格、全屏编辑、模型 chip、保存/切换/删除、未保存提示。
- [x] mock 数据可信；加载、空、错误状态齐全。
- [x] 视觉为 true-black-flat：真黑底、明度分层、白色反色主按钮；信号蓝只用于状态和数据；无渐变、发光、emoji。
- [x] 触控目标不小于 44px（模型 chip 允许 40px）。
- [x] 设计检查在 390/768/1440 无 FAIL，或有记录的原因。

## Comments

- 2026-11-08：原型已完成。`web/` 使用 Vue 3.5 + TypeScript + Vite 8 + Tailwind 4；`npm run build` 通过；Vitest 13 条通过；Playwright 3 条通过（配置流程、Tab 切换、截图）；设计 lint 0 FAIL，浏览器检查 0 FAIL / 1 WARN（1440px 下手机单列留白，刻意保留）。
- 待视觉确认：预览地址 `http://127.0.0.1:4173`，截图在 `.taste-skill/prototype/`。
- 交互约定：点档案卡片切换生效，卡片右下角「编辑」进入全屏编辑页；两个动作不共用手势。

### 2026-11-08 集成收尾

- 原型已提交到集成分支 `spec/llm-profiles-web`（`ba9a8da`），作为工单 02 的基线。
- 全部验收项已勾选；视觉确认由人类在预览地址完成，如后续有调整再单独开修复。
