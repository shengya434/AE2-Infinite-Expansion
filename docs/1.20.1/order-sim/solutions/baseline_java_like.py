"""基线 2：照抄游戏现状的做法（每根缓存 + 每次命中都逐条校验配方表 + 20 万节点上限）。

这是 1.20.1 线 RequirementCalculator 的等价实现：

- 每个根物品缓存一份「1 单位展开结果」，命中前把遍历时见过的每个物品的配方列表
  重新查一遍，和快照比对（`isValid`）；
- 展开节点数超过 200_000 就截断，返回 truncated=True，调用方必须拒绝订单；
- 没有线性子树复用。

它说明两件事：查询式校验很贵；节点上限会逼出「算不完就拒绝」的退化行为。
"""

from __future__ import annotations

import sys

sys.setrecursionlimit(100_000)

MAX_EXPANSIONS = 200_000


def _worst(inputs):
    out = []
    for inp in inputs:
        item, amt = max(inp.options, key=lambda o: o[1])
        out.append((item, amt * max(1, inp.multiplier)))
    return out


def _cost(pattern):
    return sum(amt for _item, amt in _worst(pattern.inputs))


class _Solver:
    def __init__(self) -> None:
        self.generation = -1
        self.cache: dict[str, dict] = {}
        self.patterns: dict[str, list] = {}

    def _reset_if_needed(self, ctx) -> None:
        generation = ctx.recipe_generation()
        if generation != self.generation:
            self.generation = generation
            self.cache.clear()
            self.patterns.clear()

    def _pats(self, ctx, item):
        cached = self.patterns.get(item)
        if cached is None:
            cached = ctx.patterns_for(item)
            self.patterns[item] = cached
        return cached

    def _is_expandable(self, ctx, pattern) -> bool:
        for inp in pattern.inputs:
            for item, _amt in inp.options:
                if self._pats(ctx, item):
                    return True
        return False

    def _pick(self, ctx, patterns):
        if not patterns:
            return None
        usable = [p for p in patterns if not p.virtual and self._is_expandable(ctx, p)]
        pool = usable if usable else list(patterns)
        return min(pool, key=_cost)

    def _walk(self, ctx, item, need, path, needs, pt, snapshots, budget):
        budget[0] += 1
        if budget[0] > MAX_EXPANSIONS:
            budget[1] = True
            return
        if item in path:
            return
        needs[item] = needs.get(item, 0) + need
        if ctx.item_kind(item) == "virtual":
            return
        patterns = self._pats(ctx, item)
        snapshots[item] = len(patterns)
        if not patterns:
            return
        chosen = self._pick(ctx, patterns)
        if chosen is None:
            return
        out_amount = chosen.out_amount if chosen.out_item == item else 0
        if out_amount <= 0:
            return
        times = -((-need) // out_amount)
        key = f"{chosen.out_item}#{id(chosen)}"
        pt[key] = pt.get(key, 0) + times
        path.add(item)
        for child, amt in _worst(chosen.inputs):
            self._walk(ctx, child, times * amt, path, needs, pt, snapshots, budget)
        path.discard(item)

    def _valid(self, ctx, entry) -> bool:
        for item, count in entry["snapshots"].items():
            if len(ctx.patterns_for(item)) != count:
                return False
        return True

    def _compute(self, ctx, root):
        patterns = self._pats(ctx, root)
        best = self._pick(ctx, patterns)
        root_out = 1
        if best is not None and best.out_item == root:
            root_out = max(1, best.out_amount)
        needs, pt, snapshots = {}, {}, {}
        budget = [0, False]
        self._walk(ctx, root, 1, set(), needs, pt, snapshots, budget)
        return {
            "per_unit": needs,
            "root_out": root_out,
            "snapshots": snapshots,
            "truncated": bool(budget[1]),
        }

    def estimate(self, ctx, root, amount, safe_limit):
        self._reset_if_needed(ctx)
        entry = self.cache.get(root)
        if entry is None or not self._valid(ctx, entry):
            entry = self._compute(ctx, root)
            self.cache[root] = entry
        if entry["truncated"]:
            return {"per_unit": {}, "root_out": 1, "max_safe_batch": 1, "truncated": True}

        per_unit = entry["per_unit"]
        root_out = entry["root_out"]
        limit = safe_limit * max(1, root_out)
        batch = amount
        for need in per_unit.values():
            if need > 0:
                batch = min(batch, limit // need)
        batch = max(1, min(batch, amount))
        return {
            "per_unit": per_unit,
            "root_out": root_out,
            "max_safe_batch": batch,
            "truncated": False,
        }


_SOLVER = _Solver()


def reset() -> None:
    global _SOLVER
    _SOLVER = _Solver()


def estimate(ctx, root, amount, safe_limit):
    return _SOLVER.estimate(ctx, root, amount, safe_limit)
