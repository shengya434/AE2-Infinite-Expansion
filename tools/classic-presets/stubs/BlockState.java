package net.minecraft.world.level.block.state;

import net.minecraft.world.level.block.Block;

public record BlockState(Block getBlock) {
    public boolean isAir() { return getBlock.getString().matches("minecraft:(cave_|void_)?air"); }
}
