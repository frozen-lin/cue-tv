# 预研：04 危险动作分类器插件化

**类型**：决策预研（只调研，不解决）
**关联工单**：`.scratch/system-design-refactor/issues/04-dangerous-classifier-pluggable.md`
**结论一句话**：引入「声明式危险语义」接口，把插件语义（危险工具名 + 危险文本词表）下沉到插件，通用层只保留分类框架与安全关键逻辑（签名生成、去重、文案构造）。

## 现状核实

- `DangerousActionClassifier` 是静态 `object`（`core/src/main/kotlin/com/ohmytv/core/agent/DangerousActionClassifier.kt:46`），入口 `classify`（:48）与快路径判断 `containsDangerousAction`（:76）均无插件上下文。
- 六类危险枚举在 :13-20；`categoryLabel` 硬编码中文标签（:96-103）。
- 工具名规则 `TOOL_NAME_RULES`（:269-277）与中文短语/精确标签/关键词（:279-311）全部硬编码在通用层。
- 调用点有三处，能力差异明显：
  - `AgentLoop.kt:436` —— 慢路径主循环，已有 `activePlugin: TvAppPlugin?` 构造参数（:65），可直接拿到插件。
  - `TaskCacheReplayer.kt:94` —— 快路径回放，`TaskCacheReplayer` 无插件引用，目前只回放「无危险」的干净轨迹。
  - `WebSocketConnectionHandler.kt:458` —— 网页直控设备动作，可通过 `controller.activeAppPlugin` 拿到插件（`TvAgentController.kt:142`）。
- `TvAppPlugin` 接口（`core/src/main/kotlin/com/ohmytv/core/apps/TvAppPlugin.kt:13`）只贡献 id/displayName/packageCandidates/guide/toolDefinitions，无危险语义贡献。
- ADR-0009 决策 6 明确「插件工具同样经过分类器与确认门，插件无权绕过」（`docs/adr/0009-app-plugins.md:30-31`）。

## 决策点 1：是否引入插件贡献接口

### 选项 A：声明式语义接口（推荐）

- **改法**：`TvAppPlugin` 新增可空属性（默认空），例如
  `val dangerousSemantics: DangerousSemantics get() = DangerousSemantics()`。
  `DangerousSemantics` 按 `DangerousActionCategory` 分组携带「危险工具名关键字、强动作短语、精确标签、短标签关键词」。`DangerousActionClassifier` 增加接收语义集合的分类入口（`classify(call, observation, semantics)`），通用层保留匹配引擎与文案构造；现有 6 类中文词表从通用层迁到 `TvBoxPlugin`。
- **影响**：新插件只声明「什么是危险」，通用层决定「怎么确认」；`signature`（:239-251）、`reason/action`（:81-94）、拒绝去重（`AgentLoop.kt:679`）这些安全关键逻辑统一留在框架层，不会因插件各自实现而不一致。
- **破坏性**：中。三个调用点签名要加参数；`DangerousActionClassifierTest` 直接调用旧签名且断言具体中文词表，需改为「框架 + 插件语义」两组测试。

### 选项 B：命令式回调接口

- **改法**：插件实现 `fun dangerousClassify(call, observation): DangerousAction?`，通用层先跑框架逻辑再跑插件回调。
- **影响**：插件自由度最大，可对界面做任意定制判断。
- **破坏性**：中，但语义一致性风险高——签名、去重键、reason/action 文案会被每个插件重复实现，安全语义（「同一签名拒绝后不再询问」）容易漂移。不建议。

### 选项 C：保持 object + 全局规则注册

- **改法**：装配时 `DangerousActionClassifier.register(plugin)` 把激活插件的规则塞进单例。
- **影响**：调用点几乎不动，改动最小。
- **破坏性**：低但隐患大——全局可变状态，多插件/热加载/并发装配/测试隔离都变差，违背纯 JVM 可测试方向。

**推荐**：选项 A。签名与去重是确认链的安全核心，必须留在通用层；声明式让插件只贡献「危险语义」，不碰「确认机制」。

## 决策点 2：通用层保留什么框架逻辑，插件贡献什么语义

- **通用层保留（框架）**：
  - 六类通用危险枚举与 `categoryLabel`（`DangerousActionClassifier.kt:13-20,96-103`），它们语义中立、跨应用通用。
  - 匹配引擎：工具名子串、强动作短语、精确标签、短标签长度阈值（:198-215）、`MAX_SHORT_LABEL_LENGTH`（:265）。
  - 安全关键逻辑：`signature`（:239-251）、`buildAction` 的 reason/action（:81-94）、拒绝去重（`AgentLoop.kt:679`）。
  - 「取哪些文本」逻辑 `contextTexts`/`argumentTexts`（:105-165）：依赖通用工具名 `tap/press_key/set_text/search/play/switch_source/ask_user`，属通用工具协议，不该下放。
- **插件贡献（语义）**：
  - 危险工具名关键字（对应 :269-277 中应用专属部分，如会员/支付类工具名）。
  - 危险文本短语/精确标签/关键词（对应 :279-311 中「会员、vip、支付、购买、开通」等影视仓领域词）。
- **边界判断**：`install/uninstall/delete` 这类动作词与具体应用无关，应保留为通用层默认框架规则；「会员/vip/支付」是影视仓领域语义，下沉到插件。

## 决策点 3：新增危险工具或新应用语义如何不再改通用层

- **新增通用危险工具**：改通用层工具名规则是合理且可接受的——通用工具本就归通用层，新增通用能力理应改通用层。
- **新应用的危险语义**：只需在新插件的 `DangerousSemantics` 里声明，通用层零改动。这是主线收益。
- **验证方式**：`TvBoxPlugin` 声明语义 + 通用层保留框架默认词表（`install/uninstall/delete` 等），测试拆成「框架分类测试」与「插件语义分类测试」两组，确保 `DangerousActionClassifierTest` 的现有断言在新结构下仍可表达。

## 附注

- `TaskCacheReplayer`（`TaskCacheReplayer.kt:94`）无插件引用；回放的是「已确认无危险」的缓存轨迹，且命中危险会立即回退慢路径（:95-99）。若插件语义也要在回放时生效，需给 `TaskCacheReplayer` 注入语义集合或插件引用——属实现阶段细节，预研记为「需新增一个构造参数」。
