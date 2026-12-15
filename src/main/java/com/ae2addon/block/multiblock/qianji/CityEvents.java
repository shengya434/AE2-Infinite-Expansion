package com.ae2addon.block.multiblock.qianji;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public final class CityEvents {
    private static final Set<QianJiControllerBE> LOADED = Collections.newSetFromMap(new WeakHashMap<>());

    static void add(QianJiControllerBE frame) { LOADED.add(frame); }
    static void remove(QianJiControllerBE frame) { LOADED.remove(frame); }

    static void changed(LevelAccessor level, BlockPos pos) {
        if (!(level instanceof ServerLevel)) return;
        for (var frame : LOADED) {
            if (frame.getLevel() == level && !frame.isRemoved() && frame.bounds().contains(pos)) frame.markDirty();
        }
    }

    @SubscribeEvent
    public static void refunds(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel level
                && level.getGameTime() % 40 == 0) DeferredDrops.retry(level);
    }

    @SubscribeEvent
    public static void place(BlockEvent.EntityPlaceEvent event) {
        changed(event.getLevel(), event.getPos());
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snapshot : multi.getReplacedBlockSnapshots()) changed(event.getLevel(), snapshot.getPos());
        }
    }

    @SubscribeEvent
    public static void destroy(BlockEvent.BreakEvent event) {
        changed(event.getLevel(), event.getPos());
    }
}
