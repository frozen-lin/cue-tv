# 09: 手机录音上传注入

**What to build:** 手机按住语音按钮说话，松手后录音上传 TV、识别文字自动填入网页输入框；未配置 key 时提示引导用输入法语音键。

**Blocked by:** 07（未配置降级判断）、08（POST /api/asr 端点）

**Status:** ready-for-agent

- [ ] 录音时长状态机 lift 到 core（纯函数，来自交互原型，决策部分如下），JVM 可测
- [ ] phoneapp 语音按钮按住录音（AudioRecord，PCM 16k 16bit 单声道），松手结束
- [ ] 松手后原生 HTTP POST /api/asr 上传音频，会话 Cookie 从 CookieManager 读取附到请求头，不经 WebView
- [ ] 识别文字注入网页输入框（复用现有 window.ohMyTVSetInput）
- [ ] 未配置 ASR key 时提示「请先在网页端配置 ASR，也可使用输入法语音键」，不自动弹软键盘
- [ ] 边缘情况：太短（<0.3s）提示、超时（30s）自动结束、识别失败重试、识别中误触忽略

录音状态机（来自交互原型，决策部分）：
状态：idle | recording | recognizing | success | failed | tooShort
start()：非 recording / recognizing 时进入 recording（重置时长）
stop()：recording 且时长 < 0.3s 进入 tooShort；否则进入 recognizing
tick(delta)：recording 时累加时长，达 30s 自动 stop
recognizeDone(ok)：recognizing 进入 success / failed
