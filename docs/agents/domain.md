# 领域文档

说明工程类技能在探索代码库时应如何消费本仓库的领域文档。

## 探索前先读这些

- 根目录的 **`GLOSSARY.md`**
- **`docs/adr/`**：阅读与即将处理区域相关的 ADR

如果这些文件不存在，**静默继续**。不要提示缺失，也不要主动建议创建。`/domain-modeling` 技能（经由 `/grill-with-docs` 和 `/improve-codebase-architecture` 触达）会在术语或决策真正落定时按需创建它们。

## 文件结构

单上下文仓库（本仓库采用）：

```
/
├── GLOSSARY.md
├── docs/adr/
│   ├── 0001-event-sourced-orders.md
│   └── 0002-postgres-for-write-model.md
└── src/
```

多上下文仓库（根目录存在 `GLOSSARY-MAP.md` 时）：根目录的 `GLOSSARY-MAP.md` 指向每个上下文的 `GLOSSARY.md`，上下文专属 ADR 位于 `src/<context>/docs/adr/`。

## 使用术语表词汇

当输出中提及领域概念时（Issue 标题、重构提案、假设、测试名称），使用 `GLOSSARY.md` 中定义的术语，不要漂移到术语表明确避开的同义词。

如果需要的概念尚未收录，这本身是一个信号：要么你在发明项目不使用的语言（重新考虑），要么存在真实缺口（记录给 `/domain-modeling`）。

## 标记 ADR 冲突

如果输出与现有 ADR 矛盾，明确指出来，而不是悄悄覆盖：

> _与 ADR-0007（事件溯源订单）矛盾，但值得重新讨论，因为……_
