"""基线 1：朴素解（每次下单都把整棵配方树重走一遍，无任何缓存）。

正确性没问题，问题全在耗时：订单重复、根相邻时全部重算。
"""

from __future__ import annotations

import sys

sys.setrecursionlimit(100_000)


def _worst(inputs):
    out = []
    for inp in inputs:
        item, amt = max(inp.options, key=lambda o: o[1])
        out.append((item, amt * max(1, inp.multiplier)))
    return out


def _cost(pattern):
    return sum(amt for _item, amt in _worst(pattern.inputs))


def _is_expandable(ctx, pattern, cache):
    for inp in pattern.inputs:
        for item, _amt in inp.options:
            if _patterns(ctx, item, cache):
                return True
    return False


def _patterns(ctx, item, cache):
    cached = cache.get(item)
    if cached is None:
        cached = ctx.patterns_for(item)
        cache[item] = cached
    return cached


def _pick(ctx, patterns, cache):
    if not patterns:
        return None
    usable = [p for p in patterns if not p.virtual and _is_expandable(ctx, p, cache)]
    pool = usable if usable else list(patterns)
    return min(pool, key=_cost)


def _ceildiv(a, b):
    return -((-a) // b)


def _walk(ctx, item, need, path, needs, pt, leaf, cache):
    if item in path:
        leaf[item] = leaf.get(item, 0) + need
        return
    needs[item] = needs.get(item, 0) + need
    if ctx.item_kind(item) == "virtual":
        leaf[item] = leaf.get(item, 0) + need
        return
    patterns = _patterns(ctx, item, cache)
    if not patterns:
        leaf[item] = leaf.get(item, 0) + need
        return
    chosen = _pick(ctx, patterns, cache)
    if chosen is None:
        return
    out_amount = chosen.out_amount if chosen.out_item == item else 0
    if out_amount <= 0:
        return
    times = _ceildiv(need, out_amount)
    key = f"{chosen.out_item}#{id(chosen)}"
    pt[key] = pt.get(key, 0) + times
    path.add(item)
    for child, amt in _worst(chosen.inputs):
        _walk(ctx, child, times * amt, path, needs, pt, leaf, cache)
    path.discard(item)


def estimate(ctx, root, amount, safe_limit):
    cache: dict[str, list] = {}
    patterns = _patterns(ctx, root, cache)
    best = _pick(ctx, patterns, cache)
    root_out = 1
    if best is not None and best.out_item == root:
        root_out = max(1, best.out_amount)

    needs, pt, leaf = {}, {}, {}
    _walk(ctx, root, 1, set(), needs, pt, leaf, cache)

    limit = safe_limit * max(1, root_out)
    batch = amount
    for need in needs.values():
        if need > 0:
            batch = min(batch, limit // need)
    batch = max(1, min(batch, amount))

    return {
        "per_unit": needs,
        "root_out": root_out,
        "max_safe_batch": batch,
        "truncated": False,
    }
