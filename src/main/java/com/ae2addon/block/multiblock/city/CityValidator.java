package com.ae2addon.block.multiblock.city;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 固定一次主控位置和朝向，城市与各槽独立校验，不缓存查询结果。 */
public final class CityValidator {
    public enum CityStatus { FORMED, INVALID, PENDING }
    public enum SlotStatus { EMPTY, ATTACHED_DRIVE, ATTACHED_ASSEMBLER, ATTACHED_CPU, INVALID, PENDING }

    /** localByFacing 固定主控世界坐标，分别给出四种假设朝向下的城市局部坐标。 */
    public record Mismatch(Pos world, String expected, String actual, Map<Facing, Pos> localByFacing) {
        public Mismatch {
            localByFacing = Map.copyOf(localByFacing);
        }
    }

    /** 错块按世界 Y、Z、X 升序排列，未知只计入 unknownCount。 */
    public record Result<S extends Enum<S>>(S status, List<Mismatch> errors, int unknownCount) {
        public Result {
            errors = errors.stream().sorted(Comparator
                    .comparingInt((Mismatch m) -> m.world().y())
                    .thenComparingInt(m -> m.world().z())
                    .thenComparingInt(m -> m.world().x())).toList();
        }
    }

    private final CityTemplate template;
    private final Pos controllerWorld;
    private final Facing facing;
    private final Pos origin;

    /** 按主控对齐城市，平移量为主控世界坐标减去旋转后的主控局部坐标。 */
    public CityValidator(CityTemplate template, Pos controllerWorld, Facing facing) {
        this.template = template;
        this.controllerWorld = controllerWorld;
        this.facing = facing;
        this.origin = controllerWorld.minus(facing.rotate(template.controller()));
    }

    /** 城市局部坐标转到当前世界。 */
    public Pos toWorld(Pos city) {
        return facing.rotate(city).plus(origin);
    }

    /** 固定主控世界坐标反算城市本地坐标，等价于先扣除候选朝向的平移再逆旋转。 */
    public Pos toLocal(Pos world, Facing candidate) {
        return candidate.inverse(world.minus(controllerWorld)).plus(template.controller());
    }

    private Mismatch mismatch(Pos world, String expected, String actual) {
        Map<Facing, Pos> locals = new EnumMap<>(Facing.class);
        for (Facing candidate : Facing.values()) {
            locals.put(candidate, toLocal(world, candidate));
        }
        return new Mismatch(world, expected, actual, locals);
    }

    private static String knownName(BlockQuery.Reading reading) {
        if (reading == BlockQuery.Special.AIR) return CityTemplate.AIR;
        return ((BlockQuery.Block) reading).name();
    }

    /** 仅查询空城实体表，每格一次。确定错误优先于未知，完整时返回 FORMED。 */
    public Result<CityStatus> checkCity(BlockQuery query) {
        List<Mismatch> errors = new ArrayList<>();
        int unknown = 0;
        for (var entry : template.solids().entrySet()) {
            Pos world = toWorld(entry.getKey());
            BlockQuery.Reading reading = query.at(world);
            if (reading == BlockQuery.Special.UNKNOWN) {
                unknown++;
            } else {
                String actual = knownName(reading);
                if (!entry.getValue().equals(CityTemplate.canonical(actual))) {
                    errors.add(mismatch(world, entry.getValue(), actual));
                }
            }
        }
        CityStatus status = !errors.isEmpty() ? CityStatus.INVALID
                : unknown > 0 ? CityStatus.PENDING : CityStatus.FORMED;
        return new Result<>(status, errors, unknown);
    }

    private record Sample(Pos local, Pos world, String actual) {
        boolean matches(String expected) {
            return expected.equals(CityTemplate.canonical(actual));
        }
    }

    /**
     * 仅读取指定槽的完整盒子一次。预置诊断与非预置诊断合并。
     * 已知非预置实体均未命中时按空槽比较，否则选已知错块最少的模块。
     * 有错误返回 INVALID，无错误但有未知返回 PENDING。未定义槽号在查询前抛出异常。
     */
    public Result<SlotStatus> checkSlot(int number, BlockQuery query) {
        CityTemplate.Slot slot = template.slots().get(number);
        if (slot == null) {
            throw new IllegalArgumentException("未定义槽号 " + number);
        }
        var base = template.modules().get(CityTemplate.Kind.DRIVE);
        List<Mismatch> errors = new ArrayList<>();
        List<Sample> known = new ArrayList<>(base.cells().size());
        int unknown = 0;
        for (var entry : base.cells().entrySet()) {
            Pos local = entry.getKey();
            Pos world = toWorld(slot.toCity(local));
            BlockQuery.Reading reading = query.at(world);
            if (reading == BlockQuery.Special.UNKNOWN) {
                unknown++;
                continue;
            }
            Sample sample = new Sample(local, world, knownName(reading));
            if (!base.presets().contains(local)) {
                known.add(sample);
            } else if (!sample.matches(entry.getValue())) {
                errors.add(mismatch(world, entry.getValue(), sample.actual()));
            }
        }

        CityTemplate.Kind best = closestModule(known);
        var grid = best == null ? null : template.modules().get(best);
        for (Sample sample : known) {
            String expected = grid == null ? CityTemplate.AIR : grid.cells().get(sample.local());
            if (!sample.matches(expected)) {
                errors.add(mismatch(sample.world(), expected, sample.actual()));
            }
        }
        SlotStatus status;
        if (!errors.isEmpty()) {
            status = SlotStatus.INVALID;
        } else if (unknown > 0) {
            status = SlotStatus.PENDING;
        } else if (best == null) {
            status = SlotStatus.EMPTY;
        } else {
            status = switch (best) {
                case DRIVE -> SlotStatus.ATTACHED_DRIVE;
                case ASSEMBLER -> SlotStatus.ATTACHED_ASSEMBLER;
                case CPU -> SlotStatus.ATTACHED_CPU;
            };
        }
        return new Result<>(status, errors, unknown);
    }

    /** 返回 null 表示没有实体在对应位置命中任何模块，使用空槽诊断。 */
    private CityTemplate.Kind closestModule(List<Sample> known) {
        CityTemplate.Kind best = null;
        int minimum = Integer.MAX_VALUE;
        boolean hit = false;
        for (var kind : CityTemplate.Kind.values()) {
            Map<Pos, String> cells = template.modules().get(kind).cells();
            int count = 0;
            for (Sample sample : known) {
                String expected = cells.get(sample.local());
                if (!sample.matches(expected)) {
                    count++;
                } else if (!CityTemplate.AIR.equals(expected)) {
                    hit = true;
                }
            }
            if (count < minimum) {
                minimum = count;
                best = kind;
            }
        }
        return hit ? best : null;
    }
}
