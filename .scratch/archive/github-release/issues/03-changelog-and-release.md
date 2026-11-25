# 03: CHANGELOG 与首次 Release 说明

**What to build:** 新增 `CHANGELOG.md`（Keep a Changelog，`0.1.0`）与首次 Release 说明文案。

**Blocked by:** 01

**Status:** resolved

- [x] `CHANGELOG.md`：按 Keep a Changelog 格式记录 `0.1.0` 已交付能力（配对、任务、设备控制、模型配置、危险确认、轨迹缓存、真机验证）。
- [x] 首次 Release 说明：版本 `0.1.0`、产物（TV APK）、构建与安装方式、已知限制链接（`docs/DELIVERY.md`）。
- [x] Release 说明不写未验证结论；真机未验项引用 `.scratch/tv-real-device-followup/spec.md`。

## Comments

### 2026-11-15 创建

### 2026-11-15 实现完成

- 新增 `CHANGELOG.md`：Keep a Changelog 格式，`0.1.0` 分「新增 / 变更 / 文档 / 已知限制」四节，覆盖配对、任务执行、设备控制、播放编排、模型配置、危险确认、轨迹缓存、语音识别、插件化与多品牌兼容。
- 附「首次发布说明（0.1.0）」可直接复制到 GitHub Release：版本、TV APK 与可选手机 App 产物、构建与安装命令、已知限制链接。
- 真机未验项不写成已验证结论，统一引用 `docs/REAL-DEVICE-VERIFICATION.md` 与 `.scratch/tv-real-device-followup/spec.md`。
