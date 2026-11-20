# 芒果TV 真机走查记录

日期：2026-11-20
目标电视：`192.168.100.103:5555`，MiTV-MTEQ0，1920x1080
走查范围：只读 + 搜索/选卡/起播路径；未登录、未购买、未扫码

## 设备与环境

- 应用标签：芒果TV（`application-label='芒果TV'`）
- 包名：`com.hunantv.license`
- 版本：`7.1.902.349.3.MI_TVAPP.0.0_Release`
- 入口 Activity：`com.mgtv.tv.launcher.ChannelHomeActivity`
- 反查依据：`adb shell pm list packages -3` → `pm path com.hunantv.license` → `aapt dump badging` 读 `application-label`
- 设备通道：无障碍可读首页、搜索页与结果卡片；播放中 UI 树只剩焦点占位 View

## 路径记录

| 序号 | 界面 | 操作 | 关键节点（text / content-desc / resource-id / focused） | 备注 |
| --- | --- | --- | --- | --- |
| 1 | 启动页 | `monkey -p com.hunantv.license` | `text=请使用微信扫码登录/注册`，`id=login_guide_other_login_btn` 聚焦 | 登录引导首屏，默认焦点在「其他登录方式」，按 BACK 退出 |
| 2 | 首页弹窗 | BACK | `text=立即参与！`，`id=channel_vip_imagemsg_jump_btn` 聚焦 | VIP 活动弹窗，按 BACK 退出 |
| 3 | 首页 | CENTER 关闭「知道了」 | 焦点落到左侧「首页」 | 左菜单从上到下：登录、搜索、历史、VIP、首页、电视剧、综艺、电影、少儿、动漫、短剧、播客 |
| 4 | 首页 | UP x3（逐步观测） | 焦点：首页 → VIP → 历史 → 搜索 | VIP 是第二站，连按会误入会员页 |
| 5 | 搜索页 | CENTER 进入，RIGHT 进入键盘 | `id=search_notice_txt` 提示「输入影片或演员的首字母或全拼」；字母键为可点击 TextView | 焦点从左侧菜单直接进入键盘 M/N/O 区域 |
| 6 | 搜索页 | CENTER 选字母 O | 回显 `O`；中间出现联想词「O 的全部结果..」「偶像来了」「欧阳娜娜」等；右侧立即出现结果卡片 | 输入后无需搜索按钮；结果动画期间 UI dump 报 `could not get idle state` |
| 7 | 搜索页 | 观察 | 键盘 6 列：A B C D E F / G H I J K L / M N O P Q R / S T U V X / Y Z 1 2 3 4 / 5 6 7 8 9 0；功能键 `search_delete_delete`、`search_delete_clear`、`search_switch_layout`（九宫格）、`search_qrcode_layout` | `adb shell input text ABC` 无效，回显不变 |
| 8 | 结果页 | 点击结果卡片 | 分类 tab：综合、综艺、电视剧、电影、少儿、动漫；卡片标题在 `content-desc`，带 VIP/免费角标 | 首次点击只聚焦卡片，再次 CENTER 或点击才打开详情 |
| 9 | VIP 详情 | 点击「OnCall36小时」 | 弹窗 `text=当前清晰度需登录后播放`，按钮 `登录` | 未登录无法播放；详情页可见「正片」与选集 1-10 / 11-20 / 21-25 |
| 10 | 免费详情 | 点击「超级宝贝JOJO」 | 贴片广告倒计时 13 秒，右侧「扫码跳过电视广告」二维码；详情页有「正片 / 系列合集 / VIP系列推荐」与选集 1-10、11-20 等 | 等待广告结束进入正片；未扫码 |
| 11 | 播放中 | 观察 | UI 树只有 `id=vod_focus_keep_view`（1x1 焦点占位）；截图可见画面与弹幕 | `dumpsys media_session` 里 `state=7` 且 `error=蓝牙音频已断开连接`，媒体状态不可作为唯一判据 |

## 输入与焦点

- `set_text`：无可写 EditText， TextView 键盘只接受点击/确认。
- `adb shell input text ABC`：无效，回显保持提示语。
- 键盘字母是 `clickable=true` 的 TextView，可用节点点击或 `DPAD_CENTER` 逐字母输入。
- 连续按键必需逐步观测：首页 UP 会先经过 VIP 菜单项。
- 结果动画期间 `uiautomator dump` 会失败，需截图辅助或等待稳定。
- 坐标 `input tap` 有效：结果卡片首次点击聚焦，再次点击/确认打开详情。
- 播放中 `media_state` 不可靠，确认起播以截图为主。

## 特征清单

- 远程搜索端口：未发现
- 固定路径可确定性复现：搜索结果 → 详情 → 免费内容起播可复现；VIP 内容需要登录
- 弹窗与危险区域：启动登录引导、VIP 活动弹窗、顶栏登录/开通会员、详情页登录弹窗、广告扫码跳过
- 按键需求：菜单与键盘用 DPAD + DPAD_CENTER；结果卡片支持坐标点击与节点点击
- 危险语义候选：登录、开通会员、连续包月/包年、首月特惠、扫码登录
- 敏感字段候选：登录 token、Cookie、订单字段（字段名来自客户端惯例，非界面抓取）
- 失败与边界：VIP 内容强制登录、广告期间 UI dump 失败、媒体状态不可用、结果页 BACK 先移动焦点而非退出

## 落到插件

| 走查发现 | 目标字段 | 状态 / 依据 |
| --- | --- | --- |
| 标签芒果TV，包名 `com.hunantv.license` | `packageCandidates`、`displayName` | 已验证（APK label） |
| 左菜单搜索入口与 VIP 相邻 | `guide`、`navigationHints`、`mgtv_search` | 已验证 |
| 自绘 6 列键盘，`input text` 无效 | `guide`、`navigationHints` | 已验证 |
| 联想词/结果卡片标题可读，坐标点击有效 | `mgtv_search`、`mgtv_play` | 已验证 |
| 免费内容起播需等贴片广告，播放中 UI 不可读 | `guide`、`navigationHints`、`mgtv_play` | 已验证 |
| VIP 内容需登录、顶栏会员推广 | `dangerousSemantics` | 已验证 |
| 登录 token / Cookie 字段名 | `sensitiveFields` | 推断（客户端惯例） |
| 无远程搜索端口、媒体状态不可靠 | `searchPort`、`playbackOrchestratorPort()` | 不声明，避免不可靠的确定性编排 |
| 多插件并存 | 工具名 `mgtv_search` / `mgtv_play` / `mgtv_control` | 已按插件前缀命名 |
