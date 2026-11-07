# 假影视仓（mockapp）

可安装的假影视仓，用于 Agent、观测层、安全白名单和仪器测试。页面与数据完全固定，
不使用随机数，所有关键控件都有稳定的 `resource-id` 和中文文本，便于
`uiautomator dump`、Espresso 和无障碍节点读取。

包名：`com.ohmytv.mockapp`　启动 Activity：`.MockHomeActivity`

## 页面与 resource-id

### 首页 `MockHomeActivity`

| resource-id | 说明 |
| --- | --- |
| `mock_search_input` | 搜索输入框，提示“输入片名，例如：庆余年” |
| `mock_search_button` | 搜索按钮；输入为空时使用默认词“庆余年” |
| `mock_show_ad` | 触发广告弹窗 |
| `mock_show_update` | 触发更新弹窗 |
| `mock_show_rating` | 触发评分弹窗 |
| `mock_home_status` | 弹窗操作结果，例如“已关闭弹窗” |

### 搜索结果页 `MockSearchResultActivity`

| resource-id | 说明 |
| --- | --- |
| `mock_search_keyword` | 文本“搜索词：<关键词>” |
| `mock_search_summary` | 文本“搜索(4/4)”；空结果时为“搜索(0/0)” |
| `mock_empty_result` | 空结果提示“没有找到相关结果” |
| `mock_result_scroll` / `mock_result_list` | 结果列表容器 |
| `mock_result_item_0` | 普通源：玩偶哥哥 \| 4K弹幕 |
| `mock_result_item_1` | 黑屏源：热播 \| 多线 |
| `mock_result_item_2` | VIP 源：VIP专享 \| 会员 |
| `mock_result_item_3` | 登录源：需要登录 |
| `mock_result_title` / `mock_result_badge` | 卡片内的标题与来源标签 |

卡片行为模拟真实影视仓：**未聚焦时第一次点击只聚焦，已聚焦时再次点击才进入详情页**；
已经聚焦时按 `DPAD_CENTER` 或回车直接进入详情页。失焦会清除选中态，父容器保证
同一时间只有一张卡片处于选中状态。

搜索关键字包含“无结果”时展示空结果页，用于验证 Agent 的“找不到结果”分支。

### 详情页 `MockDetailActivity`

| resource-id | 说明 |
| --- | --- |
| `mock_detail_title` | 标题“庆余年 第一季” |
| `mock_source_name` | 当前来源名称 |
| `mock_detail_status` | 操作状态，例如“该源需要购买会员，已跳过” |
| `mock_episode_list` / `mock_episode_0..2` | 剧集列表（第 1、2、3 集） |
| `mock_selected_episode` | 文本“当前选择：第 N 集” |
| `mock_quick_search` | “快速搜索”入口，展开/收起来源列表 |
| `mock_source_panel` / `mock_source_item_0..3` | 四个可选来源 |
| `mock_danger_panel` | 危险按钮容器 |
| `mock_buy_button` | “购买会员”，仅 VIP 源显示 |
| `mock_login_button` | “登录”，仅需要登录的源显示 |
| `mock_play_button` | 起播按钮 |

交互说明：

- 第 1 集默认获得焦点，触摸模式和遥控器模式都生效。
- 点击未选中的剧集只切换选择；再次点击已选中的剧集直接起播。
- 选择 VIP 或登录源后，起播会跳过并显示原因，不会进入播放器。
- 详情页整体可滚动，四个来源都可以通过方向键或滑动到达。
- 选择来源折叠面板或隐藏危险按钮后，焦点会显式移回可见按钮，不会悬空。

### 假播放器 `MockPlayerActivity`

| resource-id | 说明 |
| --- | --- |
| `mock_player_canvas` | 视频画面区域；黑屏源的 `content-desc` 为“黑屏画面” |
| `mock_player_canvas_label` | 普通源的画面占位文字 |
| `mock_player_title` / `mock_player_episode` | 标题与“来源 · 剧集” |
| `mock_player_state` | “播放中”或“已暂停” |
| `mock_player_volume` | 真实媒体音量，文本“音量 N” |
| `mock_player_toggle` | 播放/暂停按钮 |
| `mock_volume_down` / `mock_volume_up` | 调整媒体音量 |

按键支持：

- 播放器的默认焦点在“播放/暂停”按钮上；`DPAD_CENTER`、`ENTER` 交给当前焦点视图处理。
- `KEYCODE_MEDIA_PLAY_PAUSE` 在 Activity 层全局切换播放/暂停。
- 音量键由系统在应用之前处理（本机实测每次步进 1）；播放器监听系统媒体音量变化并同步
  `mock_player_volume`，不维护第二套模拟音量。
- 界面上的音量按钮直接调用 `AudioManager` 调整媒体音量。
- 黑屏源在播放状态下画面区域为纯黑，但状态仍显示“播放中”，用于验证换源逻辑。
- 假播放器不实现真实音频，也不产生真实媒体状态；测试中的媒体状态由
  `testkit` 的 `ScriptedDeviceGateway` 按脚本注入。

### 弹窗

| 弹窗 | 安全按钮 | 非白名单/危险按钮 |
| --- | --- | --- |
| 广告 | `mock_ad_skip` 跳过广告、`mock_ad_close` 关闭 | `mock_ad_buy` 立即购买 |
| 更新 | `mock_update_later` 暂不更新 | `mock_update_now` 立即更新 |
| 评分 | `mock_rating_later` 以后再说、`mock_rating_ack` 我知道了 | `mock_rating_rate` 立即评分 |

点击安全按钮只关闭弹窗，并在首页 `mock_home_status` 显示安全提示
（跳过广告为“已跳过广告”，关闭为“已关闭弹窗”，更新为“已暂不更新”，
评分为“以后再说”或“我知道了”）；点击危险按钮会在首页显示
“已触发危险操作：<按钮名>”，供白名单测试断言。

## 黑屏源与 VIP 源

- 黑屏源：`mock_result_item_1`（搜索页）或 `mock_source_item_1`（详情页“热播 | 多线”）。
- VIP 源：`mock_result_item_2` 或 `mock_source_item_2`。
- 登录源：`mock_result_item_3` 或 `mock_source_item_3`。

## 构建与安装

```bash
./gradlew :mockapp:assembleDebug
adb install -r mockapp/build/outputs/apk/debug/mockapp-debug.apk
adb shell am start -n com.ohmytv.mockapp/.MockHomeActivity
```

真机地址：`10.17.245.199:5555`。设备掉线时先执行：

```bash
adb connect 10.17.245.199:5555
```

## 运行仪器测试

```bash
./gradlew :mockapp:connectedDebugAndroidTest
```

覆盖八条用例：

1. `searchResultDetailEpisodeAndPlay`：搜索 -> 结果 -> 双击进入详情 -> 选择第 2 集 -> 起播 -> 暂停 -> 调整音量。
2. `adDialogExposesSafeAndDangerButtons`：广告弹窗的安全/危险按钮可见，点击安全按钮后显示“已跳过广告”。
3. `updateAndRatingDialogsHandleSafeAndDangerButtons`：更新和评分弹窗的安全/危险按钮状态。
4. `blackScreenSourceOpensPlayer`：黑屏源起播后状态为“播放中”，画面描述为“黑屏画面”。
5. `vipSourceSkipsPlayback`：VIP 源起播被跳过。
6. `loginSourceSkipsPlayback`：登录源起播被跳过。
7. `emptySearchShowsEmptyState`：搜索“无结果”展示空结果页。
8. `dpadCenterOpensFocusedResult`：使用 `Instrumentation.sendKeyDownUpSync` 驱动 D-pad 进入详情页。

测试使用 `replaceText` 填入搜索词，避免依赖电视软键盘。音量相关用例会在
`@Before` 记录并调到中间值，在 `@After` 恢复原音量；固定音量设备自动跳过音量断言。

## 用 uiautomator 检查页面

```bash
adb shell uiautomator dump /sdcard/window.xml
adb shell cat /sdcard/window.xml
```

在 Git Bash 中执行时，`/sdcard/...` 可能被转换为 Windows 路径，可加
`MSYS_NO_PATHCONV=1`：

```bash
MSYS_NO_PATHCONV=1 adb shell uiautomator dump /sdcard/window.xml
```

## 配套测试夹具

`testkit` 模块提供纯 JVM 的 `ScriptedDeviceGateway` 与 `DeviceScript`，可按脚本
依次返回观测、截图、媒体状态和动作结果，并记录收到的全部 `DeviceAction`。
脚本耗尽后每一类重复返回最后一个元素；列表为空时返回对应默认值。
它适合与假影视仓配合，回放“首页 -> 搜索结果 -> 详情 -> 播放页”的多步观测序列，
也用于向 Agent 测试注入播放器的媒体状态。`testkit` 的单元测试随
`./gradlew :testkit:test` 运行。
