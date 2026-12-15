package com.ae2addon.block.multiblock.city;

/** 将正面朝南（+Z）的模板绕 Y 轴转到指定朝向。 */
public enum Facing {
    SOUTH, EAST, NORTH, WEST;

    /** 局部向量转为目标朝向，保持高度。 */
    public Pos rotate(Pos p) {
        return switch (this) {
            case SOUTH -> p;
            case EAST -> new Pos(p.z(), p.y(), -p.x());
            case NORTH -> new Pos(-p.x(), p.y(), -p.z());
            case WEST -> new Pos(-p.z(), p.y(), p.x());
        };
    }

    /** 将已扣除平移的向量转回朝南的局部坐标系。 */
    public Pos inverse(Pos p) {
        return switch (this) {
            case EAST -> WEST.rotate(p);
            case WEST -> EAST.rotate(p);
            case SOUTH, NORTH -> rotate(p);
        };
    }
}
