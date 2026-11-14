# 手机 App 可配置语音识别（ASR）

## Destination

为手机 App（phoneapp 模块）引入可配置语音识别：BYOK 为主、免费服务可选，采用 TV 端中转架构，使手机 App 具备「扫码配对 + 一键语音输入」的差异化价值；同步修订 ADR-0004。产出 ASR 选型、密钥配置、音频接口、手机录音交互与 ADR 修订的可执行规格。

## Notes

- 领域：手机 App（phoneapp，WebView 薄壳）、语音识别（ASR）、BYOK（开发者自填 key）、TV 端中转。
- 每次 session 先读：`GLOSSARY.md`、`docs/adr/0004-ime-voice-input.md`、`docs/adr/`（ADR-0002 手机只负责输入与展示）。
- 已定前提（grilling 结论）：差异化 = 语音 + 扫码；目标用户 = 自己 + 家人/少量开发者；方向 = 引入可配置 ASR；组合 = BYOK 为主 + 免费可选；架构 = TV 端中转。
- 约束冲突（需在相应 ticket 显式裁定，不得悄悄覆盖）：
  - ADR-0004 当前是「零 ASR、识别交给输入法」，本 effort 将修订。
  - AGENTS.md「手机 App 不新增服务端接口」，TV 端中转会新增音频上传端点。
- 敏感信息纪律：ASR key 不得进入日志/审计/协议明文，需脱敏与 Keystore 加密（复用现有 Profile 加密体系）。
- 术语：语音识别统一写「语音识别（ASR）」；开发者自填 key 用「BYOK」。

## Decisions so far

- [免费与低成本 ASR 服务调研](issues/01-research-free-asr.md)：国内四家（讯飞/百度/阿里/腾讯）均支持 BYOK 且国内可达；讯飞为 WebSocket 流式、其余 HTTP 一次性；免费额度仅腾讯云（月 5000 次）与 OpenAI Whisper（$0.006/min）有确定数字，其余需登录确认。推荐 BYOK 首选讯飞（体验优先）或腾讯云（成本优先），免费兜底自托管 faster-whisper。
- [ASR 服务选型与默认](issues/02-grilling-asr-selection.md)：默认 BYOK 接腾讯云一句话识别（HTTP 一次性、月 5000 次免费、限普通话）；免费 = 云免费额度 + 未填 key 回落输入法语音键；v1 单厂商、AsrProfile 留 provider 字段扩展。
- [密钥与配置模型](issues/03-grilling-key-config.md)：独立单份 AsrConfig（provider+secretId+secretKey，复用 Keystore 加密，不做多档案）；配置入口网页端新增「语音识别」区块 + /api/asr；未配置时提示引导用输入法语音键、不自动弹键盘。
- [音频上传与识别接口](issues/04-grilling-audio-upload.md)：新增 POST /api/asr（multipart、同步返回文字，复用 HTTP 授权/限流/Cookie）；音频 PCM 16k 16bit 单声道、30 秒上限（经 05 调整）；裁定 AGENTS.md「不新增服务端接口」约束需修改，ASR 端点为唯一例外。
- [手机 App 录音交互](issues/05-prototype-phone-recording.md)：按住说话（方案 A）；原生 AudioRecord 采集 PCM、原生 HTTP POST /api/asr（Cookie 从 CookieManager 读）；30 秒上限、0.3 秒最短；原型在 .scratch/phoneapp-asr/proto/。
- [ADR-0004 修订](issues/06-task-adr-0004-revision.md)：ADR-0004 改写为「可配置 ASR（BYOK、腾讯云、TV 端中转）为主路径、输入法兜底」；AGENTS.md 明确 /api/asr 为「不新增服务端接口」的唯一例外。

- [网页配置 ASR key](issues/07-web-config-asr.md)：已实现。core AsrConfig/DefaultAsrSettingsRepository（ProfileCipher 独立别名加密），server GET/PUT /api/asr，web 配置区块；合并提交 a2ed1f4。
- [TV 端 ASR 识别](issues/08-tv-asr-recognition.md)：已实现。core TencentAsrClient（TC3-HMAC-SHA256 + 可注入 HttpTransport），server POST /api/asr multipart 全链路，testkit FakeAsrClient；合并提交 f1e7367。
- [手机录音上传注入](issues/09-phone-recording-upload.md)：已实现。core RecordingStateMachine/AsrLimits，phoneapp PcmAudioRecorder/AsrUploader/MainActivity 按住录音与失败重试；提交 9fe1706..3bc0b50。

## Not yet specified

- 具体 ASR HTTP/SDK 集成代码细节（依赖选型与接口设计）
- 音频编码参数（采样率 / 位深 / 容器 / 时长上限，依赖选型与接口）
- 免费服务额度耗尽策略（依赖选型）

## Out of scope

- 离线 / 端侧 ASR（Vosk、Sherpa 等）：质量与体积不匹配「自己 + 家人」场景
- 需企业资质才能开通的 ASR SDK 接入
- v1 不做流式实时转写（边说边出字），先做「说完一次性识别」
- 手机 App 保持 WebView 壳，不重写界面、不变成原生业务 App
