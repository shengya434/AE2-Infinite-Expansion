# D1 交接：需求估算加「配方代记忆化 + 惰性求值」（2.0.2 补丁项）

> 交接对象：**执行方**（拿到本文件与仓库访问权的 AI/开发者）。
> 验收与合并由**审核方**负责（§9 是硬门槛，先看它再动手）。
> 定案日期 2026-12-13。基线已复核：`.\gradlew.bat build` → BUILD SUCCESSFUL in 19s，
> `build/libs/ae2-addon-2.0.1.jar` 1670379 B。

---

## 1 任务一句话

把外部解 `order-sim/solutions/lazy_pick.py` 里**「按配方代记忆化 + 惰性求值 + 共享子树只算一次」**
的做法搬进 Java 的 `RequirementCalculator`，目标是**同样的数字、更少的配方查询与更短的墙钟**。

**不改任何对外行为**：`cheapOrderAmount` 分流、拆批判定、`buildBatchPlan` 的语义、日志文案、
配置项全部照旧。这版是补丁（`2.0.2`），不是功能版。

## 2 为什么值得做（实测事实，不是推测）

| 口径 | `alice_memo`（≈现状 Java 语义） | `lazy_pick`（待移植） |
|---|---|---|
| `sim.py` 7 用例 | 7/7，6057 查询，6.06 虚拟ms | 7/7，6056 查询，6.06 虚拟ms |
| 冷启动实耗（`bench4.py`） | 71.83ms | **18.55ms** |
| `deep_chain` 单例 | 71.53ms | **18.28ms** |
| 共享 DAG 压测（9 层×4 子，被 3 个父共享） | 652.75 / 667.13ms | **0.20~0.28ms** |

- 前两项说明：**分数一样，慢在重复展开**；第三项说明：**共享子树上现状是乘法级重算**。
- 现状 Java 侧的真实浪费点（阅读 `RequirementCalculator.java` 得出，需执行方用计数打点确认，见 §4）：
  1. `expand`（`:465`）每个节点都调一次 `service.getCraftingFor(key)`；`isExpandable`（`:579`）
     与 `pickBestPattern`（`:432`）内部**又各调一遍**同一 key —— 一次展开里同 key 可能查 3 次以上。
  2. `isValid`（`:342`）在**每次查询**时遍历 `snapshots` 里所有 key，逐个 `getCraftingFor` 比对；
     `deep_chain` 那类 6000 键的树等于每单 6000 次虚拟调用（这正是 `deep_chain` 挂在 40ms 预算上的原因）。
  3. `expand` 递归展开，**共享子树被每个父节点各展开一次**（无 DAG 拓扑），
     共享压测里就是 650ms 级别。

## 3 硬约束（违反 = 直接退回）

1. **不许动** `AE2AddonConfig.java:136` 的 `cheapOrderAmount` 默认值，不许动
   `CraftingCompat.java:180-181` / `:210` 的同步逻辑，不许动 `CraftingServiceMixin.java:379` 的分流。
2. **不许改** `RequirementCalculator` 现有 public API：`analyze(IGrid, AEKey, long, long)`、
   `maxSafeBatch(...)`、`buildBatchPlan(IGrid, AEKey, long)`、`Analysis` 的字段名与含义。
   调用点共 7 处（`BatchedCraftingOrder.java:313`、`:378`、`:769`，`CraftingServiceMixin.java:387`、`:429`），
   一个都不许改签名。
3. **不许**新增第三方依赖、不许改 `build.gradle` 的 toolchain（Java 17）、不许引入反射/字节码把戏。
4. **不许**整文件重排/格式化；diff 里只允许出现与本次优化相关的行（审核会看 `--stat`）。
5. **不许** `git push`；**不许** `git add docs/1.20.1/order-sim/solutions/lazy_pick.py`（未决项，见 §8）。
6. **不许**改 `docs/1.20.1/order-sim/sim.py`（评测器，是评审夹具）。

## 4 算法迁移要点（逐条来自 `lazy_pick.py`，带行号）

1. **一层 resolver 缓存**：`_Snapshot.patterns`（`:47`）—— 一次估算内每个 item 只查一次
   `getCraftingFor`。Java 侧对应「这次 analyze 一个 `Map<AEKey, Collection<IPatternDetails>>` 查询缓存」。
2. **节点记忆化**：`_Snapshot.step`（`:77`）/`.node`（`:90`）—— 每个 item 的
   「最省配方 + 输出量 + 每条输入的 `(child, qty)` 边」只算一次，之后 O(1) 取。
   Java 对应：把 `pickBestPattern` + `outputAmount` + 输入候选选择（`expand` 内 `:551-569`）抽成
   **每 key 一次**的解析结果。
3. **惰性求值**：`_expand`（`:217`）先按普通树单趟走；只有真的遇到「共享的非叶子」才切到
   `_dag`（`:146`）做拓扑调度。翻译过来：**别为了 DAG 付常态成本**，DAG 是退化路径。
4. **共享子树只算一次**：`_dag` 的 `pending[item][qty] counts`（`:176`、`:196`）。
   注意语义：`pending` 的**键是「单次需求数量」、值是「调用次数」**，
   绝不许先把多次调用的数量相加再取整 —— 两次各要 1 个、单次产 64 个，是 **2 次执行**，
   不是 `ceil(2/64)=1` 次。（这是移植最容易错的一条，§5.1）
5. **计划复用**：`unit`（`:100`）里「父计划只有一条边、子正好是这个 root、且 `1 <= qty <= root_out`」
   时直接由父计划拷贝改写，省掉整棵重展开；`MAX_PLANS = 8`（`:33`）+ LRU。
6. **相邻根合并不适用于一般情况**：`:107-124` 的条件很窄（单出边、单次产出覆盖、数量 1）。
   别把它推广成「任意父子复算」——那是错的。
7. **上限与截断**：`MAX_ENTRIES = 16384`、`MAX_WORK = 2_000_000`（`:32`、`:35`），超限即
   `truncated`。Java 侧已有 `MAX_EXPANSIONS = 200_000`（`:64`）与「截断即超限」语义（`:194`、`:207`），
   **保持截断方向不变**：少算 = 拒绝订单，绝不放行。

## 5 正确性红线（逐条会被对拍，错一条就退回）

1. **按「每次调用」取整，不按总量取整**：`times = ceil(need / outAmount)` 必须**逐次出现**累加
   （现状 `expand:544`、`:549` 就是这样）。改成 `ceil(∑need/outAmount)` 会让数值变小 → 拆批变大 → 溢出。
2. **`rootOutAmount` 仍是「根样板一次产出」**，`scaleToAmount`（`:141`）与 `maxSafeBatchOf`（`:284`）
   的 `/rootOut`、`×rootOut` 双向修正一处都不能少（2026-09-19 的 64 倍多产事故来源）。
3. **叶子账本 `perUnitLeafNeeds` 与中间产物账本 `perUnit` 不能混**：`buildBatchPlan` 只用叶子当
   `usedItems`（`:243-259`），中间产物进 `usedItems` 会 `MISSING_INGREDIENT`。
4. **环**：命中 `path` 时把需求记进 `leafNeeds` 并返回（`:480-483`），不许静默丢弃。
5. **EMC 假键**：`isEmcKey`（`:610`）命中即记叶子停止展开，绝不查它的配方。
6. **最省配方选择**：仍是「可展开且非 EMC 里 `patternCost` 最小」（`:432`），根样板与实际展开
   必须**同一个**（`:388-402` 的注释说清了不一致的后果）。
7. **缓存失效**：配方变了（`mutation` 用例）后结果必须重算。现状靠 `snapshots` 逐键比对；
   若改成「代际快照」，必须自己造出可靠的代际信号，否则保留逐键校验、只把它变便宜。
   **两种都可以，但要在报告里写明选了哪种、为什么 `mutation` 用例能过。**
8. **数值类型**：中间量继续用 `BigInteger`，不许落 `long` 再比较（超限判定就在边界上）。

## 6 必须交付的证据（缺一不可，缺了就退回给执行方补）

1. **解耦**：核心估算逻辑抽成**不 import 任何 `appeng.*` 类**的纯 Java 类（供离线对拍）；
   `RequirementCalculator` 退化成薄适配层，public API 不变（审核会 `grep -c "import appeng" `）。
2. **离线对拍器** `tools/estimate-harness/`：
   - 含现实现的**原样副本**（作真值 oracle，命名为 `LegacyEstimator`）。
   - 用例表照抄 `sim.py` 的 7 个用例**再加一个 `shared_dag`**（9 层 × 4 子，3 父共享）。
   - 逐项 assert：`perUnit`、`perUnitLeafNeeds`、`perUnitPatternTimes`（`BigInteger` 全等）、
     `truncated`、`rootOutAmount`、`maxSafeBatch`、`oversized`。
   - 打印两边**配方查询次数**与**墙钟**（各跑 ≥20 次取中位数）。
   - `run.ps1` 一条命令可复现（`javac` 直编即可，不依赖 gradle/AE2，方便审核方亲跑）。
3. **改前画像**：用计数打点（或临时 debug 日志）给出「现状一次 analyze 里 `getCraftingFor` 被调多少次」，
   并在报告里写清优化后降到多少。**没有 before 数字的 PR 不看。**
4. **构建证据**：`.\gradlew.bat build` 通过 + `build/libs/ae2-addon-2.0.1.jar` 大小；
   实机至少 1 次「>1e6 大单下单 → 拆批正常 + 日志里 `模拟拦截结果` 那行数值与改前一致」。
5. **报告**（`docs/1.20.1/d1-perf-report.md`）：改了什么 / 为什么 / before-after 数字 / 怎么复现 /
   已知风险与未做的事。

## 7 提交与话术规范

- 一个提交：`perf: 需求估算加配方代记忆化与共享子树复用`（唯一动源码的提交）。
- 提交信息写进 **UTF-8 无 BOM** 的 txt（`D:\大爱丽丝工作区\logs\commitmsg\`），
  先确认前三字节不是 `239,187,201`，再 `git commit -F`；作者沿用仓库配置 `Tendo Alice <tendo-alice@ae2-addon.dev>`。
- 注释里不出现人称（`我`/`我们`/`sensei`/`爱丽丝`/`Codex`），用「本模组 / 实测 / 定案」这类中性词。
- **不要**顺手改版本号（版本号那步由审核方按 `patch-2.0.2.md` 的 C 项统一做）。

## 8 仓库现状与别碰的东西

- 本地 `main` 领先远程 3 个提交（`b63045b`、`d7d291f`、`ebb2cfe`），**这轮不推**。
- `git status` 只应有 `?? docs/1.20.1/order-sim/solutions/lazy_pick.py`（未决，见 §8.1）。
- **8.1** `lazy_pick.py` 入不入库**未定**（维护者两轮搁置）。它是本任务的参考材料，
  但**不要提交、不要删、不要改动**。
- 环境坑：`java` 在 PATH 上是 26，构建用的是 `gradle.properties` 里的 `jdk-17`，别被 `java -version` 误导；
  PowerShell 是 GBK，跑 Python 前设 `$env:PYTHONIOENCODING='utf-8'`。

## 9 审核门槛（审核方按这个逐条卡）

| # | 检查项 | 判定 |
|---|---|---|
| 1 | 核心类零 `appeng.*` 依赖，API 未变，7 个调用点零改动 | 硬 |
| 2 | 离线对拍 8 用例全等（含 `BigInteger` 逐项） | 硬 |
| 3 | `mutation` 用例（配方变动）仍全等 | 硬 |
| 4 | before/after 查询次数与墙钟都有数字，且改动方向能解释 | 硬 |
| 5 | `expand` 的逐次取整语义未变 | 硬，人工读码 |
| 6 | 改后 `.\gradlew.bat build` 通过 + 实机 1 次大单 | 硬 |
| 7 | diff 只含相关行（无整文件重排、无顺手改配置） | 硬 |
| 8 | 报告写清未做的事与已知风险 | 中 |
| 9 | 提交信息符合 §7 | 中 |

审核方会亲自复跑 §6.2 的 `run.ps1`，不看报告里的数字下结论 —— 除非亲跑结果与报告一致。
