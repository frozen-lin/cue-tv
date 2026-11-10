# 任务：TV 通用 Agent 的应用插件化

- [x] 01 定义插件接口与注册表
  - 新增 `core/.../apps/TvAppPlugin.kt`：id、显示名、包名候选、应用知识文档（可空）、
    专属工具定义贡献、搜索/播放网关工厂（可空）。
  - 新增 `core/.../apps/AppPluginRegistry.kt`：静态列举插件，按已安装包名检测激活项。
  - 证明：注册表单元测试（检测命中、回退、无插件）。

- [x] 02 拆分通用工具与插件工具
  - `AgentToolCatalog` 拆为通用定义（device/task）+ 激活插件定义来源；
    `AgentToolContext` 的 search/playback/targetPackageName 改由激活插件上下文提供。
  - `AgentToolSchema` 改为按激活插件生成，`AgentExecutor` 每次任务接收实际工具集；
    Schema 只暴露通用工具 + 激活插件工具。
  - 新增通用工具 `app_guide`：按需返回激活插件的知识文档，无激活插件时返回结构化说明。
  - 证明：Schema 生成测试 + 假插件注册/未激活测试 + app_guide 测试。

- [x] 03 迁移影视仓为 TvBoxPlugin
  - `agent/tools/playback/`、`playback/`、`search/` 中影视仓专属实现归入
    `apps/tvbox/`；`TargetAppDetector` 候选列表、提示词「影视仓」字样、
    `RuntimeStatus` 文案、`TaskIntent` 关键词随插件迁移。
  - `AgentLoop`、`AgentTools`、server `AgentCommandHandler` 改为从激活插件取依赖。
  - 证明：现有影视仓测试全部通过，行为断言不变。

- [x] 04 运行时装配与无插件退化
  - `TvAgentRuntime` 用注册表检测替代 `TargetAppDetector.detect` 单点调用；
    无插件激活时 Agent 只带通用工具运行。
  - 证明：app 单元测试 + 无插件时 AgentLoop 通用任务测试。

- [x] 05 文档与 ADR
  - 新增 ADR「应用插件化」，更新 AGENTS.md 的模块职责与同步位置清单。
  - 证明：`./gradlew test` 全量通过；文档与代码一致。