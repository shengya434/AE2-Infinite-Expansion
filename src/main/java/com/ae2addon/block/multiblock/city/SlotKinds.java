package com.ae2addon.block.multiblock.city;

import com.ae2addon.block.multiblock.city.CityTemplate.Kind;
import com.ae2addon.block.multiblock.city.CityValidator.SlotStatus;

/** 已通过完整盒子校验的模块类型。空位、待复核与错块均无机型。 */
public final class SlotKinds {
    private SlotKinds() {}

    public static Kind attached(SlotStatus status) {
        if (status == null) return null;
        return switch (status) {
            case ATTACHED_DRIVE -> Kind.DRIVE;
            case ATTACHED_ASSEMBLER -> Kind.ASSEMBLER;
            case ATTACHED_CPU -> Kind.CPU;
            default -> null;
        };
    }
}
