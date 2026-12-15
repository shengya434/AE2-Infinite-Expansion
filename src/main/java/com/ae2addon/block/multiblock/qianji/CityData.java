package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.block.multiblock.city.*;
import com.ae2addon.block.multiblock.module.ModuleFootprint;
import com.ae2addon.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.*;

import static com.ae2addon.block.multiblock.city.CityTemplate.*;

final class CityData {
    static final CityTemplate TEMPLATE = TemplateLoader.load();
    static final ModuleGrid DRIVE = TEMPLATE.modules().get(Kind.DRIVE);
    private static final Map<Block, BlockQuery.Block> SYMBOLS = new IdentityHashMap<>();

    static {
        for (CityPart part : CityPart.values()) SYMBOLS.put(block(part), new BlockQuery.Block(part.design()));
    }

    static Block block(CityPart part) { return ModBlocks.CITY.get(part).get(); }
    static BlockPos mc(Pos p) { return new BlockPos(p.x(), p.y(), p.z()); }
    static Pos pos(BlockPos p) { return new Pos(p.getX(), p.getY(), p.getZ()); }

    static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    static BlockQuery query(ServerLevel level) {
        return world -> {
            BlockPos p = mc(world);
            var chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
            if (chunk == null) return BlockQuery.Special.UNKNOWN;
            var state = chunk.getBlockState(p);
            if (state.isAir()) return BlockQuery.Special.AIR;
            var symbol = SYMBOLS.get(state.getBlock());
            return symbol != null ? symbol : new BlockQuery.Block(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        };
    }

    static ModuleFootprint footprint() {
        Map<BlockPos, List<Block>> solids = new HashMap<>();
        Set<BlockPos> air = new HashSet<>();
        DRIVE.cells().forEach((p, name) -> {
            BlockPos local = mc(p).offset(3, -1, 3);
            if (AIR.equals(name)) air.add(local);
            else solids.put(local, List.of(block(CityPart.of(name))));
        });
        return new ModuleFootprint(7, 9, 7, new BlockPos(3, 0, 6), solids, air);
    }
}
