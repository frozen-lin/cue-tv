---
name: add-tv-app-plugin
description: 在 cue-tv 项目中新增一个电视应用插件（TvAppPlugin），例如支持新的目标应用。当需要扩展 AppPluginRegistry、为某个应用贡献专属工具、操作知识、危险语义、敏感字段或确定性播放编排时使用。
---

# 新增电视应用插件

## 何时不该新增插件

- 只是通用设备动作或任务工具（按键、点击、通用流程）：放进 `core/.../agent/tools/device/` 或 `core/.../agent/tools/task/`，不要新建插件。
- 只是目标应用换了包名或版本：更新现有插件的 `packageCandidates`。
- 只改显示文案：改 `displayName` 或 `guide`。
- 新增插件的门槛：至少贡献一项插件专属内容——专属工具、操作知识（`guide`）、危险语义、敏感字段或确定性播放编排。仅包名不同不构成新插件。

## 前置阅读（强制）

1. `docs/adr/0009-app-plugins.md`
2. 根 `AGENTS.md` 的「应用插件」与「修改时必须同步的位置」
3. 接口：`core/src/main/kotlin/com/ohmytv/core/apps/TvAppPlugin.kt`
4. 示例：`core/src/main/kotlin/com/ohmytv/core/apps/tvbox/TvBoxPlugin.kt`
5. 本技能的 `references/fields.md`、`references/example-tvbox.md`、`references/checklist.md`

## 步骤

1. 建目录 `core/src/main/kotlin/com/ohmytv/core/apps/<id>/`，`id` 为小写连字符。
2. 实现 `TvAppPlugin`：必填 `id`、`displayName`、`packageCandidates`；按需实现 `searchPort`、`guide`、`toolDefinitions()`、`dangerousSemantics`、`sensitiveFields`、`playbackOrchestratorPort()`、`capabilities`、`icon`。字段细节见 `references/fields.md`。
3. 专属工具放 `apps/<id>/tools/`，实现 `AgentTool`，用 `AgentToolDefinition(spec, capability, factory)` 声明；能力标签用 `AgentToolCapability`。
4. 领域编排放 `apps/<id>/search/` 与 `apps/<id>/playback/`；通用抽象（接口与模型）放 `core/search/`、`core/playback/`，不要反转依赖方向。
5. 操作知识写入 `guide`，由通用 `app_guide` 工具按需加载；不要塞进通用提示词。
6. 注册：在 `app/src/main/kotlin/com/ohmytv/agent/TvAgentRuntime.kt` 的 `AppPluginRegistry(listOf(...))` 加入插件实例。这是唯一装配点。
7. 缓存：插件 `id` 已自动纳入缓存环境键（`UiFingerprint.pluginId`、`TaskCacheEnvironment.pluginId`），无需手工处理，也不要硬编码。
8. 测试：`core` 单测覆盖工具行为、插件检测、危险语义分类，优先用 `testkit` 假实现；运行 `./gradlew :core:test :server:test`。
9. 文档：按需同步 `docs/DELIVERY.md`、`GLOSSARY.md`、`docs/adr/`。

## 必须同步的位置

- 装配：`TvAgentRuntime.kt` 的 `AppPluginRegistry(listOf(...))`。
- 工具 Schema：无需改通用注册表，`toolDefinitions()` 在插件激活时自动进入 Schema 与执行注册表。
- 缓存：`pluginId` 自动参与，无需改。
- 网页能力：`PluginCapability` 的字符串值是契约，新增能力需同步 `web/src/api/protocol.ts` 与前端渲染。
- 危险确认：插件语义走通用 `DangerousActionClassifier` 与 `AgentConfirmationGate`，不得绕过。
- 文档：根 `AGENTS.md`「修改时必须同步的位置」、`docs/DELIVERY.md`、`GLOSSARY.md`。

## 验收

- `./gradlew :core:test :server:test :app:testDebugUnitTest` 通过。
- 插件未激活时，Agent 退化为纯通用 Agent（只有通用工具）。
- 工具只在插件激活时出现在 Schema 与执行注册表。
- 审计与协议不出现敏感字段（如播放地址）。
- 逐项核对 `references/checklist.md`。

## 引用

- 字段表：`references/fields.md`
- 示例片段：`references/example-tvbox.md`
- 验收清单：`references/checklist.md`
