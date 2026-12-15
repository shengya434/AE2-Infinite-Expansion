import com.ae2addon.block.multiblock.city.*;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

import static com.ae2addon.block.multiblock.city.CityTemplate.*;
import static com.ae2addon.block.multiblock.city.CityTemplate.Kind.*;
import static com.ae2addon.block.multiblock.city.CityValidator.*;
import static com.ae2addon.block.multiblock.city.CityValidator.SlotStatus.*;

public final class CityHarness {
    private static final Pos MAIN = new Pos(0, 1, 6);
    private static final Pos CORNER = new Pos(-33, -1, -33);
    private static final Pos LINK = new Pos(27, 1, 13);
    private static final Pos CONTROL = new Pos(0, 1, 3);
    private static final Map<Kind, String> NAMES = Map.of(
            DRIVE, "驱动器控制器", ASSEMBLER, "装配控制器", CPU, "CPU 控制器");

    private final Fixtures data;
    private int passed;
    private int total;

    private CityHarness(Fixtures data) {
        this.data = data;
    }

    public static void main(String[] args) {
        WorldCases.docs = Path.of(args[0]);
        try {
            new CityHarness(new Fixtures(Path.of(args[0]), Path.of(args[1]))).run();
        } catch (Exception | AssertionError ex) {
            System.err.println("FAIL fixtures: " + ex);
            ex.printStackTrace();
            System.exit(1);
        }
    }

    static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("expected=" + expected + " actual=" + actual);
        }
    }

    private void test(String name, String expected, Supplier<?> action) {
        total++;
        long start = System.nanoTime();
        String actual;
        boolean ok;
        try {
            actual = String.valueOf(action.get());
            ok = expected.equals(actual);
        } catch (RuntimeException | AssertionError ex) {
            actual = ex.toString();
            ok = false;
        }
        if (ok) passed++;
        System.out.printf(Locale.ROOT, "%s %s expected=%s actual=%s %.2fms%n",
                ok ? "PASS" : "FAIL", name, expected, actual, (System.nanoTime() - start) / 1e6);
    }

    private static Map<String, Integer> counts(Collection<String> names) {
        Map<String, Integer> counts = new TreeMap<>();
        for (String name : names) {
            if (!AIR.equals(name)) counts.merge(name, 1, Integer::sum);
        }
        return counts;
    }

    private int cityData() {
        var cells = data.city;
        eq(MAIN, data.template.controller());
        eq("千机接入点", cells.get(new Pos(0, 2, 6)));
        eq("奇点核心", cells.get(new Pos(0, 7, 0)));
        var xs = cells.keySet().stream().mapToInt(Pos::x).summaryStatistics();
        var ys = cells.keySet().stream().mapToInt(Pos::y).summaryStatistics();
        var zs = cells.keySet().stream().mapToInt(Pos::z).summaryStatistics();
        eq(new Pos(-33, -1, -33), new Pos(xs.getMin(), ys.getMin(), zs.getMin()));
        eq(new Pos(33, 19, 33), new Pos(xs.getMax(), ys.getMax(), zs.getMax()));
        var actual = counts(cells.values());
        eq(data.materials.get("city"), actual);
        eq(Map.ofEntries(Map.entry("框架构件", 4349), Map.entry("结构基板", 3696),
                Map.entry("导能基板", 793), Map.entry("结构外壳", 622), Map.entry("千机主控", 1),
                Map.entry("千机接入点", 1), Map.entry("时空稳定矩阵", 44), Map.entry("引力约束单元", 29),
                Map.entry("奇点核心", 1), Map.entry("虚空聚束器", 9), Map.entry("千机链接器", 36)), actual);
        return cells.size();
    }

    private int towerData() {
        eq(new Pos(13, 19, 13), data.tower.size());
        eq(data.materials.get("tower"), counts(data.tower.cells().values()));
        int n = 0;
        for (var e : data.tower.cells().entrySet()) {
            if (!AIR.equals(e.getValue())) {
                eq(e.getValue(), data.city.get(e.getKey()));
                n++;
            }
        }
        return n;
    }

    private int slotData() {
        eq(36, data.rows.size());
        TestWorld w = new TestWorld(data);
        Set<Pos> seen = new HashSet<>();
        for (int id = 1; id <= 36; id++) {
            var row = data.rows.get(id);
            eq(List.of("东南", "西南", "西北", "东北").get((id - 1) / 9), row.district());
            eq(1 + (id - 1) % 9, row.index());
            var box = w.box(id);
            eq(441, box.size());
            for (Pos p : box) {
                if (Math.abs(p.x()) > 33 || Math.abs(p.z()) > 33 || !seen.add(p)) {
                    throw new AssertionError("outside or overlap " + p);
                }
            }
            for (Kind k : Kind.values()) {
                var grid = data.grids.get(k);
                eq(row.controller(), row.slot().toCity(grid.find(NAMES.get(k))));
                eq(row.linker(), row.slot().toCity(grid.find("预置链接器")));
            }
            eq("千机链接器", data.city.get(row.linker()));
            eq(false, data.city.containsKey(row.controller()));
            for (Pos local : data.grids.get(DRIVE).cells().keySet()) {
                Pos expected = data.reference(id, local);
                eq(true, box.contains(expected));
                eq(expected, row.slot().toCity(local));
            }
        }
        return seen.size();
    }

    private int moduleData(Kind kind, int solid, int added, int air) {
        var g = data.grids.get(kind);
        eq(new Pos(7, 9, 7), g.size());
        eq(441, g.cells().size());
        eq(CONTROL, g.find(NAMES.get(kind)));
        eq(new Pos(2, 1, -2), g.find("预置链接器"));
        eq(new Pos(0, 9, 0), g.find("虚空聚束器"));
        eq(data.materials.get(kind.name().toLowerCase(Locale.ROOT)), counts(g.cells().values()));
        eq(air, Collections.frequency(g.cells().values(), AIR));
        eq(76, g.presets().size());
        eq(data.grids.get(DRIVE).presets(), g.presets());
        eq(Map.of("预置框架", 75, "预置链接器", 1),
                counts(g.presets().stream().map(g.cells()::get).toList()));
        int filled = g.cells().size() - air;
        eq(solid, filled);
        eq(added, filled - g.presets().size());
        for (Pos p : g.cells().keySet()) {
            String expected = null;
            if (g.presets().contains(p)) {
                expected = g.cells().get(p).equals("预置框架") ? "框架构件" : "千机链接器";
                eq(expected, data.template.modules().get(kind).cells().get(p));
                eq(expected, data.template.modules().get(DRIVE).cells().get(p));
            }
            for (int id : data.rows.keySet()) eq(expected, data.city.get(data.reference(id, p)));
        }
        return filled;
    }

    private static String summary(Result<?> r) {
        return r.status() + "/" + r.errors().size() + "/" + r.unknownCount();
    }

    private static void error(Result<?> r, int index, Pos world, String expected, String actual) {
        Mismatch m = r.errors().get(index);
        eq(world, m.world());
        eq(expected, m.expected());
        eq(actual, m.actual());
    }

    private static <S extends Enum<S>> S clean(Result<S> result) {
        eq(List.of(), result.errors());
        eq(0, result.unknownCount());
        return result.status();
    }

    private int rotations() {
        Map<Facing, List<Pos>> cases = Map.of(
                Facing.SOUTH, List.of(MAIN, new Pos(11,1,11), new Pos(11,1,8), new Pos(9,1,13)),
                Facing.EAST, List.of(new Pos(6,1,0), new Pos(11,1,-11), new Pos(8,1,-11), new Pos(13,1,-9)),
                Facing.NORTH, List.of(new Pos(0,1,-6), new Pos(-11,1,-11), new Pos(-11,1,-8), new Pos(-9,1,-13)),
                Facing.WEST, List.of(new Pos(-6,1,0), new Pos(-11,1,11), new Pos(-8,1,11), new Pos(-13,1,9)));
        Slot slot = data.rows.get(1).slot();
        for (Facing f : Facing.values()) {
            TestWorld w = new TestWorld(data, f, new Pos(0, 0, 0));
            eq(CityStatus.FORMED, clean(w.city()));
            var v = w.validator;
            eq(cases.get(f), List.of(v.toWorld(MAIN), v.toWorld(slot.toCity(new Pos(0,1,0))),
                    v.toWorld(slot.toCity(CONTROL)), v.toWorld(slot.toCity(new Pos(2,1,-2)))));
            w.install(1, DRIVE);
            eq(ATTACHED_DRIVE, clean(w.slot(1)));
        }
        return cases.size();
    }

    private TestWorld drive3() {
        TestWorld w = new TestWorld(data);
        w.install(3, DRIVE);
        return w;
    }

    private String moveLink(Pos target, String expected, int movedIndex) {
        TestWorld w = drive3();
        eq(expected, w.blocks.getOrDefault(target, AIR));
        w.blocks.put(target, w.blocks.remove(LINK));
        var r = w.slot(3);
        error(r, 1 - movedIndex, LINK, "千机链接器", AIR);
        error(r, movedIndex, target, expected, "千机链接器");
        return summary(r);
    }

    private String combined() {
        TestWorld w = new TestWorld(data);
        w.install(1, DRIVE);
        w.install(10, ASSEMBLER);
        w.install(19, CPU);
        eq(CityStatus.FORMED, clean(w.city()));
        var modules = Map.of(1, ATTACHED_DRIVE, 10, ATTACHED_ASSEMBLER, 19, ATTACHED_CPU);
        int empty = 0;
        for (int id = 1; id <= 36; id++) {
            SlotStatus status = clean(w.slot(id));
            eq(modules.getOrDefault(id, EMPTY), status);
            if (status == EMPTY) empty++;
        }
        return w.blocks.size() + "/" + empty + "/" + w.calls;
    }

    private String repeat() {
        TestWorld w = drive3();
        w.blocks.put(new Pos(27, 9, 13), w.blocks.remove(LINK));
        var before = Map.copyOf(w.blocks);
        var first = w.slot(3);
        int calls = w.calls;
        var second = w.slot(3);
        eq(first, second);
        eq(calls, w.calls - calls);
        eq(before, w.blocks);
        eq(INVALID, first.status());
        eq(2, first.errors().size());
        try {
            first.errors().clear();
            throw new AssertionError("mutable errors");
        } catch (UnsupportedOperationException expected) {
            // 结果列表只读。
        }
        try {
            first.errors().get(0).localByFacing().clear();
            throw new AssertionError("mutable coordinates");
        } catch (UnsupportedOperationException expected) {
            // 每条记录的朝向映射也只读。
        }
        return first.equals(second) + "/" + calls + "/" + (w.calls - calls);
    }

    private String slotUnknown() {
        TestWorld w = new TestWorld(data);
        w.unknown.add(LINK);
        eq("PENDING/0/1", summary(w.slot(3)));
        w.install(3, DRIVE);
        eq("PENDING/0/1", summary(w.slot(3)));
        w.unknown.add(new Pos(29, 1, 8));
        eq("PENDING/0/2", summary(w.slot(3)));
        w.blocks.put(new Pos(27, 9, 13), "石头");
        var invalid = w.slot(3);
        error(invalid, 0, new Pos(27, 9, 13), AIR, "石头");
        return summary(invalid);
    }

    private String tie() {
        TestWorld w = new TestWorld(data);
        Pos control = data.rows.get(1).controller();
        w.unknown.addAll(w.box(1));
        eq("PENDING/0/441", summary(w.slot(1)));
        w.unknown.remove(control);
        w.unknown.remove(w.at(1, new Pos(0, 9, 0)));
        w.blocks.put(w.at(1, new Pos(0, 9, 0)), "虚空聚束器");
        var first = w.slot(1);
        eq("INVALID/1/439", summary(first));
        error(first, 0, control, "驱动器控制器", AIR);
        // (0,4,-1) 只有驱动器需要实体。已知空气排除 DRIVE 的平手优势。
        Pos extra = new Pos(0, 4, -1);
        eq("结构外壳", data.grids.get(DRIVE).cells().get(extra));
        eq(AIR, data.grids.get(ASSEMBLER).cells().get(extra));
        eq(AIR, data.grids.get(CPU).cells().get(extra));
        w.unknown.remove(w.at(1, extra));
        var second = w.slot(1);
        eq("INVALID/1/438", summary(second));
        error(second, 0, control, "装配控制器", AIR);
        return summary(first) + "+" + summary(second);
    }

    private String mixed() {
        TestWorld w = drive3();
        Pos controller = new Pos(29, 1, 8);
        Pos frame = new Pos(26, 1, 14);
        w.blocks.put(controller, "装配控制器");
        w.blocks.remove(frame);
        w.blocks.remove(LINK);
        var r = w.slot(3);
        error(r, 0, controller, "驱动器控制器", "装配控制器");
        error(r, 1, LINK, "千机链接器", AIR);
        error(r, 2, frame, "框架构件", AIR);
        return summary(r);
    }

    private int translated() {
        int checked = 0;
        for (Facing f : Facing.values()) {
            TestWorld w = new TestWorld(data, f, new Pos(251, -48, -103));
            w.blocks.replaceAll((p, name) -> switch (name) {
                case "框架构件" -> "预置框架";
                case "千机链接器" -> "预置链接器";
                default -> name;
            });
            w.blocks.put(w.world(new Pos(0, 25, 0)), "石头");
            eq(CityStatus.FORMED, clean(w.city()));
            for (int id = 1; id <= 36; id++) {
                w.install(id, CPU);
                eq(ATTACHED_CPU, clean(w.slot(id)));
                checked++;
            }
            w.blocks.remove(w.world(CORNER));
            var city = w.city();
            eq("INVALID/1/0", summary(city));
            error(city, 0, w.world(CORNER), "框架构件", AIR);
            eq(CORNER, city.errors().get(0).localByFacing().get(f));
            w.blocks.remove(w.world(LINK));
            var slot = w.slot(3);
            eq("INVALID/1/0", summary(slot));
            error(slot, 0, w.world(LINK), "千机链接器", AIR);
        }
        return checked;
    }

    private void run() {
        test("01 city/materials", "9581", this::cityData);
        test("02 tower/subset", "755", this::towerData);
        test("03 disjoint/anchors", "15876", this::slotData);
        test("04 modules/presets", "225/168/189", () -> moduleData(DRIVE, 225, 149, 216)
                + "/" + moduleData(ASSEMBLER, 168, 92, 273) + "/" + moduleData(CPU, 189, 113, 252));
        test("05 city", "FORMED/0/0/9581", () -> {
            TestWorld w = new TestWorld(data);
            return summary(w.city()) + "/" + w.calls;
        });
        test("06 missing-corner", "INVALID/1/0", () -> {
            TestWorld w = new TestWorld(data);
            w.blocks.remove(CORNER);
            var r = w.city();
            error(r, 0, CORNER, "框架构件", AIR);
            eq(Map.of(Facing.SOUTH, CORNER, Facing.EAST, new Pos(39, -1, -27),
                    Facing.NORTH, new Pos(33, -1, 45), Facing.WEST, new Pos(-39, -1, 39)),
                    r.errors().get(0).localByFacing());
            return summary(r);
        });
        test("07 wrong-main", "INVALID/1/0", () -> {
            TestWorld w = new TestWorld(data);
            w.blocks.put(MAIN, "石头");
            var r = w.city();
            error(r, 0, MAIN, "千机主控", "石头");
            return summary(r);
        });
        test("08 unknown+missing", "PENDING/0/1+INVALID/1/1", () -> {
            TestWorld w = new TestWorld(data);
            w.unknown.add(new Pos(0, 7, 0));
            var pending = w.city();
            w.blocks.remove(CORNER);
            var r = w.city();
            error(r, 0, CORNER, "框架构件", AIR);
            return summary(pending) + "+" + summary(r);
        });
        test("09 facings/slot1", "4", this::rotations);
        test("10 presets-only", "EMPTY/0/0/441", () -> {
            TestWorld w = new TestWorld(data);
            eq(76L, w.box(1).stream().filter(w.blocks::containsKey).count());
            return summary(w.slot(1)) + "/" + w.calls;
        });
        test("11 drive", "ATTACHED_DRIVE/225/216", () -> {
            TestWorld w = new TestWorld(data);
            w.install(1, DRIVE);
            var box = w.box(1);
            long solid = box.stream().filter(w.blocks::containsKey).count();
            return clean(w.slot(1)) + "/" + solid + "/" + (box.size() - solid);
        });
        test("12 districts", "ATTACHED_DRIVE/ATTACHED_ASSEMBLER/ATTACHED_CPU", () -> {
            TestWorld w = new TestWorld(data);
            w.install(10, DRIVE);
            w.install(19, ASSEMBLER);
            w.install(28, CPU);
            return clean(w.slot(10)) + "/" + clean(w.slot(19)) + "/" + clean(w.slot(28));
        });
        test("13 missing-control", "INVALID/1/0", () -> {
            TestWorld w = drive3();
            Pos p = new Pos(29, 1, 8);
            w.blocks.remove(p);
            eq("千机链接器", w.blocks.get(LINK));
            var r = w.slot(3);
            error(r, 0, p, "驱动器控制器", AIR);
            return summary(r);
        });
        test("14 link-top", "INVALID/2/0", () -> moveLink(new Pos(27, 9, 13), AIR, 1));
        test("14b link-offset", "INVALID/2/0", () -> moveLink(new Pos(26, 1, 13), "框架构件", 0));
        test("15 extra", "INVALID/1/0", () -> {
            TestWorld w = new TestWorld(data);
            Pos local = new Pos(2, 9, -2);
            for (var g : data.grids.values()) eq(AIR, g.cells().get(local));
            Pos world = w.at(1, local);
            w.blocks.put(world, "石头");
            var r = w.slot(1);
            error(r, 0, world, AIR, "石头");
            return summary(r);
        });
        test("16 solids/empty/calls", "9935/33/25457", this::combined);
        test("17 repeat", "true/441/441", this::repeat);
        test("A slot-unknown", "INVALID/1/2", this::slotUnknown);
        test("B ties-DRIVE-ASSEMBLER", "INVALID/1/439+INVALID/1/438", this::tie);
        test("C translated/aliases", "144", this::translated);
        test("D mixed/sorted", "INVALID/3/0", this::mixed);
        test("18 module-world", "36/4", () -> WorldCases.coordinates(data));
        test("19 single-owner", "1", () -> WorldCases.single(data));
        test("20 shared-controller", "2/0/1", () -> WorldCases.overlap(data));
        test("21 resources/aliases", "20", WorldCases::resources);
        test("22 full-template-conflicts", "899", () -> WorldCases.conflicts(data));
        test("23 charge/rollback/reload/refund", "9579/149/0", () -> WorldCases.ledger(data));
        test("24 assembler-3", "441/76/92/4", () -> ModuleCases.site(data, ASSEMBLER));
        test("25 cpu-3", "441/76/113/4", () -> ModuleCases.site(data, CPU));
        test("26 mixed-cluster", "12/12/12", () -> ModuleCases.mixed(data));
        test("27 assembler-claims", "2/0/1", () -> ModuleCases.overlap(data, ASSEMBLER));
        test("28 cpu-claims", "2/0/1", () -> ModuleCases.overlap(data, CPU));
        System.out.println("PASS " + passed + "/" + total);
        if (passed != total) System.exit(1);
    }
}
