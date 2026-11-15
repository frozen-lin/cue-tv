# 真机走查记录模板

落盘路径：`.scratch/<feature>/walkthrough.md`（本地临时，不提交）。

先走查再编码。本文件是「插件贡献清单」的来源，每一项插件内容都要能在这里找到依据。

## 设备与环境

- 电视：`<TV_IP>:5555`，型号与 Android 版本
- 目标应用：包名、版本号（`adb shell dumpsys package <pkg> | grep versionName`）
- 设备通道：无障碍是否可用、Shizuku 状态

## 路径记录

每一步用 `pwsh tools/dump-ui.ps1 -TvIp <TV_IP> -ScreenshotOutput .tmp/ui/<step>.png` 抓一次现场。

| 序号 | 界面 | 操作（按键/坐标/文本） | 关键节点（text / resource-id / class） | 备注 |
| --- | --- | --- | --- | --- |
| 1 | 启动页 | | | |
| 2 | 首页 | | | |
| 3 | 搜索输入 | | | |
| 4 | 搜索结果 | | | |
| 5 | 详情页 | | | |
| 6 | 选集 | | | |
| 7 | 播放中 | | | |

## 特征清单

- 远程搜索端口：`<port>` 或 不可用
- 固定路径是否可确定性复现：是 / 否（在哪一步不确定）
- 弹窗：类型、关闭方式、默认焦点
- 按键需求：方向键 / 媒体键 / 坐标点击，分别对应哪些动作
- 危险语义候选：充值、购买、登录、安装、付费点播
- 敏感字段候选：播放地址、网盘 token、Cookie
- 失败与边界场景：搜索无结果、坏源黑屏、需手动换源、强制登录

## 落到插件

| 走查发现 | 目标字段 | 状态 |
| --- | --- | --- |
| | `searchPort` / `guide` / `toolDefinitions()` / `dangerousSemantics` / `sensitiveFields` / `playbackOrchestratorPort()` | |

上表为空时不要新增插件。
