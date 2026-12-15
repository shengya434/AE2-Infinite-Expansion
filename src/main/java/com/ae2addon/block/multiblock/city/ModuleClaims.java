package com.ae2addon.block.multiblock.city;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static com.ae2addon.block.multiblock.city.CityValidator.*;

/** 倒推全部几何候选，再由调用方提供当前方块朝向和本轮校验结果。 */
public final class ModuleClaims {
    public static final Pos CONTROL = new Pos(0, 1, 3);
    public record Frame(Pos pos, Facing facing) {}
    public record Candidate(Frame frame, int slot) {}
    public record Status(CityStatus city, SlotStatus slot) {}

    @FunctionalInterface
    public interface Query {
        Status check(Candidate candidate);
    }

    private ModuleClaims() {}

    public static Pos toWorld(CityValidator city, CityTemplate.Slot slot, Pos local) {
        return city.toWorld(slot.toCity(local));
    }

    /** present 仅匹配实际存在且朝向正确的主控。每个命中的主控最多查询一次。 */
    public static List<Candidate> candidates(CityTemplate template, Pos module, CityTemplate.Kind kind,
                                              Predicate<Frame> present, Query query) {
        SlotStatus required = switch (kind) {
            case DRIVE -> SlotStatus.ATTACHED_DRIVE;
            case ASSEMBLER -> SlotStatus.ATTACHED_ASSEMBLER;
            case CPU -> SlotStatus.ATTACHED_CPU;
        };
        var slots = template.slots().keySet().stream().sorted().toList();
        var result = new ArrayList<Candidate>();
        for (Facing facing : Facing.values()) {
            for (int id : slots) {
                Pos local = template.slots().get(id).toCity(CONTROL);
                Frame frame = new Frame(module.minus(facing.rotate(local.minus(template.controller()))), facing);
                if (!present.test(frame)) continue;
                Candidate candidate = new Candidate(frame, id);
                Status status = query.check(candidate);
                if (status.city() == CityStatus.FORMED && status.slot() == required) result.add(candidate);
            }
        }
        return List.copyOf(result);
    }

    public static boolean owns(List<Candidate> matches, Frame frame) {
        return matches.size() == 1 && matches.get(0).frame().equals(frame);
    }
}
