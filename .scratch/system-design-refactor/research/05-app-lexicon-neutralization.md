# 预研：05 通用层文案与敏感字段中性化

**类型**：决策预研（只调研，不解决）
**关联工单**：`.scratch/system-design-refactor/issues/05-app-lexicon-neutralization.md`
**结论一句话**：敏感字段模式抽成可注入集合（插件贡献 tvPlayUrl 类资源 ID，通用层保留 URL/token 框架模式）；「目标应用」身份文案改用插件 displayName，未激活回退中性词「目标应用」；与身份无关的文案保持中性。

## 现状核实

- `SensitiveTextRedactor` 是静态 `object`（`core/src/main/kotlin/com/ohmytv/core/device/SensitiveTextRedactor.kt:8`），硬编码 `PLAY_URL_RESOURCE = Regex("(?i)tvPlayUrl")`（:24）与 `BARE_PLAY_URL_FIELD`（:25），另有「播放地址」标签（:12）。通用模式（URL、m3u8、Bearer、JWT、api_key、token 标签，:11-23）与应用无关，不应下沉。
- 静态调用点众多：`redact` 与 `redactNodeText` 被 `AgentMemory`、`AgentPrompts`、`AgentReflector`、`UiAutomatorDumpParser`、`DeviceCommandHandler`、`TaskCacheModels`、`TaskCacheRecorder`、`PlaybackUiParser`、`SearchTool`、`SearchCommandHandler`、`WebSocketConnectionHandler` 等十余处直接调用（Grep 已核实）。
- `SettingsStatusPresenter` 是静态 `object`（`core/src/main/kotlin/com/ohmytv/core/status/RuntimeStatus.kt:47`），`present(status)`（:53）写死「影视仓」标签（:64）与「未检测到影视仓」（:119）。`RuntimeStatus` 数据类（:4-22）没有显示名字段。
- 消费方：`app/.../SettingsActivity.kt:180`、`core/.../SettingsStatusPresenterTest.kt`、`app/.../SettingsStatusModelTest.kt`。
- `SearchCommandHandler`（`server/src/main/kotlin/com/ohmytv/server/commands/SearchCommandHandler.kt:25`）写死「影视仓」文案（:80）；其在 `WebSocketConnectionHandler.kt:71` 构造，仅传入 `controller.searchGateway`。
- `TvAgentController` 已有 `activeAppPlugin: TvAppPlugin?`（`TvAgentController.kt:142`），由 `TvAgentRuntime.kt:267` 从 `activePlugin?.plugin` 注入；`AndroidRuntimeStatusProvider`（`app/.../AndroidRuntimeStatusProvider.kt:26`）持有 `controllerProvider`，可读 `controller.activeAppPlugin?.displayName`。
- 中性词「目标应用」在提示词层已有先例：`AgentPrompts.kt:209` 在 `targetAppName` 为空时回退「目标应用」。

## 决策点 1：敏感模式是否抽成可注入集合

### 选项 A：字段级敏感模式抽成注入集合（推荐）

- **改法**：定义 `SensitiveFieldPattern`（resourceId 正则 + 裸字段正则），`TvAppPlugin` 新增可空/默认空属性贡献；`SensitiveTextRedactor` 的字段级逻辑（`redactNodeText` 与 `BARE_PLAY_URL_FIELD`）改为接收该集合，通用 URL/token 框架模式不变。插件语义通过构造/上下文注入到需要它的调用点。
- **影响**：新插件可声明自己的敏感资源 ID（如别的播放地址字段）；通用层不再持有 `tvPlayUrl` 知识。代价是十余处静态调用点要把字段集合传进来，是主要改造成本。
- **破坏性**：高（`object` 静态方法被十余处直接调用，全部要改签名或引入实例注入）。

### 选项 B：可配置单例

- **改法**：`object` 加 `@Volatile` 可变字段 + `configure(fields)`，默认内置 tvPlayUrl 保持兼容。
- **影响**：调用点不改；但全局可变状态，测试隔离差、并发装配有风险。
- **破坏性**：低，但架构不干净，不推荐。

### 选项 C：拆出独立字段注册表实例

- **改法**：新增 `SensitiveFieldRegistry`（实例），脱敏器提供带 registry 的实例路径；通用 URL/token 脱敏仍走静态 `object`；装配处（`TvAgentRuntime`）构造 registry 并注入到 `DeviceCommandHandler`、`AgentMemory` 等字段级脱敏点。
- **影响**：把「通用脱敏」与「应用字段脱敏」拆成两层，破坏面比选项 A 小。
- **破坏性**：中。

**推荐**：选项 C 的拆层方向（通用 object + 字段 registry 实例），语义等价于选项 A 但破坏更可控。`tvPlayUrl` 只出现在 resourceId 场景（`redactNodeText` :48-53 与裸字段 :36），因此只需把这两处参数化，`redact` 的通用部分不动。

## 决策点 2：状态/命令层文案是否改用 displayName

### 选项 A：RuntimeStatus 增加显示名字段（推荐）

- **改法**：`RuntimeStatus` 加 `targetAppDisplayName: String?`，由 `AndroidRuntimeStatusProvider` 从 `controller.activeAppPlugin?.displayName` 填充；`SettingsStatusPresenter` 用 `displayName ?: "目标应用"`。`SearchCommandHandler` 单独加构造参数 `targetAppName`，由 `WebSocketConnectionHandler` 从 `controller.activeAppPlugin` 传入（它不走 RuntimeStatus）。
- **影响**：显示名成为状态快照的一部分，TV 设置页与网页 `/api/status` 可一致拿到中性显示名。注意 `/api/status` 经 `RuntimeStatusDto`（`server/.../routes/ConfigRoutes.kt:61`）序列化，若要把显示名透出给网页，需同步 DTO 与 `web/src/api` 消费端。
- **破坏性**：中（RuntimeStatus 构造点、SettingsStatusPresenterTest、AndroidRuntimeStatusProviderTest、SettingsStatusModelTest 需更新；若透出网页则再加 DTO 与前端同步）。

### 选项 B：只改 present 签名加参数

- **改法**：不改数据模型，`SettingsStatusPresenter.present(status, targetAppName)` 加参，调用点（SettingsActivity、测试）传入；SearchCommandHandler 同样加参。
- **影响**：改动最小，不动 RuntimeStatus 与 DTO。
- **破坏性**：低-中（present 是纯函数，测试少）。

### 选项 C：保持「影视仓」硬编码

- 不接受，直接违背「通用层不持有应用知识」主线。

**推荐**：选项 A 作为最终态（显示名入快照，TV/网页一致）；若需控制改动范围可先落选项 B。理由：`RuntimeStatus` 本就是 TV 与网页共用的自检快照（`RuntimeStatus.kt:3` 注释），把显示名放进快照最符合数据归属。

## 决策点 3：哪些文案本就应保持中性

- **应保持中性（不依赖插件显示名）**：Shizuku 激活命令、无障碍、LLM 配置提示、Agent/服务/任务状态等与「目标应用身份」无关的文案（`RuntimeStatus.kt:48-82` 的其余条目），保持现状。
- **应改用 displayName（描述目标应用身份）**：设置页「影视仓」标签（:64）、「未检测到影视仓」（:119）、搜索建议「检查影视仓是否正常运行」（`SearchCommandHandler.kt:80`）。
- **未激活回退词**：统一用「目标应用」，与 `AgentPrompts.kt:209` 既有先例保持一致。
- **边界提示**：危险分类的 `categoryLabel`（工单 04）是通用危险类别，不应带应用名；本工单不触碰。
- **范围外**：`web/src/views/DeviceView.vue`、`ControlView.vue` 等前端也硬编码「影视仓」，属前端层而非本工单的 core/server 通用层；若后续要透出 displayName 给网页，前端消费端需一并改。
