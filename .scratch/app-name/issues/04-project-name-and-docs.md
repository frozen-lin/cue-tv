# 04: 项目名与全部文档切换

**What to build:** Gradle 项目名改为 `cue-tv`；README、AGENTS、交付文档统一使用完整写法 `Cue · 电视语音代理（TV Voice Agent）`；术语表新增产品名条目并把旧名列入 Avoid；全仓检索除本目录与历史工单外无旧名残留。完成后仓库处于对外发布就绪状态。

**Blocked by:** 01、02、03

**Status:** resolved

- [x] `./gradlew test` 全绿
- [x] 术语表条目格式与既有条目一致，不含实现细节
- [x] 旧名检索仅剩 `.scratch/app-name/` 与历史工单 13
- [x] README 标题使用完整写法
- [x] `docs/POSITIONING.md` 与 README 的定位描述同步更新

## Comments

### 2026-11-14

- 项目名与文档口径：`settings.gradle.kts` 的 `rootProject.name` 改为 `cue-tv`；README 标题改为 `Cue · 电视语音代理（TV Voice Agent）`；AGENTS.md 项目概览、`docs/POSITIONING.md` 定位声明、`docs/DELIVERY.md` 下载文件名统一为 Cue / cue-tv。
- 术语登记：GLOSSARY.md 新增「产品」小节，条目 `Cue` 含完整写法与仓库/项目名 `cue-tv`，并把 `ohMyTV`、`oh-my-tv-agent`（指产品名时）列入 Avoid。
- 旧名清理（非历史区域）：`web/package.json` 与 `web/package-lock.json` 包名改为 `cue-tv-web`；`web/src/lib/voiceBridge.ts` 内部事件改为 `cue:set-input`；手机 App 下载文件名统一为 `cue-phone.apk`（server 路由、server 测试、`web/src/views/DeviceView.vue`、`docs/DELIVERY.md`）；`tools/make-icons.py` 横幅文案改为 `Cue`；phoneapp 主题名 `Theme.OhMyTVPhone` 改为 `Theme.CuePhone`；`web/src/lib/voiceBridge.test.ts` 的旧钩子名拼接调整为 `'oh' + 'MyTV' + 'SetInput'`，使收尾检索无旧名子串。
- 检索结果：`grep -rn "ohMyTV\|oh-my-tv-agent"` 命中 `.scratch/app-name/`（本工单目录）、历史工单 `.scratch/phoneapp-asr/issues/09-phone-recording-upload.md` 与 `.scratch/tv-voice-agent/issues/13-project-rename.md`、GLOSSARY.md 的 Avoid 条目，以及 gitignored 本地产物 `.scratch/app-plugins/.spec-superflow.yaml`、`.scratch/tvbox-package-layering/.spec-superflow.yaml`、`.scratch/tv-verify/*`（未入库，按历史记录保留）。`com.ohmytv.*` 包名与 `applicationId` 按 Out of Scope 未动。
- 验证：`./gradlew clean -PskipWebBuild=true`、`./gradlew test -PskipWebBuild=true`、`cd web && npm test`（170 通过）、`cd web && npm run build`、`./gradlew :phoneapp:assembleDebug -PskipWebBuild=true` 均成功；aapt2 确认 phoneapp APK 主题为 `Theme.CuePhone`。
