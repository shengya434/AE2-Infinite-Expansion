# order-sim：下单估算评测器

把 AE2 Addon 的「下单前估算最坏材料需求 + 拆批」做成一道可运行、可打分的题。
背景与规则在 [problem.md](problem.md)，这里只讲怎么用。

## 快速开始

```powershell
cd docs\1.20.1\order-sim
$env:PYTHONIOENCODING = "utf-8"        # Windows 控制台防乱码
python sim.py                          # 跑内置全部解 + 7 个用例
python sim.py --verbose                # 逐订单打印查询次数
python sim.py --json scoreboard.json   # 另存机器可读结果
```

只跑自己的解：

```powershell
python sim.py --solutions solutions/mine.py --verbose
```

## 目录

| 路径 | 作用 |
|---|---|
| `problem.md` | 题面：世界模型、输出契约、预算、用例、评分、规则 |
| `sim.py` | 评测器：世界模型 + 参考真值 `expand_ref` + 虚拟计费 + 打分（**别改**） |
| `solutions/alice_memo.py` | 参考解：按根缓存 + 线性子树复用 + 按代失效（7/7） |
| `solutions/baseline_naive.py` | 基线：完全不缓存（6/7） |
| `solutions/baseline_java_like.py` | 基线：照抄游戏现状（6/7） |
| `scoreboard.json` | 最近一次跑分结果（机器可读） |

## 当前分数线

```
解                    small_chain  wide_tree  multi_out  cycle_pair  virtual  deep_chain  mutation  通过   查询     虚拟毫秒
alice_memo            PASS         PASS       PASS       PASS        PASS     PASS        PASS      7/7    6057     6.06
baseline_java_like    PASS         PASS       PASS       PASS        PASS     FAIL        PASS      6/7    60103    60.10
baseline_naive        PASS         PASS       PASS       PASS        PASS     FAIL        PASS      6/7    66115    66.11
```

两个基线都只挂在 `deep_chain`，原因一句话：**第一次展开 6000 节点要 6ms，还能接受；
同一根再下 9 单还从头算，累计 60ms 就爆了 40ms 的整例预算。**

## 计分口径

- 虚拟耗时 = `patterns_for` 查询次数 × 0.001ms，**不是真实墙钟**；
  卡死服务端的是查询与展开，所以只惩罚查询。
- 单次 `estimate` 上限 8ms（8000 次查询），一个用例累计上限 40ms（40000 次）。
- `per_unit` 逐项全等、`root_out` 全等、`max_safe_batch` 全等才算过；
  真值能算完的用例里返回 `truncated = True` 直接判失败。

## 加一个用例

在 `sim.py` 的「用例」区写一个 `case_xxx() -> Case`，加进 `CASES` 字典即可。
一个 `Case` = 一张配方表 + 一串 `Action`：

```python
Action("order", root, amount, safe_limit)   # 一次下单
Action("mutate", note="...", apply=fn)      # 配方变动（generation +1）
```

新用例最好一起给出「为什么它难」的一句话注释。

## 和模组的关系

模拟的是 `src/main/java/com/ae2addon/crafting/RequirementCalculator.java` 的语义
（`analyze` → `expand` → `scaleToAmount` → `maxSafeBatchOf`），
外加现在卡住全量放开的两个现实约束：

- `AE2AddonConfig.CHEAP_ORDER_AMOUNT = 1_000_000`：小额订单根本不算，因为算一次就卡；
- `BatchedCraftingOrder.OVERFLOW_THRESHOLD = Long.MAX_VALUE`：拆批基准。

这道题的满分解法就是「快速估算放开到所有订单」的前置条件，见
[`../roadmap-2.x.md`](../roadmap-2.x.md) 第 4 节。
