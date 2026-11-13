# 系统设计重构与优化（通用化主线）

## Destination

产出一份按优先级排序的系统设计重构/优化决策清单，每条含「问题—理由—改法—影响—依赖」，作为后续实际重构的输入。以「通用化」为标尺（新增第二个目标应用不改通用层），破坏性改动纳入评估但按破坏性高低标注排序。只规划，不落地实现代码。

## Notes

- 领域：Android TV 语音代理。模块依赖方向 `protocol ← core ← server ← app`，不得反转。
- 每次解决工单应 consult 的技能：grilling、domain-modeling。
- 关键 ADR：0001/0007/0008（设备通道路由）、0005（快路径缓存）、0009（应用插件化，「知识归插件」是本次主线依据）。
- 标尺：通用化。判据是「新增第二个目标应用，是否需要改通用层/服务层」。
- 风险偏好：破坏性改动（改模块边界、协议、公共接口）纳入评估，逐条标注破坏性高低。
- 参考文档：`GLOSSARY.md`（术语）、`docs/adr/`、根 `AGENTS.md`（模块边界与装配）。

## Decisions so far

- [协议单一真源路线研究](issues/08-protocol-single-source.md): 推荐契约测试 + 前端未知 type 校验（共享 golden fixture + 编译期穷尽性），暂缓单一 schema 代码生成（JSON Schema→Kotlin 无 sealed class 生成，且只能消掉类型定义重复）。
- [目标应用身份知识的单一真源](issues/01-target-app-identity-source.md): 身份知识（包名+搜索端口）真源归激活插件；删除 TargetAppDetector 统一到 AppPluginRegistry.detectActive；TvAgentConfig 移除默认值改运行时注入；搜索端口纳入 TvAppPlugin contract。
- [server 播放依赖抽象对称](issues/02-playback-abstraction-symmetry.md): 新增宽接口 PlaybackOrchestratorPort 给命令层，PlaybackRunner 保留作 Agent 窄接口；TvAgentController 不再持有具体类，改依赖接口。
- [通用层工具语义脱钩](issues/03-tool-semantics-decoupling.md): AgentToolDefinition 增能力标签（AgentToolCapability）让插件声明起播/换源语义；删除 AgentToolSchema 转发壳；AgentExecutor.decide 去掉 tools 默认参数强制传参。
- [危险动作分类器插件化](issues/04-dangerous-classifier-pluggable.md): TvAppPlugin 增声明式 dangerousSemantics，通用层保留匹配引擎与安全关键逻辑；TaskCacheReplayer 注入语义集合。
- [通用层文案与敏感字段中性化](issues/05-app-lexicon-neutralization.md): 敏感字段拆 SensitiveFieldRegistry 实例（插件贡献 tvPlayUrl 类字段）；RuntimeStatus 增 targetAppDisplayName，文案用 displayName 回退「目标应用」。
- [AgentLoop 状态机拆分](issues/06-agent-loop-decomposition.md): 按职责组件化（AgentExecutionContext + LoopGuard/DangerGate/PopupCloseStep/TrajectoryRecorder/TerminalBuilder/StepPostProcessor）；先抽 context + 快路径顶层拆，再逐段提取。澄清：插件注入已解耦，本工单价值是可维护性/可测试性。
- [DeviceGateway 接口收窄与路由/观测单一真源](issues/07-device-gateway-narrowing.md): 单接口 + 结构化能力结果 + 路由从 DeviceCapabilities 派生；tap 改传观测快照（需修订 ADR-0007）；lastPlayback 改工具结果回传 + AgentLoop 持有。
- [TvAgentRuntime 装配拆分与纯逻辑下沉边界](issues/09-runtime-assembly-and-core-boundary.md): 按层拆 buildXxx 工厂；抽 debugExtraLaunchPackages 单一入口 + 复用 activePlugin/detection 版本；写 ADR-0010 并下沉 ConfirmationStateMachine/NetworkAddress/QrCodeMatrix（PipFullscreenPolicy 留 app）。
- [缓存环境键纳入插件 id](issues/10-cache-env-plugin-id.md): TaskCacheEnvironment 增 pluginId；旧缓存自动失效，无需迁移。
- [插件工厂提供播放编排端口](issues/11-plugin-playback-port-factory.md): TvAppPlugin 增 playbackOrchestratorPort(deps) 工厂；TvAgentRuntime 从 activePlugin 取 port，不再自己 new。
- [web 页面插件功能分区](issues/12-web-plugin-capability-zones.md): 按通用能力/插件特性分区；插件区块由安装情况自然决定（插件提供 displayName+图标），能力由插件声明驱动；未激活时通用层完全可用。
- [AndroidRuntimeStatusProvider 重复检测收敛](issues/13-android-status-provider-detection.md): 复用 initialize 的检测结果（工单 01 后复用 activePlugin），不再每次 snapshot 调 detect；刷新由重新检测按钮触发。

## Not yet specified

（空：所有 fog 已 graduate 成工单并解决。）

## Out of scope

- 新增功能：TTS、多用户、多电视、公网访问、HTTPS、自动支付/登录（AGENTS.md 已排除）。
- 手机原生 App 重写界面或新增服务端接口。
- 落地重构代码本身：本图只产出决策清单，不写实现。
