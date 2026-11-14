# 示例：TvBoxPlugin 关键片段

来源：`core/src/main/kotlin/com/ohmytv/core/apps/tvbox/TvBoxPlugin.kt`。仅摘关键部分，实施时以源码为准。

## 身份与能力

```kotlin
class TvBoxPlugin : TvAppPlugin {
    override val id: String = "tvbox"
    override val displayName: String = "影视仓"
    override val packageCandidates: List<String> = PACKAGE_CANDIDATES
    override val searchPort: Int? = SEARCH_PORT
    override val icon: String = ICON

    override val capabilities: List<PluginCapability> = listOf(
        PluginCapability.SEARCH,
        PluginCapability.PLAYBACK,
        PluginCapability.SWITCH_SOURCE,
        PluginCapability.LAUNCH_APP,
    )
```

## 知识（按需加载）

```kotlin
    override val guide: String = """
        影视仓操作要点：
        - 搜索优先调用 search 工具（远程接口），失败会自动回退界面搜索。
        - 起播使用 play 工具，cardNodeId 只在刚观测到搜索结果时有效。
        - 追加指令（下一集、换源、暂停）优先复用上一轮片名。
    """.trim()
```

## 工具贡献

```kotlin
    override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = listOf(
        { AgentToolDefinition(SearchTool.SPEC) { SearchTool(it.search) } },
        {
            AgentToolDefinition(PlayTool.SPEC, PlayTool.CAPABILITY) {
                PlayTool(PlaybackStartOperation(it))
            }
        },
        { AgentToolDefinition(PlaybackActionTool.SPEC) { PlaybackActionTool(it.device) } },
    )
```

## 危险语义与敏感字段

```kotlin
    override val dangerousSemantics: List<DangerousActionSemantics> = listOf(
        DangerousActionSemantics(
            category = DangerousActionCategory.PAYMENT_MEMBERSHIP,
            toolNameKeywords = listOf("vip", "member", "purchase", "subscribe"),
            strongPhrases = listOf("开通会员", "续费", "订阅", "付费观看"),
            exactLabels = setOf("购买", "支付", "付费", "充值", "会员"),
            shortLabelKeywords = listOf("支付", "购买", "付费"),
        ),
    )

    override val sensitiveFields: SensitiveFieldPatterns = SensitiveFieldPatterns(
        resourceIdPatterns = listOf(SENSITIVE_PLAY_URL_RESOURCE),
        bareFieldPatterns = listOf(SENSITIVE_PLAY_URL_FIELD),
    )
```

## 播放编排端口

```kotlin
    override fun playbackOrchestratorPort(deps: PlaybackDependencies): PlaybackOrchestratorPort =
        PlaybackOrchestrator(
            device = deps.device,
            searchGateway = deps.searchGateway,
            clock = deps.clock,
            targetPackageName = deps.targetPackageName,
        )
```

## 注册（唯一装配点）

`app/src/main/kotlin/com/ohmytv/agent/TvAgentRuntime.kt`：

```kotlin
val pluginRegistry = AppPluginRegistry(listOf(TvBoxPlugin()))
```
