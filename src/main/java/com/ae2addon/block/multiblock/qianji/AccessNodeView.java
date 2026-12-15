package com.ae2addon.block.multiblock.qianji;

import appeng.api.networking.*;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AEColor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.Set;

/** 只读借用接入点，兼容旧订单锚点的 final getMainNode()。
 * 构造期的频道、服务、可连接面和生命周期操作都不能转发给接入点。 */
final class AccessNodeView implements IManagedGridNode {
    private final CpuControllerBE cpu;

    AccessNodeView(CpuControllerBE cpu) { this.cpu = cpu; }

    public void create(Level level, BlockPos pos) {}
    public void destroy() {}
    public void loadFromNBT(CompoundTag tag) {}
    public void saveToNBT(CompoundTag tag) {}
    public void setOwningPlayerId(int id) {}
    public void setOwningPlayer(Player player) {}
    public IGridNode getNode() { return cpu.getActionableNode(); }
    public boolean isReady() { return getNode() != null; }
    public boolean isActive() { return getNode() != null; }
    public boolean isOnline() { return getNode() != null; }
    public boolean isPowered() { return getNode() != null; }
    public boolean hasGridBooted() { return getNode() != null; }
    public IManagedGridNode setFlags(GridFlags... flags) { return this; }
    public IManagedGridNode setExposedOnSides(Set<Direction> sides) { return this; }
    public IManagedGridNode setIdlePowerUsage(double drain) { return this; }
    public IManagedGridNode setVisualRepresentation(AEItemKey key) { return this; }
    public IManagedGridNode setInWorldNode(boolean inWorld) { return this; }
    public IManagedGridNode setTagName(String name) { return this; }
    public IManagedGridNode setGridColor(AEColor color) { return this; }
    public <T extends IGridNodeService> IManagedGridNode addService(Class<T> type, T service) { return this; }
}
