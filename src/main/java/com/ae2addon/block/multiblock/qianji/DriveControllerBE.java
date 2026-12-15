package com.ae2addon.block.multiblock.qianji;

import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IManagedGridNode;
import appeng.api.orientation.BlockOrientation;
import appeng.api.util.AECableType;
import com.ae2addon.block.InfiniteDriveBE;
import com.ae2addon.block.multiblock.city.CityPart;
import com.ae2addon.block.multiblock.module.*;
import com.ae2addon.init.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;

import java.util.EnumSet;
import java.util.Set;

public final class DriveControllerBE extends InfiniteDriveBE implements IMultiblockModule {
    private ModuleCluster owner;
    private BlockPos lastFrame;

    public DriveControllerBE(BlockPos pos, BlockState state) {
        super(ModBlockEntities.QIANJI_DRIVE_CONTROLLER.get(), pos, state);
    }

    @Override protected Item getItemFromBlockEntity() { return CityData.block(CityPart.DRIVE_CONTROLLER).asItem(); }
    @Override protected IManagedGridNode createMainNode() { return new LocalDriveNode(); }
    @Override public IGridNode getGridNode(Direction side) { return null; }
    @Override public AECableType getCableConnectionType(Direction side) { return AECableType.NONE; }
    @Override public Set<Direction> getGridConnectableSides(BlockOrientation orientation) { return Set.of(); }

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
        return cap == ForgeCapabilities.ITEM_HANDLER ? LazyOptional.empty() : super.getCapability(cap, side);
    }

    @Override public BlockPos modulePos() { return worldPosition; }
    @Override public ModuleKind moduleKind() { return ModuleKind.INFINITE_DRIVE; }
    @Override public ModuleFootprint footprint() { return CityData.footprint(); }
    @Override public Set<Direction> attachFaces() { return EnumSet.allOf(Direction.class); }
    @Override public Set<ModuleCapability> capabilities() { return Set.of(ModuleCapability.STORAGE); }
    @Override public ModuleCluster cluster() { return owner; }
    @Override public void bindCluster(ModuleCluster cluster) { owner = cluster; }
    @Override public boolean isModuleFormed() { return owner != null && !isRemoved(); }
    @Override public void setFormed(boolean formed) { /* 只接受 cluster 回调。 */ }

    private QianJiControllerBE frame() {
        if (lastFrame != null && level instanceof ServerLevel server && server.hasChunkAt(lastFrame)
                && server.getBlockEntity(lastFrame) instanceof QianJiControllerBE frame && !frame.isRemoved()) return frame;
        return null;
    }

    @Override
    public boolean isFormed() {
        if (!isModuleFormed()) return false;
        var frame = frame();
        return frame != null && frame.cluster() == owner && frame.isFrameFormed();
    }

    @Override
    public ModuleAttachResult validateAsModule(ServerLevel server) {
        return server == level && !isRemoved() && server.hasChunkAt(worldPosition)
                && server.getBlockState(worldPosition).is(CityData.block(CityPart.DRIVE_CONTROLLER))
                && server.getBlockEntity(worldPosition) == this
                ? ModuleAttachResult.ATTACHED : ModuleAttachResult.REJECTED_REMOVED;
    }

    private void changed() {
        setChanged();
        var frame = frame();
        if (frame != null) frame.refreshStorage();
    }

    @Override
    public void onAttachedToFrame(ModuleCluster cluster) {
        lastFrame = cluster.framePos();
        changed();
    }

    @Override
    public void onDetachedFromFrame(DetachReason reason) {
        changed();
        lastFrame = null;
    }

    @Override
    public void onReady() {
        super.onReady();
        changed();
    }

    @Override
    public void onChangeInventory(InternalInventory inventory, int slot) {
        super.onChangeInventory(inventory, slot);
        if (level instanceof ServerLevel) changed();
    }

    @Override
    public void setPriority(int priority) {
        super.setPriority(priority);
        if (level instanceof ServerLevel) changed();
    }

    @Override
    public void openMenu(Player player) {
        if (player.level() != level || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (isFormed()) super.openMenu(player);
        else player.displayClientMessage(Component.literal("未接入千机，请检查槽位与结构"), true);
    }

    @Override
    public void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean("attached", isModuleFormed());
        if (lastFrame != null) tag.putLong("frame", lastFrame.asLong());
    }

    @Override
    public void loadTag(CompoundTag tag) {
        super.loadTag(tag);
        // 仅用作刷新提示，必须重新校验才能挂载。
        lastFrame = tag.getBoolean("attached") ? BlockPos.of(tag.getLong("frame")) : null;
    }

    @Override
    public void setRemoved() {
        if (owner != null) owner.remove(this, DetachReason.MODULE_BROKEN);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        if (owner != null) owner.remove(this, DetachReason.SERVER_UNLOAD);
        super.onChunkUnloaded();
    }
}
