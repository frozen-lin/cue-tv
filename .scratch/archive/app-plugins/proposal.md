# 提案：TV 通用 Agent 的应用插件化

## 背景与动机

当前 Agent 目标是成为 TV 通用代理，但影视仓专属逻辑散落在通用层：

- `agent/tools/playback/` 的 search、play、switch_source、playback_action 四个工具绑定影视仓；
- `PlaybackOrchestrator`、`PlaybackUiParser`、`SourceListParser`、`PlaybackVerifier` 硬编码影视仓页面结构；
- `RemoteThenUiSearchGateway` 硬编码影视仓 9978 远程搜索端口；
- `TargetAppDetector`、`AgentPrompts`、`RuntimeStatus`、`TaskIntent` 中的「影视仓」字样。

参考 pi（F:\ai-projects\pi）与 deepseek-harness（F:\ai-projects\deepseek-harness）的设计，
两者采用一致的混合形态，可作为本方案的依据：

- **代码与知识正交**。pi 的 extension 贡献可执行工具、skill 只贡献按需加载的知识文档；
  dsh 同样把 skill 与工具作为两条独立注册轴。应用专属知识不进系统提示词，
  只注入「名称 + 描述」路由目录，正文由模型按需加载。
- **注册 ≠ 激活**。pi 用 exposure/defaultActive/活动工具集控制工具是否声明给模型；
  dsh 用 scope 分层 + 每步 when 条件裁剪，未激活的工具连 schema 都不发送。
  TV 场景应用数量少，按「已安装/当前目标应用」路由即可，不需要检索器。
- **权限门与工具解耦**。dsh 的确认门是执行流水线上的独立策略层（allow/deny/ask），
  工具本体不写权限逻辑，插件工具无法绕过。本仓库的
  `DangerousActionClassifier` + `AgentConfirmationGate` 已符合该形态，插件化不得改变它。
- **宿主吃自己的插件 API**。pi 内置能力自身也是 extension；对应本方案即影视仓
  作为第一个插件迁移，接口以它验证。

结论：采用「代码插件 + 按需知识」混合形态。应用专属的确定性编排
（远程搜索、页面解析、起播验证）是代码，纯 markdown skill 无法承载；
而应用操作知识（界面结构、注意事项）应是按需加载的知识，不常驻提示词。

## 目标

1. `core` 定义 `TvAppPlugin` 接口：id、显示名、包名候选、专属工具定义贡献、
   搜索/播放网关工厂（可空）、应用知识文档（按需加载的文本，可空）。
   通用工具（device/task）保留在通用目录，任何插件都可用。
2. 影视仓成为第一个插件 `TvBoxPlugin`，现有行为完全不变（测试全绿）。
3. `AgentToolCatalog` 拆分为通用定义 + 激活插件贡献；`AgentToolSchema` 不再静态全局，
   改为按激活插件生成，`AgentExecutor` 每次任务接收实际工具集——未激活插件的工具
   不暴露给 LLM（参考 pi 的活动工具集与 dsh 的 schema 裁剪）。
4. 提示词中的「影视仓」字样改由激活插件的显示名注入；应用知识文档不常驻提示词，
   通用工具 `app_guide`（无参数或按插件 id）按需返回激活插件的知识文本
   （参考两级渐进式披露，目录常驻、正文按需）。
5. 运行时按已安装应用检测激活插件；未安装任何插件应用时退化为纯通用 Agent
   （只有通用工具，靠 LLM + 观测操作任意界面）。
6. 新增应用（如爱奇艺）只需新增一个插件实现并注册，不改通用层。

## 非目标

- 不做运行时动态加载（插件随 APK 编译，注册表静态列举；热加载演进见下文）；
- 不在本变更内实现第二个真实应用插件（用假插件验证扩展性）；
- 不改协议、配对、确认门、缓存安全规则；插件工具同样经过危险动作分类与确认门；
- 不引入工具检索（BM25）、多来源 skill 目录覆盖、插件 UI 渲染等 pi/dsh 的桌面级机制；
- 不改前端。

## 热加载演进路线（后续独立变更，不在本次范围）

- 插件接口设计保持「纯 JVM、无 Android 依赖、注册与实例化分离」，未来可由
  `DexClassLoader` 加载 dex 插件而无需改接口（本应用 targetSdk 29，不触发
  Android 14 对 target 34+ 的可写 dex 限制）。
- 演进顺序建议：静态注册（本次）-> 声明式插件包（JSON 描述页面特征与动作脚本，
  由宿主解释，复用成功路径缓存的脚本模型，无任意代码执行风险）-> 局域网导入
  dex 插件（签名校验 + 插件 API 版本检查）-> 公网插件市场（需单独决策，
  当前项目明确不提供公网访问）。
- 无论哪种形态，插件工具都必须经过危险动作分类与确认门，加载失败要隔离，
  不得拖死 Agent 主循环。

## 验收标准

- `:core:test :server:test :app:testDebugUnitTest` 全部通过；
- 现有影视仓相关测试不降低覆盖，行为断言不变；
- 新增测试证明：注册假插件后其工具出现在 Schema 与执行注册表，
  未激活插件的工具不暴露给 LLM；无插件时 Agent 仅带通用工具运行；
- `app_guide` 按需返回激活插件知识，未激活时返回结构化说明；
- `grep` 确认通用层（agent/、device/ 核心）不再出现「影视仓」字样
  （缓存关键词、状态文案随插件迁移或改为插件显示名）。

## 风险

- `AgentToolContext` 当前直接持有 search/playback，`AgentToolSchema.tools` 是静态全局，
  插件化后需按任务注入激活插件的依赖与工具集，改动面涉及 AgentLoop、AgentTools、
  AgentExecutor、server 装配与大量测试构造点；
- 缓存指纹含目标应用版本，插件化后环境键需包含插件标识，避免跨应用误命中；
- 提示词中「影视仓」字样分布较广（含缓存关键词、状态文案），需逐一迁移而非全局替换；
- 缓解：分任务小步迁移，每步跑相关模块测试；影视仓迁移前后用同一批测试断言行为。