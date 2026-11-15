# 云视听极光 / 云视听小电视 搜索走查

日期：2026-11-15
目标电视：`192.168.100.103:5555`，MiTV-MTEQ0，1920x1080
走查范围：只读操作，未登录、未购买、未起播任何内容

## 设备与环境

- 云视听极光 `com.ktcp.video`，入口 `com.ktcp.video/.activity.onepage.HomeSingleTaskActivity`
- 云视听小电视 `com.xiaodianshi.tv.yst`，入口 `com.xiaodianshi.tv.yst/.ui.main.MainActivity`，搜索页 `.ui.search.SearchActivity`
- adb `screencap` 在播放态会拍到黑屏，走查以 `uiautomator dump` + 按键序列为准

## 云视听极光（ktcp）

### 路径记录

| 序号 | 界面 | 操作 | 结果 |
| --- | --- | --- | --- |
| 1 | 首页 | 启动 | 大图预览，`uiautomator dump` 只有 1 个空节点，无障碍完全不可读 |
| 2 | 首页 | DPAD_UP | 焦点落到顶部导航的「登录」附近，危险区域，不再试探 |
| 3 | 首页 | DPAD_DOWN | 焦点回到内容卡片 |
| 4 | 首页 | DPAD_LEFT | 焦点进入左侧菜单，停在「首页」 |
| 5 | 左侧菜单 | DPAD_UP x2 | 焦点到「历史」，右侧切换为「我的历史」 |
| 6 | 左侧菜单 | DPAD_UP | 焦点到「搜索」，右侧切换为搜索页，DPAD_CENTER 进入 |
| 7 | 搜索页 | 按键输入 q / y / n | 每输一个字母联想与结果实时刷新 |
| 8 | 搜索页 | 键盘行末 DPAD_RIGHT x2 | 跳过「猜你想搜」进入结果卡片网格 |

### 特征清单

- 左侧菜单顺序：我的、搜索、历史、随便看看、首页、电视剧、电影、综艺、少儿、动漫、纪录片、游戏、SVIP、付费单片
- 搜索页键盘：6 列，A B C D E F / G H I J K L / M N O P Q R / S T U V W X / Y Z 1 2 3 4 / 5 6 7 8 9 0
- 键盘工具栏：清空、退格、T9 键盘切换
- 输入提示：「输入影片的首字母或全拼」，输首字母即出结果，无独立搜索按钮
- `input text` 无效；`uiautomator dump` 在首页与搜索页都只有 1 个节点，`set_text` 无可用 nodeId
- 坐标 `input tap` 无效，应用不处理触摸

### 落到插件

| 走查发现 | 目标字段 |
| --- | --- |
| 搜索入口在左侧菜单「搜索」项、需 LEFT 进菜单再连续 UP | `guide`、`navigationHints` |
| 只能 DPAD + DPAD_CENTER 逐字母输入，set_text 无效 | `guide`、`navigationHints` |
| 6 列键盘布局 | `guide` |
| 输首字母即出结果、行末右移进结果区 | `guide` |

## 云视听小电视（xiaodianshi）

### 路径记录

| 序号 | 界面 | 操作 | 结果 |
| --- | --- | --- | --- |
| 1 | 首页 | 启动 | 全屏预览播放，`uiautomator dump` 仅 1 个 focusable 的 ViewPager |
| 2 | 首页 | 停留数秒 | 预览自动进入播放，导航层自动隐藏；操作必须连续快速 |
| 3 | 首页 | DPAD_BACK | 退出预览并呼出导航层（顶栏 + 分类 tab + 卡片列表） |
| 4 | 首页 | DPAD_UP x2 | 焦点上行到顶栏最左搜索框 |
| 5 | 首页 | DPAD_CENTER | 进入 `com.xiaodianshi.tv.yst/.ui.search.SearchActivity` |
| 6 | 搜索页 | DPAD_UP x5 | 焦点从热搜词列表上移到顶部输入框 `search_text` |
| 7 | 搜索页 | DPAD_CENTER | 弹出字母键盘 |
| 8 | 搜索页 | DPAD_DOWN x2 | 输入框 → 清空按钮 → 键盘字母键 |

### 特征清单

- 顶栏最左是搜索框，其后是历史/收藏、账号、会员推广位
- 搜索页结构：`EditText search_text`（bounds `[162,138][570,186]`，placeholder「输入关键字或关键字首字母」，`clickable=true` 但 `focusable=false`）
- 键盘：清空 `[161,252][217,294]`、退格 `[481,252][537,294]`，字母 6 列每键 80x65，从 A 起 x=95、y=348
- 键盘行顺序：A B C D E F / G H I J K L / M N O P Q R / S T U V W X / Y Z 1 2 3 4 / 5 6 7 8 9 0
- `input text` 写入后 `search_text` 文本不变；`input tap` 到输入框不聚焦，应用不处理触摸

### 落到插件

| 走查发现 | 目标字段 |
| --- | --- |
| 预览态停留会自动播放，BACK 呼出导航层后要连续快按 | `guide`、`navigationHints` |
| 搜索入口在顶栏最左搜索框，BACK 后 UP 两次 + 确认 | `guide`、`navigationHints` |
| 搜索页需先 UP 到输入框再确认弹键盘 | `guide`、`navigationHints` |
| 6 列字母键盘只能 DPAD + 确认逐字母输入 | `guide`、`navigationHints` |

## 未覆盖

- 两个应用的登录后搜索历史、语音搜索（电视端只提供手机扫码入口）
- 小电视播放页与选集交互
