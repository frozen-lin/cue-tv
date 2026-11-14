# 01: 暂时停用自动换源

**What to build:** 按 `.scratch/disable-source-fallback/spec.md`，将 `PlaybackConfig.sourceFallbackEnabled` 默认改为 `false`，调整黑屏失败提示，保留并显式开启换源测试，同步交付文档与术语。

**Blocked by:** 无

**Status:** ready-for-agent

- [ ] `core/src/main/kotlin/com/ohmytv/core/playback/PlaybackModels.kt`：`sourceFallbackEnabled` 默认改 `false`，注释标明暂时停用、可恢复。
- [ ] `core/src/main/kotlin/com/ohmytv/core/apps/tvbox/playback/DetailPlaybackRunner.kt`：黑屏/无播放分支的 `suggestion` 改为「未自动换源，请在影视仓手动切换来源后重试」。
- [ ] `core/src/test/kotlin/com/ohmytv/core/apps/tvbox/playback/PlaybackSourceFallbackTest.kt`、`PlaybackOrchestratorTest.kt`：显式传 `sourceFallbackEnabled = true`，保持换源路径覆盖。
- [ ] `server/src/test/kotlin/com/ohmytv/server/SourceFallbackCommandTest.kt`、`PlaybackCommandTest.kt`、`OfflineE2ESupport.kt`：显式传 `sourceFallbackEnabled = true`。
- [ ] 新增测试：默认关闭时单源失败即返回，`attemptedSources` 为空、不点击其他来源。
- [ ] `docs/DELIVERY.md`：改写第 178/192/193/219-221 行的自动换源与黑屏判定描述。
- [ ] `docs/REAL-DEVICE-VERIFICATION.md`：第 24-26、89、97 行的换源与黑屏记录加注决策变更，保留历史结论。
- [ ] `GLOSSARY.md`：增「自动换源」词条，说明当前暂时停用。
- [ ] 更新 `.scratch/tv-real-device-followup/issues/01-deferred-real-device-verification.md` 第 1 项（已完成）。

## Comments

### 2026-11-15 创建

来源：真机使用中黑屏判定误报，触发自动换源。经 grilling 共识，暂时完全停用自动换源，保留代码与测试，仅改默认值。
