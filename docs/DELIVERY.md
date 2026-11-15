# 交付说明

日期：2026-11-08

本文档面向安装、配置、使用和真机验收。2026-11-08 已在目标电视上执行部分真机验收，结果见 `docs/REAL-DEVICE-VERIFICATION.md`；未执行项在验收记录中单独标注。

## 1. 交付物

- TV 端 APK：`app/build/outputs/apk/debug/app-debug.apk`。
- 手机网页：由 TV App 内置提供，无需安装手机 App。
- 手机 App（可选）：`phoneapp/build/outputs/apk/debug/phoneapp-debug.apk`，提供语音按钮；TV App 已内置，手机网页可直接下载，详见第 6 节。
- 离线 E2E 报告：`docs/E2E-OFFLINE-REPORT.md`。
- 覆盖率报告：`docs/COVERAGE.md`。
- 代码审查与修复记录：`docs/CODE-REVIEW.md`。
- 真机 E2E 脚本：`tools/real-device-e2e.ps1`。
- 现有 Phase 0 记录：`docs/phase0-findings.md`。

## 2. 安装与首次启动

前提：手机和电视在同一局域网，电视已开启 ADB 调试。

```bash
adb connect <TV_IP>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

安装后启动“Cue”：

1. App 启动前台服务，显示二维码和访问地址，例如 `http://<TV_IP>:8080/?pair=<一次性令牌>`。
2. 如果地址显示“不可用”，检查电视网络连接和 Wi-Fi 状态。
3. 二维码令牌 10 分钟过期且只能使用一次；过期后电视会自动刷新二维码。设备凭据与二维码令牌不是一回事：凭据长期有效，二维码只用于新增设备。

## 3. 启用无障碍

小米电视（MiTV-MTEQ0，Android 10）的系统设置里**没有**无障碍入口，只能通过安全设置写入。

### 一次性授权（推荐）

执行一次以下命令，让 App 获得直接写入安全设置的权限：

```bash
adb connect <TV_IP>:5555
adb shell pm grant com.ohmytv.agent android.permission.WRITE_SECURE_SETTINGS
```

授权后，手机网页“设备”Tab 的“无障碍服务”区块会出现“一键开启无障碍”按钮。电视重启后直接点该按钮即可重新启用，不再需要电脑。

该一键启用流程尚未在真机验证，首次使用请按第 9 节清单确认。

### 手动启用（未授权时）

```bash
adb shell settings put secure enabled_accessibility_services com.ohmytv.agent/com.ohmytv.agent.accessibility.TvAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

验证：`adb shell dumpsys accessibility` 的 `Bound services` 中出现 `label=Cue 无障碍控制`。
关闭：`adb shell settings put secure accessibility_enabled 0`。

未授权 WRITE_SECURE_SETTINGS 时，手机页面的按钮会回退到 Shizuku 通道执行同样的写入；Shizuku 也不可用时返回具体引导。

其他固件若有 UI 入口，路径为电视“设置” -> “无障碍” -> “Cue 无障碍控制” -> 启用；App 内不要依赖 `ACTION_ACCESSIBILITY_SETTINGS` 跳转（该固件无法解析，会 `ActivityNotFoundException`）。

启用后 App 可以：

- 读取当前界面的节点树。
- 点击节点、返回、回到主页。
- 使用 `ACTION_SET_TEXT` 输入文本。

无障碍不可用时，网页会显示当前能力范围和启用提示；Shizuku 可用时优先使用 Shizuku 通道。

## 4. 安装与激活 Shizuku（Android 10）

Shizuku 用于提供启动应用、注入按键、UI dump、截图和媒体状态读取能力。没有 Shizuku 时仍可使用无障碍完成部分操作。

1. 安装 Shizuku APK（本机安装包位于 `docs/phase0-artifacts/`，该目录被 `.gitignore` 忽略，不提交）：

   ```bash
   adb connect <TV_IP>:5555
   adb install -r <Shizuku_APK_路径>
   ```

2. 启动 Shizuku 服务。本机实测（Shizuku 13.6.0、Android 10、MiTV-MTEQ0）`start.sh` 不存在，直接执行 APK 自带的 `libshizuku.so`。安装路径随版本与安装方式变化，用 `pm path` 取到 `base.apk` 后推导其同级 `lib/arm/`，不要硬编码：

   ```bash
   # 在电视上打开 Shizuku，确认界面显示「Shizuku未运行」（可选）
   adb shell monkey -p moe.shizuku.privileged.api -c android.intent.category.LAUNCHER 1

   # 定位安装目录并启动服务
   BASE_APK=$(adb shell pm path moe.shizuku.privileged.api | sed 's/package://' | tr -d '\r')
   LIB_DIR=$(dirname "$BASE_APK")/lib/arm
   adb shell "$LIB_DIR/libshizuku.so"
   ```

   输出 `info: shizuku_server pid is <pid>` 即启动成功。验证服务确实在运行：

   ```bash
   adb shell ps -A | grep shizuku   # 应出现 shell 用户的 shizuku_server
   ```

   Shizuku 界面随之显示「Shizuku 正在运行」。服务重启后已授权应用（如 Cue）授权保留，无需重新点击「授权 Shizuku」。电视重启或 adb 连接中断后服务可能失效，重复上述命令即可恢复。

   Windows Git Bash 会把 `/data/...` 当作本地路径转换，执行前设置 `MSYS_NO_PATHCONV=1`，否则 adb 报 `No such file or directory`。

3. 回到“Cue”，点击“授权 Shizuku”，在电视授权弹窗中选择“始终允许”。
4. 在设置页确认 Shizuku 状态为 READY；网页设备状态会显示 `shizukuState=ready`。
5. 电视重启后 Shizuku 会失效，需要重新执行上述启动和授权步骤；App 会显示重新激活引导。

## 5. 配置 LLM 档案

入口：手机网页的“配置”Tab；TV App“设置与自检”页只编辑当前生效档案。

配置以“配置档案”组织：每份档案包含名称、可选厂商预设、端点、API Key 和模型。可以保存多份档案，同一时间只有一份生效。没有任何档案时，TV 设置页允许创建“默认配置”。

创建或编辑档案时需要填写：

- 厂商预设：内置 DeepSeek、阿里百炼、硅基流动、智谱、Moonshot、MiniMax、火山方舟、Ollama、LM Studio、vLLM 和自定义端点，自动填入端点、推荐模型和申请 Key 的入口。
- 端点：OpenAI 兼容接口根地址，例如 `https://<你的服务商>/v1`。必须以 `http://` 或 `https://` 开头；公网地址建议使用 HTTPS。
- API Key：服务商密钥。只写不读，界面只显示掩码；本地端点可以留空，云端端点必须填写。修改端点主机或端口后必须重新填写 Key。
- 模型：从模型目录拉取后以 chip 选择；拉取失败时保留缓存并允许手动输入。系统不设默认模型。

保存并启用后 Agent 立即使用新档案。点击“测试连接”可以验证配置。旧版单份配置不做迁移，升级后需要重新创建档案。

配置档案的领域模型、接口和厂商差异以 `.scratch/llm-profiles-web/spec.md` 为准。

### 工具调用与 JSON 回退

- 优先使用 OpenAI 兼容的 tool calling。
- 模型明确不支持工具调用时，自动回退到 JSON 输出解析，例如 `{"tool":"observe","arguments":{}}`。
- 两种方式都失败时返回 `LLM_TOOL_CALL_UNSUPPORTED` 或 `LLM_BAD_RESPONSE`。

### 常见配置错误

| 错误码 | 含义 | 处理 |
| --- | --- | --- |
| `LLM_UNAUTHORIZED` | 401，Key 无效或过期 | 重新填写该档案的 API Key |
| `LLM_TIMEOUT` | 请求超时 | 检查网络、端点、服务商状态；适当缩短任务 |
| `LLM_TOOL_CALL_UNSUPPORTED` | 模型不支持工具调用且 JSON 回退失败 | 换支持工具调用的模型，或使用能输出指定 JSON 的模型 |
| `LLM_BAD_RESPONSE` | 返回无法解析 | 检查模型是否被代理改写、是否返回空内容 |
| `LLM_NOT_CONFIGURED` | 没有生效档案或档案缺少模型 | 创建并启用一份配置档案，或补全端点、API Key 和模型 |

每份档案的 API Key 使用 Android Keystore 独立加密存储；配置接口要求会话 Cookie，且只允许局域网访问。

## 6. 手机网页配对与使用

1. 手机扫描电视上的二维码，浏览器打开 `http://<TV_IP>:8080/?pair=<令牌>`，输入设备名（默认「手机」）后提交。
2. 配对成功后服务端下发长期有效的 `tv_session` Cookie 与设备凭据；电视重启、应用升级后仍然有效，只有电视端移除设备或超出 10 台上限（自动淘汰最久未连接的一台）才失效。
3. 多台手机可以同时在线，各自独立操作；同一台手机重连会顶替它自己的旧连接。
4. 断线后不需要重新扫码，服务端会补推最近任务状态；凭据不再按时间过期。
5. 在输入框中输入文字，检查后点击“发送”。可以用手机输入法的语音键把话转成文字。

### 手机 App（可选，支持按钮语音输入）

手机网页在 HTTP 局域网下无法使用浏览器语音识别（Chrome 要求安全上下文），因此提供一个可选的原生 App（WebView 壳 + 语音按钮）。TV App 已内置该 APK，手机网页「设备」Tab 提供「下载手机 App」入口：

1. 在手机网页「设备」Tab 点「下载手机 App」，下载 `cue-phone.apk` 后安装（手机需允许安装未知来源应用）。
2. 也可以手动构建安装（APK 约 3.5MB）：

   ```bash
   ./gradlew :phoneapp:assembleDebug
   adb install -r phoneapp/build/outputs/apk/debug/phoneapp-debug.apk
   ```

3. 打开 App，点“扫码配对”扫描电视屏幕上的二维码；也可粘贴配对地址。配对地址会保存，下次直接打开。
4. 配对后 App 内嵌电视页面，右下角出现麦克风按钮。按住按钮录音、松手后上传到电视端 `/api/asr`，由电视端转发至腾讯云识别，识别文字自动填入网页输入框。
5. 录音内容经电视端转发至腾讯云，属隐私敏感路径，请在配置前知悉。未配置 ASR 密钥时，App 会提示先在网页端配置，也可改用输入法语音输入。
6. 切换网络或已保存地址不可达导致加载失败时，App 会回到配对面板并预填原地址；网络恢复或回到前台会自动重试，也可点“连接”手动重试或重新扫码。会话失效时网页会直接请求回到配对面板。

未安装 App 时，直接用输入法语音输入即可，功能不受影响。

网页支持：

- 查看 Agent 步骤、快路径命中/回退状态。
- 取消当前任务。
- 危险操作确认：显示操作和原因，允许或拒绝。
- 播放控制：暂停/继续、音量加/减、快进（待真机确认）、返回。
- 搜索、选择结果、播放第一个结果。

## 7. 常见故障排查

| 现象 | 可能原因 | 处理 |
| --- | --- | --- |
| Shizuku 显示“连接已断开”或 binder dead | Shizuku 服务被系统杀死 | 重新启动 Shizuku 服务并授权；在设置页点“重新检测” |
| 无障碍不可用 | 未启用或系统关闭服务 | 手机网页“设备”Tab 点“一键开启无障碍”；未授权时按第 3 节完成 adb 授权或启用 Shizuku |
| 启动影视仓失败 | 包名或版本变化 | App 会运行时检测包名；如仍失败，在设置页确认影视仓包名/版本，必要时更新目标包名 |
| 远程搜索 9978 不可用 | 影视仓未运行、端口变化、防火墙 | 检查 `http://<TV_IP>:9978/`；确认同一局域网；系统会回退到 UI 搜索 |
| 首个源黑屏 | 源本身不可用或 Surface 渲染 | 系统结合截图、UI 树和媒体状态判断；自动换源已暂时停用，命中黑屏时直接返回失败并提示在影视仓手动切换来源 |
| 所有来源失败 | 来源都不可用 | 默认停用换源，首个来源失败即返回 `PLAYBACK_NOT_STARTED` 并提示手动切换来源；`NO_USABLE_SOURCE` / `ALL_SOURCES_FAILED` 仅在显式开启换源时可达，不会无限重试 |
| 来源被跳过 | 命中 VIP、会员、登录、购买提示 | 这是预期行为，系统不会自动登录或支付 |
| 快进没有效果 | 影视仓快进方式尚未确认 | 网页标记为“快进（待验证）”；优先使用暂停/继续和音量 |
| Agent 步数或超时 | 任务太复杂或 LLM 无进展 | 默认 30 步、5 分钟；检查错误码 `STEP_LIMIT`、`TOTAL_TIMEOUT`、`NO_PROGRESS`、`REPEATED_FAILURE` |
| WebSocket 403 | Origin 或来源地址不合法 | 使用电视二维码给出的地址；服务端只接受私有网段和匹配的 Origin |
| WebSocket 4401 | 会话过期或认证失败 | 重新扫码配对 |
| HTTP 429 | 请求过于频繁 | 等待限流窗口后重试 |
| 网页一直空白 | 连接断开或未认证 | 手机 App 会显示配对面板：点“连接”重试或重新扫码；浏览器可刷新页面；检查电视前台服务是否运行 |

## 8. 已知限制

- 只支持局域网 HTTP，不提供 HTTPS；不要在不可信网络使用。
- 电视重启后需要重新激活 Shizuku；无障碍服务可由手机网页一键重新启用（需先按第 3 节完成一次性授权）。
- 部分视频源使用 Surface 渲染，截图可能黑屏；黑屏判定已结合多信号。真实影视仓不注册媒体会话，媒体状态恒为 `unknown`，因此起播确认以截图为主：确认窗口（12 秒）结束时播放器仍可见且截图全黑，即判定为黑屏。由于黑屏判定在真机上存在误报，自动换源暂时停用：命中黑屏时直接返回失败并提示手动切换来源，不再自动尝试其他来源；媒体状态确认为播放中时不会判定为黑屏，播放器已消失时也不会按黑屏处理。
- 真机回归结果见 `docs/REAL-DEVICE-VERIFICATION.md`；黑屏判定与换源逻辑已由单元测试和编排器测试覆盖（换源用例显式开启开关），但自动换源已暂时停用；“坏源黑屏后实际换到可用源”尚未在真机观察到，VIP 跳过、广告弹窗等场景也尚未在真机触发，快进方式仍未确认。
- 播放期间媒体状态可能返回 `unknown`，暂停、继续和快进的真实效果无法通过媒体状态确认。
- app 模块的 Activity、Service、Shizuku、Keystore 和确认 UI 属于 Android 胶水层，未计入 JVM 覆盖率；排除胶水层后 app 行覆盖率为 33.7%，仍低于 85%，详见 `docs/COVERAGE.md`。
- 成功路径缓存为 app 私有目录明文 JSON，未加密。
- 不同 LLM 服务商的工具调用格式可能存在差异；模型不支持工具调用时依赖 JSON 回退。
- MIUI TV 拒绝第三方应用启动前台服务；未进入画中画时，代理进程在内存紧张时会被 lowmemorykiller 回收。当前通过透明、不可触摸的画中画窗口保活（`oom_score_adj=100`），窗口位置和尺寸由系统控制。进入画中画前会先隐藏二维码页并延迟一帧进入，让透明背景先渲染，避免 MiUI 进入动画截到二维码页形成灰色边框；在画中画状态下重新打开应用会退出画中画并恢复全屏二维码页，手机连接不受影响（2026-11-15 真机验证通过）。
- 应用处于后台或画中画时，危险操作确认层的遥控器焦点可能落到影视仓；当前行为是安全侧默认拒绝，允许路径需要后续修复。
- 不提供公网访问、多用户、多电视、TTS 或自动支付/登录。手机原生 App 仅作为可选的 WebView 壳提供（见第 6 节），不重写界面、不引入额外服务端接口。唯一例外：为语音识别新增 `/api/asr` 音频上传端点（见 ADR-0004）。
- 第一版只保证 Android Chrome 的局域网网页体验。
- MVP 已按已知限制归档；真机未验项的后续补验清单见 `.scratch/tv-real-device-followup/spec.md`。

### 多品牌/型号兼容

TV 端系统能力因品牌、型号和系统版本而异。App 不读取 `Build.MANUFACTURER` / `Build.MODEL`，也不维护厂商兼容档案，而是按能力接口与运行时探测工作：

- 能力探测：运行时检测目标应用包名与版本、Shizuku 状态、无障碍服务连接和网络状态，汇总到 `RuntimeStatus`；检测到什么能力就用什么能力，探测失败则回退到下一通道。
- 画中画保活：默认保活策略为画中画（`PIP`）。MIUI TV 拒绝第三方应用启动前台服务，因此用透明、不可触摸的画中画窗口保持进程可见（`oom_score_adj=100`）；前台服务仅预留枚举，未实现。
- 无障碍启用三段回退：`canWrite` 时直接写安全设置（`DirectSecureSettingsEnabler`）；未授权但 Shizuku 就绪时经 Shizuku 写入（`ShizukuAccessibilityEnabler`）；两者都不可用时返回手动 adb 授权指引（`ManualGuidanceEnabler`）。
- 已知品牌差异只记在 `.scratch/multi-brand-compat/compatibility-matrix.md`；新增品牌/型号时只补矩阵条目或新增策略实现，不改通用层分支。

## 9. 电视恢复后的真机验证清单

按顺序执行；每项记录结果、耗时和失败原因。任何一项未执行时不要勾选。

### A. 准备

1. 安装 `app-debug.apk`，启动 App，确认二维码和访问地址显示正常。
2. 执行第 3 节的一次性 adb 授权，然后在手机网页“设备”Tab 点“一键开启无障碍”，确认状态显示已启用；也可按第 3 节手动写入。
3. 安装并激活 Shizuku，授权后确认状态 READY；记录实际启动命令。
4. 从厂商预设创建一份配置档案，填写 API Key 并选择模型，保存并启用；点击“测试连接”成功。
5. 手机扫码配对，确认单控制会话；断开后重连，确认任务状态恢复。

### B. 主流程与来源

6. 连续执行 20 次“打开影视仓搜索庆余年并播放”，成功率不低于 80%，记录平均耗时和失败原因。
7. 覆盖至少 3 类来源：正常源直接起播、首源黑屏后不自动换源、首源 VIP/登录后不自动换源。
8. 确认换源已停用：黑屏或来源被阻断时直接返回失败，不显示已尝试来源、不切换来源。
9. 确认 Surface 渲染源截图黑屏但媒体状态为播放中时判定起播成功，不触发失败。

### C. 安全与交互

10. 触发“立即购买”类危险操作，确认 TV 确认层出现，默认焦点在“拒绝”。
11. 用遥控器分别验证允许、拒绝和 15 秒无响应超时；拒绝后不重复尝试同一操作。
12. 制造广告、更新、评分弹窗，确认只点击关闭/取消/跳过/以后再说/暂不更新等白名单按钮。
13. 验证暂停、继续、音量加、音量减；记录快进是否有效，未确认时保持“待验证”标记。
14. 检查审计日志 `files/audit/audit.jsonl`，确认不含 API Key、令牌、m3u8、播放地址或网盘 token。

### D. 稳定性与恢复

15. 杀掉 Shizuku 服务，确认网页降级为无障碍并给出明确错误；重启 Shizuku 后自动恢复。
16. 重启电视，确认前台服务恢复、Shizuku 重新激活提示出现；在手机网页点“一键开启无障碍”恢复无障碍，重新激活 Shizuku 后可继续使用。
17. 切换 Wi-Fi 或 IP 变化后，确认二维码和访问地址自动更新。
18. 切换到影视仓后确认前台服务保持运行，网页可重连并查看任务状态。

### E. 配置与快路径

19. 分别验证 401、超时、模型不支持工具调用时的错误提示。
20. 验证远程搜索 9978 不可用时回退到 UI 搜索。
21. 相同任务第二次执行走快路径，记录快路径与慢路径耗时对比。
22. 影视仓版本变化或 UI 指纹不匹配时，确认缓存失效并回到慢路径。
23. 验证“播放第三集”“换一个源”“暂停”等追加指令能引用上一轮上下文。

### F. 已知风险复测

24. 视频播放期间观察代理进程是否被 `lowmemorykiller` 杀死；记录内存占用。
25. 长时间连续运行 20 次任务，确认无泄漏、无无限重试、无失控设备动作。

## 10. 真机 E2E 脚本

脚本：`tools/real-device-e2e.ps1`（PowerShell 7）。

### DryRun

只校验参数并打印计划，不连接电视：

```powershell
pwsh -NoProfile -File tools/real-device-e2e.ps1 `
  -TvIp 192.168.1.20 `
  -Port 8080 `
  -PairingToken "<二维码中的令牌>" `
  -Runs 20 `
  -OutputPath .\real-device-e2e-report.md `
  -DryRun
```

### 实际运行

电视恢复后，用二维码令牌或已配对会话 Cookie 运行：

```powershell
pwsh -NoProfile -File tools/real-device-e2e.ps1 `
  -TvIp 192.168.1.20 `
  -Port 8080 `
  -PairingToken "<二维码中的令牌>" `
  -TaskText "打开影视仓搜索庆余年并播放" `
  -Runs 20 `
  -RunTimeoutSeconds 90 `
  -OutputPath .\real-device-e2e-report.md
```

也可以改用 `-SessionCookie "<tv_session Cookie>"`，与 `-PairingToken` 二选一。

### 参数

| 参数 | 说明 |
| --- | --- |
| `-TvIp` | 电视局域网 IPv4 地址，必须是私有网段或回环地址 |
| `-Port` | TV App 端口，默认 8080 |
| `-PairingToken` | 二维码中的一次性配对令牌 |
| `-SessionCookie` | 已配对会话的 `tv_session` Cookie 值 |
| `-TaskText` | 任务文本，默认“打开影视仓搜索庆余年并播放” |
| `-Runs` | 连续运行次数，1..100，默认 20 |
| `-RunTimeoutSeconds` | 单次等待 `task_done`/`error` 的秒数，默认 90 |
| `-OutputPath` | Markdown 报告路径；同目录额外输出同名 `.json` |
| `-DryRun` | 只校验参数并打印计划，不连接电视 |

### 报告解读

Markdown 报告包含：

- 目标、任务文本、运行次数、成功次数、成功率。
- 每次的编号、结果（SUCCESS/ERROR/CANCELLED/TIMEOUT）、Agent 步骤数、耗时、执行路径和摘要/失败原因。

JSON 报告包含同样字段，便于后续统计。

### 安全约束

- 脚本不执行 adb、安装、shell、截图或任何破坏性操作。
- 只执行配对 HTTP GET、WebSocket 文本消息和超时取消。
- 危险操作确认一律发送 `approved=false`，绝不自动批准。
- 报告中会对配对令牌、会话 Cookie、URL、m3u8、token、magnet 等做脱敏。
- 2026-11-08 已在目标电视上实际运行 5 次和 20 次，结果见 `docs/REAL-DEVICE-VERIFICATION.md`。
