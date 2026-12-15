package com.ae2addon.block.multiblock.city;

/** 模板、城市或世界中的整数方块坐标，Y 轴向上。 */
public record Pos(int x, int y, int z) {
    public Pos plus(Pos offset) {
        return new Pos(x + offset.x, y + offset.y, z + offset.z);
    }

    public Pos minus(Pos origin) {
        return new Pos(x - origin.x, y - origin.y, z - origin.z);
    }
}
