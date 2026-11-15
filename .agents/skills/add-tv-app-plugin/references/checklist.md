# 新增插件验收清单

## 真机走查（强烈推荐，非强制）

- [ ] 已 `adb connect` 连上电视，在目标应用里手工走完 启动 → 首页 → 搜索 → 选卡 → 详情 → 选集 → 起播（无法连接真机时可跳过并标注）。
- [ ] 关键界面有 `tools/dump-ui.ps1` 抓取的节点表格与截图记录。
- [ ] `.scratch/<feature>/walkthrough.md` 已填写（模板：`references/walkthrough.md`）。
- [ ] 插件的每项贡献都能追溯到走查结论；未走查时已在交付说明中标注推断来源。

## 实现

- [ ] 插件放在 `core/src/main/kotlin/com/ohmytv/core/apps/<id>/`，`id` 小写连字符。
- [ ] `id`、`displayName`、`packageCandidates` 已填写且准确。
- [ ] 领域工具放 `apps/<id>/tools/`，领域编排放 `apps/<id>/search/`、`apps/<id>/playback/`。
- [ ] 通用抽象（接口与模型）留在 `core/search/`、`core/playback/`，未反转依赖。
- [ ] 危险动作未绕过 `DangerousActionClassifier` 与 `AgentConfirmationGate`。
- [ ] 敏感字段由插件 `sensitiveFields` 声明，未写死在通用层。

## 注册与装配

- [ ] `TvAgentRuntime.kt` 的 `AppPluginRegistry(listOf(...))` 加入插件实例。
- [ ] 工具只在插件激活时进入 Schema 与执行注册表。
- [ ] 缓存环境键包含插件 `id`（已自动，无需手工处理）。

## 测试

- [ ] 插件检测：命中任一 `packageCandidates` 即激活；未命中退化为纯通用 Agent。
- [ ] 工具行为与危险语义分类有单测，优先用 `testkit` 假实现。
- [ ] `./gradlew :core:test :server:test :app:testDebugUnitTest` 通过。

## 文档

- [ ] 根 `AGENTS.md`「修改时必须同步的位置」已更新（如新增同步点）。
- [ ] `docs/DELIVERY.md`、`GLOSSARY.md` 已同步（如引入新术语）。
- [ ] 如需记录架构取舍，新增或更新 `docs/adr/`。

## 不得

- [ ] 不得在插件中依赖 Android。
- [ ] 不得把应用身份知识（包名、搜索端口）写回通用层。
- [ ] 不得在插件中硬编码敏感字段名到通用脱敏器。
