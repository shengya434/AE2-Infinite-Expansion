import com.ae2addon.block.multiblock.city.CityTemplate;
import com.ae2addon.block.multiblock.city.Facing;
import com.ae2addon.block.multiblock.city.Pos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static com.ae2addon.block.multiblock.city.CityTemplate.*;

final class Fixtures {
    record Row(String district, int index, Slot slot, Pos controller, Pos linker) {}
    record Grid(Pos size, Map<Pos, String> cells, Set<Pos> presets) {
        Pos find(String name) {
            return unique(cells, name);
        }
    }

    final Map<Pos, String> city = new LinkedHashMap<>();
    final Map<String, Map<String, Integer>> materials = new HashMap<>();
    final Map<Integer, Row> rows = new LinkedHashMap<>();
    final Map<Kind, Grid> grids = new EnumMap<>(Kind.class);
    final Grid tower;
    final CityTemplate template;

    Fixtures(Path data, Path decoded) throws IOException {
        for (String[] f : csv(data, "city", 4)) {
            put(city, new Pos(num(f[0]), num(f[1]), num(f[2])), f[3]);
        }
        for (String[] f : csv(data, "materials", 3)) {
            put(materials.computeIfAbsent(f[0], key -> new HashMap<>()), f[1], num(f[2]));
        }
        Map<Integer, Slot> slots = new HashMap<>();
        for (String[] f : csv(data, "slots", 10)) {
            Facing front = switch (f[3]) {
                case "南" -> Facing.SOUTH;
                case "东" -> Facing.EAST;
                case "北" -> Facing.NORTH;
                case "西" -> Facing.WEST;
                default -> throw new IllegalArgumentException(f[3]);
            };
            Slot slot = new Slot(num(f[4]), num(f[5]), front);
            int id = num(f[0]);
            put(rows, id, new Row(f[1], num(f[2]), slot,
                    new Pos(num(f[6]), 1, num(f[7])), new Pos(num(f[8]), 1, num(f[9]))));
            slots.put(id, slot);
        }
        tower = grid(decoded.resolve("tower.grid"));
        Map<Kind, ModuleGrid> modules = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            Grid g = grid(decoded.resolve(kind.name().toLowerCase(Locale.ROOT) + ".grid"));
            grids.put(kind, g);
            modules.put(kind, new ModuleGrid(g.cells(), g.presets()));
        }
        template = new CityTemplate(unique(city, "千机主控"), city, slots, modules);
    }

    private static int num(String text) {
        return Integer.parseInt(text);
    }

    private static <K, V> void put(Map<K, V> map, K key, V value) {
        if (map.putIfAbsent(key, value) != null) {
            throw new IllegalArgumentException("duplicate " + key);
        }
    }

    private static Pos unique(Map<Pos, String> cells, String name) {
        var matches = cells.entrySet().stream().filter(e -> name.equals(e.getValue())).toList();
        if (matches.size() != 1) throw new IllegalArgumentException(name + " x " + matches.size());
        return matches.get(0).getKey();
    }

    // 三份 CSV 均无引号、字段内逗号或多行字段。
    private static List<String[]> csv(Path data, String name, int width) throws IOException {
        List<String> lines = Files.readAllLines(data.resolve(name + ".csv"));
        if (!lines.get(0).startsWith("\uFEFF")) throw new IOException(name + " missing BOM");
        List<String[]> rows = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] fields = line.split(",", -1);
            if (fields.length != width) throw new IOException(line);
            rows.add(fields);
        }
        return rows;
    }

    // run.ps1 只解码 JSON。坐标、预置掩码、方块名与每层实体数在此由原始行还原。
    private static Grid grid(Path file) throws IOException {
        Iterator<String> lines = Files.readAllLines(file).iterator();
        String[] dims = lines.next().split("\t");
        Pos size = new Pos(num(dims[0]), num(dims[1]), num(dims[2]));
        Map<String, String> legend = new HashMap<>();
        Set<String> codes = new HashSet<>();
        Set<Pos> presets = new HashSet<>();
        Map<Pos, String> cells = new LinkedHashMap<>();
        int layers = 0;
        while (lines.hasNext()) {
            String[] f = lines.next().split("\t");
            if ("legend".equals(f[0])) {
                put(legend, f[1], f[2]);
                if (Boolean.parseBoolean(f[3])) codes.add(f[1]);
                continue;
            }
            if (!"layer".equals(f[0]) || num(f[1]) != ++layers) throw new IOException("layer " + file);
            int solids = 0;
            for (int row = 0; row < size.z(); row++) {
                String line = lines.next();
                if (line.length() != size.x()) throw new IOException(line);
                for (int col = 0; col < size.x(); col++) {
                    String code = line.substring(col, col + 1);
                    if ("_".equals(code)) continue;
                    Pos local = new Pos(col - size.x() / 2, layers, row - size.z() / 2);
                    String name = ".".equals(code) ? AIR : Objects.requireNonNull(legend.get(code), code);
                    put(cells, local, name);
                    if (codes.contains(code)) presets.add(local);
                    if (!AIR.equals(name)) solids++;
                }
            }
            if (solids != num(f[2])) throw new IOException(file + " layer count " + layers);
        }
        if (layers != size.y()) throw new IOException("height " + file);
        return new Grid(size, cells, presets);
    }

    // 独立参照：先取同区内编号的东南中心，再做分区旋转，不调用 Slot.toCity。
    Pos reference(int id, Pos p) {
        Row row = rows.get(id);
        Slot se = rows.get(row.index()).slot();
        int a = se.centerX() - p.x(), b = se.centerZ() - p.z();
        return switch (row.district()) {
            case "东南" -> new Pos(a, p.y(), b);
            case "西南" -> new Pos(-b, p.y(), a);
            case "西北" -> new Pos(-a, p.y(), -b);
            case "东北" -> new Pos(b, p.y(), -a);
            default -> throw new IllegalArgumentException(row.district());
        };
    }
}
