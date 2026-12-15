import com.ae2addon.block.multiblock.city.*;

import java.util.*;

import static com.ae2addon.block.multiblock.city.CityTemplate.*;
import static com.ae2addon.block.multiblock.city.CityValidator.*;

/** 以独立坐标公式摆放夹具。每次校验使用新的查询许可集合，相交的城市和槽位分开计数。 */
final class TestWorld {
    private final Fixtures data;
    private final Facing facing;
    private final Pos shift;
    private final Set<Pos> cityScope = new HashSet<>();
    final Map<Pos, String> blocks = new HashMap<>();
    final Set<Pos> unknown = new HashSet<>();
    final CityValidator validator;
    int calls;

    TestWorld(Fixtures data) {
        this(data, Facing.SOUTH, new Pos(0, 0, 0));
    }

    TestWorld(Fixtures data, Facing facing, Pos shift) {
        this.data = data;
        this.facing = facing;
        this.shift = shift;
        validator = new CityValidator(data.template, world(new Pos(0, 1, 6)), facing);
        data.city.forEach((p, name) -> blocks.put(world(p), name));
        cityScope.addAll(blocks.keySet());
    }

    Pos world(Pos p) {
        int x = p.x(), z = p.z();
        Pos rotated = switch (facing) {
            case SOUTH -> p;
            case EAST -> new Pos(z, p.y(), -x);
            case NORTH -> new Pos(-x, p.y(), -z);
            case WEST -> new Pos(-z, p.y(), x);
        };
        return rotated.plus(shift);
    }

    Pos at(int id, Pos local) {
        return world(data.reference(id, local));
    }

    void install(int id, Kind kind) {
        Fixtures.Grid grid = data.grids.get(kind);
        grid.cells().forEach((p, name) -> {
            if (!grid.presets().contains(p) && !AIR.equals(name)) {
                String existing = blocks.putIfAbsent(at(id, p), name);
                if (existing != null) throw new AssertionError("overlap " + p);
            }
        });
    }

    Set<Pos> box(int id) {
        Slot slot = data.rows.get(id).slot();
        Set<Pos> box = new HashSet<>();
        for (int y = 1; y <= 9; y++) {
            for (int z = slot.centerZ() - 3; z <= slot.centerZ() + 3; z++) {
                for (int x = slot.centerX() - 3; x <= slot.centerX() + 3; x++) {
                    box.add(world(new Pos(x, y, z)));
                }
            }
        }
        return box;
    }

    Result<CityStatus> city() {
        Guard guard = new Guard(cityScope);
        return guard.verify(validator.checkCity(guard), 9581);
    }

    Result<SlotStatus> slot(int id) {
        Guard guard = new Guard(box(id));
        return guard.verify(validator.checkSlot(id, guard), 441);
    }

    private final class Guard implements BlockQuery {
        private final Set<Pos> remaining;
        private final int expectedUnknown;
        private int count;

        Guard(Set<Pos> allowed) {
            remaining = new HashSet<>(allowed);
            expectedUnknown = (int) unknown.stream().filter(allowed::contains).count();
        }

        public Reading at(Pos world) {
            if (!remaining.remove(world)) throw new AssertionError("outside or repeated " + world);
            count++;
            if (unknown.contains(world)) return Special.UNKNOWN;
            String name = blocks.get(world);
            return name == null ? Special.AIR : new Block(name);
        }

        <S extends Enum<S>> Result<S> verify(Result<S> result, int expected) {
            if (!remaining.isEmpty() || count != expected) {
                throw new AssertionError("queries " + count + "/" + expected + ", missed " + remaining.size());
            }
            calls += count;
            CityHarness.eq(expectedUnknown, result.unknownCount());
            Pos controller = world(new Pos(0, 1, 6));
            for (Mismatch error : result.errors()) {
                Pos delta = error.world().minus(controller);
                int x = delta.x(), y = delta.y() + 1, z = delta.z();
                CityHarness.eq(Map.of(
                        Facing.SOUTH, new Pos(x, y, z + 6),
                        Facing.EAST, new Pos(-z, y, x + 6),
                        Facing.NORTH, new Pos(-x, y, 6 - z),
                        Facing.WEST, new Pos(z, y, 6 - x)), error.localByFacing());
                if (unknown.contains(error.world())) throw new AssertionError("unknown reported as mismatch");
            }
            return result;
        }
    }
}
