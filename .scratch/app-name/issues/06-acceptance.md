# 06: 总体验收与真机回归

**What to build:** 全量回归确认改名没有破坏任何链路：JVM 测试、前端测试与生产构建、两个 APK 构建、真机配对与 WebSocket 文本回显、语音按钮全链路。验收结论落档到本文件 Comments。

**Blocked by:** 01、02、03、04

**Status:** resolved

- [x] 全部自动化测试与构建通过
- [x] 真机：扫码配对与 WebSocket 文本回显正常
- [x] 真机：手机麦克风键语音输入正常
- [x] 验收结论写入 Comments

## Comments

### 2026-11-14

- 全量 JVM 回归（真实执行，未命中缓存）：`./gradlew test -PskipWebBuild=true --rerun-tasks`，BUILD SUCCESSFUL，170 个任务全部 executed；测试结果 137 个 XML、1272 个测试，0 失败 0 错误 0 跳过。
- 前端：`cd web && npm test` 16 个测试文件、170 个测试全部通过；`cd web && npm run build`（vue-tsc 类型检查 + vite 生产构建）成功，产物 `server/src/main/resources/web/index.html` 的标题为 `<title>Cue</title>`。
- APK：`./gradlew :app:assembleDebug :phoneapp:assembleDebug -PskipWebBuild=true`，BUILD SUCCESSFUL。
  - TV 端 `app/build/outputs/apk/debug/app-debug.apk`（11747025 字节，约 11.2 MB）：`package: name='com.ohmytv.agent'`，`application-label:'Cue'`；资源表 `app_name=Cue`、`notification_title=Cue`、`notification_channel_name=Cue 服务`、`accessibility_service_label=Cue 无障碍控制`；minSdk 26、targetSdk 29。
  - 手机端 `phoneapp/build/outputs/apk/debug/phoneapp-debug.apk`（4489266 字节，约 4.3 MB）：`package: name='com.ohmytv.phone'`，`application-label:'Cue'`；`MainActivity` 的 `android:theme` 解析为 `style/Theme.CuePhone`（另一 Activity 为 zxing 扫码主题）；minSdk 26、targetSdk 34。
- 未执行的真机项：`adb devices` 为空，无 Android 设备连接，因此「扫码配对与 WebSocket 文本回显」与「手机麦克风键语音输入」两项无法运行；对应脚本 `tools/real-device-e2e.ps1 -TvIp <TV_IP> -PairingToken <TOKEN>` 需要真实电视 IP 与配对令牌，留待人工执行，本工单不伪造结果。
- 收尾检索：`git grep -I -e "ohMyTV" -e "oh-my-tv-agent"` 的命中仅限 `.scratch/app-name/`（本工单目录）、历史工单 `.scratch/phoneapp-asr/issues/09-phone-recording-upload.md`、`.scratch/tv-voice-agent/issues/13-project-rename.md` 与 GLOSSARY 的 Avoid 条目，与工单 04 的结论一致。
- 结论：可自动验证的回归项全部通过，未发现失败；真机项待人工，Status 置 `ready-for-human`。

### 2026-11-15 真机复验

- 设备：TV `192.168.100.103:5555`（MiTV-MTEQ0），手机 `8ece10e4`（2304FPN6DC）。
- 扫码配对：电视端重新截图解码二维码得到一次性令牌，`GET /?pair=` 兑换成功，下发 `tv_session` Cookie（302 → 200）。
- WebSocket 文本回显：携带 Cookie 连接 `/ws`，发送 `{"type":"text","text":"你好"}`，依次收到 `state=connected`、`task_status=idle`、`state=received`（detail 回显），随后发送 `cancel` 终止，未触发真实任务。
- 手机麦克风语音输入：15:42:37 真机 ASR 成功（`TencentAsrClient: ASR 请求完成：状态=200，耗时=781ms，音频时长=2580ms`）。
- 结论：两项真机项均已实际验证，Status 置 `resolved`。
- 附带发现：TV 进程 15:43:24 被 `lowmemorykiller` 回收（`oom_adj 100`，画中画保活状态下），与 `docs/DELIVERY.md` 的 MIUI 保活限制一致，已记录。
