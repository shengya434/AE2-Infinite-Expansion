package com.ae2addon.block.multiblock.qianji;

import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.orientation.BlockOrientation;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.util.AECableType;
import com.ae2addon.block.AssemblerCoreBE;
import com.ae2addon.block.AssemblerRegistry;
import com.ae2addon.block.multiblock.module.*;
import com.ae2addon.init.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

import static com.ae2addon.block.AssemblerCoreBE.TOTAL_SLOTS;

/** 只持有实物样板。服务由接入点发布，运行时索引随归属重建。 */
public final class AssemblerControllerBE extends BlockEntity implements CityModule, AssemblerPanel {
    private final Map<Integer, ItemStack> patterns = new TreeMap<>();
    private final Map<Integer, IPatternDetails> decoded = new TreeMap<>();
    private final Map<AEKey, Integer> outputs = new HashMap<>();
    private ModuleCluster owner;
    private QianJiControllerBE host;
    private long revision;

    public AssemblerControllerBE(BlockPos pos, BlockState state) {
        super(ModBlockEntities.QIANJI_ASSEMBLER_CONTROLLER.get(), pos, state);
    }

    public IGridNode getGridNode() { return null; }
    public IGridNode getGridNode(Direction side) { return null; }
    public AECableType getCableConnectionType(Direction side) { return AECableType.NONE; }
    public Set<Direction> getGridConnectableSides(BlockOrientation orientation) { return Set.of(); }
    @Override public ModuleKind moduleKind() { return ModuleKind.ASSEMBLER_CORE; }
    @Override public Set<ModuleCapability> capabilities() { return Set.of(ModuleCapability.PATTERN); }
    @Override public ModuleCluster cluster() { return owner; }
    @Override public void bindCluster(ModuleCluster cluster) { owner = cluster; }
    @Override public boolean isFormed() { return isModuleFormed(); }

    @Override public IGrid getGrid() {
        var point = point();
        return point == null ? null : point.onlineGrid();
    }

    @Override public void onAttachedToFrame(ModuleCluster cluster) {
        host = frame();
        rebuildIndex();
        AssemblerRegistry.register(this);
        if (host != null) host.refreshPatterns();
    }

    @Override public void onDetachedFromFrame(DetachReason reason) {
        AssemblerRegistry.unregister(this);
        decoded.clear();
        outputs.clear();
        revision++;
        if (host != null) host.refreshPatterns();
        host = null;
        if (reason == DetachReason.MANUAL) dropPatterns();
    }

    void tick() {
        if (owner != null && !isFormed()) detach(DetachReason.FRAME_CHANGED);
    }

    @Override public void onChunkUnloaded() {
        detach(DetachReason.SERVER_UNLOAD);
        super.onChunkUnloaded();
    }

    @Override public void setRemoved() {
        detach(DetachReason.MODULE_BROKEN);
        super.setRemoved();
    }

    void dropPatterns() {
        if (!(level instanceof ServerLevel server)) return;
        for (var stack : patterns.values()) net.minecraft.world.level.block.Block.popResource(server, worldPosition, stack);
        patterns.clear();
        setChanged();
    }

    public long revision() { return revision; }
    @Override public ItemStack getSlot(int index) {
        return patterns.getOrDefault(index, ItemStack.EMPTY).copy();
    }

    private void index(int slot, IPatternDetails details) {
        var previous = decoded.remove(slot);
        if (previous != null) {
            for (var out : previous.getOutputs()) {
                outputs.computeIfPresent(out.what(), (key, count) -> count == 1 ? null : count - 1);
            }
        }
        if (details != null && details.getOutputs() != null && details.getOutputs().length > 0) {
            decoded.put(slot, details);
            for (var out : details.getOutputs()) outputs.merge(out.what(), 1, Integer::sum);
        }
    }

    private void rebuildIndex() {
        decoded.clear();
        outputs.clear();
        patterns.forEach((i, stack) -> index(i, AssemblerCoreBE.decodeCraftingPattern(stack, level)));
        revision++;
    }

    @Override public void setSlot(int index, ItemStack stack) {
        if (!(level instanceof ServerLevel) || !isFormed() || index < 0 || index >= TOTAL_SLOTS
                || stack == null || stack.getCount() > 1) return;
        var details = AssemblerCoreBE.decodeCraftingPattern(stack, level);
        if (!stack.isEmpty() && details == null) return;
        if (stack.isEmpty()) patterns.remove(index);
        else patterns.put(index, stack.copy());
        index(index, details);
        onPatternsChanged();
    }

    @Override public void onPatternsChanged() {
        revision++;
        setChanged();
        if (host != null) host.refreshPatterns();
    }

    public List<IPatternDetails> getAvailablePatterns() {
        return getGrid() == null ? List.of() : List.copyOf(decoded.values());
    }

    @Override public boolean declares(IPatternDetails pattern) {
        if (pattern == null || getGrid() == null) return false;
        var out = pattern.getOutputs();
        return out != null && out.length > 0 && out[0] != null && outputs.containsKey(out[0].what());
    }

    private final InternalInventory terminal = new InternalInventory() {
        public int size() { return isFormed() ? TOTAL_SLOTS : 0; }
        public int getSlotLimit(int slot) { return slot >= 0 && slot < size() ? 1 : 0; }
        public ItemStack getStackInSlot(int slot) {
            return getSlotLimit(slot) == 1 ? getSlot(slot) : ItemStack.EMPTY;
        }
        public boolean isItemValid(int slot, ItemStack stack) {
            return getSlotLimit(slot) == 1 && AssemblerCoreBE.isCraftingPatternItem(stack, level);
        }
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return getSlotLimit(slot) == 0 ? stack : InternalInventory.super.insertItem(slot, stack, simulate);
        }
        public void setItemDirect(int slot, ItemStack stack) { setSlot(slot, stack); }
    };

    @Override public InternalInventory getTerminalPatternInventory() { return terminal; }
    @Override public boolean isVisibleInTerminal() { return getGrid() != null; }
    @Override public PatternContainerGroup getTerminalGroup() {
        var block = getBlockState().getBlock();
        return new PatternContainerGroup(AEItemKey.of(block), block.getName(), List.of());
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        var list = new ListTag();
        patterns.forEach((i, stack) -> {
            var entry = new CompoundTag();
            entry.putInt("i", i);
            entry.put("s", stack.save(new CompoundTag()));
            list.add(entry);
        });
        tag.put("patterns", list);
    }

    @Override public void load(CompoundTag tag) {
        super.load(tag);
        patterns.clear();
        var list = tag.getList("patterns", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var entry = list.getCompound(i);
            int index = entry.getInt("i");
            var stack = ItemStack.of(entry.getCompound("s"));
            if (index >= 0 && index < TOTAL_SLOTS && !stack.isEmpty()) patterns.put(index, stack);
        }
        if (isFormed()) {
            rebuildIndex();
            host.refreshPatterns();
        }
    }
}
