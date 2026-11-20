# 01: 默认应用与网页可选播放应用

**What to build:** 按 `.scratch/default-app-selection/spec.md` 实现默认应用：网页设置页可选择默认应用，首次默认取注册顺位第一个已安装插件；任务文本显式应用名覆盖默认应用；默认应用未安装或起播失败时回退/提示而不静默换应用。

**Blocked by:** 无

**Status:** resolved

## 背景

ADR-0012 已定决策：默认应用是设备级单一选择，网页全局可见可改；显式应用优先；卸载回退不改写；失败不静默换应用。`GLOSSARY.md` 已区分「默认应用」与「目标应用」。本工单按规格落地代码与前端。

## 验收项

- [x] 默认应用首次取注册顺位第一个已安装插件，网页可见。
- [x] 网页设置页可从已安装应用中选择默认应用，选择持久化到电视本地偏好。
- [x] 任务文本显式应用名（含受控别名）覆盖默认应用，未命中回退默认应用。
- [x] 默认应用被卸载时保留选择并标记未安装，运行时回退注册顺位第一个已安装插件。
- [x] 默认应用起播失败返回结构化错误，不自动切换到下一个已安装插件。
- [x] 插件状态接口返回已安装列表与默认应用标识，不暴露包名和搜索端口。
- [x] `:core:test :server:test :app:testDebugUnitTest` 通过，`web` 单测与构建通过。

## 备注

- 插件工具前台过滤规则保持不变。
- 应用名识别只匹配插件显示名与受控别名，不做自由 NLP。
- 核对快路径环境是否携带插件标识，避免跨应用误命中。

## Answer

已按规格实现并合入集成分支 `integration/default-app-selection`。

- 提交：`3999593` 解析与目标覆盖、`4a97bb6` 装配与接口、`5d983af` 网页、`9f4b905` 合并、`b8ee032` 审查修复。
- 落点：`core/.../apps/TargetAppResolver.kt`、`core/.../apps/DefaultAppStore.kt`、`app/.../settings/SharedPreferencesDefaultAppStore.kt`、`server/.../routes/PluginRoutes.kt`（写接口 `PUT /api/plugin/default-app`）、`server/.../commands/DeviceAgentTask.kt`、`web/src/api/plugin.ts`、`web/src/views/ConfigView.vue`、`web/e2e/fake-server.ts`。
- 快路径已携带解析后的 `pluginId`；插件状态接口不返回包名与搜索端口；默认应用候选限制为已安装且具备确定性起播编排的插件，避免选到无法起播的应用。
- 验证：`:core:test :server:test :app:testDebugUnitTest`、`npm test`（214 项）、`npm run build`、`npm run e2e`（31 项）全部通过。

## Comments

- 2026-11-20：由 grill-with-docs 设计访谈与 ADR-0012 产生，直接进入 ready-for-agent。

- 2026-11-20：实现完成，代码审查两轴问题已修复；合并提交 `9f4b905`，修复提交 `b8ee032`。
