# 03: 兼容矩阵与文档同步

**What to build:** 维护 `.scratch/multi-brand-compat/compatibility-matrix.md`；同步 `docs/DELIVERY.md` 的多品牌兼容说明与 `GLOSSARY.md` 术语。

**Blocked by:** 01、02（文档描述与新行为一致后再改）

**Status:** ready-for-agent

- [ ] `compatibility-matrix.md` 记录小米 MiTV-MTEQ0 实测项与新增条目模板。
- [ ] `docs/DELIVERY.md` 增补「多品牌/型号兼容」小节：能力探测、画中画保活、无障碍三段回退。
- [ ] `GLOSSARY.md` 增「保活策略」「无障碍启用」词条（如与现有术语不冲突）。
- [ ] 更新 `.scratch/tv-real-device-followup/spec.md` 与工单，引用本 feature。

## Comments

### 2026-11-15 创建

矩阵只记录事实，不驱动代码分支；代码按能力接口与运行时探测工作。
