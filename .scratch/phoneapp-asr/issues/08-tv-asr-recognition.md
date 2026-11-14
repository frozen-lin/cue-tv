# 08: TV 端 ASR 识别

**What to build:** 向 TV 端 POST 一段 PCM 音频，TV 转调腾讯云一句话识别，同步返回识别文字；未配置 key 时返回明确错误，不泄露敏感信息。

**Blocked by:** 07（需读取已配置的 AsrConfig key）

**Status:** ready-for-agent

- [ ] core 实现 AsrClient：腾讯云一句话识别 HTTP 一次性调用，含 TC3 签名与请求构造
- [ ] server 新增 POST /api/asr：接收 multipart 音频（PCM 16k 16bit 单声道，时长上限 30 秒），转调 AsrClient，同步返回文字
- [ ] 未配置 ASR key 时返回明确的结构化错误（如「未配置语音识别」），不泄露密钥 / 令牌
- [ ] 音频大小 / 时长超限返回结构化错误
- [ ] POST /api/asr 复用现有会话 Cookie 鉴权、IP 限流、Origin 校验
- [ ] 测试：core 单测覆盖 AsrClient 签名与请求（假 HTTP）；server testApplication 覆盖 POST 全链路（假 AsrClient，离线夹具）
