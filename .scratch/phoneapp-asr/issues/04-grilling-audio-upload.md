# 音频上传与识别接口

Type: grilling
Status: resolved

Blocked by: 02

## Question

确定手机到 TV 的音频上传与识别接口形态：新增 HTTP 端点（multipart `/api/asr`）还是复用 WebSocket 帧；同步阻塞返回文字还是异步；音频格式 / 采样率 / 时长上限。产出：音频接口设计决策。

注意：这会新增服务端接口，与 AGENTS.md「手机 App 不新增服务端接口」约束冲突，需一并裁定。

## Answer

决议（2026-11-14，grilling）：

1. 接口形态：新增 HTTP 端点 `POST /api/asr`，multipart/form-data 上传音频，同步返回识别文字。复用现有 HTTP 授权 / 限流 / 会话 Cookie 校验（authorizeProtectedRequest / IpRateLimiter）。WebSocket 保持纯文本 JSON 协议，不承载二进制音频。
2. 同步 / 异步：同步返回（录音短、识别 1-2 秒，阻塞可接受）。
3. 音频参数：PCM 16kHz 16bit 单声道（AudioRecord 输出），时长上限 30 秒（经 Ticket 05 由 15 秒调整），TV 端原样转发腾讯云一句话识别。
4. 约束裁定：AGENTS.md「手机 App 不新增服务端接口」约束需修改，明确 `/api/asr` 为唯一例外（手机 App 仍保持 WebView 壳、不重写界面）。该文档修改随 ADR-0004 修订一并执行。
