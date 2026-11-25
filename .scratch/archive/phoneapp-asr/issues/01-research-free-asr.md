# 免费与低成本 ASR 服务调研

Type: research
Status: resolved

## Question

调研国内可达的免费 / 低成本语音识别（ASR）服务，为「BYOK 为主 + 免费可选」的选型提供事实基础。覆盖：讯飞开放平台（语音听写）、百度智能云语音（短语音识别）、阿里云智能语音 NLS、腾讯云语音识别、OpenAI Whisper API（`/v1/audio/transcriptions`）、可自托管的 Whisper / faster-whisper。每家需查明：免费额度（月时长 / 次数）、调用协议（HTTP 一次性 / 流式 WebSocket）、音频格式与采样率要求、是否支持第三方 BYOK 接入、国内直连可达性。产出：对比表 + 推荐候选清单。

## Answer

## 数据可信度说明

本会话网络受限（WebFetch 被域名校验拦截、WebSearch 代理多次返回空结果），**无法实时抓取各家官方定价页正文**。以下结论分级标注：

- 「调用协议」「音频格式与采样率」「BYOK 接入」「国内直连可达性」属于相对稳定的技术事实，可据官方开发者文档确认；
- 「免费额度」中，仅 OpenAI Whisper 的 `$0.006/分钟`（长期稳定公开价格）与腾讯云一句话识别「每月免费 5000 次」（官方计费文档长期记载）可直接给出；其余各家免费额度均受实名认证、促销活动影响，一律标注 **「需登录确认」**。
- **落地选型前，务必在对应云厂商控制台核对当日免费额度与计费单价**，本文数字不作为承诺。

## 对比表

| 服务 | 免费额度 | 调用协议 | 音频格式 / 采样率 | BYOK 接入 | 国内直连 |
| --- | --- | --- | --- | --- | --- |
| 讯飞开放平台 · 语音听写（流式版） | 需登录确认（实名认证后有免费调用量，随政策调整） | **WebSocket 流式**（`wss://iat-api.xfyun.cn/v2/iat`），实时出字 | PCM 16bit 单声道，**16kHz**，每帧 1280 字节（约 40ms） | 支持（appid + api_key + api_secret 自填） | 可达 |
| 百度智能云 · 短语音识别（标准/极速版） | 需登录确认（有免费调用额度，随活动调整） | **HTTP 一次性**（POST 上传整段，约 60 秒内）；实时识别另走 WebSocket | pcm / wav / amr / m4a，采样率 8k 或 16k | 支持（API Key + Secret Key 自填换 token） | 可达 |
| 阿里云智能语音 NLS · 一句话识别 | 需登录确认（新用户历史上有免费试用政策，具体以控制台为准） | **HTTP 一次性**（POST，约 60 秒内）；实时识别走 WebSocket | pcm / wav / opus 等，**16kHz** | 支持（AccessKey + AppKey 自填） | 可达 |
| 腾讯云语音识别 · 一句话识别 | 每月免费 5000 次，超量约 0.0024 元/次（落地前核对） | **HTTP 一次性**（POST，约 60 秒内，仅普通话） | wav / mp3 / pcm，采样率 8k 或 16k | 支持（SecretId + SecretKey 自填） | 可达 |
| OpenAI Whisper API（`/v1/audio/transcriptions`） | 无免费额度，**$0.006/分钟**（按秒取整计费） | **HTTP 一次性**（POST，multipart/form-data） | mp3 / m4a / wav / webm / mp4 等，单文件 ≤25MB，自动重采样 | 支持（OpenAI API Key 自填） | **不可直连**（需代理） |
| 自托管 Whisper / faster-whisper | 完全免费（MIT 开源，模型免费下载） | 本地进程 / 自建 HTTP 服务（可套 FastAPI 或 whisper.cpp server） | 任意格式（ffmpeg 解码），内部重采样 16kHz 单声道 | 无 key，完全自托管 | 本机 / 局域网可达 |

## 推荐候选清单

针对「自用 + 家人、BYOK 为主、免费可选、TV 端中转、国内可达」场景：

1. **BYOK 首选（体验优先）：讯飞语音听写（流式版）**。WebSocket 流式、边说边出字，最贴合手机语音输入的实时体验，协议与 TV 端中转的 WebSocket 通道天然一致。代价是免费额度需实名登录确认、超量后要购买套餐；若只求「免费额度稳、单价低、实现简单」，改选 **腾讯云一句话识别**（每月 5000 次免费、超量 0.0024 元/次、HTTP 一次性）。两者 key 均由用户自填，符合 BYOK。
2. **免费兜底（零成本）：自托管 faster-whisper**。无 key、无调用费用、数据不出家门，最符合隐私诉求；代价是需要一台能常驻的机器（CPU 可跑 small/medium，中文建议 medium 或 large-v3-turbo），延迟高于云端且有部署门槛。建议作为「可选免费模式」而非默认主方案。
3. **OpenAI Whisper API 不推荐为主方案**：国内不可直连、无免费额度、需境外支付，仅当用户已有代理时作备用。
4. **百度、阿里云** 与腾讯/讯飞同属国内 BYOK 选项，额度政策趋同且随活动波动，作为备选即可，不必重复接入。

补充的协议选择判断：手机端语音输入若要「实时转写」体验，选 WebSocket 流式（讯飞）；若接受「说完再识别」，HTTP 一次性（腾讯/百度/阿里）实现更简单、成本更可控。

## 参考来源（官方入口）

- 讯飞语音听写（流式版）WebAPI 文档：<https://www.xfyun.cn/doc/asr/voicedictation/API.html>
- 讯飞语音听写服务页：<https://www.xfyun.cn/services/iat>
- 百度智能云语音产品页：<https://cloud.baidu.com/product/speech/asr>
- 阿里云智能语音交互计费概述：<https://help.aliyun.com/zh/ims/billing-of-intelligent-speech-interaction>
- 阿里云一句话识别计费：<https://help.aliyun.com/zh/ims/developer-reference/billing-of-one-sentence-recognition>
- 腾讯云一句话识别免费额度：<https://cloud.tencent.com/document/product/1093/35686>
- 腾讯云语音识别价格总览：<https://cloud.tencent.com/document/product/1093/35723>
- OpenAI 定价页（Whisper $0.006/min）：<https://openai.com/api/pricing/>
- faster-whisper：<https://github.com/SYSTRAN/faster-whisper>
