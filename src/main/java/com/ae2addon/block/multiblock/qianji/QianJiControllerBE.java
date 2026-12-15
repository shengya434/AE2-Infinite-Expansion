package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.AE2Addon;
import com.ae2addon.block.multiblock.city.*;
import com.ae2addon.block.multiblock.module.*;
import com.ae2addon.init.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.stream.IntStream;

import static com.ae2addon.block.multiblock.city.CityValidator.*;
import static com.ae2addon.block.multiblock.module.ModuleAttachResult.*;
import static com.ae2addon.block.multiblock.qianji.CityData.*;

public final class QianJiControllerBE extends BlockEntity implements IMultiblockFrame, MenuProvider {
    private final ModuleCluster cluster;
    private final Map<Integer, SlotStatus> slots = new HashMap<>();
    private final Map<Integer, String> issues = new HashMap<>();
    final BuildSession build = new BuildSession(this);
    private CityStatus status;
    private boolean dirty = true;
    private boolean scanning;
    private boolean storageDirty;
    private boolean patternsDirty;
    private long nextScan;
    int menuRevision;

    public QianJiControllerBE(BlockPos pos, BlockState state) {
        super(ModBlockEntities.QIANJI_CONTROLLER.get(), pos, state);
        cluster = new ModuleCluster(pos, maxModules());
    }

    @Override public FrameKind frameKind() { return FrameKind.QIANJI; }
    @Override public BlockPos framePos() { return worldPosition; }
    @Override public Direction facing() { return getBlockState().getValue(CityBlock.FACING); }
    @Override public boolean isFrameFormed() { return status == CityStatus.FORMED && !isRemoved(); }
    @Override public Set<ModuleKind> allowedModuleKinds() { return Set.of(
            ModuleKind.INFINITE_DRIVE, ModuleKind.ASSEMBLER_CORE, ModuleKind.INTEGRATED_CPU); }
    @Override public ModuleCluster cluster() { return cluster; }

    CityStatus status() { return status; }
    SlotStatus slot(int id) { return slots.get(id); }
    String issue(int id) { return issues.getOrDefault(id, ""); }
    ServerLevel server() { return (ServerLevel) level; }
    private Facing front() { return Facing.valueOf(facing().name()); }
    CityValidator validator() { return new CityValidator(TEMPLATE, pos(worldPosition), front()); }

    @Override public FrameBounds bounds() {
        BlockPos center = mc(validator().toWorld(new Pos(0, 0, 0)));
        return new FrameBounds(center.offset(-33, -1, -33), center.offset(33, 19, 33));
    }

    @Override public boolean isFrameBlock(BlockPos p) {
        return TEMPLATE.solids().containsKey(validator().toLocal(pos(p), front()));
    }

    @Override public List<ModuleSlot> moduleSlots() {
        var city = validator();
        return IntStream.rangeClosed(1, maxModules()).mapToObj(id -> new ModuleSlot(
                mc(ModuleClaims.toWorld(city, TEMPLATE.slots().get(id), ModuleClaims.CONTROL)),
                EnumSet.allOf(Direction.class))).toList();
    }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel) {
            CityEvents.add(this);
            markDirty();
        }
    }

    @Override public void setBlockState(BlockState next) {
        if (getBlockState() != next) markDirty();
        super.setBlockState(next);
    }

    void markDirty() { dirty = true; }
    void networkChanged() { menuRevision++; }

    void tick() {
        if (dirty || level.getGameTime() >= nextScan) validateCity();
        build.tick();
    }

    private void diagnose(int id, Result<?> result, boolean changed) {
        if (result.errors().isEmpty()) issues.remove(id);
        else {
            var m = result.errors().get(0);
            issues.put(id, mc(m.world()).toShortString() + " 期望 " + m.expected() + " 实际 " + m.actual());
        }
        if (!changed) return;
        AE2Addon.LOGGER.info("[ae2addon] 千机主控 pos={} slot={} status={} errors={} unknown={}",
                worldPosition, id, result.status(), result.errors().size(), result.unknownCount());
        result.errors().stream().limit(3).forEach(m -> AE2Addon.LOGGER.info("[ae2addon] {}", m));
        menuRevision++;
    }

    void validateCity() {
        dirty = false;
        nextScan = level.getGameTime() + 40;
        var city = validator();
        var query = CityData.query(server());
        var result = city.checkCity(query);
        boolean changed = status != result.status();
        status = result.status();
        diagnose(0, result, changed);
        scanning = true;
        try {
            if (!isFrameFormed()) {
                slots.clear();
                issues.keySet().removeIf(id -> id != 0);
                cluster.dissolve(DetachReason.FRAME_CHANGED);
                return;
            }
            var positions = moduleSlots();
            for (int id = 1; id <= maxModules(); id++) {
                var check = city.checkSlot(id, query);
                build.siteChecked(id, check.status());
                diagnose(id, check, slots.put(id, check.status()) != check.status() && check.status() != SlotStatus.EMPTY);
            }
            for (var member : cluster.modules()) {
                if (positions.stream().noneMatch(slot -> slot.controllerPos().equals(member.modulePos()))) {
                    detachModule(member, DetachReason.FRAME_CHANGED);
                }
            }
            for (int id = 1; id <= maxModules(); id++) {
                BlockPos p = positions.get(id - 1).controllerPos();
                var previous = cluster.moduleAt(p);
                var kind = SlotKinds.attached(slots.get(id));
                var module = kind != null && loaded(server(), p)
                        && level.getBlockEntity(p) instanceof IMultiblockModule be
                        && supported(be) && CityModule.kind(be) == kind ? be : null;
                if (previous != null && previous != module) detachModule(previous, DetachReason.MODULE_UNFORMED);
                if (module == null) continue;
                // 本轮 checkSlot 已校验全部 441 格，候选复用同一份结果。
                var matches = claims(p, kind, true);
                if (!ModuleClaims.owns(matches, identity())) {
                    if (module.cluster() != null) module.cluster().remove(module, DetachReason.CONFLICT);
                    issues.put(id, "归属冲突，未接入");
                } else if (module.cluster() != cluster) {
                    if (module.cluster() != null) module.cluster().remove(module, DetachReason.FRAME_CHANGED);
                    cluster.add(module);
                }
            }
        } finally {
            scanning = false;
            if (changed || storageDirty) refreshStorage();
            if (changed || patternsDirty) refreshPatterns();
        }
    }

    private ModuleClaims.Frame identity() { return new ModuleClaims.Frame(pos(worldPosition), front()); }

    private List<ModuleClaims.Candidate> claims(BlockPos p, CityTemplate.Kind kind, boolean reuseScan) {
        var self = identity();
        var cityValidator = validator();
        return ModuleClaims.candidates(TEMPLATE, pos(p), kind, frame -> {
            if (reuseScan && self.equals(frame)) return true;
            // 已确认的本城实体中只有一个主控，不重复查询这些格。
            if (reuseScan && TEMPLATE.solids().containsKey(cityValidator.toLocal(frame.pos(), self.facing()))) return false;
            BlockPos at = mc(frame.pos());
            if (!loaded(server(), at)) return false;
            var state = level.getBlockState(at);
            return state.is(block(CityPart.CONTROLLER))
                    && state.getValue(CityBlock.FACING).name().equals(frame.facing().name());
        }, c -> {
            if (reuseScan && self.equals(c.frame())) return new ModuleClaims.Status(status, slots.get(c.slot()));
            var other = new CityValidator(TEMPLATE, c.frame().pos(), c.frame().facing());
            var query = CityData.query(server());
            var city = other.checkCity(query).status();
            return new ModuleClaims.Status(city, city == CityStatus.FORMED ? other.checkSlot(c.slot(), query).status() : null);
        });
    }

    private boolean supported(IMultiblockModule module) {
        return (module instanceof DriveControllerBE || module instanceof CityModule)
                && allowedModuleKinds().contains(module.moduleKind())
                && module instanceof BlockEntity be && !be.isRemoved() && be.getLevel() == level;
    }

    @Override public ModuleAttachResult attachModule(IMultiblockModule module) {
        if (!isFrameFormed()) return REJECTED_FRAME_NOT_FORMED;
        if (module == null) return REJECTED_REMOVED;
        if (!supported(module)) return REJECTED_WRONG_KIND;
        var valid = module.validateAsModule(server());
        if (!valid.attached()) {
            if (valid == REJECTED_OTHER_CLUSTER && module.cluster() != null)
                module.cluster().remove(module, DetachReason.CONFLICT);
            return valid;
        }
        if (moduleSlots().stream().noneMatch(s -> s.controllerPos().equals(module.modulePos()))) {
            return REJECTED_NOT_TOUCHING;
        }
        var matches = claims(module.modulePos(), CityModule.kind(module), false);
        if (matches.size() > 1) {
            if (module.cluster() != null) module.cluster().remove(module, DetachReason.CONFLICT);
            return REJECTED_OTHER_CLUSTER;
        }
        if (!ModuleClaims.owns(matches, identity())) return REJECTED_FOOTPRINT;
        if (module.cluster() != null && module.cluster() != cluster) return REJECTED_OTHER_CLUSTER;
        if (cluster.contains(module.modulePos())) return REJECTED_SLOT_OCCUPIED;
        return cluster.add(module);
    }

    @Override public void detachModule(IMultiblockModule module, DetachReason reason) {
        cluster.remove(module, reason);
    }

    QianJiAccessPointBE access() {
        var p = worldPosition.above();
        return loaded(server(), p) && level.getBlockEntity(p) instanceof QianJiAccessPointBE point
                && point.frame() == this ? point : null;
    }

    void refreshPatterns() {
        patternsDirty = scanning;
        if (scanning || isRemoved()) return;
        var point = access();
        if (point != null) point.updatePatterns();
    }

    void refreshStorage() {
        storageDirty = scanning;
        if (scanning || isRemoved()) return;
        var point = access();
        if (point != null) point.updateStorage();
        menuRevision++;
    }

    void broken() {
        build.broken();
        cluster.dissolve(DetachReason.FRAME_BROKEN);
        if (level.getBlockEntity(worldPosition.above()) instanceof QianJiAccessPointBE point) point.tick();
    }

    @Override public void onChunkUnloaded() {
        if (level instanceof ServerLevel) {
            CityEvents.remove(this);
            cluster.dissolve(DetachReason.SERVER_UNLOAD);
        }
        super.onChunkUnloaded();
    }

    @Override public void setRemoved() {
        if (level instanceof ServerLevel) {
            CityEvents.remove(this);
            cluster.dissolve(DetachReason.FRAME_BROKEN);
        }
        super.setRemoved();
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.put("build", build.save());
    }

    @Override public void load(CompoundTag tag) {
        super.load(tag);
        build.load(tag.getCompound("build"));
        markDirty();
    }

    boolean canUse(Player player) {
        return player.level() == level && !isRemoved() && player.distanceToSqr(worldPosition.getCenter()) <= 64
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }

    @Override public Component getDisplayName() { return Component.literal("千机 · 结构搭建"); }
    @Override public BuildMenu createMenu(int id, Inventory inventory, Player player) {
        return new BuildMenu(id, inventory, this);
    }
}
