# 04: Shizuku 通道、按键与截图

**What to build:** 集成 Shizuku，检查安装、运行和授权状态；通过 Shizuku 执行启动应用、注入按键、读取 UI dump、截图；Shizuku 不可用时降级到无障碍模式，并在 TV 和网页显示状态与激活引导。

**Blocked by:** 03（设备网关与无障碍观测）

**Status:** resolved

- [x] TV App 能检测 Shizuku 未安装、未运行、未授权、可用和 binder 断开五种状态。
- [x] Shizuku 可用时，网页可以注入方向、确认、返回、播放暂停和音量键，并获取截图和 UI dump。
- [x] Shizuku 不可用时自动降级到无障碍能力，网页明确显示当前能力范围和激活命令。
- [x] TV 重启后 Shizuku 失效时，界面提示用 `adb connect <TV_IP>:5555` 重新激活。
- [x] 所有 shell 命令使用固定模板，参数只允许数字、包名正则和 Base64 文本，禁止拼接任意 shell。

## Comments

- 2026-11-07：Shizuku APK 已准备好：`docs/phase0-artifacts/shizuku-v13.6.0.r1086.2650830c-release.apk`（该目录被 `.gitignore` 忽略）。04 工单可直接 `adb install -r` 到电视 `10.17.245.199:5555`。
- 2026-11-07：实现与验证完成。
  - 实现：固定 `dev.rikka.shizuku:api/provider:13.1.0`；Manifest 增加 `ShizukuProvider`；五状态 monitor（sticky received + 800ms 宽限 + 5s 轮询 + binder death）；固定 argv shell executor（串行、并发读 stdout/stderr、超时销毁、输出上限）；`UiAutomatorDumpParser`（nodeId 路径、bounds、password 剔除、DOCTYPE/ENTITY 拒绝、大小限制、文本脱敏）；`MediaSessionDumpParser`；`ShizukuDeviceGateway`；`CompositeDeviceGateway`；`SensitiveTextRedactor`。协议新增 `screenshot`、`media_state`、`dump_ui`、`swipe`、`shizukuState` 和能力位，WebSocket 帧上限提升到 4MB；网页增加 Shizuku 状态、全按键、截图、UI dump、媒体状态；TV 界面增加状态、激活命令和授权/重新检测按钮。
  - 测试：`./gradlew test` 224 次执行（app debug/release 各 34 条，唯一 190 条），0 失败；`:core:test` 76 条；`:app:assembleDebug` 成功。
  - 真机（`10.17.245.199:5555`，Android 10）：READY、UNAUTHORIZED、BINDER_DEAD、NOT_RUNNING 已实测；NOT_INSTALLED 仅 JVM 单测覆盖（按要求保留 Shizuku 未卸载）。授权弹窗 D-pad 可操作，“始终允许”默认聚焦，`KEYCODE_DPAD_CENTER` 可完成授权。
  - 真机动作：方向/确认/返回/播放暂停/音量/快进、坐标点击、滑动、启动影视仓、截图（非黑屏，约 0.65–1.9MB）、UI dump（24–95 节点）、媒体状态（idle，音量 21–27）均通过 WebSocket 验证。
  - 降级与恢复：杀掉 `shizuku_server` 后 TV 显示“连接已断开”，网页降级为无障碍（`channel=accessibility`，`screenshot/swipe=false`），方向/播放/音量键返回明确错误，UI dump 仍可用；重启 server 后无需重启 App 自动恢复 READY。force-stop App 后重启显示“未运行”并给出激活命令，恢复 server 后再次自动恢复。
  - 脱敏：真机 UI dump 中 `http://`、`m3u8`、`token=`、`magnet:` 均为 0 命中；播放地址文本替换为 `[已隐藏]`；App 日志无播放地址或凭证。
  - 备注：本机 Shizuku 13.6.0 未生成 `start.sh`，实际 ADB 启动命令为 `adb shell /data/app/moe.shizuku.privileged.api-.../lib/arm/libshizuku.so`（路径随安装变化）；界面仍按工单要求显示 `start.sh`。已启用 `com.ohmytv.agent` 无障碍服务用于降级验证。

### 2026-11-08 最终收尾

- 本工单实现已合入集成分支 `spec/tv-voice-agent`；代码审查修复合并于 `a3135cd`。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过（core 543、server 157、app 87、testkit 7）；core 行覆盖率 89.0%、server 88.3%、core+server 合计 88.8%；`:app:assembleDebug` 成功。
- 电视关闭后未再执行任何 adb 或真机操作；此前已验证的 READY、UNAUTHORIZED、BINDER_DEAD、NOT_RUNNING 与按键、截图、UI dump、媒体状态结论仍然有效，NOT_INSTALLED 仍仅由 JVM 测试覆盖。
- 状态：实现与离线验证完成，待电视恢复后做最终 APK 回归。
- 状态：实现与离线验证完成，待电视恢复后做最终 APK 回归。

- 2026-11-15：实测 Shizuku 13.6.0 激活方式为 `adb shell pm path moe.shizuku.privileged.api` 定位安装目录后执行其 `lib/arm/libshizuku.so`，本机不存在 `start.sh`。`ShizukuGuidance.ACTIVATION_COMMAND` 已改为该方式，TV 与网页激活提示同源生效；原「界面仍显示 start.sh」的偏差消除。
