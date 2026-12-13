"""候选解 A：爱丽丝的做法（按根缓存 + 线性子树复用 + 按代失效）。

思路三层：

1. **按根缓存**：每个根物品的「1 单位展开结果」缓存一次，重复下单直接复用
   （和游戏里 RequirementCalculator 的 CachedNeeds 同思路）。
2. **线性子树复用**：一棵子树里所有被选中的样板都是「一次出 1 个」时，展开是线性的，
   即 expand(need=k) == k × expand(need=1)。这种子树可以在别的根的遍历里整块复用，
   不必重走；含环或含多产出样板的子树不满足线性，老实重走。
3. **按配方代失效**：缓存带 recipe_generation，配方一变整批丢弃——
   不做「逐条查询校验」（那会让每次命中都退化成一次全量查询）。

剩余可优化空间（留给后来者）：
- 多产出样板（out>1）子树的跨根复用还没做；
- 相邻根可以用「父计划减去自身」直接推导，现在还是重走一遍。
"""

from __future__ import annotations

import sys

sys.setrecursionlimit(100_000)


def _worst(inputs) -> list[tuple[str, int]]:
    out = []
    for inp in inputs:
        item, amt = max(inp.options, key=lambda o: o[1])
        out.append((item, amt * max(1, inp.multiplier)))
    return out


def _cost(pattern) -> int:
    return sum(amt for _item, amt in _worst(pattern.inputs))


def _ceildiv(a: int, b: int) -> int:
    return -((-a) // b)


class _Solver:
    def __init__(self) -> None:
        self.generation = -1
        self.patterns: dict[str, list] = {}
        self.per_unit_root: dict[str, tuple[dict[str, int], int]] = {}
        # 线性子树：item -> (needs, pattern_times, leaf_needs)，都是「1 单位」口径
        self.linear: dict[str, tuple[dict[str, int], dict[str, int], dict[str, int]]] = {}

    # --- 基础设施 ---------------------------------------------------------
    def _reset_if_needed(self, ctx) -> None:
        generation = ctx.recipe_generation()
        if generation != self.generation:
            self.generation = generation
            self.patterns.clear()
            self.per_unit_root.clear()
            self.linear.clear()

    def _get_patterns(self, ctx, item: str) -> list:
        """同一代里配方表不会变，查一次存起来（游戏里存的是快照引用）。"""
        cached = self.patterns.get(item)
        if cached is None:
            cached = ctx.patterns_for(item)
            self.patterns[item] = cached
        return cached

    def _has_patterns(self, ctx, item: str) -> bool:
        return bool(self._get_patterns(ctx, item))

    def _pick(self, ctx, patterns):
        if not patterns:
            return None
        usable = [p for p in patterns if not p.virtual and self._is_expandable(ctx, p)]
        pool = usable if usable else list(patterns)
        return min(pool, key=_cost)

    def _is_expandable(self, ctx, pattern) -> bool:
        for inp in pattern.inputs:
            for item, _amt in inp.options:
                if self._has_patterns(ctx, item):
                    return True
        return False

    # --- 展开 -------------------------------------------------------------
    def _walk(self, ctx, item, need, path, needs, pt, leaf, state) -> None:
        if item not in path:
            cached = self.linear.get(item)
            if cached is not None:
                for k, v in cached[0].items():
                    needs[k] = needs.get(k, 0) + v * need
                for k, v in cached[1].items():
                    pt[k] = pt.get(k, 0) + v * need
                for k, v in cached[2].items():
                    leaf[k] = leaf.get(k, 0) + v * need
                return

        if item in path:
            state["cycle"] = True
            leaf[item] = leaf.get(item, 0) + need
            return

        needs[item] = needs.get(item, 0) + need
        if ctx.item_kind(item) == "virtual":
            leaf[item] = leaf.get(item, 0) + need
            return
        if not self._has_patterns(ctx, item):
            leaf[item] = leaf.get(item, 0) + need
            return

        chosen = self._pick(ctx, self._get_patterns(ctx, item))
        if chosen is None:
            return
        out_amount = chosen.out_amount if chosen.out_item == item else 0
        if out_amount <= 0:
            return
        if out_amount != 1:
            state["nonlinear"] = True
        times = _ceildiv(need, out_amount)
        key = f"{chosen.out_item}#{id(chosen)}"
        pt[key] = pt.get(key, 0) + times
        path.add(item)
        for child, amt in _worst(chosen.inputs):
            self._walk(ctx, child, times * amt, path, needs, pt, leaf, state)
        path.discard(item)

    def _unit_plan(self, ctx, root: str) -> tuple[dict[str, int], int]:
        patterns = self._get_patterns(ctx, root)
        best = self._pick(ctx, patterns)
        root_out = 1
        if best is not None and best.out_item == root:
            root_out = max(1, best.out_amount)

        needs: dict[str, int] = {}
        pt: dict[str, int] = {}
        leaf: dict[str, int] = {}
        state = {"cycle": False, "nonlinear": False}
        self._walk(ctx, root, 1, set(), needs, pt, leaf, state)

        # 只有「无环且全 1:1」的子树才能按倍数复用
        if not state["cycle"] and not state["nonlinear"]:
            self.linear[root] = (needs, pt, leaf)
        return needs, root_out

    # --- 对外接口 ---------------------------------------------------------
    def estimate(self, ctx, root, amount, safe_limit):
        self._reset_if_needed(ctx)

        cached = self.per_unit_root.get(root)
        if cached is None:
            cached = self._unit_plan(ctx, root)
            self.per_unit_root[root] = cached
        per_unit, root_out = cached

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
