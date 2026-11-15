# 01: LICENSE 与 README 重构

**What to build:** 新增 MIT LICENSE；重构 README，内置快速开始、去掉内部与不提交路径引用、留截图占位。

**Blocked by:** 无

**Status:** ready-for-agent

- [ ] `LICENSE`：MIT 全文，版权行 `Copyright 2026 Cue`（占位，发布前替换）。
- [ ] README 新增「快速开始」：安装 TV APK → 启用无障碍 → 激活 Shizuku → 手机扫码；详细步骤链到 `docs/DELIVERY.md`。
- [ ] README 移除对 `.taste-skill/`、`.scratch/` 的引用，改引用 `docs/` 与 `GLOSSARY.md`。
- [ ] README 保留面向开发者的构建、测试与架构章节。
- [ ] README 预留截图与演示占位，标注「待补」。
- [ ] 核对 `docs/POSITIONING.md` 与 README 口径一致。

## Comments

### 2026-11-15 创建

来源：首次开源发布文档整理。`.scratch/` 保留公开，README 不引用内部路径。

### 2026-11-15 许可证改为 MIT

来源：维护者决定。原决策为 Apache-2.0，现改为 MIT，同步更新 `spec.md` 决策与验收标准。
