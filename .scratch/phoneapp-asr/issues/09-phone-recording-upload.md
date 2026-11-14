# 09: 手机录音上传注入

**What to build:** 手机按住语音按钮说话，松手后录音上传 TV、识别文字自动填入网页输入框；未配置 key 时提示引导用输入法语音键。

**Blocked by:** 07（未配置降级判断）、08（POST /api/asr 端点）

**Status:** resolved

- [x] 录音时长状态机 lift 到 core（纯函数，来自交互原型，决策部分如下），JVM 可测
- [x] phoneapp 语音按钮按住录音（AudioRecord，PCM 16k 16bit 单声道），松手结束
- [x] 松手后原生 HTTP POST /api/asr 上传音频，会话 Cookie 从 CookieManager 读取附到请求头，不经 WebView
- [x] 识别文字注入网页输入框（复用现有 window.ohMyTVSetInput）
- [x] 未配置 ASR key 时提示「请先在网页端配置 ASR，也可使用输入法语音键」，不自动弹软键盘
- [x] 边缘情况：太短（<0.3s）提示、超时（30s）自动结束、识别失败重试、识别中误触忽略

## Comments

- 2026-11-14：实现完成。core RecordingStateMachine（MIN 300ms / MAX 30s）+ 11 个测试；phoneapp PcmAudioRecorder + AsrUploader（Cookie 头、上传前裁剪到 960KB）+ MainActivity 按住录音/松手上传/失败重试/未配置降级；注入沿用 window.ohMyTVSetInput。提交 9fe1706、7434218、7d0cf14、3bc0b50。验证：core/server/app JVM 测试、web Vitest、phoneapp assembleDebug 通过；录音交互与真机联调待验。审查修复 f1aca59、9c0243d。

录音状态机（来自交互原型，决策部分）：
状态：idle | recording | recognizing | success | failed | tooShort
start()：非 recording / recognizing 时进入 recording（重置时长）
stop()：recording 且时长 < 0.3s 进入 tooShort；否则进入 recognizing
tick(delta)：recording 时累加时长，达 30s 自动 stop
recognizeDone(ok)：recognizing 进入 success / failed
