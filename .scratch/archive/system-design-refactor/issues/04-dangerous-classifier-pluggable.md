# 04: 危险动作分类器插件化

**Type:** grilling
**Status:** resolved

## Question

`DangerousActionClassifier`（`core/agent/DangerousActionClassifier.kt:46` 起）是静态单例，工具名规则与中文关键词（约 269–311 行）全部硬编码，无插件贡献接口。ADR-0009 要求插件专属工具同样过确认门，但分类器无法让插件贡献危险语义。

需拍板的决策点：

1. 是否引入插件贡献接口，让插件声明自己的危险工具名与危险语义（如「卸载」「支付」「登录」「删除内容」）？
2. 通用层保留什么框架性分类逻辑，插件贡献什么语义？
3. 新增危险工具或新应用的危险语义如何不再改通用层？

## 背景

当前新增一个危险工具或新目标应用的危险语义，都必须改通用层分类器。阻碍通用化。危险动作确认链（TV 本地确认 + 手机网页确认）的语义层应可扩展。

## Answer

### 决策（2026-11-13）

1. **声明式危险语义接口**：`TvAppPlugin` 新增 `dangerousSemantics`（默认空），按 `DangerousActionCategory` 分组携带「危险工具名关键字、强动作短语、精确标签、短标签关键词」。`DangerousActionClassifier` 增加接收语义集合的分类入口（`classify(call, observation, semantics)`），通用层保留匹配引擎与安全关键逻辑（`signature`、`buildAction` 的 reason/action、拒绝去重）。
2. **边界**：通用层保留六类枚举、匹配引擎、签名/去重/文案、`install/uninstall/delete` 等通用动作词；插件贡献应用专属危险工具名关键字（会员/支付类）与影视仓领域词表（会员/vip/支付/购买/开通）。
3. **`TaskCacheReplayer` 注入语义集合**：回放时也用插件语义判断，保持与写入缓存一致。

### 影响

- 破坏性：中。三个调用点签名加参数；`DangerousActionClassifierTest` 拆成「框架分类测试」与「插件语义分类测试」两组。
- 与工单 03 协同：`AgentToolCapability` 与 `dangerousSemantics` 可共用同一能力标签枚举。
- 安全语义（签名/去重/文案）统一留框架层，不因插件各自实现而漂移。
