package net.minecraft.core;

public enum Direction {
    SOUTH(0, 1), WEST(-1, 0), NORTH(0, -1), EAST(1, 0);

    private final int x, z;
    Direction(int x, int z) { this.x = x; this.z = z; }
    public int getStepX() { return x; }
    public int getStepZ() { return z; }
    public Direction getClockWise() { return values()[(ordinal() + 1) % 4]; }
    public Direction getCounterClockWise() { return values()[(ordinal() + 3) % 4]; }
    public Direction getOpposite() { return values()[(ordinal() + 2) % 4]; }
    public String getName() { return name(); }
    public Axis getAxis() { return new Axis(); }
    public static class Axis {
        public boolean isHorizontal() { return true; }
    }
}
