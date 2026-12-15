package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.block.multiblock.city.*;
import com.ae2addon.block.multiblock.city.CityTemplate.Kind;
import com.ae2addon.block.multiblock.module.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.Block;

import java.util.*;

import static com.ae2addon.block.multiblock.qianji.CityData.*;

/** 城市模板是唯一的模块几何来源。运行时归属由 ModuleCluster 维护。 */
interface CityModule extends IMultiblockModule {
    private BlockEntity entity() { return (BlockEntity) this; }

    static Kind kind(IMultiblockModule module) {
        return switch (module.moduleKind()) {
            case INFINITE_DRIVE -> Kind.DRIVE;
            case ASSEMBLER_CORE -> Kind.ASSEMBLER;
            case INTEGRATED_CPU -> Kind.CPU;
            default -> null;
        };
    }

    @Override default BlockPos modulePos() { return entity().getBlockPos(); }
    @Override default Set<Direction> attachFaces() { return EnumSet.allOf(Direction.class); }

    @Override default ModuleFootprint footprint() {
        Map<BlockPos, List<Block>> solids = new HashMap<>();
        Set<BlockPos> air = new HashSet<>();
        TEMPLATE.modules().get(kind(this)).cells().forEach((p, name) -> {
            var local = mc(p).offset(3, -1, 3);
            if (CityTemplate.AIR.equals(name)) air.add(local);
            else solids.put(local, List.of(block(CityPart.of(name))));
        });
        return new ModuleFootprint(7, 9, 7, new BlockPos(3, 0, 6), solids, air);
    }

    @Override default ModuleAttachResult validateAsModule(ServerLevel level) {
        if (level == null || level != entity().getLevel() || entity().isRemoved() || !loaded(level, modulePos())
                || level.getBlockEntity(modulePos()) != this) return ModuleAttachResult.REJECTED_REMOVED;
        var matches = ModuleClaims.candidates(TEMPLATE, pos(modulePos()), kind(this), candidate -> {
            var p = mc(candidate.pos());
            return loaded(level, p) && level.getBlockEntity(p) instanceof QianJiControllerBE frame
                    && !frame.isRemoved() && frame.facing().name().equals(candidate.facing().name());
        }, candidate -> {
            var frame = candidate.frame();
            var city = new CityValidator(TEMPLATE, frame.pos(), frame.facing());
            var query = CityData.query(level);
            var status = city.checkCity(query).status();
            return new ModuleClaims.Status(status, status == CityValidator.CityStatus.FORMED
                    ? city.checkSlot(candidate.slot(), query).status() : null);
        });
        if (matches.size() > 1) return ModuleAttachResult.REJECTED_OTHER_CLUSTER;
        return matches.isEmpty() ? ModuleAttachResult.REJECTED_FOOTPRINT : ModuleAttachResult.ATTACHED;
    }

    default QianJiControllerBE frame() {
        var owner = cluster();
        if (owner == null || entity().isRemoved() || !(entity().getLevel() instanceof ServerLevel server)
                || !loaded(server, owner.framePos()) || owner.moduleAt(modulePos()) != this) return null;
        return server.getBlockEntity(owner.framePos()) instanceof QianJiControllerBE frame
                && frame.cluster() == owner && frame.isFrameFormed() ? frame : null;
    }

    @Override default boolean isModuleFormed() { return frame() != null; }

    default QianJiAccessPointBE point() {
        var frame = frame();
        return frame == null ? null : frame.access();
    }

    default boolean canUse(Player player) {
        return player.level() == entity().getLevel() && !player.isSpectator() && isModuleFormed()
                && player.distanceToSqr(modulePos().getCenter()) <= 64
                && player.level().hasChunkAt(modulePos()) && player.level().getBlockEntity(modulePos()) == this;
    }

    default void detach(DetachReason reason) {
        if (cluster() != null) cluster().remove(this, reason);
    }
}
