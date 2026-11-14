# 02: 语音桥接改名并跨端可用

**What to build:** 手机壳 App 的显示名改为 `Cue`；它注入网页的 JS 钩子由 `ohMyTVSetInput` 改名 `cueSetInput`，注入端、消费端与对应单测同批更新，并保证旧版网页配新版原生层时降级为「无语音注入」而不是报错。

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] 全仓检索 `ohMyTVSetInput` 无结果
- [ ] 桥接单测全部通过：钩子注册、事件派发、缺失守卫
- [ ] 手机壳 APK 构建成功，桌面显示名为 `Cue`
- [ ] 真机验证麦克风键仍能把文本注入网页输入框
