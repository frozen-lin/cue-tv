# 真机走查记录模板

落盘路径：`.scratch/<feature>/walkthrough.md`（本地临时，按需提交）。
先走查再编码。本文件是「插件贡献清单」的来源，每项插件内容都要能在这里找到依据；未验证项写「不适用/未验证」并说明原因。

## 设备与环境

- 电视：`<TV_IP>:5555`，型号与 Android 版本
- 应用标签：`<用户说的名字>`；包名：`<pkg>`
- 反查依据：`adb shell pm list packages -3` → `pm path` → `aapt dump badging | grep application-label`
- 版本号：`adb shell dumpsys package <pkg> | grep versionName`
- 入口 Activity：`<activity>`
- 设备通道：无障碍是否可读、Shizuku 状态、截图是否可用

## 路径记录

每按一次键后重新 `observe` 确认焦点，再决定下一次按键；每步用
`pwsh tools/dump-ui.ps1 -TvIp <TV_IP> -ScreenshotOutput .tmp/ui/<step>.png` 抓现场。

| 序号 | 界面 | 操作（按键/坐标/文本） | 关键节点（text / content-desc / resource-id / focused） | 备注 |
| --- | --- | --- | --- | --- |
| 1 | 启动页 | | | |
| 2 | 首页 | | | 记录默认焦点与左侧菜单顺序 |
| 3 | 搜索输入 | | | 记录输入框是否可写、键盘布局 |
| 4 | 搜索结果 | | | 记录卡片标题在 text 还是 content-desc |
| 5 | 详情页 / 播放器 | | | 记录是否直接起播、广告形式 |
| 6 | 选集 | | | 记录面板入口、危险首项 |
| 7 | 播放中 | | | 记录 UI 树是否只剩播放器、media_state 是否可信 |

## 输入与焦点

- `set_text` 是否有效：是 / 否（依据）
- `adb shell input text` 是否有效：是 / 否（依据）
- 自绘键盘布局：列/行顺序、功能键、联想词触发方式、确认键
- 连续按键是否会跳过焦点：是 / 否（误入了哪个页面）
- 广告或播放中 UI dump 是否失败：`could not get idle state` / 正常
- `media_state` 在广告与正片中的取值：播放中 / unknown / 不可用

## 特征清单

- 远程搜索端口：`<port>` 或 不可用
- 固定路径是否可确定性复现：是 / 否（在哪一步不确定）
- 弹窗：类型、默认焦点、关闭方式
- 按键需求：方向键 / 媒体键 / 坐标点击，分别对应哪些动作
- 危险语义候选：充值、购买、VIP 开通、登录、安装、付费点播
- 敏感字段候选：播放地址、网盘 token、Cookie、订单字段；标注来源是界面抓取还是惯例推断
- 失败与边界场景：搜索无结果、坏源黑屏、需手动换源、强制登录、广告期间无法 dump

## 落到插件

| 走查发现 | 目标字段 | 状态 / 依据 |
| --- | --- | --- |
| | `packageCandidates` / `searchPort` / `guide` / `navigationHints` / `toolDefinitions()` / `dangerousSemantics` / `sensitiveFields` / `playbackOrchestratorPort()` | 已验证 / 推断（来源）/ 不适用（原因） |
| 工具名前缀 | `<id>_search`、`<id>_play` 等 | 多插件并存时避免同名 |

上表为空时不要新增插件。
