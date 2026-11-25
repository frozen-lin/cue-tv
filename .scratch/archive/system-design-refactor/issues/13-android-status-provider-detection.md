# 13: AndroidRuntimeStatusProvider 重复检测收敛

**Type:** grilling
**Status:** resolved

## Question

`AndroidRuntimeStatusProvider.kt:51` 每次 `snapshot()` 都重新调用 `TargetAppDetector.detect(packageProvider)`，而该 provider 在 `:41` 自己 new 了一个 `AndroidAppPackageProvider`。状态页轮询会反复查询 PackageManager，且与 initialize 的检测结果可能不一致（用户后装应用时）。

需拍板的决策点：

1. `AndroidRuntimeStatusProvider` 是否改为复用 initialize 的检测结果（注入），还是接受其独立性（每次重新检测）？
2. 若复用，检测结果的失效/刷新时机如何（用户后装应用时）？
3. 与工单 01 的「检测统一到 `AppPluginRegistry.detectActive`」如何协调？

## 背景

工单 09 的 Q2 引申：预研指出「状态页轮询的重复检测应单独处理，不应与本次收敛捆绑」。低优先。

## Answer

### 决策（2026-11-14）

1. **复用 initialize 的检测结果**（Q1 a）：`AndroidRuntimeStatusProvider` 不再每次 snapshot 调 `TargetAppDetector.detect`；改为注入 initialize 的检测结果（`ActiveAppPlugin`/`TargetAppDetection`）。`controller?.config?.targetPackageName` 优先作为激活目标包，detect 只用于未激活时的补充。
2. **刷新时机**（Q2 a）：snapshot 直接读注入的检测结果；用户后装应用时由「重新检测」按钮或 `AppPluginRegistry` 重新检测触发刷新，与 `TargetAppDetector.kt:29`「重新检测即可」语义一致。
3. **与工单 01 协调**（Q3 a）：等待工单 01 落地（删除 `TargetAppDetector`、统一到 `AppPluginRegistry.detectActive`）后，改为复用 `activePlugin`。

### 影响

- 破坏性：低。`AndroidRuntimeStatusProvider` 构造参数调整；依赖工单 01 的最终形态。
- 消除每次 snapshot 的 PackageManager 查询与检测结果不一致。
