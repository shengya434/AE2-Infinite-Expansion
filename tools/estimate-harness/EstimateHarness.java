package com.ae2addon.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.IPatternDetails.IInput;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import java.math.BigInteger;
import java.util.*;

public final class EstimateHarness {
    private static final int RUNS = 21;

    record Pattern(GenericStack[] getOutputs, IInput[] getInputs, boolean virtual) implements IPatternDetails {}
    record Order(AEKey root, long amount, long limit, Runnable before) {}
    record Case(String name, Grid graph, List<Order> orders) {}
    record Sample(long nanos, List<Integer> queries) {}

    static final class Grid implements IGrid, IGrid.Service {
        final Map<AEKey, List<IPatternDetails>> table = new HashMap<>();
        int queries;
        Set<AEKey> seen;

        public Service getCraftingService() { return this; }

        public Collection<IPatternDetails> getCraftingFor(AEKey key) {
            queries++;
            if (seen != null && (key.name().equals("emc") || !seen.add(key))) {
                throw new AssertionError("unexpected query " + key);
            }
            return table.getOrDefault(key, List.of());
        }

        void add(String root, long out, IInput... inputs) {
            var key = new AEKey(root);
            var recipes = new ArrayList<>(table.getOrDefault(key, List.of()));
            recipes.add(new Pattern(new GenericStack[]{new GenericStack(key, out)}, inputs, root.equals("v_alt")));
            // Publish a new list so the unmodified legacy snapshot can observe mutations.
            table.put(key, List.copyOf(recipes));
        }
    }

    static IInput slot(String key, long amount) {
        return new IInput(1, new GenericStack(new AEKey(key), amount));
    }

    static Grid chain(String prefix, int size) {
        var g = new Grid();
        for (int i = 0; i < size - 1; i++) g.add(prefix + i, 1, slot(prefix + (i + 1), 1));
        return g;
    }

    static Order order(String root, long amount, long limit) {
        return new Order(new AEKey(root), amount, limit, () -> {});
    }

    static Case diamond(int parents, long out) {
        var g = new Grid();
        for (int i = 0; i < 9; i++) {
            var slots = new IInput[4];
            for (int j = 0; j < 4; j++) slots[j] = slot("L" + (i + 1) + "-" + j, 1);
            for (int j = 0; j < parents; j++) g.add("L" + i + "-" + j, out, slots);
        }
        return new Case(parents == 3 ? "shared_dag" : "dag_cap", g, List.of(order("L0-0", 1000, 1_000_000)));
    }

    static List<Case> cases() {
        var cases = new ArrayList<Case>();
        cases.add(new Case("small_chain", chain("small_chain", 8), List.of(
                order("small_chain0", 64, 10_000), order("small_chain0", 1_000_000, 10_000))));
        var wide = new Grid();
        var mids = new IInput[6];
        for (int i = 0; i < 6; i++) {
            mids[i] = slot("w_mid" + i, 2);
            var kids = new IInput[4];
            for (int j = 0; j < 4; j++) kids[j] = slot("w_leaf" + (i * 4 + j), 3);
            wide.add("w_mid" + i, 1, kids);
        }
        wide.add("w_root", 1, mids);
        cases.add(new Case("wide_tree", wide, List.of(order("w_root", 5000, 100_000),
                order("w_mid0", 5000, 100_000), order("w_root", 1_000_000_000_000_000_000L, 100_000))));
        var multi = new Grid();
        multi.add("m_bulk", 64, slot("m_dust", 8));
        multi.add("m_mid", 8, slot("m_bulk", 1), slot("m_binder", 2));
        multi.add("m_top", 1, slot("m_mid", 1));
        cases.add(new Case("multi_out", multi, List.of(order("m_top", 1, 1000),
                order("m_top", 999, 1000), order("m_mid", 77, 1000))));
        var cycle = new Grid();
        cycle.add("cyc_a", 1, slot("cyc_b", 1));
        cycle.add("cyc_b", 1, slot("cyc_a", 1), slot("cyc_leaf", 4));
        cases.add(new Case("cycle_pair", cycle, List.of(order("cyc_a", 10, 1000), order("cyc_b", 10, 1000))));
        var virtual = new Grid();
        virtual.add("v_item", 1, slot("emc", 1000), slot("v_base", 2));
        virtual.add("v_alt", 1, slot("v_base", 40));
        cases.add(new Case("virtual", virtual, List.of(order("v_item", 3, 10_000), order("v_item", 4, 10_000))));
        var orders = new ArrayList<Order>();
        for (int i = 0; i < 10; i++) orders.add(order("d0", 10, 1_000_000_000_000L));
        orders.add(order("d1", 10, 1_000_000_000_000L));
        cases.add(new Case("deep_chain", chain("d", 6000), orders));
        var mutation = new Grid();
        mutation.add("mu_root", 1, slot("mu_mid", 1));
        mutation.add("mu_mid", 1, slot("mu_old", 9));
        var mid = new AEKey("mu_mid");
        var original = mutation.table.get(mid);
        cases.add(new Case("mutation", mutation, List.of(
                new Order(new AEKey("mu_root"), 1, 1000, () -> mutation.table.put(mid, original)),
                new Order(new AEKey("mu_root"), 1, 1000, () -> mutation.add("mu_mid", 1, slot("mu_new", 2))))));
        // Three parents share the next four keys. The fourth key at each level is a leaf.
        cases.add(diamond(3, 1));
        return cases;
    }

    static void equal(String field, Object before, Object after) {
        if (!Objects.equals(before, after)) throw new AssertionError(field + ": " + before + " != " + after);
    }

    static void verify(Case c) {
        var g = c.graph;
        for (var o : c.orders) {
            o.before.run();
            var a = LegacyEstimator.analyze(g, o.root, o.amount, o.limit);
            g.seen = new HashSet<>();
            var b = RequirementCalculator.analyze(g, o.root, o.amount, o.limit);
            g.seen = null;
            var old = LegacyEstimator.CACHES.get(g).entries.get(o.root);
            var now = RequirementCalculator.CACHES.get(g).entries.get(o.root);
            equal("perUnit", a.perUnit, b.perUnit);
            equal("perUnitLeafNeeds", old.perUnitLeafNeeds, now.perUnitLeafNeeds);
            equal("perUnitPatternTimes", old.perUnitPatternTimes, now.perUnitPatternTimes);
            equal("truncated", a.truncated, b.truncated);
            equal("rootOutAmount", old.rootOutAmount, now.rootOutAmount);
            equal("maxSafeBatch", a.maxSafeBatch, b.maxSafeBatch);
            equal("oversized", a.oversized, b.oversized);
            equal("needs", a.needs, b.needs);
            equal("plan", LegacyEstimator.buildBatchPlan(g, o.root, o.amount),
                    RequirementCalculator.buildBatchPlan(g, o.root, o.amount));
        }
    }

    static void regressions() {
        var shared = new Grid();
        shared.add("top", 1, slot("bulk", 1), slot("bulk", 1), slot("bulk", 65), slot("loop", 2));
        shared.add("bulk", 64, slot("ore", 9));
        shared.add("loop", 1, slot("top", 1));
        verify(new Case("round_then_cycle", shared, List.of(order("top", 17, 100))));
        equal("per-call rounding", BigInteger.valueOf(36),
                RequirementCalculator.analyze(shared, new AEKey("top"), 17, 100).perUnit.get(new AEKey("ore")));

        var bulk = new Grid();
        bulk.add("parent", 1, slot("root", 63));
        bulk.add("root", 1, slot("raw", 1));
        bulk.add("root", 64, slot("part", 3));
        bulk.add("part", 1, new IInput(Long.MAX_VALUE, null, new GenericStack(new AEKey("ore"), Long.MAX_VALUE)));
        verify(new Case("adjacent", bulk, List.of(order("parent", 1, 1000),
                order("root", Long.MAX_VALUE, Long.MAX_VALUE), order("part", 1, 1))));

        // A changed candidate that never appeared in the selected edges must invalidate the plan.
        var g = new Grid();
        g.add("pick", 1, slot("base", 9));
        g.add("base", 1, slot("ore", 1));
        g.add("pick", 64, slot("option", 2));
        var key = new AEKey("pick");
        var options = new ArrayList<>(g.table.get(key));
        g.table.put(key, options);
        RequirementCalculator.analyze(g, key, 1000, 10);
        g.add("option", 1, slot("ore", 1));
        equal("candidate", BigInteger.valueOf(32),
                RequirementCalculator.analyze(g, key, 1000, 10).needs.get(new AEKey("ore")));
        options.remove(1);
        equal("in-place mutation", BigInteger.valueOf(9000),
                RequirementCalculator.analyze(g, key, 1000, 10).needs.get(new AEKey("ore")));
        g.seen = new HashSet<>();
        RequirementCalculator.analyze(g, new AEKey("emc"), 1, 1);
        equal("EMC queries", 0, g.seen.size());

        var random = new Random(20261213);
        for (int i = 0; i < 300; i++) {
            var graph = new Grid();
            for (int j = 0; j < 6; j++) {
                int recipes = random.nextInt(4);
                for (int k = 0; k < recipes; k++) {
                    var slots = new IInput[random.nextInt(4)];
                    for (int s = 0; s < slots.length; s++) {
                        slots[s] = new IInput(random.nextInt(5) - 1,
                                new GenericStack(new AEKey("r" + random.nextInt(8)), random.nextInt(9)),
                                new GenericStack(new AEKey("r" + random.nextInt(8)), random.nextInt(9)));
                    }
                    graph.add("r" + j, random.nextInt(5), slots);
                }
            }
            var orders = new ArrayList<Order>();
            for (int j = 0; j < 6; j++) orders.add(order("r" + j, Long.MAX_VALUE, 1000));
            verify(new Case("random-" + i, graph, orders));
        }
        System.out.println("PASS rounding, cycle, adjacent, BigInteger, mutation, EMC, 300 seeded graphs");
    }

    static Sample measure(Case c, boolean legacy) {
        var g = c.graph;
        LegacyEstimator.CACHES.clear();
        RequirementCalculator.CACHES.clear();
        var queries = new ArrayList<Integer>();
        long nanos = 0;
        for (var o : c.orders) {
            o.before.run();
            g.queries = 0;
            long start = System.nanoTime();
            if (legacy) LegacyEstimator.analyze(g, o.root, o.amount, o.limit);
            else RequirementCalculator.analyze(g, o.root, o.amount, o.limit);
            nanos += System.nanoTime() - start;
            queries.add(g.queries);
        }
        return new Sample(nanos, queries);
    }

    static void bench(Case c) {
        verify(c);
        long[] old = new long[RUNS], now = new long[RUNS];
        Sample a = null, b = null;
        for (int i = -5; i < RUNS; i++) {
            var first = measure(c, i % 2 == 0);
            var second = measure(c, i % 2 != 0);
            a = i % 2 == 0 ? first : second;
            b = i % 2 == 0 ? second : first;
            if (i >= 0) {
                old[i] = a.nanos;
                now[i] = b.nanos;
            }
        }
        Arrays.sort(old);
        Arrays.sort(now);
        System.out.printf(Locale.ROOT, "PASS %-12s %s -> %s | %.4f -> %.4f ms%n",
                c.name, a.queries, b.queries, old[RUNS / 2] / 1e6, now[RUNS / 2] / 1e6);
    }

    public static void main(String[] args) {
        regressions();
        System.out.println("getCraftingFor/order | median/case (5 warmups, " + RUNS + " runs), legacy -> new");
        for (var c : cases()) bench(c);
        System.out.println("8/8 PASS");
        // The fully connected four-parent version in bench_diamond.py exceeds 200,000 visits.
        bench(diamond(4, 8));
    }
}
