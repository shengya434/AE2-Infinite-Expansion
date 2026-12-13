package com.ae2addon.crafting;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static java.math.BigInteger.ONE;

/** 每网格一个估算器。配方查询函数只在单次调用期间持有，避免通过缓存反向引用网格。 */
abstract class RequirementEstimator<K, P, I, S> {
    private static final int MAX_EXPANSIONS = 200_000;
    private static final int CACHE_MAX_ENTRIES = 4096;
    private static final int MAX_PARENTS = 8;

    abstract boolean isEmcKey(K key);
    abstract I[] inputs(P pattern);
    abstract S[] candidates(I input);
    abstract long multiplier(I input);
    abstract K key(S stack);
    abstract long amount(S stack);
    abstract long outputAmount(P pattern, K key);

    private record Edge<K>(K key, BigInteger qty) {}

    static final class Plan<K, P> {
        final Map<K, BigInteger> perUnit = new HashMap<>();
        final Map<K, BigInteger> perUnitLeafNeeds = new HashMap<>();
        final Map<P, BigInteger> perUnitPatternTimes = new HashMap<>();
        final Map<K, List<P>> snapshots;
        final long rootOutAmount;
        final P rootPattern;
        final Edge<K> onlyChild;
        boolean truncated;
        boolean acyclic = true;

        Plan(Map<K, List<P>> snapshots, long out, P pattern, List<Edge<K>> edges) {
            this.snapshots = snapshots;
            rootOutAmount = Math.max(1, out);
            rootPattern = pattern;
            onlyChild = edges.size() == 1 ? edges.get(0) : null;
        }

        BigInteger scaleToAmount(BigInteger value, BigInteger amount) {
            BigInteger total = ONE.equals(value) ? amount : value.multiply(amount);
            if (rootOutAmount == 1) return total;
            BigInteger div = BigInteger.valueOf(rootOutAmount);
            return total.add(div).subtract(ONE).divide(div);
        }

        Result<K> analyze(long amount, long safeLimit) {
            BigInteger limit = BigInteger.valueOf(safeLimit);
            BigInteger amountBI = BigInteger.valueOf(amount);
            Map<K, BigInteger> needs = new HashMap<>(perUnit.size() * 4 / 3 + 1);
            boolean oversized = truncated;
            for (var e : perUnit.entrySet()) {
                BigInteger scaled = scaleToAmount(e.getValue(), amountBI);
                needs.put(e.getKey(), scaled);
                if (!oversized && scaled.compareTo(limit) > 0) oversized = true;
            }
            long batch = amount;
            if (truncated) batch = 1;
            else if (oversized) batch = maxSafeBatchOf(amount, limit);
            return new Result<>(oversized, batch, needs);
        }

        // 每单位按根样板完整执行一次展开，反推批量时必须乘回单次产出。
        private long maxSafeBatchOf(long amount, BigInteger limit) {
            BigInteger batch = BigInteger.valueOf(amount);
            limit = limit.multiply(BigInteger.valueOf(rootOutAmount));
            for (var need : perUnit.values()) {
                if (need.signum() > 0) batch = batch.min(limit.divide(need));
            }
            return batch.max(ONE).longValueExact();
        }
    }

    record Result<K>(boolean oversized, long maxSafeBatch, Map<K, BigInteger> needs) {}

    final LinkedHashMap<K, Plan<K, P>> entries = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<K, Plan<K, P>> eldest) {
            return size() > CACHE_MAX_ENTRIES;
        }
    };

    // 额外索引只存键，避免被逐出的计划仍持有整棵树。
    private final LinkedHashMap<K, K> parents = new LinkedHashMap<>(8, 0.75f, true);

    Plan<K, P> unit(K root, Function<K, Collection<P>> lookup) {
        var cached = entries.get(root);
        K parent = cached == null ? parents.get(root) : null;
        if (parent != null) {
            var source = entries.get(parent);
            if (source != null && source.acyclic && !source.truncated
                    && source.onlyChild != null && root.equals(source.onlyChild.key)) {
                cached = source;
            }
        }

        // 命中时不创建遍历状态。校验全部通过时返回原快照，否则返回已校验前缀。
        Map<K, List<P>> checked = cached == null ? Map.of() : validate(cached, lookup);
        boolean valid = cached != null && checked == cached.snapshots;
        if (valid && parent == null) return cached;

        var pass = new Pass(lookup, checked);
        var plan = valid ? pass.derive(root, parent, cached) : null;
        if (plan == null) plan = pass.expand(root);
        entries.put(root, plan);
        if (plan.onlyChild != null && plan.acyclic && !plan.truncated) {
            parents.put(plan.onlyChild.key, root);
            if (parents.size() > MAX_PARENTS) parents.remove(parents.keySet().iterator().next());
        }
        onComputed(root, plan);
        return plan;
    }

    void onComputed(K root, Plan<K, P> plan) {}

    // 无可靠版本号。校验按顺序比较，等价配方的胜负取决于顺序；快照不能引用可变列表。
    private Map<K, List<P>> validate(Plan<K, P> plan, Function<K, Collection<P>> lookup) {
        for (var e : plan.snapshots.entrySet()) {
            var current = lookup.apply(e.getKey());
            var old = e.getValue();
            if (samePatterns(old, current)) continue;
            // 失效重算时只复用已查前缀。新计划只保留实际访问过的依赖。
            Map<K, List<P>> checked = new HashMap<>();
            for (var prefix : plan.snapshots.entrySet()) {
                if (prefix.getKey().equals(e.getKey())) break;
                checked.put(prefix.getKey(), prefix.getValue());
            }
            checked.put(e.getKey(), List.copyOf(current));
            return checked;
        }
        return plan.snapshots;
    }

    private boolean samePatterns(List<P> old, Collection<P> current) {
        if (current == old) return true;
        if (current.size() != old.size()) return false;
        int i = 0;
        for (P pattern : current) {
            if (!old.get(i++).equals(pattern)) return false;
        }
        return true;
    }

    private final class Pass {
        final Function<K, Collection<P>> lookup;
        final Map<K, List<P>> snapshots = new LinkedHashMap<>();
        final Map<K, Node> nodes = new HashMap<>();
        final Map<K, List<P>> checked;

        Pass(Function<K, Collection<P>> lookup, Map<K, List<P>> checked) {
            this.checked = checked;
            this.lookup = lookup;
        }

        List<P> patterns(K key) {
            return snapshots.computeIfAbsent(key, k -> {
                var prior = checked.get(k);
                return prior != null ? prior : List.copyOf(lookup.apply(k));
            });
        }

        // 只有一个根输入、子样板仍只执行一次时，删掉父根及其执行次数即可。
        Plan<K, P> derive(K root, K parent, Plan<K, P> source) {
            var child = node(root);
            var qty = source.onlyChild.qty;
            if (qty.signum() <= 0 || qty.compareTo(BigInteger.valueOf(child.out)) > 0) {
                return null;
            }
            var plan = new Plan<>(source.snapshots, child.out, child.pattern, child.edges);
            plan.perUnit.putAll(source.perUnit);
            plan.perUnit.remove(parent);
            plan.perUnit.put(root, ONE);
            plan.perUnitLeafNeeds.putAll(source.perUnitLeafNeeds);
            plan.perUnitLeafNeeds.replace(root, ONE);
            plan.perUnitPatternTimes.putAll(source.perUnitPatternTimes);
            plan.perUnitPatternTimes.compute(source.rootPattern, (p, n) -> n.equals(ONE) ? null : n.subtract(ONE));
            return plan;
        }

        Node node(K key) {
            return nodes.computeIfAbsent(key, k -> {
                if (isEmcKey(k)) return new Node(k, null);
                var recipes = patterns(k);
                return new Node(k, recipes.isEmpty() ? null : pickBestPattern(recipes));
            });
        }

        P pickBestPattern(List<P> recipes) {
            // 单样板即使不可继续展开也必然被兜底选中。
            if (recipes.size() == 1) return recipes.get(0);
            P best = null;
            BigInteger bestCost = null;
            boolean preferred = false;
            for (P pattern : recipes) {
                boolean usable = expandable(pattern);
                if (preferred && !usable) continue;
                BigInteger cost = BigInteger.ZERO;
                for (I input : inputs(pattern)) {
                    S chosen = largest(input);
                    if (chosen != null && amount(chosen) > 0) cost = cost.add(quantity(input, chosen));
                }
                if (best == null || usable != preferred || cost.compareTo(bestCost) < 0) {
                    best = pattern;
                    bestCost = cost;
                    preferred = usable;
                }
            }
            return best;
        }

        boolean expandable(P pattern) {
            boolean found = false;
            for (I input : inputs(pattern)) {
                for (S option : candidates(input)) {
                    if (option == null || key(option) == null) continue;
                    K k = key(option);
                    if (isEmcKey(k)) return false;
                    if (!found && !patterns(k).isEmpty()) found = true;
                }
            }
            return found;
        }

        S largest(I input) {
            S chosen = null;
            for (S option : candidates(input)) {
                if (option != null && key(option) != null
                        && (chosen == null || amount(option) > amount(chosen))) chosen = option;
            }
            return chosen;
        }

        BigInteger quantity(I input, S chosen) {
            return BigInteger.valueOf(amount(chosen)).multiply(BigInteger.valueOf(Math.max(1, multiplier(input))));
        }

        private final class Node {
            final K key;
            final P pattern;
            final long out;
            final List<Edge<K>> edges;

            boolean onPath;
            // 首次 DFS 退出时记下子树的逻辑调用数；逆退出顺序即无环子图的拓扑序。
            int subtreeSize;
            Node next;
            Map<BigInteger, BigInteger> pending;

            Node(K key, P pattern) {
                this.key = key;
                this.pattern = pattern;
                out = pattern == null ? 0 : outputAmount(pattern, key);
                if (out <= 0) {
                    edges = List.of();
                    return;
                }
                I[] slots = inputs(pattern);
                edges = new ArrayList<>(slots.length);
                for (I input : slots) {
                    S chosen = largest(input);
                    if (chosen != null) edges.add(new Edge<>(key(chosen), quantity(input, chosen)));
                }
            }

            BigInteger account(Plan<K, P> plan, BigInteger need, BigInteger count) {
                BigInteger total = count == ONE ? need : need.multiply(count);
                plan.perUnit.merge(key, total, BigInteger::add);
                if (pattern == null) plan.perUnitLeafNeeds.merge(key, total, BigInteger::add);
                if (out <= 0) return BigInteger.ZERO;

                // 每次出现单独取整。两次各要 1 个、每次出 64 个，必须执行两次。
                BigInteger times = out == 1 ? need
                        : need.add(BigInteger.valueOf(out - 1)).divide(BigInteger.valueOf(out));
                plan.perUnitPatternTimes.merge(pattern, count == ONE ? times : times.multiply(count), BigInteger::add);
                return times;
            }

            void defer(BigInteger need, BigInteger count) {
                if (pending == null) pending = new HashMap<>();
                pending.merge(need, count, BigInteger::add);
            }
        }

        private final class Frame {
            final Node node;
            final BigInteger times;
            final int start;
            int index;

            Frame(Node node, BigInteger times, int start) {
                this.node = node;
                this.times = times;
                this.start = start;
            }
        }

        Plan<K, P> expand(K root) {
            Node current = node(root);
            var plan = new Plan<>(snapshots, current.out, current.pattern, current.edges);
            var stack = new ArrayDeque<Frame>();
            BigInteger need = ONE;
            Node finished = null;
            boolean shared = false;
            int visits = 0;
            while (true) {
                if (current.onPath) {
                    plan.acyclic = false;
                    plan.perUnitLeafNeeds.merge(current.key, need, BigInteger::add);
                    visits++;
                } else if (plan.acyclic && current.subtreeSize > 0 && current.subtreeSize <= MAX_EXPANSIONS - visits) {
                    // 只跳过能完整落入预算的非叶子。跨截断点的子树仍按 DFS 顺序取前缀。
                    current.defer(need, ONE);
                    shared = true;
                    visits += current.subtreeSize;
                } else {
                    BigInteger times = current.account(plan, need, ONE);
                    if (!current.edges.isEmpty()) {
                        current.onPath = true;
                        stack.push(new Frame(current, times, visits));
                    }
                    visits++;
                }
                while (!stack.isEmpty() && stack.peek().index == stack.peek().node.edges.size()) {
                    Frame frame = stack.pop();
                    Node done = frame.node;
                    done.onPath = false;
                    if (plan.acyclic) {
                        done.subtreeSize = visits - frame.start;
                        done.next = finished;
                        finished = done;
                    }
                }
                if (stack.isEmpty()) break;
                if (visits == MAX_EXPANSIONS) {
                    plan.truncated = true;
                    break;
                }
                Frame parent = stack.peek();
                Edge<K> edge = parent.node.edges.get(parent.index++);
                current = node(edge.key);
                need = ONE.equals(edge.qty) ? parent.times : parent.times.multiply(edge.qty);
            }
            // 若后续遇环，之前已推迟的完整无环子树仍需结账，环上节点始终逐路径展开。
            if (shared) drain(plan, finished);
            return plan;
        }

        private void drain(Plan<K, P> plan, Node finished) {
            for (Node n = finished; n != null; n = n.next) {
                if (n.pending == null) continue;
                for (var call : n.pending.entrySet()) {
                    BigInteger count = call.getValue();
                    BigInteger times = n.account(plan, call.getKey(), count);
                    for (var edge : n.edges) {
                        Node child = nodes.get(edge.key);
                        BigInteger need = times.multiply(edge.qty);
                        if (child.edges.isEmpty()) child.account(plan, need, count);
                        else child.defer(need, count);
                    }
                }
                n.pending = null;
            }
        }
    }
}
