# 变更日志

本文档按 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.0.0/) 格式记录版本变更，版本号遵循[语义化版本](https://semver.org/lang/zh-CN/)。

## [0.1.0] - 2026-11-15

首个开源版本。

### 新增

- **配对与连接**：TV 端一次性配对令牌 + HttpOnly 会话 Cookie，手机扫码或手动输入地址即可连接；仅允许局域网与回环地址。
- **任务执行**：TV 端 Agent 循环，把自然语言意图转换为对第三方应用界面的操作；手机只负责输入与展示（ADR-0002）。
- **设备控制**：无障碍与 Shizuku 组合通道，支持界面观测、点击、文本输入、返回/主页、方向键、截图与媒体状态；点击按最近一次观测来源路由。
- **播放编排**：搜索（远程接口优先、界面搜索兜底）、选卡、详情、选集、起播、验证；黑屏判定结合截图、界面树与媒体状态。
- **模型配置**：多份 LLM 配置档案与厂商预设，API Key 经 Android Keystore 加密；模型目录拉取与 10 分钟缓存。
- **危险确认**：危险动作统一分类，TV 与手机双通道确认，先返回者生效；拒绝后的同一签名不再询问。
- **轨迹缓存**：任务意图 + 界面指纹命中时回放，降低重复任务的耗时与不确定性。
- **语音识别**：可选手机 App 提供原生语音按钮，一句话识别；密钥只写不读、本地加密保存，失败提示展示错误码且不自动重录。
- **应用插件化**：目标应用身份（包名候选、搜索端口、专属工具与知识）由插件自持，通用层不写死具体应用（ADR-0009）。
- **多品牌兼容**：保活策略抽象为 `PIP` / `FOREGROUND_SERVICE` / `NONE`；无障碍启用按能力三段回退（直接写安全设置 → Shizuku → 手动指引）。

### 变更

- 自动换源默认停用（`sourceFallbackEnabled = false`）：命中黑屏时直接返回失败并提示手动切换来源，代码与测试保留，可显式开启。
- 应用更名为 Cue（`Cue · 电视语音代理（TV Voice Agent）`）。

### 文档

- 补齐 MIT LICENSE、README 快速开始、`.github` Issue 与 PR 模板、本变更日志。
- 新增定位声明、多品牌兼容矩阵与真机验收记录。

### 已知限制

- 只支持局域网 HTTP，不提供 HTTPS、公网访问、多用户、多电视、TTS 或自动支付/登录。
- 真机验收为部分执行，未执行项与后续补验清单见 `docs/REAL-DEVICE-VERIFICATION.md` 与 `.scratch/tv-real-device-followup/spec.md`。
- 自动换源暂时停用；黑屏请手动切换来源。
- 部分视频源使用 Surface 渲染，截图可能黑屏，起播确认以截图为主；快进方式尚未在真机确认。
- MIUI TV 拒绝第三方应用启动前台服务，当前以透明、不可触摸的画中画窗口保活。
- 完整限制见 `docs/DELIVERY.md` 第 8 节。

## 首次发布说明（0.1.0）

> 可直接复制到 GitHub Release 正文。

**Cue 0.1.0** 是首个开源版本：在 Android TV 上把一句话变成对第三方视频应用的操作，Agent 循环、界面观测与设备操作全部在电视本机完成，手机只负责说话与确认，全程不离开局域网。

**产物**

- TV 端 APK：`app/build/outputs/apk/debug/app-debug.apk`
- 可选手机 App（原生语音按钮）：`phoneapp/build/outputs/apk/debug/phoneapp-debug.apk`

**构建**

```bash
./gradlew :app:assembleDebug :phoneapp:assembleDebug
```

**安装**

```bash
adb connect <TV_IP>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r phoneapp/build/outputs/apk/debug/phoneapp-debug.apk
```

安装后在电视上启用无障碍并激活 Shizuku，手机与电视连同一局域网，扫描电视屏幕上的二维码即可使用。详细步骤见 `docs/DELIVERY.md`。

**已知限制**：见 `docs/DELIVERY.md` 第 8 节；真机未验项见 `docs/REAL-DEVICE-VERIFICATION.md` 与 `.scratch/tv-real-device-followup/spec.md`。
