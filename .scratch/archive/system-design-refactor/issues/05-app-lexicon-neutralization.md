# 05: 通用层文案与敏感字段中性化

**Type:** grilling
**Status:** resolved

## Question

通用层残留两类应用专属字符串：

- 敏感字段：`SensitiveTextRedactor`（`core/device/SensitiveTextRedactor.kt:24-25`）硬编码 `tvPlayUrl` 作为播放地址字段。
- 文案：`RuntimeStatus`（`core/status/RuntimeStatus.kt:64,119`）写死「影视仓」标签与「未检测到影视仓」；`SettingsStatusPresenter`、`SearchCommandHandler`（`server/commands/SearchCommandHandler.kt:80` 等）也有面向用户的「影视仓」文案。

需拍板的决策点：

1. 敏感模式（resourceId / text）是否抽成可注入的集合，由插件贡献，通用脱敏器只保留框架？
2. 状态/命令层文案是否改用 `TvAppPlugin.displayName`（未激活时用「目标应用」中性词）？
3. 是否存在某些文案本就应保持中性、不该依赖插件显示名？

## 背景

字符串级知识泄漏，优先级低于身份知识（工单 01），但同属「通用层不持有应用知识」主线。新插件若有不同敏感字段或显示名，当前无法扩展。

## Answer

### 决策（2026-11-14）

1. **敏感字段模式拆层**（Q1 c）：新增 `SensitiveFieldRegistry`（实例）承载字段级敏感模式（resourceId 正则 + 裸字段正则），由 `TvAppPlugin` 贡献（如 `tvPlayUrl`）；`SensitiveTextRedactor` 的通用 URL/token 框架模式保留在静态 object，字段级脱敏（`redactNodeText:48-53`、裸字段 `:36`）改走 registry 实例。装配处（`TvAgentRuntime`）构造 registry 并注入到字段级脱敏点。
2. **状态/命令层文案改用 displayName**（Q2 a）：`RuntimeStatus` 增 `targetAppDisplayName` 字段，由 `AndroidRuntimeStatusProvider` 从 `controller.activeAppPlugin?.displayName` 填充；`SettingsStatusPresenter` 用 `displayName ?: "目标应用"`；`SearchCommandHandler` 加 `targetAppName` 参数（由 `WebSocketConnectionHandler` 从 `controller.activeAppPlugin` 传入）。
3. **保持中性的文案**：Shizuku 激活命令、无障碍、LLM 配置提示、Agent/服务/任务状态、危险类别 `categoryLabel`（工单 04）等与目标应用身份无关的文案保持现状。
4. **前端范围**（Q3）：不直接纳入本工单；用户提出「web 页面按通用能力/插件特性能力分区」的设计，具象为工单 12（blocked by 03/04/05）。

### 影响

- 破坏性：中-高。字段级脱敏的静态调用点需引入 registry；`RuntimeStatus` 构造点、相关测试、DTO（若透出网页）需更新。
- 未激活插件时统一回退「目标应用」，与 `AgentPrompts.kt:209` 先例一致。
