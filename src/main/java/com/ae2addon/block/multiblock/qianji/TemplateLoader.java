package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.block.multiblock.city.*;
import com.google.gson.JsonParser;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.ae2addon.block.multiblock.city.CityTemplate.*;

/** 只从模组资源解析模板，不查询世界或注册表。 */
public final class TemplateLoader {
    private TemplateLoader() {}
    private static BufferedReader open(String file) {
        var in = TemplateLoader.class.getResourceAsStream("/ae2addon/qianji_data/" + file);
        return new BufferedReader(new InputStreamReader(Objects.requireNonNull(in, file), StandardCharsets.UTF_8));
    }

    private static List<String[]> csv(String name) throws IOException {
        try (var reader = open(name)) {
            return reader.lines().skip(1).map(line -> line.split(",", -1)).toList();
        }
    }

    public static CityTemplate load() {
        try {
            Map<Pos, String> solids = new LinkedHashMap<>();
            for (String[] row : csv("city.csv")) {
                Pos pos = new Pos(Integer.parseInt(row[0]), Integer.parseInt(row[1]), Integer.parseInt(row[2]));
                if (solids.put(pos, CityPart.of(row[3]).design()) != null) throw new IOException(row[3]);
            }
            Map<Integer, Slot> slots = new TreeMap<>();
            for (String[] row : csv("slots.csv")) {
                Facing facing = switch (row[3]) {
                    case "南" -> Facing.SOUTH;
                    case "东" -> Facing.EAST;
                    case "北" -> Facing.NORTH;
                    case "西" -> Facing.WEST;
                    default -> throw new IOException(row[3]);
                };
                slots.put(Integer.parseInt(row[0]), new Slot(Integer.parseInt(row[4]), Integer.parseInt(row[5]), facing));
            }
            if (solids.size() != 9581 || slots.size() != 36) throw new IOException("Incomplete city");
            Map<Kind, ModuleGrid> grids = new EnumMap<>(Kind.class);
            for (Kind kind : Kind.values()) grids.put(kind, grid(kind));
            return new CityTemplate(new Pos(0, 1, 6), solids, slots, grids);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ModuleGrid grid(Kind kind) throws IOException {
        try (var reader = open(kind.name().toLowerCase(Locale.ROOT) + ".json")) {
            var json = JsonParser.parseReader(reader).getAsJsonObject();
            var legend = json.getAsJsonObject("legend");
            Set<String> codes = new HashSet<>();
            json.getAsJsonArray("preset_codes").forEach(code -> codes.add(code.getAsString()));
            Map<Pos, String> cells = new LinkedHashMap<>();
            Set<Pos> presets = new HashSet<>();
            for (var layer : json.getAsJsonArray("layers")) {
                int y = layer.getAsJsonObject().get("y").getAsInt();
                int z = -3;
                for (var row : layer.getAsJsonObject().getAsJsonArray("rows")) {
                    String line = row.getAsString();
                    for (int x = 0; x < line.length(); x++) {
                        Pos pos = new Pos(x - 3, y, z);
                        String code = line.substring(x, x + 1);
                        if (codes.contains(code)) presets.add(pos);
                        cells.put(pos, ".".equals(code) ? AIR : CityPart.of(legend.get(code).getAsString()).design());
                    }
                    z++;
                }
            }
            if (cells.size() != 441 || presets.size() != 76) throw new IOException(kind.name());
            return new ModuleGrid(cells, presets);
        }
    }
}
