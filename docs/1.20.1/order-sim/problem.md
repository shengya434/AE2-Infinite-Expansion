# 题目：配方树「最坏材料估算 + 拆批」估算器

## 0. 背景

这是 Minecraft 模组 **AE2 Addon**（AE2 附属，1.20.1 / Forge）里的一个真实性能问题。

玩家在终端下单时，模组要先算清楚「这一单最坏会要多少材料」，才知道能一次排多少批（`max_safe_batch`）。
问题在于：巨型整合包里配方树又深又宽，还会有环（A 的配方要 B，B 的配方又要 A）和虚拟货币键（EMC 类）。
把整棵树老老实实展开一遍，真的会让服务端卡死——现在的代码里就有一道 `cheapOrderAmount = 1_000_000` 的闸门，
小额订单干脆不算（走原版路径），只有大单才估。

这道题把那段逻辑抽出来做成可运行、可打分的评测器：

- 世界模型（配方表、样板、候选槽）在 `sim.py` 里，**你可以读**；
- 你写一个 `estimate(ctx, root, amount, safe_limit)`，在**虚拟时间预算**内返回和参考真值一致的结果；
- 真值由 `expand_ref()` 精确展开得到，语义与游戏的 `RequirementCalculator.expand` 一致。

评测器不测真实墙钟，只测**配方查询次数**。理由：卡死服务端的是查询和展开，而不是 Python 的整数运算。

---

## 1. 你的任务

在 `solutions/` 下放一个 `.py`，导出：

```python
def estimate(ctx, root, amount, safe_limit) -> dict:
    ...
```

返回值：

| 键 | 含义 | 判分 |
|---|---|---|
| `per_unit` | 按 **1 个单位** `root` 展开的整棵树每物品需求（含中间产物与根；值为 0 的可省略） | 与真值**逐项全等** |
| `root_out` | 根样板单次产出；根没有可展开样板时为 1 | 全等 |
| `max_safe_batch` | 瓶颈材料决定的单批上限，见 §3 | 全等 |
| `truncated` | 你是否放弃了这次估算；真值能完整算出的用例里出现 `true` **直接判失败** | 必须为 `False` |

> 注意 `per_unit` 是「1 单位」口径，**不乘** `amount`；`amount` 只影响 `max_safe_batch`。

---

## 2. 世界模型

```python
@dataclass(frozen=True)
class Input:                      # 样板的一格输入
    options: tuple[tuple[str, int], ...]   # 可选材料；展开时取「数量最大」的那个
    multiplier: int = 1                    # 该格额外倍率（相乘）

@dataclass(frozen=True)
class Pattern:                    # 一个样板（单产出）
    out_item: str
    out_amount: int
    inputs: tuple[Input, ...]
    virtual: bool = False         # 虚拟货币转换样板，永不被选中展开
```

**展开语义（真值定义，`sim.py:expand_ref`）**

1. 从 `root` 按 `need = 1` 开始，沿样板树向下乘；
2. 一格的取其 `options` 里 `amount` 最大的候选（并列取第一个），实际需求 = `amount × max(1, multiplier)`；
3. 选样板：在「非 `virtual` 且 `is_expandable`」的样板里取 **`pattern_cost` 最小**的那个；
   若全部被排除，则退而取全量里 `pattern_cost` 最小的（仍可能被选中，但下面会因为产出为 0 停下）；
   - `pattern_cost` = 各格「最大候选数量 × max(1, multiplier)」之和；
   - `is_expandable` = 至少有一个输入的**任一候选**本身还有样板；
4. `times = ceil(need / 单次产出)`，该样板计入 `pattern_times`；
5. 递归时把 `need` 换成 `times × 该格数量`；
6. **环**：若某物品在当前递归路径上已出现，则不再展开，其 `need` 记进 `leaf_needs`；
7. **虚拟键**：`ctx.item_kind(item) == "virtual"` 的物品只记账不展开；
8. **无样板**：该物品就是叶子，`need` 记进 `leaf_needs`。

**输出只需要 `per_unit`（= `needs`，含中间产物与根）、`root_out`、`max_safe_batch`。**
`leaf_needs` 和 `pattern_times` 是给你调试用的，不判分。

---

## 3. `max_safe_batch`

瓶颈材料决定一次能排多少成品（镜像 Java 的 `maxSafeBatchOf`）：

```python
limit = safe_limit * max(1, root_out)
batch = amount
for need in per_unit.values():
    if need > 0:
        batch = min(batch, limit // need)
max_safe_batch = max(1, min(batch, amount))     # batch <= 0 时取 1
```

注意 `per_unit` 里包括根自己和中间产物，**它们也参与取最小**。

---

## 4. 预算与计费

`ctx` 只有三个方法：

| 方法 | 计费 | 说明 |
|---|---|---|
| `ctx.patterns_for(item) -> list[Pattern]` | **0.001ms / 次** | 唯一能拿到配方表的入口 |
| `ctx.item_kind(item) -> "virtual" \| "normal"` | 免费 | 相当于 AEKey 类型，本来就不用查表 |
| `ctx.recipe_generation() -> int` | 免费 | 配方表版本号；配方一变就 +1，**缓存必须按它失效** |

- 单次 `estimate` 内累计查询超过 **8.0ms**（8000 次）→ 抛 `BudgetExceeded`，该次判失败；
- 一个用例（含全部订单）累计超过 **40.0ms**（40000 次）→ 该用例判失败；
- 每次 `patterns_for` 返回的是**当前配方表**；你在同一代里把它缓存下来是允许的（游戏里也是存快照引用），
  但跨代必须失效，否则 `mutation` 用例会算错。

> 计时是虚拟的：`模拟耗时 = 查询次数 × 0.001ms`。跑得快不代表赢，查得少才代表赢。

---

## 5. 用例（`python sim.py` 全跑）

| 用例 | 考点 |
|---|---|
| `small_chain` | 8 层 1:1 链的常规订单，用来抓最基本的正确性 |
| `wide_tree` | 宽树（6 中段 × 4 叶）+ **1e18 订单**：整数不能溢出、缩放要正确 |
| `multi_out` | 根 1:1、子样板 8/64 产出：`root_out` 与 `ceil` 缩放的经典陷阱 |
| `cycle_pair` | A↔B 互转环：命中路径即记叶子，不能死循环也不能少记 |
| `virtual` | 虚拟货币键只记账；标了 `virtual` 的样板永不被选中 |
| `deep_chain` | **6000 层链 + 同一根下 10 次重复订单 + 一个相邻根**：不缓存必爆预算 |
| `mutation` | 中途新增更省的样板：缓存不按 `recipe_generation` 失效就会算错 |

`deep_chain` 是这个题库的「主战场」：单次展开 6000 个节点 = 6000 次查询 = 6ms，
一次订单刚好在 8ms 内，所以**第一次**必须老实展开；但从第二次开始还老实展开，累计 11 × 6 = 66ms，直接超总预算。

---

## 6. 评分

- 每个用例：所有订单的 `per_unit`（逐项）、`root_out`、`max_safe_batch` 全等，且整例虚拟耗时 ≤ 40ms，才算 `PASS`；
- 排行榜按「通过用例数 → 总查询次数 → 总虚拟耗时」排序；
- 满分 = 7/7，且查询次数越少越好。

---

## 7. 规则

1. **不能改 `sim.py`**（它是评测器）。要改题目语义请先提 issue。
2. 只能通过 `ctx` 拿配方表；直接读 `ctx._graph`、`graph.patterns` 之类的私有字段视为作弊
   （评测器不拦，但成绩无效，别干）。
3. 不要在解里 `import sim` 去调 `expand_ref` 抄真值——那等于让真值替你展开。
4. 递归深度可能到 6000 层；`sim.py` 已经放宽了 `sys.setrecursionlimit`，你的解自己也要注意。
5. 允许用标准库；不要引入第三方依赖。

---

## 8. 参考分数线

`python sim.py` 的输出（2026-12-13，Python 3.13）：

| 解 | 通过 | 查询次数 | 虚拟耗时 | 思路 |
|---|---|---|---|---|
| `alice_memo` | **7/7** | **6 057** | 6.06ms | 按根缓存 + 线性子树复用 + 按代失效 + 同代配方表缓存 |
| `baseline_java_like` | 6/7 | 60 103 | 60.10ms | 每根缓存，但每次命中都逐条重查校验配方表；20 万节点上限截断 |
| `baseline_naive` | 6/7 | 66 115 | 66.11ms | 完全不缓存：每个订单从头展开 |

两个基线在 `deep_chain` 上都因为**重复订单**超总预算——这正是游戏里那道
`cheapOrderAmount` 闸门存在的理由：不是算不对，是算一次就够贵，不能每单都重算。

`alice_memo` 的两个关键点：

1. **同代配方表缓存**：同一 `recipe_generation` 里每个物品的样板列表只查一次（`dict` 存快照）。
2. **线性子树复用**：如果某物品的子树满足「全部样板 `out_amount == 1`、且沿路径无环」，
   那么它的展开结果与「从根展开多少」无关，只与倍数成正比——可以存「1 单位」结果直接乘。
   非线性的部分（有多产出、有环）不合并，老老实实展开。

---

## 9. 怎么交

```powershell
# 1. 把解放进 solutions/（文件名随意，别改 sim.py 和已有文件）
# 2. 只用你的解跑一遍
python sim.py --solutions solutions/你的解.py --verbose
# 3. 只跑某个用例
python sim.py --solutions solutions/你的解.py --case deep_chain
# 4. 出机器可读结果
python sim.py --json scoreboard.json
```

`--verbose` 会逐条打印每个订单的查询次数与虚拟耗时，`BudgetExceeded` 会显示卡在哪个订单。
控制台中文乱码时（Windows GBK）先设 `$env:PYTHONIOENCODING="utf-8"` 再把输出重定向到文件看。
