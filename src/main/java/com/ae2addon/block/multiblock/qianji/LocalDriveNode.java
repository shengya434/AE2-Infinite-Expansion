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

/**
 * DriveBlockEntity 在构造时直接向 final getMainNode() 注册服务和频道标志。
 * 模块只复用库存及 watcher 生命周期，此适配器不创建节点，也不保留服务。
 */
final class LocalDriveNode implements IManagedGridNode {
    public void create(Level level, BlockPos pos) {}
    public void destroy() {}
    public void loadFromNBT(CompoundTag tag) {}
    public void saveToNBT(CompoundTag tag) {}
    public void setOwningPlayerId(int id) {}
    public void setOwningPlayer(Player player) {}
    public IGridNode getNode() { return null; }
    public boolean isReady() { return false; }
    public boolean isActive() { return false; }
    public boolean isOnline() { return false; }
    public boolean isPowered() { return false; }
    public boolean hasGridBooted() { return false; }
    public IManagedGridNode setFlags(GridFlags... flags) { return this; }
    public IManagedGridNode setExposedOnSides(Set<Direction> sides) { return this; }
    public IManagedGridNode setIdlePowerUsage(double drain) { return this; }
    public IManagedGridNode setVisualRepresentation(AEItemKey key) { return this; }
    public IManagedGridNode setInWorldNode(boolean inWorld) { return this; }
    public IManagedGridNode setTagName(String name) { return this; }
    public IManagedGridNode setGridColor(AEColor color) { return this; }
    public <T extends IGridNodeService> IManagedGridNode addService(Class<T> type, T service) { return this; }
}
