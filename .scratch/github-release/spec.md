# GitHub 首次开源发布文档：规格说明

Status: ready-for-agent

## 问题陈述

项目已改名 `Cue / cue-tv` 并计划开源，但缺少 LICENSE、面向公众的 README、`.github` 模板与变更日志。README 引用了不提交的 `.taste-skill/` 与内部 `.scratch/` 路径，且偏开发者视角，普通用户缺少安装与使用入口。

## 决策

1. 目标：GitHub 首次开源发布就绪。
2. 许可证：Apache-2.0；版权主体先用占位 `Copyright 2026 Cue`，发布前替换为真实主体。
3. README 面向用户 + 开发者：新增「快速开始」（安装 TV APK → 启用无障碍 → 激活 Shizuku → 手机扫码），详细步骤链到 `docs/DELIVERY.md`；构建、测试、架构章节保留。
4. README 不再引用 `.scratch/` 与 `.taste-skill/` 等内部或不提交路径，改引用 `docs/` 与 `GLOSSARY.md`。
5. `.scratch/` 保留公开（透明开发）。
6. 截图与演示：README 预留占位并标注待补。
7. `.github/`：Issue 模板（bug / feature）+ PR 模板。
8. 首版 `0.1.0`；CHANGELOG 采用 Keep a Changelog 格式。
9. 首次 Release 说明：产物为 TV APK，说明构建与安装方式。

## 范围

- 新增：`LICENSE`、`.github/ISSUE_TEMPLATE/*`、`.github/pull_request_template.md`、`CHANGELOG.md`。
- 修改：`README.md`。
- 可选：`docs/DELIVERY.md` 与 README 快速开始口径对齐。

## 不包含

- 不创建真实 GitHub 仓库或推送（当前无 remote）。
- 不构建发布版 APK，不改版本号常量。
- 不删除 `.scratch/`。
- 不替换 LICENSE 版权主体（发布前由维护者决定）。

## 验收标准

- LICENSE 为 Apache-2.0 全文，含占位版权行。
- README 同时含「快速开始」与开发者章节，且无 `.scratch/`、`.taste-skill/` 引用。
- `.github/` 模板存在且含检查清单。
- CHANGELOG 记录 `0.1.0` 已交付能力。
- 首次 Release 说明可直接复制使用。

## 关联文档

- 定位：`docs/POSITIONING.md`
- 交付与故障排查：`docs/DELIVERY.md`
- 真机记录：`docs/REAL-DEVICE-VERIFICATION.md`
- 改名决策：`.scratch/app-name/spec.md`
