# 08: E2E、覆盖率与真机验收

**What to build:** 补齐 Playwright 测试、覆盖率报告和真机验收清单，确认多档案配置在真实电视上可用。

**Blocked by:** 06（配置流程接真实接口）、07（其他 Tab 接真实数据）

**Status:** ready-for-human

- [x] Playwright 覆盖配置流程、Tab 跳转、删除确认和未保存提示。
- [x] core 和 server 覆盖率 80% 以上，报告存档。
- [ ] 真机：扫码、创建档案、拉取模型、切换生效、删除。
- [ ] 真机：Agent 使用新档案执行一次任务。
- [ ] 真机：本地 Ollama 空 Key、云端 401、端点变更后重填 Key。
- [x] README 的构建与运行说明已更新。

## Comments

- 暂无。

### 2026-11-08 离线部分完成

- 分支 `ticket/08-e2e-coverage`，从集成分支 `0e78dfe` 创建。
- Playwright：在原有 15 条基础上新增 4 条，共 19 条全部通过；新增覆盖自定义端点创建、删除生效档案后自动切换、Tab 切换保留控制页输入、刷新页面未保存确认；原有 Tab 用例补充 `aria-current` 断言。
- Vitest：124 条通过；`npm run build` 通过。
- JVM：`./gradlew test` 通过；core 657 条、server 206 条，0 失败。
- 覆盖率：core 行覆盖 89.7%（6508/7254），server 行覆盖 88.5%（1959/2214），core + server 89.4%（8467/9468）；报告位于 `core/build/reports/jacoco/test/html/index.html` 与 `server/build/reports/jacoco/test/html/index.html`，数字已写入 `docs/COVERAGE.md`。
- 文档：README 补充 E2E 覆盖范围；`docs/REAL-DEVICE-VERIFICATION.md` 增加第 6 节多档案真机验收清单（M1-M9），明确标注电视占用期间不执行。
- 真机项未执行：电视正在使用，未运行 adb、未连接 `10.17.245.199`、未安装 APK、未执行非 DryRun 真机脚本。M1-M9 全部保持未勾选。
