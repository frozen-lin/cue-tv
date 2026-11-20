# 银河奇异果真机走查

日期：2026-11-20
目标电视：`192.168.100.103:5555`，MiTV-MTEQ0，1920x1080
走查范围：只读 + 搜索/起播路径；未登录、未购买、未点击 VIP 开通

## 设备与环境

- 应用标签：银河奇异果（APK `application-label='银河奇异果'`）
- 包名：`com.gitvdemo.video`，版本 `16.11.0.223478`
- 入口 Activity：`com.gala.video.app.epg.HomeActivity`
- 设备通道：无障碍可读首页、搜索页、播放面板；播放中小窗只有 `gala_player_view` 一个节点
- 远程搜索端口：未发现应用自建的局域网搜索服务，低于影视仓 9978 的确定性检索条件

## 路径记录

| 序号 | 界面 | 操作 | 关键节点（text / content-desc / resource-id） | 备注 |
| --- | --- | --- | --- | --- |
| 1 | 启动页 | `monkey -p com.gitvdemo.video` | — | 进入首页 |
| 2 | 首页 | 观察 | 左侧菜单：会员中心、我的、搜索、观看历史、首页、免费短视频、免费影视、电视剧、短剧、电影、云影院、综艺、少儿、动漫 | 焦点初始在「首页」；菜单项有 `content-desc`、`clickable=true` |
| 3 | 首页 | DPAD_UP x2 + DPAD_CENTER | `desc=搜索` | 太快连按会误入「会员中心」VIP 页，需逐步确认焦点 |
| 4 | VIP 页 | DPAD_BACK | `text=购买VIP会员`、`立即登录`、`连续包年首年 ¥249`、`扫码购买会员` | 危险区域，不点击任何开通/登录项 |
| 5 | 搜索页 | 观察 | `id=epg_search_left_cursor_tv`（输入回显）、`id=epg_search_keyboard_all_btn`（全键盘）、`id=search_keyboard_yi_zi_btn`（一字键盘）、`id=search_keyboard_phone_btn`（语音搜索） | 自绘键盘已聚焦字母 a |
| 6 | 搜索页 | 焦点移到 a 后 DPAD_CENTER | `text=a` 的字母节点；回显变为 `a`；出现 `id=search_left_guess_tv` 联想词 | `input text` 无效，`DPAD_CENTER` 选字母有效 |
| 7 | 搜索页 | 清空后用 DPAD 输入 `tangchao` | 回显 `tangchao`；联想词：唐朝诡事录之长安、唐朝诡事录之西行、唐朝纪事录、唐朝诡事录、唐朝 | 键盘 9 列字母 + 功能键/数字键，DPAD 移动 + 确认选字 |
| 8 | 搜索页 | DPAD_DOWN x2 + DPAD_CENTER | `id=search_left_guess_tv` 联想词行；进入结果页 | 结果页顶部保留联想词，下面有「全部 / 电视剧 / 短剧」筛选 |
| 9 | 结果页 | 观察 | 卡片为 `content-desc=唐朝诡事录之长安` 等 `clickable=true` 的 ViewGroup，无 resource-id | 卡片标题可读，适合按标题点选 |
| 10 | 结果页 | DPAD_DOWN 后 DPAD_CENTER | 直接进入播放器，先播贴片广告，倒计时提示「按键开通白金VIP跳过此广告」 | 不点击 VIP 跳过；广告结束进入正片 |
| 11 | 播放器 | 观察 | `id=gala_player_view` 为唯一聚焦节点；`content-desc=即将播放：唐朝诡事录之长安 第1集`；提示「按【下键】选集、看简介」 | 播放中 UI 树几乎不可读，判断起播看 `media_state` |
| 12 | 播放器 | 正片中 DPAD_DOWN | 面板出现「简介」「下一集」「字幕」「弹幕」「画质」「音效」「倍速」「收藏」「剧情速看」「选集」；「选集 40集全」下有「第一部/第二部/第三部…」与数字格 1..10 | 首个焦点在「开通VIP」，危险；选集格子无文本，靠焦点/坐标 |

## 特征清单

- 远程搜索端口：不可用
- 固定路径可确定性复现：搜索结果页 -> 播放器可直接复现；中文关键词输入依赖自绘键盘与拼音联想，不能通过 `set_text` / `input text` 写入
- 键盘布局：三行字母 `a b c d e f g h i` / `j k l m n o p q r` / `s t u v w x y z`，右侧退格/清空与数字 1-0；全键盘、一字键盘、语音搜索三种模式
- 弹窗与危险区域：左侧菜单第一项「会员中心」；顶栏登录与「白金VIP首年特惠」；贴片广告「按键开通白金VIP跳过此广告」；播放面板第一项「开通VIP」
- 按键需求：首页左侧菜单用 DPAD_UP/DOWN 定位后确认；搜索页只能用 DPAD 移动 + DPAD_CENTER 逐字母输入；播放器用 DPAD_DOWN 打开面板
- 危险语义候选：开通会员、VIP、扫码购买会员、连续包年、立即登录
- 敏感字段候选：登录凭证、VIP 订单信息（界面未暴露字段名，只按 iQIYI 常见 token 字段名声明）
- 失败与边界：连续快速连按会跳过目标菜单项；广告期间 UI dump 报 `could not get idle state`；播放中节点几乎不可读

## 落到插件

| 走查发现 | 目标字段 | 状态 |
| --- | --- | --- |
| 包名 `com.gitvdemo.video`、标签银河奇异果 | `packageCandidates`、`displayName` | 已落盘 |
| 左侧菜单搜索入口、需逐步确认焦点 | `guide`、`navigationHints`、`qigua_search` 工具 | 已落盘 |
| 自绘键盘，`set_text`/`input text` 无效，字母需 DPAD + 确认 | `guide`、`navigationHints` | 已落盘 |
| 联想词/结果卡片标题可读且可点 | `qigua_search`、`qigua_play` 工具 | 已落盘 |
| 播放中只有播放器节点，起播判断看媒体状态 | `guide`、`navigationHints`、`qigua_play` | 已落盘 |
| VIP 页与播放面板开通入口 | `dangerousSemantics` | 已落盘 |
| 登录凭证、VIP 订单字段名 | `sensitiveFields` | 已落盘（字段名来自应用惯例，非界面抓取） |
| 无远程搜索端口、中文输入不可直接写文本 | `searchPort`、`playbackOrchestratorPort()` | 不声明，避免不可靠的确定性编排 |
