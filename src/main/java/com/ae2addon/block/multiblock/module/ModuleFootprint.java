package com.ae2addon.block.multiblock.module;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 模块自身的**小结构描述**（相对模块控制器）。
 * <p>
 * 2026-12-14（二阶段 §6-1）：沿用 {@code StructureMatcher} 的局部坐标约定 ——
 * 原点 = 结构最小角 {@code (0,0,0)}，xyz 递增；{@link #coreOffset()} 是模块控制器
 * 在这一小结构里的局部坐标（判定时该格跳过，和控制器的世界坐标重合）。
 * <p>
 * 三态语义（和旧巨图一致，但**是按格声明的**，不是整盒强制空气）：
 * <ul>
 *   <li>{@link #solids()}：必须是这些方块之一（列表可多项，任一命中）</li>
 *   <li>{@link #mustBeAir()}：必须是空气</li>
 *   <li>其余格：**忽略**（有也行、没有也行）—— 小结构周围的装饰/线缆不会误判</li>
 * </ul>
 * 模块实现自己决定要不要把整盒的 '.' 都塞进 {@code mustBeAir}；
 * 单格模块见 {@link #single(Block)}。
 *
 * @param width      局部 x 方向格数
 * @param height     局部 y 方向格数
 * @param depth      局部 z 方向格数
 * @param coreOffset 模块控制器自身的局部坐标
 * @param solids     局部坐标 → 可接受的方块（非空列表）
 * @param mustBeAir  必须为空气的局部坐标
 */
public record ModuleFootprint(int width, int height, int depth, BlockPos coreOffset,
                              Map<BlockPos, List<Block>> solids,
                              Set<BlockPos> mustBeAir) {

    public ModuleFootprint {
        if (width <= 0 || height <= 0 || depth <= 0) {
            throw new IllegalArgumentException("footprint 尺寸必须为正: " + width + "x" + height + "x" + depth);
        }
        if (coreOffset == null) {
            throw new IllegalArgumentException("footprint 缺少 coreOffset");
        }
        if (!inside(coreOffset, width, height, depth)) {
            throw new IllegalArgumentException("coreOffset 越界: " + coreOffset);
        }
        if (solids == null || solids.isEmpty()) {
            throw new IllegalArgumentException("footprint 至少要有一格实体");
        }
        for (Map.Entry<BlockPos, List<Block>> e : solids.entrySet()) {
            if (!inside(e.getKey(), width, height, depth)) {
                throw new IllegalArgumentException("solids 坐标越界: " + e.getKey());
            }
            if (e.getValue() == null || e.getValue().isEmpty()) {
                throw new IllegalArgumentException("solids 的方块列表不能为空: " + e.getKey());
            }
        }
        if (mustBeAir == null) {
            throw new IllegalArgumentException("mustBeAir 不能为 null（没有就传 Set.of()）");
        }
        for (BlockPos p : mustBeAir) {
            if (!inside(p, width, height, depth)) {
                throw new IllegalArgumentException("mustBeAir 坐标越界: " + p);
            }
            if (solids.containsKey(p)) {
                throw new IllegalArgumentException("同一格不能既要求实体又要求空气: " + p);
            }
        }
        // 防外部可变集合穿透（记录是不可变契约）
        Map<BlockPos, List<Block>> copy = new java.util.HashMap<>();
        for (Map.Entry<BlockPos, List<Block>> e : solids.entrySet()) {
            copy.put(e.getKey().immutable(), List.copyOf(e.getValue()));
        }
        solids = Map.copyOf(copy);
        mustBeAir = Set.copyOf(mustBeAir);
        coreOffset = coreOffset.immutable();
    }

    /** 单格模块（例如装配处理器就占一格） */
    public static ModuleFootprint single(Block block) {
        BlockPos zero = BlockPos.ZERO;
        return new ModuleFootprint(1, 1, 1, zero, Map.of(zero, List.of(block)), Set.of());
    }

    private static boolean inside(BlockPos p, int w, int h, int d) {
        return p.getX() >= 0 && p.getX() < w
                && p.getY() >= 0 && p.getY() < h
                && p.getZ() >= 0 && p.getZ() < d;
    }

    /** 该局部坐标期望的方块组；{@code null} = 不要求实体（可能要求空气，见 {@link #isAirRequired}） */
    @Nullable
    public List<Block> expectedAt(int x, int y, int z) {
        return solids.get(new BlockPos(x, y, z));
    }

    /** 该局部坐标是否必须是空气 */
    public boolean isAirRequired(int x, int y, int z) {
        return mustBeAir.contains(new BlockPos(x, y, z));
    }

    /** 该局部坐标是否参与判定（实体或空气）；false = 忽略格 */
    public boolean isChecked(int x, int y, int z) {
        return expectedAt(x, y, z) != null || isAirRequired(x, y, z);
    }

    /** 实体格数（退料统计 / 材料预览用） */
    public int solidCount() {
        return solids.size();
    }

    /** 包围盒格数（性能评估用：判定要不要整盒扫） */
    public long boundingVolume() {
        return (long) width * height * depth;
    }

    /** 局部坐标转字符串（日志用） */
    public static String describe(BlockPos local) {
        return local.toShortString();
    }
}
