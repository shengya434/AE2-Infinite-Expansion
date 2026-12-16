package com.ae2addon.block.multiblock.preset;

import com.ae2addon.block.multiblock.IntegratedCpuStructure;
import com.ae2addon.block.multiblock.StructureMatcher;
import com.ae2addon.block.multiblock.city.Facing;
import com.ae2addon.block.multiblock.city.Pos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.ae2addon.block.multiblock.preset.ClassicFamily.*;
import static com.ae2addon.block.multiblock.preset.PresetTemplate.AIR;

public final class ClassicHarness {
    private static final String EXP = "classic_integrated_cpu_expanded", PLAIN = "classic_integrated_cpu_noexpand";
    private static final String Q = "classic_qianji", D = "classic_infinite_drive";
    private static final String ASSEMBLER = "ae2addon:assembler_core", SKY = "ae2:smooth_sky_stone_block";
    private static final String METAL = "minecraft:netherite_block", EGG = "minecraft:dragon_egg";
    private static final String GRAY = "minecraft:gray_concrete", LIGHT = "minecraft:light_gray_concrete";
    private static final String DRIVE = "ae2:drive", WRONG = "test:wrong";
    private static final Pos CORE = new Pos(-183, 72, 347);
    private static final List<Facing> ORDER = List.of(Facing.SOUTH, Facing.WEST, Facing.NORTH, Facing.EAST);
    private static int tests, passed;

    public static void main(String[] args) {
        test("catalog / family order", ClassicHarness::catalog);
        test("CPU counts / 32 differences", ClassicHarness::counts);
        test("QianJi and drive materials / air", () -> {
            materials(Q, Map.of(METAL, 25, EGG, 1), 0);
            materials(D, Map.of(GRAY, 88, LIGHT, 19, DRIVE, 1), 16);
        });
        for (String id : List.of(EXP, PLAIN, Q, D)) {
            test(id + " / legacy grid, plan and four rotations", () -> legacy(id));
        }
        test("CPU priority / simultaneous candidates", ClassicHarness::priority);
        test("CPU replacement / dot and tilde / missing", ClassicHarness::replacement);
        test("CPU last failure / orientation diagnostics", ClassicHarness::diagnostics);
        test("QianJi missing / swapped egg / extra", ClassicHarness::qianji);
        test("drive 16 occupied air cells / ME missing or misplaced", ClassicHarness::drive);
        test("resources / layer, ignore, spaces and alternatives", ClassicHarness::syntax);
        test("resources / missing and malformed", ClassicHarness::malformed);
        System.out.printf("%s %d/%d%n", passed == tests ? "PASS" : "FAIL", passed, tests);
        if (passed != tests) System.exit(1);
    }

    private static void test(String label, Runnable check) {
        tests++;
        try {
            check.run();
            passed++;
            System.out.printf("PASS %02d %s%n", tests, label);
        } catch (AssertionError | RuntimeException error) {
            System.err.printf("FAIL %02d %s%n", tests, label);
            error.printStackTrace();
        }
    }

    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("expected=" + expected + " actual=" + actual);
    }

    private static void catalog() {
        var all = BuiltinPresets.all();
        eq(4, all.size());
        eq(4, new HashSet<>(all.stream().map(PresetTemplate::id).toList()).size());
        eq(List.of(EXP, PLAIN), BuiltinPresets.family(INTEGRATED_CPU).stream().map(PresetTemplate::id).toList());
        for (var p : all) {
            eq(p, BuiltinPresets.byId(p.id()));
            eq(false, p.displayName().isBlank() || p.family().displayName().isBlank());
        }
        metadata(EXP, INTEGRATED_CPU, new Pos(23, 47, 33), new Pos(11, 23, 16));
        metadata(PLAIN, INTEGRATED_CPU, new Pos(23, 47, 33), new Pos(11, 23, 16));
        metadata(Q, QIANJI, new Pos(3, 3, 3), new Pos(1, 1, 0));
        metadata(D, INFINITE_DRIVE, new Pos(5, 5, 5), new Pos(2, 0, 4));
    }

    private static void metadata(String id, ClassicFamily family, Pos size, Pos offset) {
        var p = BuiltinPresets.byId(id);
        eq(family, p.family());
        eq(size, new Pos(p.width(), p.height(), p.depth()));
        eq(offset, p.coreOffset());
    }

    private static void counts() {
        var a = BuiltinPresets.byId(EXP);
        var b = BuiltinPresets.byId(PLAIN);
        int differences = 0;
        for (var p : List.of(a, b)) {
            eq(2247, p.planCells().size());
            eq(p.planCells(), p.checks());
            int dots = 0, ignored = 0;
            for (int y = 0; y < 47; y++) for (int z = 0; z < 33; z++) for (int x = 0; x < 23; x++) {
                if (p == a && a.symbolAt(x, y, z) != b.symbolAt(x, y, z)) differences++;
                if (x == 11 && y == 23 && z == 16) continue;
                if (p.symbolAt(x, y, z) == '.') dots++;
                if (p.symbolAt(x, y, z) == '~') ignored++;
            }
            eq(p == a ? 33424 : 33425, dots);
            eq(p == a ? 1 : 0, ignored);
        }
        eq(32, differences);
        eq('~', a.symbolAt(12, 23, 16));
        eq('.', b.symbolAt(12, 23, 16));
        eq('p', a.symbolAt(11, 23, 18));
        eq('n', b.symbolAt(11, 23, 18));
    }

    private static void materials(String id, Map<String, Integer> expected, int air) {
        var p = BuiltinPresets.byId(id);
        var counts = new HashMap<String, Integer>();
        for (var cell : p.planCells()) counts.merge(cell.accepted().get(0), 1, Integer::sum);
        eq(expected, counts);
        eq(air, p.checks().size() - p.planCells().size());
    }

    // 独立重述旧资源解析和两台小结构的期望函数。世界样本从此表构造。
    private static Map<Pos, String> reference(PresetTemplate p) {
        var grid = new LinkedHashMap<Pos, String>();
        var palette = new HashMap<Character, String>();
        var rows = new ArrayList<String>();
        if (p.family() == INTEGRATED_CPU) {
            String path = "/data/ae2addon/integrated_cpu_structure" + (p.id().equals(EXP) ? "" : "_noexpand") + ".txt";
            try (var input = ClassicHarness.class.getResourceAsStream(path)) {
                boolean layers = false;
                for (String raw : new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                    String line = raw.trim();
                    if (line.startsWith("block ")) {
                        String[] parts = line.split("\\s+");
                        palette.put(parts[1].charAt(0), parts[2]);
                    } else if (line.equals("layers")) layers = true;
                    else if (layers && !line.isEmpty() && !line.startsWith("#") && !line.startsWith("layer ")
                            && !line.startsWith("ignore ")) rows.add(line.replace(' ', '.'));
                }
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            eq(rows, p.rows());
            eq(palette.keySet(), p.groups().keySet());
            palette.forEach((symbol, block) -> eq(List.of(block), p.declared().get(symbol)));
        }
        for (int y = 0; y < p.height(); y++) for (int z = 0; z < p.depth(); z++) for (int x = 0; x < p.width(); x++) {
            Pos local = new Pos(x, y, z);
            String id = switch (p.family()) {
                case INTEGRATED_CPU -> palette.get(rows.get(y * 33 + z).charAt(x));
                case QIANJI -> x == 1 && y == 1 && z == 1 ? EGG : METAL;
                case INFINITE_DRIVE -> {
                    if (y == 0 || y == 4 || z == 0 || x == 0 || x == 4) yield GRAY;
                    if (y == 1 || y == 3) yield x == 2 ? LIGHT : AIR;
                    yield x == 2 && z == 2 ? DRIVE : LIGHT;
                }
            };
            List<String> expected = id == null ? List.of() : ASSEMBLER.equals(id) ? List.of(id, SKY) : List.of(id);
            eq(expected, p.groups().getOrDefault(p.symbolAt(x, y, z), List.of()));
            if (!local.equals(p.coreOffset()) && id != null) grid.put(local, id);
        }
        return grid;
    }

    private static BlockPos block(Pos p) { return new BlockPos(p.x(), p.y(), p.z()); }

    private static Pos world(Pos local, Pos offset, Facing body) {
        Direction forward = Direction.valueOf(body.name()), right = forward.getCounterClockWise();
        Pos d = local.minus(offset);
        Pos rotation = new Pos(right.getStepX() * d.x() + forward.getStepX() * d.z(), d.y(),
                right.getStepZ() * d.x() + forward.getStepZ() * d.z());
        eq(rotation, body.rotate(d));
        return CORE.plus(rotation);
    }

    private static final class World extends ServerLevel implements PresetMatcher.BlockIdQuery {
        final Map<Pos, String> blocks = new LinkedHashMap<>();

        World(PresetTemplate p, Facing body) {
            reference(p).forEach((pos, id) -> {
                if (!AIR.equals(id)) blocks.put(world(pos, p.coreOffset(), body), id);
            });
        }

        public String blockId(int x, int y, int z) {
            Pos pos = new Pos(x, y, z);
            if (CORE.equals(pos)) throw new AssertionError("core queried");
            return blocks.getOrDefault(pos, AIR);
        }

        public BlockState getBlockState(BlockPos pos) {
            return new BlockState(IntegratedCpuStructure.byName(blockId(pos.getX(), pos.getY(), pos.getZ())));
        }

        Pos find(String id) {
            return blocks.entrySet().stream().filter(e -> id.equals(e.getValue())).findFirst().orElseThrow().getKey();
        }
    }

    private static void legacy(String id) {
        var p = BuiltinPresets.byId(id);
        var grid = reference(p);
        var solids = new LinkedHashMap<>(grid);
        solids.values().removeIf(AIR::equals);
        eq(List.copyOf(grid.keySet()), p.checks().stream().map(PresetTemplate.Cell::local).toList());
        eq(List.copyOf(solids.keySet()), p.planCells().stream().map(PresetTemplate.Cell::local).toList());
        for (var cell : p.checks()) eq(solids.getOrDefault(cell.local(), AIR), cell.accepted().get(0));

        for (Facing body : ORDER) {
            var w = new World(p, body);
            var result = PresetMatcher.match(p.family(), CORE, w);
            var hit = Objects.requireNonNull(result.match());
            eq(id, hit.presetId());
            eq(p.family(), hit.family());
            eq(body, hit.body());
            Direction dir = Direction.valueOf(body.name());
            Direction front = p.coreOffset().z() * 2 < p.depth() ? dir.getOpposite() : dir;
            eq(front.name(), hit.front().name());
            eq(List.copyOf(w.blocks.keySet()), hit.toConsume());
            eq(p.planCells(), hit.localCells());
            eq(List.of(), result.problems());
            var mapped = StructureMatcher.match(w, p.family(), block(CORE));
            eq(p, mapped.template());
            eq(dir, mapped.match().body());
            eq(front, mapped.match().front());
            eq(hit.toConsume().stream().map(ClassicHarness::block).toList(), mapped.match().toConsume());
            if (p.family() == INTEGRATED_CPU) cpuView(p, solids, w, dir);
        }
    }

    private static void cpuView(PresetTemplate p, Map<Pos, String> solids, World w, Direction dir) {
        var view = p.id().equals(EXP) ? IntegratedCpuStructure.get() :
                IntegratedCpuStructure.loadVariant("/data/ae2addon/integrated_cpu_structure_noexpand.txt");
        eq(view, IntegratedCpuStructure.from(p));
        eq(block(p.coreOffset()), view.coreOffset());
        eq(p.rows(), view.rows());
        eq(solids.size(), view.plan().size());
        int i = 0;
        for (var entry : solids.entrySet()) {
            var cell = view.plan().get(i++);
            eq(entry.getKey(), new Pos(cell.x(), cell.y(), cell.z()));
            eq(List.of(IntegratedCpuStructure.byName(entry.getValue())), cell.accepted());
            eq(cell.accepted(), view.expectedAt(cell.x(), cell.y(), cell.z()));
            if (ASSEMBLER.equals(entry.getValue())) {
                var sky = IntegratedCpuStructure.byName(SKY);
                eq(List.of(sky), IntegratedCpuStructure.replacementsOf(cell.accepted().get(0)));
                eq(true, IntegratedCpuStructure.matches(new BlockState(sky), cell.accepted()));
            }
        }
        var xs = solids.keySet().stream().mapToInt(Pos::x).summaryStatistics();
        var ys = solids.keySet().stream().mapToInt(Pos::y).summaryStatistics();
        var zs = solids.keySet().stream().mapToInt(Pos::z).summaryStatistics();
        eq(new IntegratedCpuStructure.Extent(xs.getMin(), ys.getMin(), zs.getMin(),
                xs.getMax(), ys.getMax(), zs.getMax()), view.occupiedExtent());
        w.blocks.remove(w.blocks.keySet().iterator().next());
        w.blocks.put(CORE.plus(new Pos(100, 1, 1)), WRONG);
        var expected = w.blocks.keySet().stream().filter(pos -> !WRONG.equals(w.blocks.get(pos)))
                .map(ClassicHarness::block).toList();
        eq(expected, IntegratedCpuStructure.coveredPositions(w, block(CORE), view, dir));
        var union = IntegratedCpuStructure.coveredPositions(w, block(CORE), view, null);
        eq(expected.size(), union.size());
        eq(new HashSet<>(expected), new HashSet<>(union));
    }

    private static void priority() {
        var a = BuiltinPresets.byId(EXP);
        var b = BuiltinPresets.byId(PLAIN);
        var w = new World(a, Facing.EAST);
        // 真实模板在任意相对方向均有互斥格。复用含拓展网格，构造可同时命中的候选。
        for (var body : ORDER) {
            var other = new World(b, body);
            eq(true, w.blocks.entrySet().stream().anyMatch(e -> other.blocks.containsKey(e.getKey())
                    && !ASSEMBLER.equals(e.getValue()) && !other.blocks.get(e.getKey()).equals(e.getValue())));
        }
        var twin = new PresetTemplate(PLAIN, INTEGRATED_CPU, "test", a.width(), a.height(), a.depth(),
                a.coreOffset(), a.declared(), a.rows());
        eq(EXP, PresetMatcher.matchAny(List.of(a, twin), CORE, w).match().presetId());
        eq(PLAIN, PresetMatcher.matchAny(List.of(twin, a), CORE, w).match().presetId());
        // 千机相邻方向的龙蛋和合金格互斥，用南北双命中和空世界查询轨迹分别验证。
        var q = BuiltinPresets.byId(Q);
        var all = new World(q, Facing.SOUTH);
        all.blocks.putAll(new World(q, Facing.NORTH).blocks);
        eq(Facing.SOUTH, PresetMatcher.match(QIANJI, CORE, all).match().body());
        all.blocks.remove(CORE.plus(new Pos(0, 0, 1)));
        eq(Facing.NORTH, PresetMatcher.match(QIANJI, CORE, all).match().body());
        var queries = new ArrayList<Pos>();
        PresetMatcher.match(QIANJI, CORE, (x, y, z) -> {
            queries.add(new Pos(x, y, z));
            return AIR;
        });
        eq(ORDER.stream().map(body -> world(new Pos(0, 0, 0), q.coreOffset(), body)).toList(), queries);
    }

    private static void replacement() {
        var p = BuiltinPresets.byId(EXP);
        for (Facing body : ORDER) {
            var w = new World(p, body);
            Pos slot = w.find(ASSEMBLER);
            w.blocks.put(slot, SKY);
            for (int x : List.of(12, 13)) w.blocks.put(world(new Pos(x, 23, 16), p.coreOffset(), body), WRONG);
            var hit = PresetMatcher.match(INTEGRATED_CPU, CORE, w).match();
            eq(EXP, hit.presetId());
            eq(body, hit.body());
            eq(2247, hit.toConsume().size());
            w.blocks.put(slot, WRONG);
            eq(null, PresetMatcher.match(INTEGRATED_CPU, CORE, w).match());
            if (body == Facing.EAST) {
                var error = PresetMatcher.matchAny(List.of(p), CORE, w).problems().get(0);
                eq(slot, error.world());
                eq(List.of(ASSEMBLER, SKY), error.expected());
                eq(WRONG, error.actual());
            }
            w.blocks.remove(slot);
            eq(null, PresetMatcher.match(INTEGRATED_CPU, CORE, w).match());
        }
    }

    private static void diagnostics() {
        var p = BuiltinPresets.byId(PLAIN);
        var w = new World(p, Facing.EAST);
        Pos edge = w.blocks.keySet().stream().filter(pos -> Math.abs(pos.x() - CORE.x()) > 11).findFirst().orElseThrow();
        String was = w.blocks.put(edge, WRONG);
        var result = PresetMatcher.match(INTEGRATED_CPU, CORE, w);
        eq(null, result.match());
        eq(p, result.template());
        eq(1, result.problems().size());
        var error = result.problems().get(0);
        eq(Facing.EAST, error.body());
        eq(edge, error.world());
        eq(List.of(was), error.expected());
        eq(WRONG, error.actual());
        eq(ORDER, List.copyOf(error.orientations().keySet()));
        for (var body : ORDER) {
            var local = error.orientations().get(body);
            eq(edge, world(local.pos(), p.coreOffset(), body));
        }
        eq(false, error.orientations().get(Facing.SOUTH).inBounds());
        var mapped = StructureMatcher.match(w, INTEGRATED_CPU, block(CORE)).problems().get(0);
        eq(block(edge), mapped.pos());
        eq(WRONG, mapped.found().getBlock().getString());
        for (String token : List.of("朝南→局部(", "朝西→局部(", "朝北→局部(", "朝东→局部(", "=越界", "=" + was)) {
            eq(true, mapped.expectedName().contains(token));
        }
        var near = PresetMatcher.describeAllOrientations(BuiltinPresets.byId(EXP), CORE, CORE.plus(new Pos(1, 0, 0)));
        eq('~', near.get(Facing.SOUTH).symbol());
        eq('h', near.get(Facing.NORTH).symbol());
        var dot = PresetMatcher.describeAllOrientations(BuiltinPresets.byId(EXP), CORE, CORE.plus(new Pos(2, 0, 0)));
        eq('.', dot.get(Facing.SOUTH).symbol());
        eq(List.of(), dot.get(Facing.SOUTH).expected());
    }

    private static void qianji() {
        var w = new World(BuiltinPresets.byId(Q), Facing.SOUTH);
        w.blocks.put(CORE.plus(new Pos(9, 0, 0)), WRONG);
        eq(26, PresetMatcher.match(QIANJI, CORE, w).match().toConsume().size());
        Pos metal = w.find(METAL), egg = w.find(EGG);
        w.blocks.remove(metal);
        eq(null, PresetMatcher.match(QIANJI, CORE, w).match());
        eq(block(metal), StructureMatcher.match(w, QIANJI, block(CORE)).problems().get(0).pos());
        w.blocks.put(metal, EGG);
        w.blocks.put(egg, METAL);
        eq(null, PresetMatcher.match(QIANJI, CORE, w).match());
        w.blocks.put(metal, METAL);
        w.blocks.put(egg, AIR);
        eq(null, PresetMatcher.match(QIANJI, CORE, w).match());
    }

    private static void drive() {
        var p = BuiltinPresets.byId(D);
        var w = new World(p, Facing.SOUTH);
        int count = 0;
        for (var entry : reference(p).entrySet()) {
            if (!AIR.equals(entry.getValue())) continue;
            count++;
            Pos pos = world(entry.getKey(), p.coreOffset(), Facing.SOUTH);
            w.blocks.put(pos, WRONG);
            var failed = PresetMatcher.match(INFINITE_DRIVE, CORE, w);
            eq(null, failed.match());
            eq(Facing.EAST, failed.problems().get(0).body());
            eq(pos, failed.southProblems().get(0).world());
            var mapped = StructureMatcher.match(w, INFINITE_DRIVE, block(CORE)).problems().get(0);
            eq(block(pos), mapped.pos());
            eq("空气", mapped.expectedName());
            w.blocks.put(pos, "minecraft:cave_air");
            eq(Direction.SOUTH, StructureMatcher.match(w, INFINITE_DRIVE, block(CORE)).match().front());
            w.blocks.remove(pos);
        }
        eq(16, count);
        Pos drive = w.find(DRIVE);
        w.blocks.remove(drive);
        eq(null, PresetMatcher.match(INFINITE_DRIVE, CORE, w).match());
        w.blocks.put(w.find(LIGHT), DRIVE);
        w.blocks.put(drive, LIGHT);
        eq(null, PresetMatcher.match(INFINITE_DRIVE, CORE, w).match());
    }

    private static PresetTemplate parse(String source) {
        return BuiltinPresets.parseCpu("broken.txt", EXP, "test",
                new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)));
    }

    private static void syntax() {
        var p = parse("size 4 1 1\ncore 0 0 0\nblock a stone,ae2:drive\nignore cable\nlayers\nlayer 9\n. a~");
        eq(List.of("..a~"), p.rows());
        eq(List.of("minecraft:stone", DRIVE), p.planCells().get(0).accepted());
    }

    private static void malformed() {
        try {
            BuiltinPresets.loadCpu("/missing.txt", EXP, "test");
            throw new AssertionError("missing resource accepted");
        } catch (IllegalStateException e) {
            eq(true, e.getMessage().contains("missing.txt"));
        }
        String header = "size 2 1 1\ncore 0 0 0\nblock a stone\nlayers\n";
        for (String source : List.of("", "size 1 z 1", "core 1", "block a", header, header + ".",
                header + ".x", header + "..", header + ".a\n.a", header.replace("core 0", "core 2") + ".a",
                header + "core 0 0 0\n.a", header + "size 2 1 1\n.a", header + "layers\n.a")) {
            try {
                parse(source);
                throw new AssertionError("malformed input accepted: " + source);
            } catch (IllegalStateException e) {
                eq(true, e.getMessage().contains("broken.txt"));
            }
        }
    }
}
