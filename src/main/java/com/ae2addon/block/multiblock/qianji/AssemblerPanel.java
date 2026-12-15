package com.ae2addon.block.multiblock.qianji;

import appeng.api.crafting.IPatternDetails;
import appeng.helpers.patternprovider.PatternContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** 两种装配控制器共用的菜单与声明查询。 */
public interface AssemblerPanel extends PatternContainer {
    default BlockEntity panelEntity() { return (BlockEntity) this; }
    boolean isFormed();
    boolean declares(IPatternDetails pattern);
    ItemStack getSlot(int index);
    void setSlot(int index, ItemStack stack);
    void onPatternsChanged();
}
