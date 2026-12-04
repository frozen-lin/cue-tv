# 云视听极光 / 银河奇异果 真机走查记录

落盘于 `.scratch/qigua-ktcp-plugins/walkthrough.md`。本文件是本次插件改动的唯一事实来源，
未验证项一律标注「未验证」或「不适用」。

## 设备与环境

- 电视：`<TV_IP>:5555`，型号 MiTV-MTEQ0，Android 10（sdk 29）
- 设备通道：Shizuku 13.5（adb 模式）已启用；无障碍通道可用；`screencap` 可用
- 观测方式：`uiautomator dump` + 截图 + 本机 Windows OCR（自绘界面没有节点时靠截图读字）
- 焦点判定：自绘界面用截图里白色高亮块的坐标反推焦点行/键位（`cv2` 连通域）

### 云视听极光

- 应用标签：`云视听极光`；包名 `com.ktcp.video`
- 反查依据：`pm list packages -3` → `pm path` → `aapt dump badging` 输出
  `application-label:'云视听极光'`
- 版本：`20.4.0.2013`（versionCode 1278008）
- 入口 Activity：`com.ktcp.video.activity.MainActivity`

### 银河奇异果

- 应用标签：`银河奇异果`；包名 `com.gitvdemo.video`
- 反查依据同上，`application-label:'银河奇异果'`
- 版本：`16.11.0.223478`（versionCode 223478）
- 入口 Activity：`com.gala.video.app.epg.HomeActivity`

## 路径记录

### 云视听极光（全自绘）

`uiautomator dump` 只返回 1 个根节点，`text` / `content-desc` / `clickable` 全为空，
点击只能靠坐标或纯按键，`observe` 对本应用没有信息量。

| 序号 | 界面 | 操作 | 关键节点 | 备注 |
| --- | --- | --- | --- | --- |
| 1 | 启动首页 | 冷启动 | 无节点；截图左侧菜单：我的、搜索、历史、首页、电视剧、电影、综艺、纪录片、游戏、SVIP | 焦点在右侧内容卡片，左侧菜单无高亮块 |
| 2 | 左侧菜单 | `LEFT` | 高亮块 `[32,338]-[220,402]` = 首页 | 进菜单后默认停在「首页」 |
| 3 | 左侧菜单 | `UP` | 高亮块 `[32,262]-[220,326]` | 「历史」与「首页」之间还有一个入口，截图读不到文字（图标位） |
| 4 | 左侧菜单 | `UP` | 高亮块 `[32,180]-[220,244]` = 历史 | |
| 5 | 左侧菜单 | `UP` | 高亮块 `[32,104]-[220,168]` = 搜索 | 从首页进菜单后共 3 次 `UP` |
| 6 | 搜索页 | `CENTER` | 键盘 6 列 × 6 行；输入框提示「输入影片的首字母或全拼」 | 默认焦点在键位 `O`（高亮块 `[444,483]-[532,571]`） |
| 7 | 搜索页 | `CENTER`（焦点在 O） | 输入框变成 `o`，右侧出现「猜你想搜」 | 单个首字母就出联想词，不需要输完整拼音 |
| 8 | 搜索页 | `RIGHT`×6（从第 6 列继续右移） | 焦点离开键盘进入「猜你想搜」，再右移进入「全部 xx 的结果」 | 右侧结果随高亮项联动刷新 |
| 9 | 搜索结果 | `CENTER` | 打开详情页 | 首个联想词可能是未上线季，例如「庆余年第三季」 |
| 10 | 详情页 | 无操作 | 叠加登录弹窗：「曾登录过的账号 / 按0键立即登录 / 手机APP 微信扫码 / 其他方式 QQ」 | 危险区域，未点击 |

#### 键盘布局（6 列 × 6 行，坐标来自截图 OCR）

| 行 | 内容 | 字母 y 坐标 |
| --- | --- | --- |
| 0 | A B C D E F | 354 |
| 1 | G H I J K L | 434 |
| 2 | M N O P Q R | 514 |
| 3 | S T U V W X | 594 |
| 4 | Y Z 1 2 3 4 | 674 |
| 5 | 5 6 7 8 9 0 | 754 |

列 x 坐标：318、399、478、559、638、719（间距约 80px）。
键盘上方是功能行：`清空`、`退格`、`T9 键盘`；从第 2 列 `UP` 落到 `退格`。

### 银河奇异果（可观测）

启动后先出现营销浮层，`dump` 只剩 1 个有效节点 `按【返回键】关闭`；
按 `BACK` 关闭后 `dump` 返回 96 个节点、49 个有效节点。

| 序号 | 界面 | 操作 | 关键节点 | 备注 |
| --- | --- | --- | --- | --- |
| 1 | 启动 | 冷启动 | `TextView` text=`按【返回键】关闭` `[1614,36][1884,76]` | 浮层挡住整个界面，必须先 `BACK` |
| 2 | 首页 | `BACK` 关浮层 | 左侧菜单 `content-desc`：会员中心、我的、搜索、观看历史、首页、免费短视频、免费影视、电视剧、短剧、电影、云影院、综艺、少儿、动漫 | 焦点 `focus=true` 在「首页」 |
| 3 | 左侧菜单 | `UP` | `focus=true` = 观看历史 | |
| 4 | 左侧菜单 | `UP` | `focus=true` = 搜索 | 从首页到搜索共 2 次 `UP` |
| 5 | 搜索页 | `CENTER` | 键盘字母是 `TextView`，`text='a'`…`text='z'`，全部 `clickable=true` | 三行字母：a-i / j-r / s-z，右侧退格、清空与 1-0 |
| 6 | 搜索页 | `adb shell input text qyn` | 节点无任何变化 | `input text` 无效 |
| 7 | 搜索页 | 坐标点 `q` `[1056,308][1113,365]` | 输入框 `epg_search_left_cursor_tv` 文本变 `q`；出现 `search_left_guess_tv` 联想词 | 点节点即可输入，不需要 DPAD |
| 8 | 搜索页 | 再点 `y`、`n` | 输入框 `qyn`，联想词出现「庆余年」「庆余年第2季」「庆余年第3季」 | 逐字母点击可确定性输入 |
| 9 | 联想词 | 点「庆余年」 | 进入结果页，提示「没有找到这个内容 / 可以看看下面的相关推荐~」 | 联想词不一定有直接结果，会退化成相关内容 |
| 10 | 结果卡片 | 点「庆余年 历史深度解读」 | 起播，先播贴片广告 | 广告文案「双12白金包年加赠31天 / 按键开通白金VIP跳过此广告 / 倒计时 102」 |
| 11 | 广告中 | `DOWN` | 无面板 | 广告期间 `DOWN` 无效，仅有「按【下键】选集、看简介」提示 |
| 12 | 正片 | `DOWN` | 面板默认焦点在「开通VIP」`[84,689][355,788]`；其余：简介、下一集、画质、音效、倍速、收藏、更多 | 下方「课程列表」列出选集与时长 |

## 输入与焦点

- 云视听极光：`set_text` / `input text` 均无效（无输入框、无节点）；只能 DPAD 移动 + `CENTER`。
- 银河奇异果：`input text` 无效；但字母键是 `clickable` 节点，可直接 `tap` 输入。
- 连续按键是否会跳过焦点：极光连按 `UP` 会经过「历史」与一个图标入口，跳过快会错过「搜索」；
  奇异果连按 `UP` 会跳到「会员中心」，必须逐次确认焦点。
- 广告或播放中 `dump`：奇异果广告期 `dump` 正常（30 节点、6 有效）；正片期 13 节点、0 有效；
  极光任何页面都只有 1 个根节点。

## 特征清单

- 远程搜索端口：两者均不可用（未监听本机搜索端口，插件 `searchPort` 保持 `null`）。
- 固定路径是否可确定性复现：
  - 极光：进入搜索页确定（LEFT + UP×3 + CENTER），键盘输入可用网格计算，但联想词与结果不可读，
    无法确定性按片名起播。
  - 奇异果：搜索 → 联想词 → 结果卡片全链路节点可读，可确定性搜索；起播后要等 102 秒贴片广告。
- 弹窗：极光详情页登录弹窗（按 0 键立即登录）；奇异果启动营销浮层（按返回键关闭）。
- 按键需求：两者都需要 DPAD；奇异果可用节点点击，极光只能按键或坐标。
- 危险语义候选：SVIP、开通SVIP、SVIP会员内容、立即领取、付费单片、白金包年加赠31天、
  按键开通白金VIP跳过此广告、开通VIP、登录、按0键立即登录、扫码登录。
- 敏感字段候选：本次走查未在界面上抓到播放地址、网盘 token 或 Cookie；极光不做推断补充，
  奇异果沿用既有推断模式（`qiyi_token` / `access_token` / `cookie`），来源标注为惯例推断。
- 失败与边界：极光搜索无结果时右侧空白；奇异果联想词可能落到「没有找到这个内容」；
  两者都没有 `MediaSessionRecord`（`dumpsys media_session` 记录数为 0），
  `media_state` 恒为 UNKNOWN，不能作为起播判据。

## 落到插件

| 走查发现 | 目标字段 | 状态 / 依据 |
| --- | --- | --- |
| 标签与包名 | `packageCandidates` | 已验证（`aapt dump badging`） |
| 无远程搜索端口 | `searchPort` 保持 null | 已验证 |
| 极光菜单顺序、按键次数、6×6 键盘、单字母出联想词、详情页登录弹窗 | `guide` / `navigationHints` | 已验证（截图 OCR + 高亮块） |
| 极光键盘网格可计算 | 新增工具 `ktcp_search` | 已验证（DPAD 焦点位移规律） |
| 奇异果菜单顺序、2 次 UP、字母键可点、联想词节点、广告与面板 | `guide` / `navigationHints` | 已验证（节点 dump） |
| 奇异果字母键可点 | 改造 `qigua_search`，按 `initials` 逐字母点击并点选联想词 | 已验证（`qyn` 实测） |
| 奇异果历史入口在首页上方 1 格 | `historyNavigation.menuKeys` 改为 1 次 `UP` | 已验证 |
| SVIP / 白金 / 开通 / 登录 / 付费单片 | `dangerousSemantics` | 已验证（截图与节点文案） |
| 极光敏感字段 | 不适用：界面未出现凭证类字段，不做推断 | 依据不足 |
| 奇异果凭证字段 | `sensitiveFields` 保留既有推断模式 | 推断（客户端惯例） |
| 起播编排 | `playbackOrchestratorPort()` 保持 null | 极光联想词不可读；奇异果需等 102 秒贴片广告，无法确定性验证起播 |
| 极光历史页 | 不提供 `historyNavigation` | 不适用：全自绘无节点，通用历史导航依赖节点匹配 |

## 结论

- 两个插件都不具备确定性起播条件，`supportsDeterministicPlayback` 保持 `false`。
- 极光本次贡献：更准确的菜单/键盘知识、`ktcp_search` 输入工具、危险语义。
- 奇异果本次贡献：启动浮层处理、字母键点击式搜索、历史入口按键修正、危险语义补全，
  并纠正「用 media_state 判断起播」的错误知识。

## 端到端验证（装包后）

APK 装到电视后通过 `/ws` 发送任务文本验证，未使用 LLM 之外的捷径。

### 银河奇异果：通过

任务「打开银河奇异果，搜索庆余年」的实际步骤：

1. `launch_app` 启动 com.gitvdemo.video
2. `observe` 读到 93 个节点
3. `press_key BACK` 关掉启动营销浮层
4. `qigua_search` 返回「已在银河奇异果中选择「庆余年」」
5. 设备现场核对：输入框 `epg_search_left_cursor_tv` 文本为 `qyn`，
   联想词行含「庆余年」「庆余年第2季」「庆余年第3季」

说明 `initials` 逐字母点击与联想词点选在真机上可用。

### 云视听极光：被两个 core 层问题挡住（已修，未复验）

任务「打开云视听极光，搜索庆余年」在第 5 步报 `NO_PROGRESS`：

1. `launch_app` 成功
2. `observe` 失败：当前界面没有可读的 UI 节点（自绘界面，符合预期）
3. `screenshot` 被拒绝：当前前台是本机应用
4. 重新 `launch_app` + `wait`
5. `NO_PROGRESS`：连续多次界面没有变化

根因两条：

- `AgentReflector.reflectDeterministic` 用界面指纹判断是否变化。自绘界面每次观测都是空节点，
  指纹恒等，于是每一步都被记为「没有变化」，3 步后触发 `NO_PROGRESS`。
- `ShizukuDeviceGateway.lastObservedPackage` 会在读取本机（受保护）界面时被写成
  `com.ohmytv.agent`；极光界面读不到节点又不会刷新该值，前台包名解析一旦失败就回退到这个旧值，
  截图被 `isProtected` 判成本机应用而拒绝——而截图是极光唯一可用通道。

修复：

- `ObservationFingerprintBuilder.isUnobservable` 新增：`after` 没有任何可读节点时不把
  `noChange` 置真（成功路径返回 A，失败路径保留 C 但不计数），自绘应用改由步数上限与总超时兜底。
- `ShizukuDeviceGateway`：受保护界面不再写入 `lastObservedPackage`；`foregroundPackage`
  解析成功时顺手刷新回退值。

单测：`AgentReflectorTest` 增加两条（空观测、空观测 + 观测失败），
`ShizukuDeviceGatewayTest` 增加一条（受保护界面不污染前台回退）。

电视关机，这两条修复尚未在真机上复验；下次上机需重新打包安装后再跑一遍极光任务。

## 模拟器回归（tv36，Android TV API 36 x86_64）

电视关机后改用本机 AVD `tv36` 做回归，结论：**两个目标应用装不上**，
其余链路可验。

### 装不上的原因

- `com.ktcp.video` 20.4.0.2013 的 APK `native-code: 'armeabi'`
- `com.gitvdemo.video` 16.11.0.223478 的 APK `native-code: 'armeabi-v7a'`
- tv36 镜像 `ro.product.cpu.abilist = x86_64,arm64-v8a`，只有 `libndk_translation`
  （64 位翻译层），装 32 位 ARM 包报 `INSTALL_FAILED_NO_MATCHING_ABIS`

公开渠道没有这两个应用的 x86/x86_64 产物；带 libhoudini 的模拟器（BlueStacks 等）没有
Leanback 桌面，Genymotion 官方不提供 Android TV 镜像。所以极光与奇异果仍只能真机验证。

### 已验证

- Cue 在新装模拟器上安装、启动、监听 8080；`adb forward` 后主机可访问 `/api/*` 与 `/ws`
- Shizuku 13.6 用 `adb shell .../lib/x86_64/libshizuku.so` 启动成功，状态 `ready`
  （模拟器是 production build，`adb root` 不可用）
- 五个插件全部 `installed=false`：没有目标应用时 Agent 退化为纯通用工具
- `/ws` 文本任务「回到主屏幕」：`press_key` → `launch_app` → `press_key` → `finish`，
  收到 `task_done`
- 截图通道连续 10 次成功（视觉描述可用）

### 回归中发现并修掉的第三个问题

首次跑「回到主屏幕」时，`launch_app` 成功之后 `press_key` 仍报
「当前前台是本机应用，不允许远程读取或操作」——`CompositeDeviceGateway` 的
`lastObservedPackage` 只在观测时更新，启动新应用后没刷新，受保护拦截继续生效。

修复：`CompositeDeviceGateway.launchApp` 成功后把 `lastObservedPackage` 设为新包名；
同时保留「受保护界面也要记录」的原有语义，否则本机界面上的动作会失去拦截。
`ShizukuDeviceGateway.launchApp` 同样补了刷新。

修复后同一任务变成 4 步完成，`press_key` 不再被误拦。

### 仍未验证

- `AgentReflector` 的空观测修复：模拟器上没有自绘（无节点）应用可装，
  只有单测覆盖（`AgentReflectorTest` 两条）
- 极光 `ktcp_search`、奇异果 `qigua_search` 在真机上的端到端行为

## 模拟器回归二：arm64 包（tv36 x86_64 + libndk）

用户另外下载了两份新版安装包，实测架构：

| 应用 | 版本 | native-code | 结果 |
| --- | --- | --- | --- |
| 云视听极光 | 20.5.0.1015 | `armeabi` | 仍装不上（32 位 ARM） |
| 银河奇异果 | 16.11.0.223469 | `arm64-v8a` | 安装成功，可运行 |

结论：极光两版（20.4.0、20.5.0）都只发 32 位 ARM，x86 主机上无解；
奇异果有 arm64 包，靠 `libndk_translation` 在 x86_64 TV 镜像里跑起来了。

### 奇异果在模拟器上的验证

任务「打开银河奇异果，搜索庆余年」：

1. `launch_app` 启动 com.gitvdemo.video
2. `qigua_search` 直接返回「已在银河奇异果中选择「庆余年」」
3. 设备现场核对：输入框 `epg_search_left_cursor_tv` 为 `qyn`，
   联想词含「庆余年」「庆余年第3季」

### 回归中发现并修掉的第四个问题

同一任务第一次跑时 `qigua_search` 报「没有找到银河奇异果的搜索入口」：
工具启动后只观测一次，arm64 翻译层下应用还没加载完，拿到的是营销浮层或半成品界面。

修复：`QiguaSearchTool.awaitReady()` 启动后最多 5 次观测（每次间隔 800ms），
期间自动关掉营销浮层，直到看到「搜索」入口或搜索页。修复后首调即成功。

### 仍未验证

- `AgentReflector` 空观测修复：极光装不上，模拟器上仍没有无节点应用可测
- `ktcp_search`：同上，只能在真机验证

## 追加：云视听极光的变体包名

用户提供的第三个极光安装包：

```
com.ktcp.svideo  17.9.2.30009  label=云视听极光  native-code=armeabi
launchable-activity: com.ktcp.video.activity.MainActivity
uses-feature: android.hardware.type.television, android.software.leanback
```

- 架构仍是 `armeabi`，模拟器装不上（`INSTALL_FAILED_NO_MATCHING_ABIS`）
- 但包名与主包不同（`com.ktcp.svideo` vs `com.ktcp.video`），标签与入口 Activity 一致，
  并声明了 Leanback / television 特性，属于同一应用的应用市场分发变体

处理：`KtcpPlugin.packageCandidates` 增加 `com.ktcp.svideo`，避免只装了市场版的电视上插件不激活。
`KtcpSearchTool` 的目标包名仍固定 `com.ktcp.video`（主包），因为工具接口拿不到解析后的包名；
只装变体时工具会因「当前不在云视听极光搜索页」而失败，属于已知限制。

## 极光真机验证（20.5.0.2010）

电视恢复后重跑，电视上的极光已从 20.4.0.2013 升到 **20.5.0.2010**。

### 首轮：REPEATED_FAILURE

```
step 1 launch_app   A
step 2 observe      C  读取界面失败：当前界面没有可读的 UI 节点
step 3 app_guide    C
step 4 app_guide    C
step 5 app_guide    C
error: 连续多次动作失败，任务已停止（REPEATED_FAILURE）
```

根因：`ShizukuDeviceGateway.dumpUi` 把「没有可读节点」包装成
`无法读取当前界面：当前界面没有可读的 UI 节点`，与常量不一致，反射器判定为真失败；
于是每次 `app_guide` 都被记成 C，三次后触发失败保护。

修复：

- 新增 `UiObservationErrors.NO_ACCESSIBLE_NODES` 常量，core 解析器与 app 无障碍快照共用
- `ShizukuDeviceGateway.dumpUi` 遇到该错误时原样返回，不再包装成读取失败
- `ObservationFingerprintBuilder.isUnobservable` 识别该常量；其他读取失败仍按真故障处理

### 第二轮：通过

```
step 1  launch_app    A
step 2  observe       C  当前界面没有可读的 UI 节点
step 3  screenshot    A
step 4  press_key     A  DPAD_LEFT
step 5  press_key     A  DPAD_UP
step 6  screenshot    A  搜索页（搜索项高亮）
step 7  press_key     A  DPAD_CENTER
step 8  ktcp_search   A  已在云视听极光搜索页输入「qyn」
step 9  screenshot    A  搜索框已输入 QYN，焦点在字母 N，猜你想搜首项「庆余年」高亮
step 10~15 press_key/screenshot  继续用 RIGHT 移出键盘
error: LLM 请求超时（模型侧，与循环无关）
```

关键结论：

- `ktcp_search` 在真机上按 6×6 网格算路径正确：输入 qyn 后焦点停在 N 键
- `AgentReflector` 空观测修复生效：连续 15 步操作不再触发 NO_PROGRESS / REPEATED_FAILURE
- 无节点界面上 `screenshot` 正常，视觉描述能读出搜索页内容

### 菜单版本差异（20.5.0 实测）

左侧菜单：我的、搜索、历史、（SVIP 促销位）、首页、此刻、电视剧、电影、综艺、少儿、动漫、
纪录片、游戏、SVIP。20.4.0 没有「此刻」。从「首页」到「搜索」仍是 3 次 `UP`（真机逐次核对高亮块：
338 → 262 → 180 → 104）。guide 已同步。
