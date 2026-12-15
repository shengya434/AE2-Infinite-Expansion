import com.ae2addon.block.multiblock.city.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

import static com.ae2addon.block.multiblock.city.CityTemplate.*;
import static com.ae2addon.block.multiblock.city.ModuleClaims.*;

final class WorldCases {
    private static final Frame SOUTH = new Frame(new Pos(0, 1, 6), Facing.SOUTH);
    private static final Pos P = new Pos(11, 1, 8);

    static String coordinates(Fixtures data) {
        var city = new TestWorld(data);
        data.rows.forEach((i, row) -> CityHarness.eq(row.controller(), toWorld(city.validator, row.slot(), CONTROL)));
        var expected = Map.of(Facing.SOUTH, P, Facing.EAST, new Pos(8, 1, -11),
                Facing.NORTH, new Pos(-11, 1, -8), Facing.WEST, new Pos(-8, 1, 11));
        expected.forEach((f, p) -> {
            var world = new TestWorld(data, f, new Pos(0, 0, 0));
            CityHarness.eq(p, toWorld(world.validator, data.rows.get(1).slot(), CONTROL));
            CityHarness.eq(p, world.validator.toWorld(P));
        });
        return data.rows.size() + "/" + expected.size();
    }

    static int single(Fixtures data) {
        var world = new TestWorld(data);
        world.install(1, Kind.DRIVE);
        Query query = c -> new Status(world.city().status(), world.slot(c.slot()).status());
        var matches = candidates(data.template, P, Kind.DRIVE, SOUTH::equals, query);
        CityHarness.eq(List.of(new Candidate(SOUTH, 1)), matches);
        CityHarness.eq(true, owns(matches, SOUTH));
        CityHarness.eq(10022, world.calls);
        CityHarness.eq(List.of(), candidates(data.template, P, Kind.CPU, SOUTH::equals, query));
        world.unknown.add(P);
        CityHarness.eq(List.of(), candidates(data.template, P, Kind.DRIVE, SOUTH::equals, query));
        return matches.size();
    }

    // 完整地基无法相容。缩减城市实体表，保留真实主控、槽位、旋转和 441 格共用模块。
    static String overlap(Fixtures data) {
        Frame east = new Frame(new Pos(-3, 1, 0), Facing.EAST);
        var template = new CityTemplate(SOUTH.pos(), Map.of(SOUTH.pos(), "千机主控"),
                data.template.slots(), data.template.modules());
        TestWorld w = new TestWorld(data);
        w.install(1, Kind.DRIVE);
        w.blocks.keySet().retainAll(w.box(1));
        w.blocks.put(SOUTH.pos(), "千机主控");
        w.blocks.put(east.pos(), "千机主控");
        Map<Pos, Facing> frames = Map.of(SOUTH.pos(), SOUTH.facing(), east.pos(), east.facing());
        java.util.function.Supplier<List<Candidate>> scan = () -> candidates(template, P, Kind.DRIVE,
                f -> frames.get(f.pos()) == f.facing() && "千机主控".equals(w.blocks.get(f.pos())), c -> {
                    var v = new CityValidator(template, c.frame().pos(), c.frame().facing());
                    Set<Pos> allowed = w.box(1);
                    allowed.add(c.frame().pos());
                    BlockQuery guard = pos -> {
                        if (!allowed.remove(pos)) throw new AssertionError(pos);
                        String name = w.blocks.get(pos);
                        return name == null ? BlockQuery.Special.AIR : new BlockQuery.Block(name);
                    };
                    var status = new Status(v.checkCity(guard).status(), v.checkSlot(c.slot(), guard).status());
                    CityHarness.eq(0, allowed.size());
                    return status;
                });
        var both = scan.get();
        CityHarness.eq(List.of(new Candidate(SOUTH, 1), new Candidate(east, 11)), both);
        CityHarness.eq(both, scan.get());
        long owners = both.stream().filter(c -> owns(both, c.frame())).count();
        w.blocks.remove(east.pos());
        var one = scan.get();
        CityHarness.eq(true, owns(one, SOUTH));
        w.blocks.remove(SOUTH.pos());
        CityHarness.eq(List.of(), scan.get());
        return both.size() + "/" + owners + "/" + one.size();
    }

    static int conflicts(Fixtures data) {
        Set<Frame> checked = new HashSet<>();
        for (var row : data.rows.values()) {
            candidates(data.template, row.controller(), Kind.DRIVE, frame -> {
                if (frame.equals(SOUTH) || !checked.add(frame)) return false;
                var v = new CityValidator(data.template, frame.pos(), frame.facing());
                for (var e : data.city.entrySet()) {
                    String existing = data.city.get(v.toWorld(e.getKey()));
                    if (existing != null && !existing.equals(e.getValue())) return false;
                }
                throw new AssertionError("compatible " + frame);
            }, c -> { throw new AssertionError(c); });
        }
        return checked.size();
    }

    static String ledger(Fixtures data) {
        var counts = new EnumMap<CityPart, BuildLedger>(CityPart.class);
        data.city.forEach((p, symbol) -> {
            var part = CityPart.of(symbol);
            if (part == CityPart.CONTROLLER || part == CityPart.ACCESS_POINT) return;
            var before = counts.getOrDefault(part, BuildLedger.ZERO);
            CityHarness.eq(before, before.reserve().rollback());
            counts.put(part, before.reserve().commit());
        });
        int city = counts.values().stream().mapToInt(BuildLedger::placed).sum();
        counts.clear();
        var drive = data.template.modules().get(Kind.DRIVE);
        drive.cells().forEach((p, symbol) -> {
            if (drive.presets().contains(p) || AIR.equals(symbol)) return;
            var part = CityPart.of(symbol);
            var before = counts.getOrDefault(part, BuildLedger.ZERO);
            var failed = before.reserve();
            var restored = new BuildLedger(failed.withdrawn(), failed.placed(), failed.returned());
            CityHarness.eq(1, restored.pendingRefund());
            var paid = restored.refund().reserve().commit();
            CityHarness.eq(paid.placed(), paid.withdrawn() - paid.returned());
            counts.put(part, paid);
        });
        int placed = counts.values().stream().mapToInt(BuildLedger::placed).sum();
        CityHarness.eq(placed, counts.values().stream().mapToInt(BuildLedger::returned).sum());
        try {
            BuildLedger.ZERO.refund();
            throw new AssertionError("double refund accepted");
        } catch (IllegalArgumentException expected) {
            return city + "/" + placed + "/" + counts.values().stream().mapToInt(BuildLedger::pendingRefund).sum();
        }
    }

    static Path docs;

    static int resources() {
        try {
            Path root = docs.getParent().getParent().getParent().resolve("src/main/resources");
            Path folder = root.resolve("ae2addon/qianji_data");
            try (var files = Files.list(docs)) {
                for (Path file : files.toList()) CityHarness.eq(-1L, Files.mismatch(file, folder.resolve(file.getFileName())));
            }
            var names = new HashSet<String>();
            for (String line : Files.readAllLines(folder.resolve("materials.csv")).stream().skip(1).toList()) {
                names.add(canonical(line.split(",")[1]));
            }
            Set<String> ids = new HashSet<>();
            for (String name : names) {
                CityPart part = CityPart.of(name);
                CityHarness.eq(name, part.design());
                CityHarness.eq(true, ids.add(part.id()));
                CityHarness.eq(true, Files.exists(root.resolve("assets/ae2addon/blockstates/" + part.id() + ".json")));
            }
            CityHarness.eq(names.size(), CityPart.values().length);
            CityHarness.eq(CityPart.FRAME, CityPart.of("预置框架"));
            CityHarness.eq(CityPart.LINKER, CityPart.of("预置链接器"));
            return ids.size();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
