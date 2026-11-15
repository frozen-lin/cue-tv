# 真机验证记录

日期：2026-11-08

目标电视：`10.17.245.199:5555`，MiTV-MTEQ0，Android 10（API 29），1920x1080。

设备环境：

- APK：`app/build/outputs/apk/debug/app-debug.apk`（0.1.0 debug）。
- LLM：阿里云 OpenAI 兼容接口，模型 `qwen3.8-flash`。
- Shizuku 13.6.0，服务运行中；无障碍服务已启用。
- 影视仓 `com.huawei.himovceie` 5.0.46。

## 1. 结果总览

| 编号 | 项目 | 结果 | 说明 |
| --- | --- | --- | --- |
| A1 | 安装、启动、二维码与访问地址 | 通过 | 覆盖安装后前台服务启动，8080 监听，二维码可解码 |
| A2 | 无障碍启用 | 通过 | `/api/status` 返回 `accessibilityEnabled=true`，服务已绑定 |
| A3 | Shizuku 激活 | 通过 | `shizukuState=ready`，全部能力为 true；实际启动命令为 `libshizuku.so` |
| A4 | LLM 配置 | 通过 | 配置已保存；错误 Key 返回 401，黑洞地址返回超时 |
| A5 | 扫码配对与断线重连 | 通过 | 配对后下发 Cookie；同一会话重连会补推 `task_status` |
| B6 | 20 次连续任务 | 通过 | 20/20 成功，成功率 100%，要求不低于 80% |
| B7 | 三类来源覆盖 | 部分 | 正常源直接起播已验证；黑屏换源、VIP 跳过未在真机触发（2026-11-15 决策变更：自动换源暂时停用，改为验证“坏源黑屏后不自动换源并提示手动切换来源”） |
| B8 | 换源展示 | 部分 | 未触发换源场景，真机未看到来源切换展示（自动换源已停用，后续不再以换源展示作为验收项） |
| B9 | Surface 黑屏不误换源 | 未执行 | 未遇到该场景（自动换源已停用，该项不再适用） |
| C10 | 危险操作确认层 | 通过 | 确认层出现，默认焦点在“拒绝”，15 秒无操作自动拒绝 |
| C11 | 允许/拒绝/超时 | 部分 | 拒绝与超时通过；允许路径未验证成功 |
| C12 | 广告/更新/评分弹窗 | 未执行 | 未遇到此类弹窗 |
| C13 | 播放控制 | 部分 | 暂停/继续、音量加/减、返回命令均成功；音量 5→6→5 已验证；暂停与快进效果无法通过媒体状态确认 |
| C14 | 审计日志脱敏 | 通过 | 155 行日志中 m3u8、http、token、api_key、magnet 命中数均为 0 |
| D15 | Shizuku 被杀与恢复 | 通过 | 杀掉后降级为无障碍通道；重启 Shizuku 后恢复 ready |
| D16 | 重启电视恢复 | 通过 | 服务开机自启，8080 可访问；Shizuku 提示重新激活；重启后恢复 ready |
| D17 | Wi-Fi/IP 变化 | 未执行 | 未改变网络 |
| D18 | 切到影视仓后保持运行 | 通过 | 画中画保活下进程存活，网页可重连 |
| E19 | 401/超时/工具调用不支持 | 部分 | 401 与超时已映射；模型不支持工具调用未模拟 |
| E20 | 远程搜索 9978 回退 | 未执行 | 未模拟 9978 不可用 |
| E21 | 快路径 | 通过 | 20 次中 19 次命中快路径，约 40 秒；慢路径约 52 秒 |
| E22 | 缓存失效 | 未执行 | 未升级影视仓或改 UI 指纹 |
| E23 | 多轮追加指令 | 通过 | “播放第三集”“暂停”均能引用上一轮上下文 |
| F24 | 播放期间内存 | 部分 | 代理 PSS 约 68 MB，影视仓约 242 MB；未进入画中画时会被 lowmemorykiller 回收 |
| F25 | 20 次连续运行 | 通过 | 与 B6 同一轮，全程未重启、未失控 |

## 2. 二十次连续任务

任务文本：`打开影视仓搜索庆余年并播放`。

- 运行次数：20。
- 成功次数：20。
- 成功率：100%。
- 耗时范围：38.9 秒至 52.6 秒，平均约 44.9 秒。
- 快路径：19 次命中。
- 实际起播：每次均为《庆余年》第 1 集。
- 进程：全程 `oom_score_adj=100`，未被回收。

报告文件：`.scratch/tv-verify/e2e-20.md` 与 `.scratch/tv-verify/e2e-20.json`（本地临时目录，不提交）。

## 3. 保活验证

MIUI TV 拒绝第三方应用启动前台服务：

```text
AppsRelaunchController: Refused to start foreground service(startServiceLocked):
caller=com.ohmytv.agent, isCallerSystem=false
```

尝试过的方案：

| 方案 | 结果 |
| --- | --- |
| 前台服务 | 被系统拒绝 |
| Doze 白名单 | 无效，oom_adj 仍为 700 |
| `rt_pkg_white_list` | 无效 |
| 1x1 透明悬浮窗 | 系统日志 `has system window, so kill it`，切后台立即被杀 |
| 画中画 | 有效，`oom_score_adj` 从 700 降到 100 |

最终实现：`MainActivity` 声明 `supportsPictureInPicture`，离开前台时进入 1:1 画中画，隐藏内容并把窗口背景设为透明，同时设置 `FLAG_NOT_TOUCHABLE`。系统窗口属性确认同时具有 `NOT_TOUCHABLE` 和 `TRANSPARENT`。

限制：画中画窗口位置和像素尺寸由系统控制，App 只能设置宽高比；透明窗口仍占用右下角约 358x358 的区域，但点击已可穿透。

## 4. 验证中发现并修复的问题

1. 只给关键词时总是播放第一条搜索结果，导致“庆余年”播成“庆余年 第二季”。新增 `SearchCardSelector`，标题完全匹配优先。
2. 起播成功后 Agent 继续截图和观测，直到 `NO_PROGRESS`。提示词增加“play 成功后立即 finish”。
3. 暂停等播放控制后 Agent 反复读取媒体状态并失败。提示词增加“playback_action 成功后直接 finish，不要依赖 media_state”。
4. 追加指令“播放第三集”会在界面里反复点击。提示词增加“追加指令复用上一轮片名，直接调用 play/switch_source/playback_action”。
5. Shizuku 激活提示只给出 `start.sh`，本机该文件不存在。提示文本补充 `libshizuku.so` 启动方式。
6. `tools/real-device-e2e.ps1` 的 `ConnectAsync` 返回值污染管道，导致 `Dispose` 调用失败。已补 `| Out-Null`。
7. 黑屏后不自动换源。真实影视仓不注册媒体会话，媒体状态恒为 `unknown`；播放器已出现且截图持续全黑时，黑屏判定只拿到一个信号，确认超时后返回 `skipReason=null`，编排器视为不可重试，直接失败而不换源。已改为：确认窗口结束时播放器仍可见且最后一次截图全黑，返回 `BLACK_SCREEN`，进入换源流程；媒体状态确认为播放中时仍然不换源；播放器已消失时清空截图证据，不按黑屏换源，避免误按返回键。新增 `PlaybackVerifierTest` 与编排器级用例覆盖上述路径。真机复测说明见第 5 节。2026-11-15 决策变更：黑屏判定真机存在误报，自动换源暂时停用，本条换源行为不再作为默认路径，仅保留代码与显式开启的测试。
8. 画中画后重新打开应用无法全屏，且小窗偶发可见边框。`MainActivity` 增加 `singleTop` 与 `onNewIntent`/`onResume` 处理：仍在画中画时结束任务并重启全屏页面；进入画中画前先隐藏二维码页并让窗口透明，画中画期间不接收焦点。真机进一步定位到边框根因是同一帧内调用 `enterPictureInPictureMode`，MiUI 的进入动画仍截到二维码页；改为用 `window.decorView.post` 延迟一帧进入，让透明背景先渲染。2026-11-15 在 MiTV-MTEQ0 对照验证：旧版 PiP 中心为浅灰白（467/14400 白色像素），新版完全透出底层画面（0 白色像素）。服务和配对状态在进程级运行时中，Activity 重启不影响手机连接。

## 5. 未解决或需要后续工单

- 危险操作确认的“允许”路径未验证成功：应用处于后台或画中画时，确认层没有稳定获得焦点，遥控器方向键会落到影视仓。当前行为是安全侧默认拒绝，但允许路径需要修复后再验。
- 播放期间的媒体状态始终为 `unknown`，无法用媒体状态确认暂停、继续和快进是否真正生效。快进仍应保持“待验证”标记。
- 画中画下如果代理自身是唯一可见窗口，`observe` 会读到自己的窗口并返回“不允许读取电视端设置页”。本次 Agent 能自行恢复，但建议区分“自身画中画”和“设置页”两种情况。
- 黑屏换源：根因已定位并修复（见第 4 节第 7 条），单元与编排器测试已覆盖。真机在修复后连续运行 3 次正常起播，均未遇到坏源，因此“坏源黑屏后实际换到可用源”仍未在真机观察到；需要在遇到黑屏源时复测，网页的 `attemptedSources` 应出现 `reason=BLACK_SCREEN`。2026-11-15 决策变更：自动换源暂时停用，该项改为“坏源黑屏后不自动换源并提示手动切换来源”，真机补验见 `.scratch/tv-real-device-followup/issues/01-deferred-real-device-verification.md`。
- VIP 跳过、广告弹窗、缓存失效、Wi-Fi 切换等场景未在真机触发。
- 以上未验项已按已知限制归档，后续补验清单见 `.scratch/tv-real-device-followup/spec.md`。

## 6. 多档案配置真机验收清单（电视占用期间不执行）

状态：**未执行**。电视当前正在使用，以下步骤只作为电视空闲后的操作清单；占用期间不得运行 adb、安装 APK、连接 `10.17.245.199`，也不得执行 `tools/real-device-e2e.ps1` 的非 DryRun 模式。

执行前确认电视无人使用，并记录实际结果；任何一项未执行时不要勾选。

### 6.1 准备与安装

```powershell
adb connect <TV_IP>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.ohmytv.agent/.MainActivity
```

电视 App 显示二维码和访问地址后，再开始下面的手机网页验收。

### 6.2 验收项

| 编号 | 步骤 | 预期结果 | 结果 |
| --- | --- | --- | --- |
| M1 扫码配对 | 手机扫描电视二维码，打开 `http://<TV_IP>:8080/?pair=<二维码令牌>` | 页面显示控制、设备、配置、日志四个 Tab；浏览器写入 `tv_session` Cookie | 未执行 |
| M2 创建档案 | 配置 Tab -> 新增档案 -> 选择 DeepSeek -> 填写 API Key -> 保存并启用 | 配置页显示“当前生效”；`GET /api/profiles` 只返回掩码，不含明文 Key | 未执行 |
| M3 拉取模型 | 在 M2 的编辑页等待自动拉取，或在模型区点“刷新” | 模型 chip 出现；`POST /api/models` 返回模型列表；10 分钟内再次进入使用缓存，手动刷新绕过缓存 | 未执行 |
| M4 切换生效 | 再创建一份档案（例如 Ollama 或第二份 DeepSeek），在配置页点击另一份档案卡片 | 提示“已切换到「档案名」”；生效卡片与 `activeProfileId` 同步更新；同一时间只有一份生效 | 未执行 |
| M5 删除档案 | 编辑当前生效档案 -> 删除这份档案 -> 确认 | 弹出删除确认；确认后自动切换到列表第一份；删完所有档案后显示“还没有配置档案” | 未执行 |
| M6 Agent 使用新档案 | 切换到新档案后，在控制页发送“打开影视仓搜索庆余年并播放” | 任务正常执行；`GET /api/status` 的 `llmModel` 与生效档案一致；审计日志不含 API Key | 未执行 |
| M7 本地 Ollama 空 Key | 新增档案 -> 选择 Ollama -> 保持 API Key 为空 -> 拉取模型 -> 保存并启用 | 允许保存；模型拉取可用或回退手输；`hasApiKey=false`，Agent 能调用本地端点 | 未执行 |
| M8 云端 401 | 新增云端档案，填写无效 API Key 后保存，再点“测试连接”或执行任务 | 返回 `LLM_UNAUTHORIZED` 或“API Key 认证失败”；输入不丢失；接口与日志不出现明文 Key | 未执行 |
| M9 端点变更后重填 Key | 编辑已有云端档案，修改端点主机或端口，保持 Key 为空并保存 | 阻止保存并提示“更换端点主机后必须重新填写 API Key”；填写新 Key 后可保存 | 未执行 |

### 6.3 辅助检查命令

电视空闲且已配对后，可在开发机执行：

```powershell
# 查看运行时状态与生效模型
curl.exe -s "http://<TV_IP>:8080/api/status" -H "Cookie: tv_session=<会话 Cookie>"

# 查看档案摘要（不得出现明文 Key）
curl.exe -s "http://<TV_IP>:8080/api/profiles" -H "Cookie: tv_session=<会话 Cookie>"

# 检查审计日志是否泄露 Key、令牌或播放地址
adb shell "grep -Ei 'api[_-]?key|token|m3u8|magnet' /data/data/com.ohmytv.agent/files/audit/audit.jsonl"
```

`grep` 无输出表示未命中敏感词。若需要重新扫码，等待电视刷新二维码后使用新的 `<二维码令牌>`。
