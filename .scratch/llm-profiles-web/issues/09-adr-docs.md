# 09: ADR 与文档

**What to build:** 记录多档案、不迁移和仅 OpenAI 兼容三个关键决策，并补齐前端开发与构建文档。

**Blocked by:** 无（可与实现并行）

**Status:** resolved

- [x] `docs/adr/0006-llm-profiles.md`：多档案、不迁移、仅 OpenAI 兼容的权衡。
- [x] README 增加 `web/` 的开发、构建和测试说明。
- [x] 更新相关文档中的单份配置描述。
- [x] `GLOSSARY.md` 的术语与实现保持一致。

## Comments

- 2026-11-08：ADR 已写；README 与文档更新待前端接入 Android 构建后补齐。
- 2026-11-08：分支 `ticket/09-adr-docs` 完成。新增 `README.md`；更新 `docs/DELIVERY.md` 的配置章节、错误码和验收清单；按实现修正 `GLOSSARY.md` 的配置档案、端点、模型目录和本地端点定义。ADR 与最终实现一致，未改。历史记录 `docs/CODE-REVIEW.md`、`docs/REAL-DEVICE-VERIFICATION.md` 保留原样。
- 验证：`web/npm ci`、`npm run build`、`npm test`（13 项）、`npm run e2e`（3 项）通过；`./gradlew :core:test :server:test -PskipWebBuild=true` 与 `./gradlew :app:assembleDebug -PskipWebBuild=true` 通过。
