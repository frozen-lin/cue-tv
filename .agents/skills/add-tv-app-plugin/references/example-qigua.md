# 示例：QiguaPlugin（有专属工具、无确定性编排）

来源：`core/src/main/kotlin/com/ohmytv/core/apps/qigua/QiguaPlugin.kt`。适用于界面可读、但没有远程搜索端口且输入只能按键的应用。

## 身份与能力

```kotlin
class QiguaPlugin : TvAppPlugin {
    override val id: String = "qigua"
    override val displayName: String = "银河奇异果"
    override val packageCandidates: List<String> = listOf("com.gitvdemo.video")
    override val icon: String = "tv"
    override val capabilities: List<PluginCapability> = listOf(
        PluginCapability.SEARCH,
        PluginCapability.PLAYBACK,
        PluginCapability.LAUNCH_APP,
    )
```

包名来自 APK `application-label='银河奇异果'` 反查，不是从用户给的应用名猜测。

## 知识按职责拆分

```kotlin
    override val guide: String = """
        银河奇异果操作要点：
        - 首页左侧菜单第一项是会员中心；去搜索按 UP 两次，每次按键后确认焦点。
        - 搜索页没有可写入输入框，set_text 与 input text 都无效；
          只能 DPAD 移动 + DPAD_CENTER 逐字母输入拼音。
        - 点击结果后先播贴片广告，广告结束才进入正片；播放中看 media_state。
    """.trim()

    override val navigationHints: String = """
        - 去搜索：从「首页」按 UP 两次到「搜索」，逐步确认焦点。
        - 搜索页自绘键盘：DPAD 移动 + DPAD_CENTER 逐字母输入拼音，set_text 无效。
    """.trim()
```

## 工具贡献（名字带前缀）

```kotlin
    override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = listOf(
        { AgentToolDefinition(QiguaSearchTool.SPEC) { QiguaSearchTool(it.device, TARGET_PACKAGE) } },
        {
            AgentToolDefinition(QiguaPlayTool.SPEC, QiguaPlayTool.CAPABILITY) {
                QiguaPlayTool(it.device)
            }
        },
        { AgentToolDefinition(QiguaControlTool.SPEC) { QiguaControlTool(it.device) } },
    )
```

`qigua_search`、`qigua_play`、`qigua_control` 避免与影视仓插件的
`search`、`play`、`playback_action` 冲突；同名工具会被 `AgentToolCatalog` 按注册顺序去重。

## 危险语义与敏感字段

```kotlin
    override val dangerousSemantics: List<DangerousActionSemantics> = listOf(
        DangerousActionSemantics(
            category = DangerousActionCategory.PAYMENT_MEMBERSHIP,
            strongPhrases = listOf("扫码购买会员", "开通VIP", "连续包年"),
            exactLabels = setOf("购买", "支付", "会员", "VIP"),
            shortLabelKeywords = listOf("支付", "购买", "会员"),
        ),
    )

    override val sensitiveFields: SensitiveFieldPatterns = SensitiveFieldPatterns(
        bareFieldPatterns = listOf(Regex("(?i)(qiyi|vip)_?token\\s*[=:：]?\\s*\\S+")),
    )
```

字段名来自客户端惯例时，在 `.scratch/<feature>/walkthrough.md` 标注「推断」，不要写成界面已验证。

## 不实现编排时写明原因

```kotlin
// 不覆盖 playbackOrchestratorPort()：
// 无远程搜索端口，中文输入依赖自绘键盘与拼音联想，无法确定性地按关键词起播。
// 原因记录在 .scratch/qigua/walkthrough.md。
```

## 注册（唯一装配点）

`app/src/main/kotlin/com/ohmytv/agent/TvAgentRuntime.kt`：

```kotlin
val pluginRegistry = AppPluginRegistry(
    listOf(TvBoxPlugin(), XiaoDianShiPlugin(), KtcpPlugin(), QiguaPlugin()),
)
```
