package net.minecraft.server.level;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public abstract class ServerLevel {
    public abstract BlockState getBlockState(BlockPos pos);
}
