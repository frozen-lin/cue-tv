# ADR-0004 修订

Type: task
Status: resolved

Blocked by: 02

## Question

把 ADR-0004《用手机输入法语音转文字替代网页录音》修订为反映新方向：可配置 ASR（BYOK 为主、免费可选、TV 端中转）为主路径，输入法语音键降为兜底。同时修改 AGENTS.md「手机 App 不新增服务端接口」条目，明确 `/api/asr` 为唯一例外。产出：ADR-0004 修订文本 + AGENTS.md 约束更新。

## Answer

已完成（2026-11-14）：

1. ADR-0004 已从《用手机输入法语音转文字替代网页录音》修订为《手机 App 内置可配置语音识别（ASR）》，反映新方向：可配置 ASR（BYOK 为主、腾讯云、TV 端中转）为主路径，输入法语音键兜底；补充背景（系统语音引擎不可靠的实测）、决策、理由、代价与边界。文件：docs/adr/0004-ime-voice-input.md。
2. AGENTS.md 约束条目已更新：「手机 App 不新增服务端接口」明确 `/api/asr` 为唯一例外。

产出：ADR-0004 修订文本 + AGENTS.md 约束更新。
