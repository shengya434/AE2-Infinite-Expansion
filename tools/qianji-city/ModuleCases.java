import com.ae2addon.block.multiblock.city.*;
import com.ae2addon.block.multiblock.module.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

import static com.ae2addon.block.multiblock.city.CityTemplate.*;
import static com.ae2addon.block.multiblock.city.CityValidator.*;
import static com.ae2addon.block.multiblock.city.ModuleClaims.*;
import static com.ae2addon.block.multiblock.module.ModuleKind.*;

final class ModuleCases {
    static String site(Fixtures data, Kind kind) {
        var grid = data.grids.get(kind);
        var row = data.rows.get(3);
        CityHarness.eq(new Pos(29, 1, 8), row.controller());
        int placed = 0;
        int directions = 0;
        for (var facing : Facing.values()) {
            var w = new TestWorld(data, facing, new Pos(-100, 64, 201));
            var controller = toWorld(w.validator, row.slot(), new Pos(0, 1, 3));
            CityHarness.eq(w.world(row.controller()), controller);
            CityHarness.eq(w.world(row.linker()), toWorld(w.validator, row.slot(), new Pos(2, 1, -2)));
            int before = w.blocks.size();
            w.install(3, kind);
            placed = w.blocks.size() - before;
            CityHarness.eq(kind == Kind.ASSEMBLER ? 92 : 113, placed);
            CityHarness.eq(grid.cells().get(CONTROL), w.blocks.get(controller));
            CityHarness.eq(kind, SlotKinds.attached(w.slot(3).status()));
            CityHarness.eq(441, w.calls);
            w.blocks.remove(w.world(row.linker()));
            var broken = w.slot(3);
            CityHarness.eq(SlotStatus.INVALID, broken.status());
            CityHarness.eq(w.world(row.linker()), broken.errors().get(0).world());
            directions++;
        }
        return grid.cells().size() + "/" + grid.presets().size() + "/" + placed + "/" + directions;
    }

    static String mixed(Fixtures data) {
        var w = new TestWorld(data);
        var cluster = new ModuleCluster(new BlockPos(0, 1, 6), 36);
        for (int id = 1; id <= 36; id++) {
            var expected = Kind.values()[(id - 1) % 3];
            w.install(id, expected);
            var actual = SlotKinds.attached(w.slot(id).status());
            CityHarness.eq(expected, actual);
            ModuleKind type = switch (actual) {
                case DRIVE -> INFINITE_DRIVE;
                case ASSEMBLER -> ASSEMBLER_CORE;
                case CPU -> INTEGRATED_CPU;
            };
            var p = w.at(id, CONTROL);
            var module = new Member(new BlockPos(p.x(), p.y(), p.z()), type);
            CityHarness.eq(ModuleAttachResult.ATTACHED, cluster.add(module));
            CityHarness.eq((id + 2) / 3, cluster.countOf(type));
        }
        CityHarness.eq(CityStatus.FORMED, w.city().status());
        CityHarness.eq(false, cluster.canAcceptMore());
        var counts = cluster.countOf(INFINITE_DRIVE) + "/" + cluster.countOf(ASSEMBLER_CORE)
                + "/" + cluster.countOf(INTEGRATED_CPU);
        cluster.remove(cluster.modules().stream().filter(m -> m.moduleKind() == INTEGRATED_CPU)
                .findFirst().orElseThrow(), DetachReason.SERVER_UNLOAD);
        CityHarness.eq(11, cluster.countOf(INTEGRATED_CPU));
        CityHarness.eq(12, cluster.countOf(ASSEMBLER_CORE));
        return counts;
    }

    // 与 20 相同的缩小地基，两个候选都使用真实槽位和完整模块。
    static String overlap(Fixtures data, Kind kind) {
        var south = new Frame(new Pos(0, 1, 6), Facing.SOUTH);
        var east = new Frame(new Pos(-3, 1, 0), Facing.EAST);
        var template = new CityTemplate(south.pos(), Map.of(south.pos(), "千机主控"),
                data.template.slots(), data.template.modules());
        var w = new TestWorld(data);
        w.install(1, kind);
        w.blocks.keySet().retainAll(w.box(1));
        for (var frame : List.of(south, east)) w.blocks.put(frame.pos(), "千机主控");
        BlockQuery query = p -> w.blocks.containsKey(p)
                ? new BlockQuery.Block(w.blocks.get(p)) : BlockQuery.Special.AIR;
        java.util.function.Supplier<List<Candidate>> scan = () -> candidates(template, w.at(1, CONTROL), kind,
                f -> (south.equals(f) || east.equals(f)) && w.blocks.containsKey(f.pos()), candidate -> {
                    var f = candidate.frame();
                    var city = new CityValidator(template, f.pos(), f.facing());
                    return new Status(city.checkCity(query).status(), city.checkSlot(candidate.slot(), query).status());
                });
        var both = scan.get();
        CityHarness.eq(List.of(new Candidate(south, 1), new Candidate(east, 11)), both);
        long owners = both.stream().filter(c -> owns(both, c.frame())).count();
        w.blocks.remove(east.pos());
        var one = scan.get();
        CityHarness.eq(true, owns(one, south));
        return both.size() + "/" + owners + "/" + one.size();
    }

    private static final class Member implements IMultiblockModule {
        private final BlockPos pos;
        private final ModuleKind kind;
        private ModuleCluster owner;

        Member(BlockPos pos, ModuleKind kind) { this.pos = pos; this.kind = kind; }
        public BlockPos modulePos() { return pos; }
        public ModuleKind moduleKind() { return kind; }
        public ModuleCluster cluster() { return owner; }
        public void bindCluster(ModuleCluster cluster) { owner = cluster; }
        public boolean isModuleFormed() { return owner != null; }
        public Set<ModuleCapability> capabilities() { return Set.of(); }
        public Set<Direction> attachFaces() { return Set.of(); }
        public ModuleFootprint footprint() { throw new AssertionError(); }
        public ModuleAttachResult validateAsModule(ServerLevel level) { throw new AssertionError(); }
        public void onAttachedToFrame(ModuleCluster cluster) { CityHarness.eq(cluster, owner); }
        public void onDetachedFromFrame(DetachReason reason) { CityHarness.eq(null, owner); }
    }
}
