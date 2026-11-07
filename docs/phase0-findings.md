# Phase 0 验证记录

生成时间：2026-11-07
设备：10.17.245.199:5555
系统：Android 10（SDK 29）
分辨率：1920x1080
默认输入法：com.sohu.inputmethod.sogou.tv/.SogouIME

## 影视仓

- 包名：`com.huawei.himovceie`
- 版本：5.0.46（versionCode 146，minSdk 21，targetSdk 28）
- 首页 Activity：`com.github.tvbox.osc.ui.activity.HomeActivity`
- 详情 Activity：`com.github.tvbox.osc.ui.activity.DetailActivity`
- 应用标题：豆豆┃片单

## 已验证能力

### 启动与 UI 树

- `adb shell monkey -p com.huawei.himovceie -c android.intent.category.LEANBACK_LAUNCHER 1` 可以启动应用。
- 首页 UI 树 117 个节点，有效节点 58；搜索页 171 个节点，有效节点 153；详情页 114 个节点，有效节点 83。
- 搜索框 resource-id：`com.huawei.himovceie:id/etSearch`；搜索按钮：`tvSearch`。
- 搜索结果卡片和详情页剧集按钮的文本、resource-id、bounds 都可读，适合无障碍或 UI 树观测。

### 中文搜索（关键发现）

- 影视仓自带远程搜索服务：`http://<TV_IP>:9978/`。
- 搜索协议：`POST http://<TV_IP>:9978/action`，表单字段 `do=search&word=<关键词>`，成功返回 `ok`。
- 验证：搜索“庆余年”返回 `ok`，电视端显示 `搜索(12/32)` 和多个结果。
- 结论：中文搜索可以绕过输入框和 ADBKeyboard，优先使用该接口。

### 结果选择与起播

- 搜索结果卡片第一次点击只聚焦，第二次点击或 `KEYCODE_DPAD_CENTER` 才打开详情页。
- 详情页第 1 集默认聚焦，按 `KEYCODE_DPAD_CENTER` 起播。
- 详情页“快速搜索”可以列出其他数据源，用于换源。
- 换源路径：详情页 -> 快速搜索 -> 选择源 -> 选择剧集。

### 视频源

- “热播 | 多线”源：音频状态为 started，但电视画面黑屏，不可用。
- “玩偶哥哥 | 4K弹幕”源：起播成功，点击预览窗可全屏，截图能捕获视频画面，可用。
- 结论：需要多源尝试和黑屏检测，不能只看音频状态判断“可看”。

### 播放控制

- `adb shell input keyevent 85`（MEDIA_PLAY_PAUSE）：音频状态 `started -> paused -> started`，暂停/恢复有效。
- `adb shell input keyevent 24/25`：系统音量从 15 变为 16，音量键有效。
- `adb shell input keyevent 90`（MEDIA_FAST_FORWARD）：未观察到音频状态变化，快进需要另行验证（可尝试进度条点击或 DPAD_RIGHT）。
- 播放中 `uiautomator dump` 有时成功、有时报 `could not get idle state`，需要重试和截图兜底。

### 截图

- `screencap` 可用。
- 部分源使用 Surface 渲染时截图黑屏；“玩偶哥哥”源可以截到视频画面。
- 播放器控件包含“S渲染”切换项，后续可以研究切换到可截图的渲染模式。

### 中文输入

- 远程搜索接口已经解决搜索词输入。
- `ACTION_SET_TEXT` 和 ADBKeyboard 尚未验证；如果后续需要操作其他输入框，再补测。

### Shizuku

- 当前未安装 Shizuku。
- ADB 命令（`monkey`、`input keyevent`、`uiautomator dump`、`screencap`）均可使用，说明 Shizuku 激活后具备同等能力。
- 待办：安装 Shizuku，验证电视端授权弹窗能否用遥控器操作，以及重启后重新激活流程。

## 安全提示

- 影视仓详情页的“播放地址”包含运行时凭证（网盘 token 等）。
- `docs/phase0-artifacts/` 已加入 `.gitignore`，不要提交其中的 UI XML 或截图。
- 任何报告、日志、提交信息都不得包含这些凭证。

## 结论

Phase 0 核心链路通过：启动影视仓、远程接口中文搜索、选择结果、换源、起播、全屏、暂停/恢复、音量均可用。剩余待办：Shizuku 安装与激活、`ACTION_SET_TEXT`/ADBKeyboard、快进方式、黑屏源自动跳过策略。
