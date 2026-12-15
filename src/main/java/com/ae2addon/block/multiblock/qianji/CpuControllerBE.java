package com.ae2addon.block.multiblock.qianji;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IManagedGridNode;
import appeng.api.orientation.BlockOrientation;
import appeng.api.util.AECableType;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.ae2addon.api.IntegratedCraftingServiceBridge;
import com.ae2addon.block.IntegratedCPUBE;
import com.ae2addon.block.IntegratedCPURegistry;
import com.ae2addon.block.multiblock.module.*;
import com.ae2addon.init.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Set;

/** 每台控制器持有一个独立主簇。分裂、回收、作业与容量均走集成 CPU 的实现。 */
public final class CpuControllerBE extends IntegratedCPUBE implements CityModule {
    private ModuleCluster owner;
    private CraftingCPUCluster primary;
    private IGrid registeredGrid;
    private java.lang.ref.WeakReference<IGrid> pausedGrid;
    private ListTag savedLanes = new ListTag();
    private boolean halted;

    public CpuControllerBE(BlockPos pos, BlockState state) {
        super(ModBlockEntities.QIANJI_CPU_CONTROLLER.get(), pos, state);
    }

    @Override public ModuleKind moduleKind() { return ModuleKind.INTEGRATED_CPU; }
    @Override public Set<ModuleCapability> capabilities() {
        return Set.of(ModuleCapability.CRAFTING, ModuleCapability.PARALLEL);
    }
    @Override public ModuleCluster cluster() { return owner; }
    @Override public void bindCluster(ModuleCluster cluster) { owner = cluster; }
    @Override public boolean isFormed() { return isModuleFormed(); }
    @Override public boolean hasCoProcessing() { return true; }
    @Override public CraftingCPUCluster getCluster() { return primary; }

    // 排除经典结构扫描、自动拼簇及旧坐标搭建包。主簇和虚拟簇统一单独存档。
    @Override protected boolean classicStructure() { return false; }
    @Override public boolean isValid() { return false; }
    @Override public void onReady() {}
    @Override public void updateMultiBlock(BlockPos pos) {}
    @Override public void setCoreBlock(boolean value) {}
    @Override public void setFormed(boolean value) {}
    @Override public boolean isAssemblerPos(BlockPos pos) { return false; }
    @Override public boolean startBuild(Player player) { return false; }
    @Override public int startRecycle(Player player) { return 0; }
    @Override public Item getItemFromBlockEntity() { return getBlockState().getBlock().asItem(); }

    @Override protected IManagedGridNode createMainNode() { return new AccessNodeView(this); }
    @Override public IGridNode getGridNode() { return null; }
    @Override public IGridNode getGridNode(Direction side) { return null; }
    @Override public AECableType getCableConnectionType(Direction side) { return AECableType.NONE; }
    @Override public Set<Direction> getGridConnectableSides(BlockOrientation orientation) { return Set.of(); }
    @Override public IGridNode getActionableNode() {
        var node = onlineNode();
        return node != null && node.getGrid() == registeredGrid ? node : null;
    }

    private IGridNode onlineNode() {
        var point = point();
        return point != null && point.onlineGrid() != null ? point.getGridNode() : null;
    }

    public static CpuControllerBE controllerOf(CraftingCPUCluster lane) {
        var blocks = lane.getBlockEntities();
        return blocks.hasNext() && blocks.next() instanceof CpuControllerBE cpu ? cpu : null;
    }

    @Override public net.minecraft.network.chat.Component getCustomName() {
        var custom = super.getCustomName();
        return custom != null ? custom : getBlockState().getBlock().getName().append(" " + worldPosition.toShortString());
    }

    public boolean halted() { return halted; }
    public void setHalted(boolean value) {
        halted = value;
        setChanged();
    }

    @Override public void onAttachedToFrame(ModuleCluster cluster) {
        restoreLanes();
        IntegratedCPURegistry.register(this);
        syncGrid();
    }

    @Override public void onDetachedFromFrame(DetachReason reason) {
        unregister();
        pausedGrid = null;
        IntegratedCPURegistry.unregister(this);
        if (reason == DetachReason.MANUAL) releaseContents();
    }

    private void unregister() {
        if (registeredGrid != null && registeredGrid.getCraftingService() instanceof IntegratedCraftingServiceBridge bridge) {
            for (var lane : allCpus()) bridge.ae2addon$unregisterCpu(lane);
        }
        registeredGrid = null;
    }

    void tick() {
        if (owner != null && !isFormed()) detach(DetachReason.FRAME_CHANGED);
        syncGrid();
    }

    public void syncGrid() {
        var node = onlineNode();
        var next = node == null ? null : node.getGrid();
        if (next == registeredGrid) return;
        pausedGrid = next == null && getActiveJobCount() > 0
                ? new java.lang.ref.WeakReference<>(registeredGrid) : null;
        unregister();
        registeredGrid = next;
        if (next != null) refreshLanes();
    }

    /** 断电或断线时只保留原网格已有的作业关联。 */
    public boolean holdsJob(IGrid grid, CraftingCPUCluster lane) {
        return pausedGrid != null && pausedGrid.get() == grid && isFormed() && lane.isBusy()
                && allCpus().contains(lane);
    }

    @Override public void refreshLanes() {
        if (getActionableNode() != null) super.refreshLanes();
    }

    @Override public void onChunkUnloaded() {
        detach(DetachReason.SERVER_UNLOAD);
        super.onChunkUnloaded();
    }

    @Override public void setRemoved() {
        detach(DetachReason.MODULE_BROKEN);
        super.setRemoved();
    }

    void releaseContents() {
        if (!(level instanceof ServerLevel server)) return;
        restoreLanes();
        for (var lane : allCpus()) {
            lane.cancelJob();
            var inventory = lane.craftingLogic.getInventory();
            var drops = new ArrayList<ItemStack>();
            for (var entry : inventory.list) {
                entry.getKey().addDrops(entry.getLongValue(), drops, server, worldPosition);
            }
            inventory.clear();
            appeng.util.Platform.spawnDrops(server, worldPosition, drops);
        }
        setChanged();
    }

    // loadTag 可能早于 level 与接入点就绪。首次接入或真正拆除时才解码作业。
    private void restoreLanes() {
        if (primary != null) return;
        primary = createLaneCluster();
        for (int i = 0; i < savedLanes.size(); i++) {
            var lane = i == 0 ? primary : createVirtualCpu();
            lane.readFromNBT(savedLanes.getCompound(i));
        }
        savedLanes.clear();
    }

    @Override public void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean("paused", halted);
        var lanes = savedLanes.copy();
        for (var lane : allCpus()) {
            var state = new CompoundTag();
            lane.writeToNBT(state);
            lanes.add(state);
        }
        tag.put("cityLanes", lanes);
    }

    @Override public void loadTag(CompoundTag tag) {
        super.loadTag(tag);
        halted = tag.getBoolean("paused");
        if (primary == null) savedLanes = tag.getList("cityLanes", Tag.TAG_COMPOUND).copy();
    }
}
