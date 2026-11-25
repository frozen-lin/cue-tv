# 暂时停用自动换源：规格说明

Status: ready-for-agent

## 问题陈述

影视仓播放正常画面时，黑屏判定偶发误报为 `BLACK_SCREEN`，Agent 因此自动切换到其他来源。自动换源建立在不可靠的黑屏判定上，反而打断正常播放。结论是：黑屏判定在真机上的可靠性不足，暂时不需要自动换源。

## 决策

暂时完全停用自动换源。多份来源中首个来源失败时直接返回结构化失败，不进入换源循环，不尝试其他来源。VIP/登录/购买跳过发生在换源循环内，随之不再触发。

停用是暂时且可逆的：保留全部换源代码与测试，仅将开关默认值改为 `false`。

## 范围

- `PlaybackConfig.sourceFallbackEnabled` 默认改为 `false`，注释标明「暂时停用，可恢复」。
- 黑屏/无播放失败的提示改为明确告知未自动换源，错误码保持 `PLAYBACK_NOT_STARTED`。
- 保留 `SourceFallbackController` 与现有换源测试；相关测试显式传 `sourceFallbackEnabled = true`，并新增「默认关闭时单源失败即返回」测试。
- 更新 `docs/DELIVERY.md` 中自动换源与黑屏判定的描述。
- `GLOSSARY.md` 增「自动换源」词条。

## 不包含

- 不删除换源代码，不删除换源测试。
- 不新增网页开关或运行时配置项。
- 不修改黑屏判定算法本身（误报修复另议）。
- 不新增 ADR；本决策可逆且暂时，记录在工单与交付文档中。

## 验收标准

- 默认配置下，首个来源黑屏或命中付费墙时直接返回失败，`attemptedSources` 为空。
- 黑屏失败提示明确说明未自动换源。
- 显式开启开关时，原有换源行为与测试保持通过。
- `docs/DELIVERY.md` 与 `GLOSSARY.md` 不再声称系统会自动换源。
- core 与 server JVM 测试通过。

## 关联文档

- 真机补验：`.scratch/tv-real-device-followup/spec.md`
- 插件化：`docs/adr/0009-app-plugins.md`
- 交付与已知限制：`docs/DELIVERY.md`
- 术语表：`GLOSSARY.md`
