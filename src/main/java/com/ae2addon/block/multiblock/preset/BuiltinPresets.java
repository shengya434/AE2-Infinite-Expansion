package com.ae2addon.block.multiblock.preset;

import com.ae2addon.block.multiblock.city.Pos;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class BuiltinPresets {
    public static final String EXPANDED = "/data/ae2addon/integrated_cpu_structure.txt";
    public static final String NOEXPAND = "/data/ae2addon/integrated_cpu_structure_noexpand.txt";

    private BuiltinPresets() {}

    // 按家族懒加载，独立整机不依赖其他家族的资源。
    private static final Map<ClassicFamily, List<PresetTemplate>> FAMILIES = new EnumMap<>(ClassicFamily.class);
    private static final Map<String, PresetTemplate> CPU_VARIANTS = new HashMap<>();

    /** 搭建和预览允许单独读一份，另一份损坏时仍能取得默认模板。 */
    public static synchronized PresetTemplate cpu(String path) {
        return CPU_VARIANTS.computeIfAbsent(path, resource -> switch (resource) {
            case EXPANDED -> loadCpu(resource, "classic_integrated_cpu_expanded", "集成型 CPU（含拓展）");
            case NOEXPAND -> loadCpu(resource, "classic_integrated_cpu_noexpand", "集成型 CPU（无拓展）");
            default -> throw new IllegalArgumentException("未知结构定义资源: " + resource);
        });
    }

    public static synchronized List<PresetTemplate> family(ClassicFamily family) {
        return FAMILIES.computeIfAbsent(family, key -> switch (key) {
            case INTEGRATED_CPU -> List.of(cpu(EXPANDED), cpu(NOEXPAND));
            case QIANJI -> List.of(new PresetTemplate("classic_qianji", key, key.displayName(),
                    3, 3, 3, new Pos(1, 1, 0),
                    Map.of('n', List.of("minecraft:netherite_block"), 'e', List.of("minecraft:dragon_egg")),
                    List.of("nnn", "nnn", "nnn",
                            "nnn", "nen", "nnn",
                            "nnn", "nnn", "nnn")));
            case INFINITE_DRIVE -> List.of(new PresetTemplate("classic_infinite_drive", key, key.displayName(),
                    5, 5, 5, new Pos(2, 0, 4),
                    Map.of('g', List.of("minecraft:gray_concrete"), 'l', List.of("minecraft:light_gray_concrete"),
                            'd', List.of("ae2:drive"), '_', List.of(PresetTemplate.AIR)),
                    List.of("ggggg", "ggggg", "ggggg", "ggggg", "ggggg",
                            "ggggg", "g_l_g", "g_l_g", "g_l_g", "g_l_g",
                            "ggggg", "glllg", "gldlg", "glllg", "glllg",
                            "ggggg", "g_l_g", "g_l_g", "g_l_g", "g_l_g",
                            "ggggg", "ggggg", "ggggg", "ggggg", "ggggg")));
        });
    }

    public static List<PresetTemplate> all() {
        return List.of(ClassicFamily.values()).stream().flatMap(f -> family(f).stream()).toList();
    }

    public static PresetTemplate byId(String id) {
        return all().stream().filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知预设 " + id));
    }

    static PresetTemplate loadCpu(String path, String id, String name) {
        return parseCpu(path, id, name, BuiltinPresets.class.getResourceAsStream(path));
    }

    static PresetTemplate parseCpu(String path, String id, String name, InputStream input) {
        if (input == null) throw new IllegalStateException("找不到结构定义资源: " + path);
        int lineNumber = 0;
        try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            Pos size = null, core = null;
            var groups = new HashMap<Character, List<String>>();
            var rows = new ArrayList<String>();
            boolean layers = false;
            String raw;
            while ((raw = reader.readLine()) != null) {
                lineNumber++;
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                if (line.startsWith("size ")) {
                    if (size != null) throw new IllegalArgumentException("重复 size");
                    size = triple(line);
                } else if (line.startsWith("core ")) {
                    if (core != null) throw new IllegalArgumentException("重复 core");
                    core = triple(line);
                } else if (line.startsWith("block ")) {
                    String[] parts = line.split("\\s+", 3);
                    if (parts.length != 3 || parts[1].length() != 1 || ".~".contains(parts[1])) {
                        throw new IllegalArgumentException("无效符号声明 " + line);
                    }
                    var blocks = new ArrayList<String>();
                    for (String item : parts[2].split(",", -1)) {
                        String block = item.trim();
                        if (!block.contains(":")) block = "minecraft:" + block;
                        if (!block.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                            throw new IllegalArgumentException("无效方块 id " + block);
                        }
                        blocks.add(block);
                    }
                    if (groups.put(parts[1].charAt(0), blocks) != null) {
                        throw new IllegalArgumentException("重复符号 " + parts[1]);
                    }
                } else if (line.equals("layers")) {
                    if (layers) throw new IllegalArgumentException("重复 layers");
                    layers = true;
                } else if (line.startsWith("layer ") || line.startsWith("ignore ")) {
                    // 层号与忽略格说明不参与排序和判定。
                    continue;
                } else if (layers) {
                    rows.add(line.replace(' ', '.'));
                } else {
                    throw new IllegalArgumentException("未知声明 " + line);
                }
            }
            if (size == null || core == null) throw new IllegalArgumentException("缺少 size/core");
            return new PresetTemplate(id, ClassicFamily.INTEGRATED_CPU, name,
                    size.x(), size.y(), size.z(), core, groups, rows);
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("结构定义错误 " + path + " (行 " + lineNumber + "): " + e.getMessage(), e);
        }
    }

    private static Pos triple(String line) {
        String[] parts = line.split("\\s+");
        if (parts.length != 4) throw new IllegalArgumentException("需要三个整数 " + line);
        return new Pos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
    }
}
