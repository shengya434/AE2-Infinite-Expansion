package com.ae2addon.block;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import com.ae2addon.block.multiblock.qianji.AssemblerPanel;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 同网装配声明。经典核心由自身节点取网格，固定城装配模块由接入点取网格。 */
public final class AssemblerRegistry {

    private static final Set<AssemblerPanel> ACTIVE = ConcurrentHashMap.newKeySet();

    private AssemblerRegistry() {
    }

    public static void register(AssemblerPanel blockEntity) {
        ACTIVE.add(blockEntity);
    }

    public static void unregister(AssemblerPanel blockEntity) {
        ACTIVE.remove(blockEntity);
    }

    /** 按首产物查找实际声明者，不能让同网第一个空模块遮住其他来源。 */
    public static AssemblerPanel moduleFor(IntegratedCPUBE owner, IPatternDetails pattern) {
        if (owner == null || owner.isRemoved() || !owner.isFormed()) return null;
        var node = owner.getActionableNode();
        return node == null ? null : find(node.getGrid(), pattern);
    }

    public static AssemblerPanel moduleForGrid(IGrid grid) {
        return find(grid, null);
    }

    public static boolean declares(IGrid grid, IPatternDetails pattern) {
        return pattern != null && find(grid, pattern) != null;
    }

    private static AssemblerPanel find(IGrid grid, IPatternDetails pattern) {
        if (grid == null) return null;
        for (var core : ACTIVE) {
            if (core.panelEntity().isRemoved() || !core.isFormed()) continue;
            if (core instanceof AssemblerCoreBE legacy && legacy.getOwnerCPU() == null) legacy.refreshOwnerNow();
            if (core.getGrid() == grid && (pattern == null || core.declares(pattern))) return core;
        }
        return null;
    }
}
