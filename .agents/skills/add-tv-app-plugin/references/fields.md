# TvAppPlugin 字段表

来源：`core/src/main/kotlin/com/ohmytv/core/apps/TvAppPlugin.kt`。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `id` | `String` | 是 | 稳定标识，小写连字符；用于缓存环境键与日志。 |
| `displayName` | `String` | 是 | 注入提示词与状态页，例如「影视仓」。 |
| `packageCandidates` | `List<String>` | 是 | 包名候选，按优先级排列；命中任一即视为已安装。 |
| `searchPort` | `Int?` | 否 | 远程搜索服务端口；`null` 表示无远程搜索能力，默认 `null`。 |
| `guide` | `String?` | 否 | 应用操作知识，由通用 `app_guide` 按需加载，默认 `null`。 |
| `toolDefinitions()` | `List<(AgentToolContext) -> AgentToolDefinition>` | 否 | 专属工具定义；默认空。 |
| `dangerousSemantics` | `List<DangerousActionSemantics>` | 否 | 插件专属危险语义；默认空，只使用通用词表。 |
| `sensitiveFields` | `SensitiveFieldPatterns` | 否 | 插件专属敏感字段模式；默认 `EMPTY`。 |
| `playbackOrchestratorPort(deps)` | `PlaybackOrchestratorPort?` | 否 | 确定性播放编排端口；`null` 表示无播放能力，默认 `null`。 |
| `capabilities` | `List<PluginCapability>` | 否 | 能力声明；网页按能力渲染插件区块，默认空。 |
| `icon` | `String?` | 否 | 受控图标标识，例如 `tv`；空时网页用默认图标。 |

## 相关类型

- `AgentToolDefinition(spec, capability, factory)`：`spec` 是 `LlmTool`，`capability` 是 `AgentToolCapability`，`factory` 接收 `AgentToolContext`。
- `DangerousActionSemantics(category, toolNameKeywords, strongPhrases, exactLabels, shortLabelKeywords)`：只声明「什么是危险」，分类、签名与确认去重由通用层处理。
- `SensitiveFieldPatterns(resourceIdPatterns, bareFieldPatterns)`：资源 ID 命中整段文本不进入观测；裸字段名命中连取值一起隐藏。
- `PluginCapability`：`SEARCH("search")`、`PLAYBACK("playback")`、`SWITCH_SOURCE("switchSource")`、`LAUNCH_APP("launchApp")`。

## 依赖方向

`protocol ← core ← server ← app`。插件是纯 JVM 定义，不依赖 Android；运行时装配由宿主 `TvAgentRuntime` 完成。
