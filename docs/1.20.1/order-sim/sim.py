"""下单估算评测器（order-sim）。

把 AE2 Addon 的「每次下单前估算最坏材料需求 + 拆批」抽象成一个可运行、可打分的题：

    python sim.py                      # 跑全部内置解 + 内置用例，打印分数线
    python sim.py --solutions a.py     # 只跑指定解（可多个）
    python sim.py --case deep_chain    # 只跑指定用例
    python sim.py --json out.json      # 另存机器可读结果

题目规则见 problem.md。这个文件只包含：世界模型、参考真值、预算计量、评分。
候选解放在 solutions/ 下，接口是 estimate(ctx, root, amount, safe_limit)。

真值（ground truth）与游戏内 RequirementCalculator.expand 同语义：
- 按 1 个产物展开整棵配方树，need 沿链乘上去，times = ceil(need / 单次产出)；
- 同一路径上重复出现的物品按「环」处理，不再展开，记入叶子需求；
- 虚拟货币键（EMC 类）只记账不展开；
- 多候选输入的样板取「数量最大」的候选；可选配方取「单次材料总消耗最小、且可继续展开、且非虚拟」的那个；
- 最终材料需求 = ceil(每单位需求 × 订单量 / 根样板单次产出)。
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import math
import os
import random
import statistics
import sys
import time
from dataclasses import dataclass, field

sys.setrecursionlimit(100_000)

# ---------------------------------------------------------------- 世界模型


@dataclass(frozen=True)
class Input:
    """样板的一格输入；options 是「可选材料」，展开时取数量最大者（保守上界）。"""

    options: tuple[tuple[str, int], ...]
    multiplier: int = 1

    def worst(self) -> tuple[str, int]:
        item, amt = max(self.options, key=lambda o: o[1])
        return item, amt * max(1, self.multiplier)


@dataclass(frozen=True)
class Pattern:
    out_item: str
    out_amount: int
    inputs: tuple[Input, ...]
    virtual: bool = False  # True = 虚拟货币转换样板（EMC 类），永不被选中展开


@dataclass
class Graph:
    patterns: dict[str, list[Pattern]] = field(default_factory=dict)
    virtual: set[str] = field(default_factory=set)

    def patterns_for(self, item: str) -> list[Pattern]:
        return self.patterns.get(item, [])

    def add(self, pattern: Pattern) -> None:
        self.patterns.setdefault(pattern.out_item, []).append(pattern)

    def drop(self, out_item: str, index: int = 0) -> None:
        self.patterns[out_item].pop(index)


def pattern_cost(pattern: Pattern) -> int:
    total = 0
    for inp in pattern.inputs:
        item, amt = inp.worst()
        total += amt
    return total


def is_expandable(graph: Graph, pattern: Pattern) -> bool:
    """至少一个输入候选本身有配方可继续展开（镜像 Java 的 isExpandable）。"""
    for inp in pattern.inputs:
        for item, _amt in inp.options:
            if graph.patterns_for(item):
                return True
    return False


def pick_best_pattern(graph: Graph, patterns: list[Pattern]) -> Pattern | None:
    """选「可展开、非虚拟」里单次消耗最小的；全被排除则退回全量里最小的。"""
    if not patterns:
        return None
    usable = [p for p in patterns if not p.virtual and is_expandable(graph, p)]
    pool = usable if usable else list(patterns)
    return min(pool, key=pattern_cost)


def output_amount(pattern: Pattern, item: str) -> int:
    return pattern.out_amount if pattern.out_item == item else 0


# ---------------------------------------------------------------- 参考真值


@dataclass
class Expansion:
    needs: dict[str, int] = field(default_factory=dict)  # 含中间产物与根
    pattern_times: dict[str, int] = field(default_factory=dict)
    leaf_needs: dict[str, int] = field(default_factory=dict)
    root_out: int = 1


def _ceildiv(a: int, b: int) -> int:
    return -((-a) // b)


def expand_ref(graph: Graph, root: str) -> Expansion:
    """精确展开 1 个单位 root 的整棵配方树（无预算、无缓存）。"""
    out = Expansion()
    best = pick_best_pattern(graph, graph.patterns_for(root))
    if best is not None:
        out.root_out = max(1, output_amount(best, root))

    def walk(item: str, need: int, path: set[str]) -> None:
        if item in path:
            out.leaf_needs[item] = out.leaf_needs.get(item, 0) + need
            return
        out.needs[item] = out.needs.get(item, 0) + need
        if item in graph.virtual:
            out.leaf_needs[item] = out.leaf_needs.get(item, 0) + need
            return
        pats = graph.patterns_for(item)
        if not pats:
            out.leaf_needs[item] = out.leaf_needs.get(item, 0) + need
            return
        chosen = pick_best_pattern(graph, pats)
        if chosen is None:
            return
        amount_out = output_amount(chosen, item)
        if amount_out <= 0:
            return
        times = _ceildiv(need, amount_out)
        key = f"{chosen.out_item}#{id(chosen)}"
        out.pattern_times[key] = out.pattern_times.get(key, 0) + times
        path.add(item)
        for inp in chosen.inputs:
            child, amt = inp.worst()
            walk(child, times * amt, path)
        path.discard(item)

    walk(root, 1, set())
    return out


def max_safe_batch(per_unit: dict[str, int], root_out: int, amount: int, safe_limit: int) -> int:
    """瓶颈材料决定单批产物上限（镜像 Java 的 maxSafeBatchOf）。"""
    batch = amount
    limit = safe_limit * max(1, root_out)
    for need in per_unit.values():
        if need <= 0:
            continue
        batch = min(batch, limit // need)
    if batch <= 0:
        return 1
    return max(1, min(batch, amount))


def truth(graph: Graph, root: str, amount: int, safe_limit: int) -> dict:
    expansion = expand_ref(graph, root)
    return {
        "per_unit": expansion.needs,
        "root_out": max(1, expansion.root_out),
        "max_safe_batch": max_safe_batch(expansion.needs, expansion.root_out, amount, safe_limit),
        "leaf_needs": expansion.leaf_needs,
    }


# ---------------------------------------------------------------- 预算上下文

QUERY_COST_MS = 0.001  # 查一次「某物品有哪些样板」的虚拟耗时（约等于一次 AE2 服务查询）
PER_ORDER_BUDGET_MS = 8.0
TOTAL_BUDGET_MS = 40.0
NODE_CAP = 2_000_000  # 真值展开节点上限，超过该值的用例不生成


class BudgetExceeded(Exception):
    pass


class Context:
    """交给候选解的唯一入口。所有配方查询都要经过它，否则算作弊（评测器数不到）。"""

    def __init__(self, graph: Graph, generation: int = 1) -> None:
        self._graph = graph
        self._generation = generation
        self.queries = 0
        self.clock_ms = 0.0

    def patterns_for(self, item: str) -> list[Pattern]:
        self.queries += 1
        self.clock_ms += QUERY_COST_MS
        if self.clock_ms > PER_ORDER_BUDGET_MS:
            raise BudgetExceeded(f"单次下单估算超过 {PER_ORDER_BUDGET_MS}ms 预算")
        return self._graph.patterns_for(item)

    def item_kind(self, item: str) -> str:
        """物品种类：'virtual'（虚拟货币）或 'normal'。免费——AEKey 类型本来就不用查表。"""
        return "virtual" if item in self._graph.virtual else "normal"

    def recipe_generation(self) -> int:
        """配方表版本号：每当配方增删，评测器 +1。缓存必须按它失效。"""
        return self._generation


# ---------------------------------------------------------------- 用例


@dataclass
class Action:
    kind: str  # "order" | "mutate"
    root: str = ""
    amount: int = 0
    safe_limit: int = 0
    note: str = ""
    apply: object = None


@dataclass
class Case:
    name: str
    graph: Graph
    actions: list[Action]
    note: str = ""


def _chain(length: int, prefix: str = "c") -> tuple[Graph, str, str]:
    graph = Graph()
    for i in range(length - 1):
        graph.add(Pattern(f"{prefix}{i}", 1, (Input(((f"{prefix}{i + 1}", 1),)),)))
    return graph, f"{prefix}0", f"{prefix}{length - 1}"


def case_small_chain() -> Case:
    graph, root, _leaf = _chain(8, prefix="small_chain")
    return Case(
        "small_chain",
        graph,
        [
            Action("order", root, 64, 10_000),
            Action("order", root, 1_000_000, 10_000),
        ],
        "8 层 1:1 链，常规订单",
    )


def case_wide_tree() -> Case:
    graph = Graph()
    mids = [f"w_mid{i}" for i in range(6)]
    leaves = [f"w_leaf{i}" for i in range(24)]
    graph.add(Pattern("w_root", 1, tuple(Input(((m, 2),)) for m in mids)))
    for i, mid in enumerate(mids):
        kids = leaves[i * 4 : i * 4 + 4]
        graph.add(Pattern(mid, 1, tuple(Input(((k, 3),)) for k in kids)))
    return Case(
        "wide_tree",
        graph,
        [
            Action("order", "w_root", 5_000, 100_000),
            Action("order", "w_mid0", 5_000, 100_000),
            Action("order", "w_root", 10**18, 100_000, "1e18 订单"),
        ],
        "宽树 + 1e18 订单（BigInteger 缩放）",
    )


def case_multi_out() -> Case:
    graph = Graph()
    graph.add(Pattern("m_bulk", 64, (Input((("m_dust", 8),)),)))
    graph.add(Pattern("m_mid", 8, (Input((("m_bulk", 1),)), Input((("m_binder", 2),)))))
    graph.add(Pattern("m_top", 1, (Input((("m_mid", 1),)),)))
    return Case(
        "multi_out",
        graph,
        [
            Action("order", "m_top", 1, 1_000),
            Action("order", "m_top", 999, 1_000, "根样板 1:1、子样板 8/64 产出"),
            Action("order", "m_mid", 77, 1_000),
        ],
        "多产出样板：root_out 与 ceil 缩放的陷阱",
    )


def case_cycle_pair() -> Case:
    graph = Graph()
    graph.add(Pattern("cyc_a", 1, (Input((("cyc_b", 1),)),)))
    graph.add(Pattern("cyc_b", 1, (Input((("cyc_a", 1),)), Input((("cyc_leaf", 4),)))))
    return Case(
        "cycle_pair",
        graph,
        [Action("order", "cyc_a", 10, 1_000), Action("order", "cyc_b", 10, 1_000)],
        "A↔B 互转环：命中路径即记叶子，不再展开",
    )


def case_virtual() -> Case:
    graph = Graph()
    graph.virtual.add("emc")
    graph.add(Pattern("v_item", 1, (Input((("emc", 1000),)), Input((("v_base", 2),)))))
    graph.add(Pattern("v_alt", 1, (Input((("v_base", 40),)),), virtual=True))
    return Case(
        "virtual",
        graph,
        [
            Action("order", "v_item", 3, 10_000),
            Action("order", "v_item", 4, 10_000, "虚拟货币键只记账"),
        ],
        "虚拟货币：只记账不展开，虚拟样板永不被选中",
    )


def case_deep_chain() -> Case:
    graph, root, _leaf = _chain(6_000, prefix="d")
    actions = [Action("order", root, 10, 10**12)]
    actions += [Action("order", root, 10, 10**12, "重复订单：缓存应命中") for _ in range(9)]
    actions.append(Action("order", "d1", 10, 10**12, "相邻根：应复用子结果"))
    return Case("deep_chain", graph, actions, "6000 层链 + 重复订单：不缓存必超预算")


def case_mutation() -> Case:
    graph = Graph()
    graph.add(Pattern("mu_root", 1, (Input((("mu_mid", 1),)),)))
    graph.add(Pattern("mu_mid", 1, (Input((("mu_old", 9),)),)))

    def add_new_pattern(g: Graph) -> None:
        g.add(Pattern("mu_mid", 1, (Input((("mu_new", 2),)),)))

    return Case(
        "mutation",
        graph,
        [
            Action("order", "mu_root", 1, 1_000),
            Action("mutate", note="mu_mid 新增更省的样板", apply=add_new_pattern),
            Action("order", "mu_root", 1, 1_000, "配方变了：缓存必须失效"),
        ],
        "配方热更新：按 recipe_generation 失效缓存",
    )


CASES = {
    "small_chain": case_small_chain,
    "wide_tree": case_wide_tree,
    "multi_out": case_multi_out,
    "cycle_pair": case_cycle_pair,
    "virtual": case_virtual,
    "deep_chain": case_deep_chain,
    "mutation": case_mutation,
}


# ---------------------------------------------------------------- 评测


@dataclass
class CaseResult:
    case: str
    passed: bool
    queries: int
    ms: float
    problems: list[str] = field(default_factory=list)


def _diff_note(expected: dict[str, int], actual: dict[str, int]) -> str:
    keys = set(expected) | set(actual)
    bad = [k for k in keys if expected.get(k, 0) != actual.get(k, 0)]
    if not bad:
        return ""
    bad.sort()
    head = ", ".join(f"{k}: 期望 {expected.get(k, 0)} 实得 {actual.get(k, 0)}" for k in bad[:4])
    return f"{len(bad)} 个物品需求不符（{head}{' …' if len(bad) > 4 else ''}）"


def run_case(case: Case, solver, verbose: bool = False) -> CaseResult:
    graph = case.graph
    generation = 1
    ctx = Context(graph, generation)
    total_queries = 0
    total_ms = 0.0
    problems: list[str] = []

    for idx, action in enumerate(case.actions):
        if action.kind == "mutate":
            action.apply(graph)
            generation += 1
            ctx = Context(graph, generation)
            if verbose:
                print(f"  [{case.name}] mutate → generation={generation}")
            continue

        expect = truth(graph, action.root, action.amount, action.safe_limit)
        ctx.queries = 0
        ctx.clock_ms = 0.0
        try:
            answer = solver.estimate(ctx, action.root, action.amount, action.safe_limit)
        except BudgetExceeded as exc:
            problems.append(f"#{idx} {action.root}: 预算超限（{exc}）")
            total_queries += ctx.queries
            total_ms += ctx.clock_ms
            continue
        except Exception as exc:  # 候选解的 bug 不能炸掉整个评测
            problems.append(f"#{idx} {action.root}: 抛异常 {type(exc).__name__}: {exc}")
            total_queries += ctx.queries
            total_ms += ctx.clock_ms
            continue
        total_queries += ctx.queries
        total_ms += ctx.clock_ms

        if not isinstance(answer, dict):
            problems.append(f"#{idx} {action.root}: 返回值不是 dict")
            continue
        if answer.get("truncated"):
            problems.append(f"#{idx} {action.root}: 声明 truncated（真值可完整算出，不允许放弃）")
            continue
        got_per_unit = {k: int(v) for k, v in (answer.get("per_unit") or {}).items() if int(v)}
        note = _diff_note(expect["per_unit"], got_per_unit)
        if note:
            problems.append(f"#{idx} {action.root}: {note}")
        if int(answer.get("root_out", -1)) != expect["root_out"]:
            problems.append(
                f"#{idx} {action.root}: root_out 期望 {expect['root_out']} 实得 {answer.get('root_out')}"
            )
        if int(answer.get("max_safe_batch", -1)) != expect["max_safe_batch"]:
            problems.append(
                f"#{idx} {action.root}: max_safe_batch 期望 {expect['max_safe_batch']} "
                f"实得 {answer.get('max_safe_batch')}"
            )
        if verbose:
            print(
                f"  [{case.name}] #{idx} {action.root}×{action.amount} "
                f"queries={ctx.queries} ms={ctx.clock_ms:.3f} "
                f"{'OK' if not problems else 'FAIL'}"
            )

    if total_ms > TOTAL_BUDGET_MS:
        problems.append(f"整例累计 {total_ms:.1f}ms 超过总预算 {TOTAL_BUDGET_MS}ms")
    return CaseResult(case.name, not problems, total_queries, total_ms, problems)


def load_solver(path: str):
    name = os.path.splitext(os.path.basename(path))[0]
    spec = importlib.util.spec_from_file_location(f"solver_{name}", path)
    if spec is None or spec.loader is None:
        raise SystemExit(f"无法加载 {path}")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    if not hasattr(module, "estimate"):
        raise SystemExit(f"{path} 没有 estimate(ctx, root, amount, safe_limit)")
    return module


def main(argv: list[str]) -> int:
    here = os.path.dirname(os.path.abspath(__file__))
    parser = argparse.ArgumentParser(description="下单估算评测器")
    parser.add_argument("--solutions", nargs="*", default=None, help="候选解文件（默认 solutions/*.py）")
    parser.add_argument("--case", nargs="*", default=None, help="只跑这些用例")
    parser.add_argument("--json", default=None, help="结果另存 JSON")
    parser.add_argument("--verbose", action="store_true")
    parser.add_argument("--repeat", type=int, default=1, help="重复评测取中位数（默认 1）")
    args = parser.parse_args(argv)

    if args.solutions:
        solver_paths = args.solutions
    else:
        sol_dir = os.path.join(here, "solutions")
        solver_paths = sorted(
            os.path.join(sol_dir, f) for f in os.listdir(sol_dir) if f.endswith(".py")
        )
    if not solver_paths:
        print("没有候选解：把实现放进 solutions/ 或传 --solutions", file=sys.stderr)
        return 2

    case_names = args.case or list(CASES)
    unknown = [c for c in case_names if c not in CASES]
    if unknown:
        print(f"未知用例：{unknown}，可选 {list(CASES)}", file=sys.stderr)
        return 2

    report: dict[str, dict] = {}
    for path in solver_paths:
        solver = load_solver(path)
        label = os.path.splitext(os.path.basename(path))[0]
        if hasattr(solver, "reset"):
            solver.reset()
        rows: dict[str, CaseResult] = {}
        for case_name in case_names:
            best: CaseResult | None = None
            for _ in range(max(1, args.repeat)):
                case = CASES[case_name]()
                if hasattr(solver, "reset"):
                    solver.reset()
                result = run_case(case, solver, verbose=args.verbose)
                if best is None or (result.passed and not best.passed):
                    best = result
            rows[case_name] = best
        report[label] = {
            "cases": {
                name: {
                    "passed": r.passed,
                    "queries": r.queries,
                    "ms": round(r.ms, 3),
                    "problems": r.problems,
                }
                for name, r in rows.items()
            },
            "passed": sum(1 for r in rows.values() if r.passed),
            "queries": sum(r.queries for r in rows.values()),
            "ms": round(sum(r.ms for r in rows.values()), 3),
        }

    headers = ["解"] + case_names + ["通过", "查询", "虚拟毫秒"]
    widths = [max(14, len(h) + 2) for h in headers]
    print(" ".join(h.ljust(w) for h, w in zip(headers, widths)))
    print("-" * (sum(widths) + len(widths)))
    for label, data in report.items():
        cells = [label] + [
            ("PASS" if data["cases"][c]["passed"] else "FAIL") for c in case_names
        ] + [f"{data['passed']}/{len(case_names)}", str(data["queries"]), f"{data['ms']:.2f}"]
        print(" ".join(str(c).ljust(w) for c, w in zip(cells, widths)))

    failures = [
        (label, cname, problem)
        for label, data in report.items()
        for cname, cdata in data["cases"].items()
        for problem in cdata["problems"]
    ]
    if failures:
        print("\n失败细节：")
        for label, cname, problem in failures[:40]:
            print(f"  {label} / {cname}: {problem}")
        if len(failures) > 40:
            print(f"  …共 {len(failures)} 条")

    if args.json:
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump(report, f, ensure_ascii=False, indent=2)
        print(f"\n结果已写入 {args.json}")

    best = max(report.values(), key=lambda d: (d["passed"], -d["queries"], -d["ms"]))
    print(f"\n当前最优：{best['passed']}/{len(case_names)} 通过，查询 {best['queries']} 次，"
          f"虚拟耗时 {best['ms']:.2f}ms")
    return 0 if all(d["passed"] == len(case_names) for d in report.values()) else 1


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
