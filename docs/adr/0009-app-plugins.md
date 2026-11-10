# ADR-0009：应用插件化

## 状态

已接受（2026-11-10）

## 背景

Agent 目标是 TV 通用代理，但影视仓专属逻辑起初散落在通用层
（`agent/tools/playback/`、`PlaybackOrchestrator`、`RemoteThenUiSearchGateway`、
`TargetAppDetector`、提示词与状态页中的「影视仓」字样）。新增目标应用
（如爱奇艺）需要改通用层，违背通用代理的扩展目标。

参考 pi 与 deepseek-harness 的设计，两者都采用「代码插件 + 按需知识」
的混合形态：可执行能力由插件贡献，操作知识按需加载；工具注册与激活分离，
未激活的工具连 schema 都不发给模型；权限门作为独立策略层与工具解耦。

## 决策

1. `core` 定义纯 JVM 的 `TvAppPlugin` 接口：`id`、`displayName`、
   `packageCandidates`、`guide`（按需知识，可空）、`toolDefinitions()`
   （专属工具贡献，可空）。通用工具（device/task）不依赖任何插件。
2. `AppPluginRegistry` 按已安装包名检测激活插件；未命中时 Agent 退化为
   纯通用 Agent（只有通用工具，靠 LLM + 观测操作任意界面）。
3. `AgentToolCatalog` 拆分为通用定义 + 激活插件贡献；`AgentToolSchema`
   不再静态全局，`AgentExecutor` 每次任务接收实际工具集。
4. 应用操作知识通过通用工具 `app_guide` 按需加载（两级渐进式披露），
   不常驻提示词；插件显示名注入可启动应用列表。
5. 影视仓迁移为第一个插件 `TvBoxPlugin`，行为不变。
6. 插件工具同样经过 `DangerousActionClassifier` 与 `AgentConfirmationGate`，
   插件无权绕过危险动作确认。

## 后果

- 正面：新增应用只需新增插件实现并注册，通用层稳定；工具按激活裁剪，
  节省提示词并防误调用；接口纯 JVM 为未来热加载留出空间。
- 负面：`AgentToolContext` 增加 `activePlugin`，`AgentLoop`/`AgentTools`/
  `AgentExecutor` 与大量测试构造点需传递插件；插件标识需纳入缓存环境键，
  避免跨应用误命中（后续工单）。
- 热加载（dex 插件、声明式插件包、插件市场）为后续独立变更，不在本次范围。

## 参考

- pi：extension 贡献工具、skill 按需知识、exposure/defaultActive 工具激活。
- deepseek-harness：skill 与工具正交、scope 分层裁剪、权限门独立于工具。
