---
name: add-tv-app-plugin
description: 在 cue-tv 项目中新增一个电视应用插件（TvAppPlugin），例如支持新的目标应用。强烈推荐先连电视真机走查目标应用，再据走查结论贡献专属工具、操作知识、危险语义、敏感字段或确定性播放编排。当需要扩展 AppPluginRegistry 时使用。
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
4. 按形态选模板：有确定性编排看 `core/.../apps/tvbox/TvBoxPlugin.kt`；仅知识看 `core/.../apps/ktcp/KtcpPlugin.kt` 与 `core/.../apps/xiaodianshi/XiaoDianShiPlugin.kt`；有专属工具但无编排看 `references/example-qigua.md`
5. 本技能的 `references/fields.md`、`references/example-tvbox.md`、`references/walkthrough.md`、`references/checklist.md`

## 第一步（强烈推荐）：真机走查

强烈推荐的起点，但不是硬性前置。插件的价值来自目标应用的真实行为；跳过这一步写出的 `guide` 容易退化成泛泛提示词。实在无法连电视时才按已有资料实现，并在交付说明里标注推断来源。

1. 先 `adb devices` 看设备是否已连接，已连接就不要重复 `adb connect`。用 `scrcpy` 投屏，或手机网页遥控加实体遥控器。
2. 用户给出应用名但没给包名时，按标签反查，不要靠猜测：
   ```bash
   adb shell pm list packages -3
   # 对每个候选包拉取 APK 后读 application-label
   adb shell pm path <pkg>
   adb shell cp <apk_path> /sdcard/app.apk   # Git Bash 下避免路径被转换
   adb pull /sdcard/app.apk .tmp/app.apk
   aapt dump badging .tmp/app.apk | grep application-label
   ```
   记录「标签 → 包名 → 版本 → 入口 Activity」，确认后再写 `packageCandidates`。
3. 每走一步抓一次现场：`pwsh tools/dump-ui.ps1 -TvIp <TV_IP> -ScreenshotOutput .tmp/ui/<step>.png`。记录 `text`、`content-desc`、`resource-id`、控件类型、`focused`/`clickable`；自绘应用往往只有 `content-desc`。
4. 每按一次键就重新 `observe` 确认焦点，再决定下一次按键。连续快速注入会跳过目标菜单项，误入会员或购买页。
5. 完整走固定路径：启动 → 首页 → 搜索输入 → 结果卡片 → 详情 → 选集 → 起播。记录广告、更新、评分、VIP 弹窗与默认焦点。
6. 单独验证输入方式：`set_text` 与 `adb shell input text` 是否有效；若只能 DPAD 逐字母输入，记下键盘布局、联想词触发方式与确认键。
7. 记录边界：搜索无结果、贴片广告期间 UI dump 失败、播放中节点不可读、`media_state` 是否可用、强制登录。
8. 结论写入 `.scratch/<feature>/walkthrough.md`，模板见 `references/walkthrough.md`。
9. 按映射表把结论落到插件字段；走查没覆盖的字段写「不适用/未验证」并记原因，不要凭空编写：

| 走查发现 | 落到插件哪里 |
| --- | --- |
| 应用标签与包名不一致 | APK `application-label` 反查结果 → `packageCandidates` |
| 固定路径可确定执行（搜索 → 选卡 → 起播） | `playbackOrchestratorPort()` 与 `apps/<id>/playback/`，否则留空并说明 |
| 应用暴露可用的远程搜索端口 | `searchPort` |
| 可读标题但输入只能按键 | `guide`、`navigationHints`、`apps/<id>/tools/` 的专属工具 |
| 弹窗类型、默认焦点、可用按键 | `guide`、`navigationHints` |
| 应用内专属动作（如选集、下一集） | `apps/<id>/tools/` 的专属工具 |
| 充值、购买、登录、安装等语义 | `dangerousSemantics` |
| 播放地址、网盘 token、Cookie | `sensitiveFields`，字段名靠推断时标注来源 |
| 多个插件可能同时安装 | 专属工具名加 `<id>_` 前缀，避免被通用层按注册顺序去重 |

走查完若上表一项都填不出来，就不要新增插件，回到「何时不该新增插件」。

## 实现步骤（走查之后）

1. 建目录 `core/src/main/kotlin/com/ohmytv/core/apps/<id>/`，`id` 为小写连字符。
2. 实现 `TvAppPlugin`：必填 `id`、`displayName`、`packageCandidates`；按走查证据填 `searchPort`、`guide`、`navigationHints`、`toolDefinitions()`、`dangerousSemantics`、`sensitiveFields`、`playbackOrchestratorPort()`、`capabilities`、`icon`。字段细节见 `references/fields.md`。
3. 专属工具放 `apps/<id>/tools/`，实现 `AgentTool`，用 `AgentToolDefinition(spec, capability, factory)` 声明；名字用 `<id>_` 前缀保证跨插件唯一，能力标签用 `AgentToolCapability`。
4. 工具只在前台命中该插件时进入 Schema 与执行注册表；不要假设工具在任何界面都可调用。
5. 领域编排放 `apps/<id>/search/` 与 `apps/<id>/playback/`；通用抽象（接口与模型）放 `core/search/`、`core/playback/`，不要反转依赖方向。
6. 操作知识写入 `guide`，由通用 `app_guide` 工具按需加载；简短按键事实写入 `navigationHints`，不要塞进通用提示词。
7. 不实现 `playbackOrchestratorPort()` 时，在走查记录与交付说明写明原因（例如无远程搜索端口、输入法不可写），不要只留一个 `null`。
8. 注册：在 `app/src/main/kotlin/com/ohmytv/agent/TvAgentRuntime.kt` 的 `AppPluginRegistry(listOf(...))` 加入插件实例。这是唯一装配点。
9. 缓存：插件 `id` 已自动纳入缓存环境键（`UiFingerprint.pluginId`、`TaskCacheEnvironment.pluginId`），无需手工处理，也不要硬编码。
10. 测试：`core` 单测覆盖插件检测、工具行为、危险语义分类、工具名不冲突；优先用 `testkit` 假实现；运行 `./gradlew :core:test :server:test :app:testDebugUnitTest`。
11. 文档：按需同步 `docs/DELIVERY.md`、`GLOSSARY.md`、`docs/adr/`。

## 必须同步的位置

- 装配：`TvAgentRuntime.kt` 的 `AppPluginRegistry(listOf(...))`。
- 工具 Schema：无需改通用注册表，`toolDefinitions()` 在插件激活时自动进入 Schema 与执行注册表；同名工具按注册顺序去重，所以名字必须跨插件唯一。
- 工具可用性：`AgentToolCatalog.pluginToolOwners()` 按前台包名过滤，专属工具不会在其他应用界面出现。
- 缓存：`pluginId` 自动参与，无需改。
- 网页能力：`PluginCapability` 的字符串值是契约，新增能力需同步 `web/src/api/protocol.ts` 与前端渲染；复用现有值时无需改。
- 危险确认：插件语义走通用 `DangerousActionClassifier` 与 `AgentConfirmationGate`，不得绕过。
- 文档：根 `AGENTS.md`「修改时必须同步的位置」、`docs/DELIVERY.md`、`GLOSSARY.md`。

## 验收

- 留下 `.scratch/<feature>/walkthrough.md`，每项插件贡献都能追溯到走查结论；未走查或推断字段已在交付说明标注来源。
- 工具名带插件前缀；两个插件同时安装时互不顶替，未激活插件的工具不出现。
- 不实现的适用项有明确原因，没有空占位。
- `./gradlew :core:test :server:test :app:testDebugUnitTest` 通过。
- 插件未激活时，Agent 退化为纯通用 Agent（只有通用工具）。
- 审计与协议不出现敏感字段（如播放地址）。
- 逐项核对 `references/checklist.md`。

## 引用

- 字段表：`references/fields.md`
- 有编排示例：`references/example-tvbox.md`
- 有工具无编排示例：`references/example-qigua.md`
- 走查记录模板：`references/walkthrough.md`
- 验收清单：`references/checklist.md`
