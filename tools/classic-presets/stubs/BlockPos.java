package net.minecraft.core;

public record BlockPos(int getX, int getY, int getZ) {
    public BlockPos offset(int dx, int dy, int dz) {
        return new BlockPos(getX + dx, getY + dy, getZ + dz);
    }
}
