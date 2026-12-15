package net.minecraft.core;

public record BlockPos(int getX, int getY, int getZ) {
    public static final BlockPos ZERO = new BlockPos(0, 0, 0);
    public BlockPos immutable() { return this; }
    public String toShortString() { return toString(); }
}
