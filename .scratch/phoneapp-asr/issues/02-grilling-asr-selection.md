# ASR 服务选型与默认

Type: grilling
Status: resolved

Blocked by: 01

## Question

在 Ticket 01 调研基础上，确定默认 ASR 服务与 BYOK 对接协议：默认接哪家（倾向协议简单、免费额度够自用、国内可达）、BYOK 时 key 对应哪家端点、音频用 HTTP 一次性上传还是流式。产出：ASR 选型决策。

## Answer

决议（2026-11-14，grilling）：

1. 默认 BYOK 服务：腾讯云一句话识别（HTTP 一次性，POST 整段音频，约 60 秒内，仅普通话）。理由：免费额度明确（每月 5000 次，超量约 0.0024 元/次）、协议简单、说完再识别的 1-2 秒延迟对遥控场景够用。
2. 协议：HTTP 一次性（非流式）。手机录完一句 → 上传 TV → TV POST 腾讯云 → 返回文字。音频格式 wav/mp3/pcm，采样率 8k 或 16k（落地时以腾讯云当前文档为准）。
3. 免费形态：云免费额度（腾讯月 5000 次）+ 未配置 key 时回落输入法语音键。不引入自托管 faster-whisper（需常驻机器、部署门槛高，不匹配自己+家人场景）。
4. 厂商数量：v1 只接腾讯云一家；AsrProfile 留 provider 字段以便后续扩展（如讯飞/百度）。

对下游影响：Ticket 03 的 key 建模为腾讯云 SecretId + SecretKey；Ticket 04 的音频接口走 HTTP 一次性上传；Ticket 06 的 ADR-0004 修订据此定稿。
