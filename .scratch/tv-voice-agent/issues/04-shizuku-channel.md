# 04: Shizuku 通道、按键与截图

**What to build:** 集成 Shizuku，检查安装、运行和授权状态；通过 Shizuku 执行启动应用、注入按键、读取 UI dump、截图；Shizuku 不可用时降级到无障碍模式，并在 TV 和网页显示状态与激活引导。

**Blocked by:** 03（设备网关与无障碍观测）

**Status:** ready-for-agent

- [ ] TV App 能检测 Shizuku 未安装、未运行、未授权、可用和 binder 断开五种状态。
- [ ] Shizuku 可用时，网页可以注入方向、确认、返回、播放暂停和音量键，并获取截图和 UI dump。
- [ ] Shizuku 不可用时自动降级到无障碍能力，网页明确显示当前能力范围和激活命令。
- [ ] TV 重启后 Shizuku 失效时，界面提示用 `adb connect <TV_IP>:5555` 重新激活。
- [ ] 所有 shell 命令使用固定模板，参数只允许数字、包名正则和 Base64 文本，禁止拼接任意 shell。

## Comments

- 2026-11-07：Shizuku APK 已准备好：`docs/phase0-artifacts/shizuku-v13.6.0.r1086.2650830c-release.apk`（该目录被 `.gitignore` 忽略）。04 工单可直接 `adb install -r` 到电视 `10.17.245.199:5555`。
