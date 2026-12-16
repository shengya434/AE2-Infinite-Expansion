package com.ae2addon.block.multiblock.preset;

import com.ae2addon.block.multiblock.city.Pos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 完整网格用于诊断，稀疏计划按旧链的 y、z、x 顺序遍历。 */
public final class PresetTemplate {
    public static final String AIR = "minecraft:air";
    private static final Map<String, List<String>> REPLACEMENTS = Map.of(
            "ae2addon:assembler_core", List.of("ae2:smooth_sky_stone_block"));

    public record Cell(Pos local, List<String> accepted) {
        public boolean requiresAir() {
            return AIR.equals(accepted.get(0));
        }
    }

    private final String id;
    private final ClassicFamily family;
    private final String displayName;
    private final int width, height, depth;
    private final Pos coreOffset;
    private final List<String> rows;
    private final Map<Character, List<String>> declared;
    private final Map<Character, List<String>> groups;
    private final List<Cell> checks;
    private final List<Cell> planCells;

    PresetTemplate(String id, ClassicFamily family, String displayName, int width, int height, int depth,
                   Pos coreOffset, Map<Character, List<String>> palette, List<String> rows) {
        this.id = id;
        this.family = family;
        this.displayName = displayName;
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.coreOffset = coreOffset;
        this.rows = List.copyOf(rows);
        if (width <= 0 || height <= 0 || depth <= 0 || !contains(coreOffset)
                || rows.size() != (long) height * depth) {
            throw new IllegalArgumentException("size/core 或行数错误，实际行数 " + rows.size());
        }

        // 旧搭建器先尝试资源声明的方块，再追加替代品。保留原组以免改变取料顺序。
        var raw = new HashMap<Character, List<String>>();
        var expanded = new HashMap<Character, List<String>>();
        palette.forEach((symbol, ids) -> {
            raw.put(symbol, List.copyOf(ids));
            var accepted = new ArrayList<>(ids);
            for (String block : ids) accepted.addAll(replacementsOf(block));
            expanded.put(symbol, List.copyOf(accepted));
        });
        declared = Map.copyOf(raw);
        groups = Map.copyOf(expanded);

        var cells = new ArrayList<Cell>();
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < depth; z++) {
                String row = rows.get(y * depth + z);
                if (row.length() != width) {
                    throw new IllegalArgumentException("行宽错误 y=" + y + " z=" + z);
                }
                for (int x = 0; x < width; x++) {
                    char symbol = row.charAt(x);
                    if (symbol == '.' || symbol == '~') continue;
                    var accepted = groups.get(symbol);
                    if (accepted == null || accepted.isEmpty()) {
                        throw new IllegalArgumentException("未定义符号 " + symbol);
                    }
                    Pos local = new Pos(x, y, z);
                    if (!local.equals(coreOffset)) cells.add(new Cell(local, accepted));
                }
            }
        }
        checks = List.copyOf(cells);
        planCells = checks.stream().filter(cell -> !cell.requiresAir()).toList();
        if (planCells.isEmpty()) throw new IllegalArgumentException("模板没有实体格");
    }

    public static List<String> replacementsOf(String id) {
        return REPLACEMENTS.getOrDefault(id, List.of());
    }

    public String id() { return id; }
    public ClassicFamily family() { return family; }
    public String displayName() { return displayName; }
    public int width() { return width; }
    public int height() { return height; }
    public int depth() { return depth; }
    public Pos coreOffset() { return coreOffset; }
    public List<String> rows() { return rows; }
    public Map<Character, List<String>> declared() { return declared; }
    public Map<Character, List<String>> groups() { return groups; }
    public List<Cell> planCells() { return planCells; }
    public List<Cell> checks() { return checks; }

    public boolean contains(Pos p) {
        return p.x() >= 0 && p.x() < width && p.y() >= 0 && p.y() < height && p.z() >= 0 && p.z() < depth;
    }

    public char symbolAt(int x, int y, int z) {
        return rows.get(y * depth + z).charAt(x);
    }
}
