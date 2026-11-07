# 用手机输入法语音转文字替代网页录音

Status: accepted

网页录音需要 `getUserMedia` 和安全上下文，自签证书会被 Chrome 阻止；而国内 Chrome 的 Web Speech API 又依赖不可用的 Google 服务。我们决定网页只提供文字输入框，用户用手机输入法的语音键完成识别，再点发送。这样零麦克风权限、无需 ASR API，中文识别交给输入法厂商；代价是交互多两三次点击，识别质量取决于输入法。
