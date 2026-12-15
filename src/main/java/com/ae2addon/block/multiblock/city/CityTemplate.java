package com.ae2addon.block.multiblock.city;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 不可变的空城与模块数据。controller 是城市本地主控，solids 只含城市实体，
 * slots 以全局槽号索引，modules 为每种模块提供同一完整盒子的局部坐标。
 */
public record CityTemplate(Pos controller, Map<Pos, String> solids,
                           Map<Integer, Slot> slots, Map<Kind, ModuleGrid> modules) {
    /** 模板留空气格和错块记录中的空气标记。 */
    public static final String AIR = "AIR";

    /** 声明顺序即模块诊断平手时的优先级。 */
    public enum Kind { DRIVE, ASSEMBLER, CPU }

    /** 已转至所在分区的城市本地中心 X/Z 与模块正面朝向。 */
    public record Slot(int centerX, int centerZ, Facing front) {
        public Slot {
            Objects.requireNonNull(front);
        }

        /** 将模块局部坐标放入城市，层号保持不变。 */
        public Pos toCity(Pos local) {
            Pos offset = front.rotate(local);
            return new Pos(centerX + offset.x(), offset.y(), centerZ + offset.z());
        }
    }

    /** cells 显式包含 AIR。预置位置由模板标注，普通同名方块不自动成为预置件。 */
    public record ModuleGrid(Map<Pos, String> cells, Set<Pos> presets) {
        public ModuleGrid {
            cells = normalized(cells);
            presets = Set.copyOf(presets);
            for (Pos p : presets) {
                if (AIR.equals(cells.getOrDefault(p, AIR))) {
                    throw new IllegalArgumentException("预置格缺少实体 " + p);
                }
            }
        }
    }

    public CityTemplate {
        solids = normalized(solids);
        if (!solids.containsKey(controller) || solids.containsValue(AIR)) {
            throw new IllegalArgumentException("空城实体表必须包含主控且不能含空气");
        }
        slots = Map.copyOf(slots);
        modules = Map.copyOf(modules);
        if (!modules.keySet().equals(Set.of(Kind.values()))) {
            throw new IllegalArgumentException("模块种类不完整");
        }
        ModuleGrid base = modules.get(Kind.DRIVE);
        for (ModuleGrid grid : modules.values()) {
            if (grid.cells().isEmpty() || !grid.cells().keySet().equals(base.cells().keySet())
                    || !grid.presets().equals(base.presets())) {
                throw new IllegalArgumentException("模块范围或预置位置不一致");
            }
            for (Pos p : base.presets()) {
                if (!base.cells().get(p).equals(grid.cells().get(p))) {
                    throw new IllegalArgumentException("预置方块不一致 " + p);
                }
            }
        }
    }

    /** 两组预置别名在模板与查询侧均按城市设计名称比较。 */
    public static String canonical(String name) {
        return switch (name) {
            case "预置框架" -> "框架构件";
            case "预置链接器" -> "千机链接器";
            default -> name;
        };
    }

    private static Map<Pos, String> normalized(Map<Pos, String> source) {
        Map<Pos, String> copy = new LinkedHashMap<>();
        source.forEach((pos, name) -> copy.put(Objects.requireNonNull(pos), canonical(name)));
        return Collections.unmodifiableMap(copy);
    }
}
