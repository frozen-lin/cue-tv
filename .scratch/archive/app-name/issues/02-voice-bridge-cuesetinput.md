# 02: 语音桥接改名并跨端可用

**What to build:** 手机壳 App 的显示名改为 `Cue`；它注入网页的 JS 钩子由 `ohMyTVSetInput` 改名 `cueSetInput`，注入端、消费端与对应单测同批更新，并保证旧版网页配新版原生层时降级为「无语音注入」而不是报错。

**Blocked by:** None (can start immediately)

**Status:** resolved

- [x] 全仓检索 `ohMyTVSetInput` 无结果（代码与测试已无残留；`.scratch/app-name/` 工单与规格的历史记录按 04 的边界保留）
- [x] 桥接单测全部通过：钩子注册、事件派发、缺失守卫
- [x] 手机壳 APK 构建成功，桌面显示名为 `Cue`
- [ ] 真机验证麦克风键仍能把文本注入网页输入框

## Comments

- 2026-11-14：实现完成。手机壳注入端 `MainActivity.injectText` 的 evaluateJavascript 改为调用 `window.cueSetInput`（保留 `cueSetInput && cueSetInput(...)` 短路守卫，旧网页配新版原生层时降级为无语音注入而非报错）；网页消费端 `voiceBridge.ts` 的宿主接口与注册逻辑同步改名，保留 `typeof host.cueSetInput === 'function'` 守卫（已存在实现不覆盖）；`ControlView.vue` 仅监听内部事件 `SET_INPUT_EVENT`，不涉钩子名，未改动。单测红→绿：改名并新增旧名不再注册、旧钩子名共存不影响、同名非函数按缺失处理三条路径，共 7 条。`phoneapp/strings.xml` 的 `app_name` 改为 `Cue`，启动器标签经 `aapt2 dump badging` 核对为 `Cue`。验证：`web` 的 `npm test` 170 条全绿、`npm run build`（含 vue-tsc）通过；`:phoneapp:assembleDebug -PskipWebBuild=true` 成功，APK 的 classes*.dex 含 `cueSetInput` 且无旧名。真机麦克风键注入待人工验证。
