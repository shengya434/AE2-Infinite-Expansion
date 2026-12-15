package com.ae2addon.block.multiblock.qianji;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.*;
import appeng.api.networking.security.IActionSource;
import appeng.api.orientation.BlockOrientation;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.*;
import appeng.api.util.AECableType;
import appeng.blockentity.grid.AENetworkBlockEntity;
import com.ae2addon.block.multiblock.city.CityPart;
import com.ae2addon.init.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class QianJiAccessPointBE extends AENetworkBlockEntity implements IStorageProvider, ICraftingProvider {
    private boolean exposed;
    private boolean refresh;
    private IGrid lastGrid;
    private long revision;

    public QianJiAccessPointBE(BlockPos pos, BlockState state) {
        super(ModBlockEntities.QIANJI_ACCESS_POINT.get(), pos, state);
    }

    @Override protected Item getItemFromBlockEntity() { return CityData.block(CityPart.ACCESS_POINT).asItem(); }

    @Override
    protected IManagedGridNode createMainNode() {
        return super.createMainNode().setIdlePowerUsage(20000.0).addService(IStorageProvider.class, this)
                .addService(ICraftingProvider.class, this);
    }

    QianJiControllerBE frame() {
        if (level == null || isRemoved() || !level.hasChunkAt(worldPosition)
                || !level.getBlockState(worldPosition).is(CityData.block(CityPart.ACCESS_POINT))
                || !level.getBlockState(worldPosition.below()).is(CityData.block(CityPart.CONTROLLER))) return null;
        return level.getBlockEntity(worldPosition.below()) instanceof QianJiControllerBE frame && !frame.isRemoved()
                ? frame : null;
    }

    @Override public IGridNode getGridNode() { return frame() == null ? null : getMainNode().getNode(); }
    @Override public IGridNode getGridNode(Direction side) { return frame() == null ? null : super.getGridNode(side); }
    @Override public AECableType getCableConnectionType(Direction side) {
        return frame() == null ? AECableType.NONE : super.getCableConnectionType(side);
    }
    @Override public Set<Direction> getGridConnectableSides(BlockOrientation orientation) {
        return exposed ? EnumSet.allOf(Direction.class) : EnumSet.noneOf(Direction.class);
    }

    IGrid onlineGrid() {
        var node = getGridNode();
        return node != null && node.isActive() && node.isOnline() && node.isPowered()
                && !node.getConnections().isEmpty() ? node.getGrid() : null;
    }

    @Override
    public void onReady() {
        exposed = frame() != null;
        onGridConnectableSidesChanged();
        super.onReady();
        refresh = true;
    }

    @Override
    public void onMainNodeStateChanged(IGridNodeListener.State state) {
        refresh = true;
    }

    void tick() {
        var frame = frame();
        if (exposed != (frame != null)) {
            exposed = frame != null;
            onGridConnectableSidesChanged();
            refresh = true;
        }
        var grid = onlineGrid();
        if (refresh || grid != lastGrid) {
            refresh = false;
            lastGrid = grid;
            if (frame != null) frame.networkChanged();
            updateStorage();
            updatePatterns();
            if (frame != null) {
                for (var module : frame.cluster().modules()) {
                    if (module instanceof CpuControllerBE cpu) cpu.syncGrid();
                }
            }
        }
    }

    void updatePatterns() {
        if (getMainNode().getGrid() != null) ICraftingProvider.requestUpdate(getMainNode());
    }

    @Override public List<IPatternDetails> getAvailablePatterns() {
        var frame = frame();
        if (frame == null || !frame.isFrameFormed() || onlineGrid() == null) return List.of();
        var patterns = new LinkedHashSet<IPatternDetails>();
        for (var module : frame.cluster().modules()) {
            if (module instanceof AssemblerControllerBE assembler && assembler.isFormed()) {
                patterns.addAll(assembler.getAvailablePatterns());
            }
        }
        return List.copyOf(patterns);
    }

    @Override public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs) { return false; }
    @Override public boolean isBusy() { return false; }

    void updateStorage() {
        revision++;
        if (getMainNode().getGrid() != null) IStorageProvider.requestUpdate(getMainNode());
    }

    @Override
    public void mountInventories(IStorageMounts mounts) {
        var frame = frame();
        var grid = onlineGrid();
        if (frame == null || !frame.isFrameFormed() || grid == null) return;
        for (var module : frame.cluster().modules()) {
            if (!(module instanceof DriveControllerBE drive) || !drive.isFormed()) continue;
            for (int i = 0; i < drive.getCellCount(); i++) {
                MEStorage cell = drive.getCellInventory(i);
                if (cell != null) mounts.mount(new MountedCell(grid, drive, cell), drive.getPriority());
            }
        }
    }

    // 旧网格、旧挂载或断电期间持有的引用不能继续操作元件。
    private final class MountedCell implements MEStorage {
        private final long mounted = revision;
        private final IGrid grid;
        private final DriveControllerBE drive;
        private final MEStorage cell;

        MountedCell(IGrid grid, DriveControllerBE drive, MEStorage cell) {
            this.grid = grid;
            this.drive = drive;
            this.cell = cell;
        }

        private boolean available() {
            return revision == mounted && onlineGrid() == grid && drive.isFormed() && frame().cluster() == drive.cluster();
        }

        @Override public Component getDescription() { return cell.getDescription(); }
        @Override public boolean isPreferredStorageFor(AEKey key, IActionSource source) {
            return available() && cell.isPreferredStorageFor(key, source);
        }
        @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
            return available() ? cell.insert(key, amount, mode, source) : 0;
        }
        @Override public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
            return available() ? cell.extract(key, amount, mode, source) : 0;
        }
        @Override public void getAvailableStacks(KeyCounter out) {
            if (available()) cell.getAvailableStacks(out);
        }
    }
}
