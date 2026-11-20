# 新增插件验收清单

## 真机走查（强烈推荐，非强制）

- [ ] 先跑 `adb devices`；设备已连接时未重复 `adb connect`。
- [ ] 应用名与包名不一致时，已用 `aapt dump badging` 的 `application-label` 反查确认，未靠猜测填 `packageCandidates`。
- [ ] 已走完 启动 → 首页 → 搜索 → 选卡 → 详情/播放 → 选集 → 起播；无法连接真机时可跳过并标注。
- [ ] 每按一次键都重新观测焦点，未连续盲按跳过菜单项。
- [ ] 已单独记录 `set_text` / `input text` 是否有效，以及自绘键盘布局与联想词触发方式。
- [ ] 关键界面有 `tools/dump-ui.ps1` 抓取的节点表格与截图；自绘应用已记录 `content-desc`。
- [ ] 已记录广告、播放中 UI dump 失败、`media_state` 可信度等边界。
- [ ] `.scratch/<feature>/walkthrough.md` 已填写（模板：`references/walkthrough.md`）。
- [ ] 每项插件贡献可追溯到走查结论；推断字段已写清来源，未验证字段未当成事实。

## 实现

- [ ] 插件放在 `core/src/main/kotlin/com/ohmytv/core/apps/<id>/`，`id` 小写连字符。
- [ ] `id`、`displayName`、`packageCandidates` 已填写且准确。
- [ ] 专属工具名带 `<id>_` 前缀，多个插件同时安装时不会按注册顺序互相顶替。
- [ ] 领域工具放 `apps/<id>/tools/`，领域编排放 `apps/<id>/search/`、`apps/<id>/playback/`。
- [ ] 通用抽象（接口与模型）留在 `core/search/`、`core/playback/`，未反转依赖。
- [ ] 操作知识按职责拆分：完整路径进 `guide`，简短按键事实进 `navigationHints`。
- [ ] 不实现 `playbackOrchestratorPort()` 时，走查记录与交付说明已写明原因。
- [ ] 危险动作未绕过 `DangerousActionClassifier` 与 `AgentConfirmationGate`。
- [ ] 敏感字段由插件 `sensitiveFields` 声明，未写死在通用层。

## 注册与装配

- [ ] `TvAgentRuntime.kt` 的 `AppPluginRegistry(listOf(...))` 加入插件实例。
- [ ] 工具只在应用前台命中插件时进入 Schema 与执行注册表。
- [ ] 缓存环境键包含插件 `id`（已自动，无需手工处理）。
- [ ] `capabilities` 复用已有字符串值；确需新增值时已同步前端协议与渲染。

## 测试

- [ ] 插件检测：命中任一 `packageCandidates` 即激活；未命中退化为纯通用 Agent。
- [ ] 工具行为与危险语义分类有单测，优先用 `testkit` 假实现。
- [ ] 多插件并存时工具名不冲突，未激活插件的工具不出现。
- [ ] `./gradlew :core:test :server:test :app:testDebugUnitTest` 通过。

## 文档

- [ ] 根 `AGENTS.md`「修改时必须同步的位置」已更新（如新增同步点）。
- [ ] `docs/DELIVERY.md`、`GLOSSARY.md` 已同步（如引入新术语）。
- [ ] 如需记录架构取舍，新增或更新 `docs/adr/`。

## 不得

- [ ] 不得在插件中依赖 Android。
- [ ] 不得把应用身份知识（包名、搜索端口）写回通用层。
- [ ] 不得在插件中硬编码敏感字段名到通用脱敏器。
- [ ] 不得因用户说「所有」就补齐走查未覆盖的字段；先说明不适用原因。
