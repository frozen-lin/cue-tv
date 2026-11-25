# 手机 App 录音交互

Type: prototype
Status: resolved

Blocked by: 04

## Question

确定手机 App 语音按钮交互：按住说话（按住录音、松开识别）还是点击一次开始 / 自动结束；录音采集与发送方式（PCM 16k 已由 04 定，聚焦原生 AudioRecord + 原生 HTTP POST /api/asr，还是传给 WebView 由 fetch 发送）；识别中 / 失败的用户反馈。产出：手机录音交互原型 + 决策。

注：未配置 ASR 时的提示引导已在 03 决议；音频格式 / 时长上限已在 04 决议。

## Answer

决议（2026-11-14，prototype + grilling）：

1. 交互方案：方案 A 按住说话（按住按钮开始录音，松手结束并识别）。符合微信 / 输入法语音习惯，松手即发。
2. 录音时长上限：30 秒（覆盖 Ticket 04 的 15 秒）。超时自动结束并识别。最短 0.3 秒，太短提示重说。
3. 发送方式：原生直接 POST。手机原生层 AudioRecord 采集 PCM 16k 16bit 单声道，松手后原生 HTTP POST /api/asr，会话 Cookie 从 CookieManager 读取附到请求头。不经过 WebView。
4. 边缘情况：说话太短（<0.3s）提示不识别；超时（30s）自动结束；识别失败提示重试；识别中误触被忽略（不重复触发）。
5. 识别中 / 失败反馈：UI 细节留 spec（识别中显示加载态，失败显示重试入口）。

原型（throwaway）：.scratch/phoneapp-asr/proto/voice-interaction-prototype.html，其中纯逻辑状态机模块可 lift 进 phoneapp。
