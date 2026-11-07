# 问题追踪器：本地 Markdown

本仓库的 Issue 与规格文档以 Markdown 文件形式存放在 `.scratch/` 目录中。

## 约定

- 每个特性一个目录：`.scratch/<feature-slug>/`
- 规格文档为 `.scratch/<feature-slug>/spec.md`
- 实现 Issue 每个工单一文件：`.scratch/<feature-slug>/issues/<NN>-<slug>.md`，从 `01` 开始编号，禁止把所有工单合并成一个文件
- 每个 Issue 文件顶部用一行 `Status:` 记录 triage 状态（取值见 `triage-labels.md`）
- 评论与对话历史追加到文件底部 `## Comments` 标题下

## 当技能要求「发布到问题追踪器」时

在 `.scratch/<feature-slug>/` 下新建文件（目录不存在则先创建）。

## 当技能要求「获取相关工单」时

读取引用路径下的文件。用户通常会直接给出路径或工单编号。

## 寻路操作

供 `/wayfinder` 使用。**地图**是一个文件，每个工单对应一个**子**文件。

- **地图**：`.scratch/<effort>/map.md`（包含 Notes / Decisions-so-far / Fog 正文）
- **子工单**：`.scratch/<effort>/issues/NN-<slug>.md`，从 `01` 开始编号，正文写问题。`Type:` 行记录工单类型（`research`/`prototype`/`grilling`/`task`）；`Status:` 行记录 `claimed`/`resolved`
- **阻塞**：顶部附近的 `Blocked by: NN, NN` 行。所列文件全部 `resolved` 时该工单解除阻塞
- **前沿**：扫描 `.scratch/<effort>/issues/` 中未关闭、未阻塞、未认领的文件；编号最小者优先
- **认领**：先设置 `Status: claimed` 并保存，再开始工作
- **解决**：在 `## Answer` 标题下追加答案，设置 `Status: resolved`，然后把上下文指针（要点 + 链接）追加到 `map.md` 的 Decisions-so-far 中
