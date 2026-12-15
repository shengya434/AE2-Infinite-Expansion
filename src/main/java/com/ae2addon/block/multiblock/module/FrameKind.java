package com.ae2addon.block.multiblock.module;

/**
 * 主框架结构类型：决定扫描边界与模块位上限。
 * <p>
 * 2026-12-15 千机定稿（见 2.1.0 实机交接 §1/§3），按结构类型设边界，避免无意放大所有扫描范围：
 * <ul>
 *   <li>{@link #GENERIC}：通用 / 经典巨图（旧 23×47×33），沿用 2026-12-14 定下的上限 64³ / 32 模块；</li>
 *   <li>{@link #QIANJI}：千机·阿比舒固定城，67×67（坐标 −33..+33），36 个预置模块位。</li>
 * </ul>
 */
public enum FrameKind {

    /** 通用 / 经典巨图：每轴 ≤ 64，模块数 ≤ 32 */
    GENERIC(IMultiblockFrame.MAX_EDGE, IMultiblockFrame.MAX_MODULES),

    /** 千机·阿比舒固定城：每轴 ≤ 67，模块数 ≤ 36（四角各 3×3 空位） */
    QIANJI(67, 36);

    private final int maxEdge;
    private final int maxModules;

    FrameKind(int maxEdge, int maxModules) {
        if (maxEdge <= 0) {
            throw new IllegalArgumentException("maxEdge 必须为正: " + maxEdge);
        }
        if (maxModules <= 0) {
            throw new IllegalArgumentException("maxModules 必须为正: " + maxModules);
        }
        this.maxEdge = maxEdge;
        this.maxModules = maxModules;
    }

    /** 该结构类型每轴最大边长 */
    public int maxEdge() {
        return maxEdge;
    }

    /** 该结构类型模块数上限 */
    public int maxModules() {
        return maxModules;
    }
}
