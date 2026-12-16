package com.ae2addon.block.multiblock.preset;

import com.ae2addon.block.multiblock.city.Facing;
import com.ae2addon.block.multiblock.city.Pos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PresetMatcher {
    private static final List<Facing> ORDER = List.of(Facing.SOUTH, Facing.WEST, Facing.NORTH, Facing.EAST);

    private PresetMatcher() {}

    @FunctionalInterface
    public interface BlockIdQuery {
        String blockId(int x, int y, int z);
    }

    public record Match(PresetTemplate template, Facing body, Facing front, List<Pos> toConsume) {
        public String presetId() { return template.id(); }
        public ClassicFamily family() { return template.family(); }
        public List<PresetTemplate.Cell> localCells() { return template.planCells(); }
    }

    public record Local(Pos pos, boolean inBounds, char symbol, List<String> expected) {}

    public record Problem(Facing body, Pos world, List<String> expected, String actual,
                          Map<Facing, Local> orientations) {}

    /** 全部失败时保留最后朝向的首错，以及旧千机和驱动器提示用的南向首错。 */
    public record Result(PresetTemplate template, Match match, List<Problem> problems, List<Problem> southProblems) {}

    public static Result match(ClassicFamily family, Pos core, BlockIdQuery query) {
        return matchAny(BuiltinPresets.family(family), core, query);
    }

    static Result matchAny(List<PresetTemplate> templates, Pos core, BlockIdQuery query) {
        PresetTemplate last = templates.get(templates.size() - 1);
        List<Problem> problems = List.of(), south = List.of();
        for (PresetTemplate template : templates) {
            orientations:
            for (Facing body : ORDER) {
                var consume = new ArrayList<Pos>();
                for (var cell : template.checks()) {
                    Pos world = core.plus(body.rotate(cell.local().minus(template.coreOffset())));
                    String actual = query.blockId(world.x(), world.y(), world.z());
                    if (actual == null || !cell.accepted().contains(actual)) {
                        if (template == last && (body == Facing.EAST ||
                                (body == Facing.SOUTH && template.family() != ClassicFamily.INTEGRATED_CPU))) {
                            var problem = new Problem(body, world, cell.accepted(), actual,
                                    describeAllOrientations(template, core, world));
                            if (body == Facing.SOUTH) south = List.of(problem);
                            else problems = List.of(problem);
                        }
                        continue orientations;
                    }
                    if (!cell.requiresAir()) consume.add(world);
                }
                Facing front = frontFor(body, template.depth(), template.coreOffset().z());
                return new Result(template, new Match(template, body, front, List.copyOf(consume)), List.of(), List.of());
            }
        }
        return new Result(last, null, problems, south);
    }

    public static Facing frontFor(Facing body, int depth, int coreZ) {
        if (coreZ * 2 >= depth) return body;
        return switch (body) {
            case SOUTH -> Facing.NORTH;
            case NORTH -> Facing.SOUTH;
            case WEST -> Facing.EAST;
            case EAST -> Facing.WEST;
        };
    }

    public static Map<Facing, Local> describeAllOrientations(PresetTemplate template, Pos core, Pos world) {
        var result = new LinkedHashMap<Facing, Local>();
        for (Facing facing : ORDER) {
            Pos local = template.coreOffset().plus(facing.inverse(world.minus(core)));
            boolean inside = template.contains(local);
            char symbol = inside ? template.symbolAt(local.x(), local.y(), local.z()) : '.';
            result.put(facing, new Local(local, inside, symbol, template.groups().getOrDefault(symbol, List.of())));
        }
        return Collections.unmodifiableMap(result);
    }
}
