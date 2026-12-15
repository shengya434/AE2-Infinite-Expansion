package com.ae2addon.block.multiblock.qianji;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.MEStorage;
import com.ae2addon.block.multiblock.city.*;
import com.ae2addon.block.multiblock.city.CityTemplate.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Cancelable;

import java.util.*;
import java.util.function.ToIntFunction;

import static com.ae2addon.block.multiblock.qianji.CityData.*;

final class BuildSession {
    private static final int BATCH = 16;
    private final QianJiControllerBE frame;
    private final Map<CityPart, BuildLedger> ledger = new EnumMap<>(CityPart.class);
    // 与账本分离的实物记录。取消后只有此前从 EMPTY 开工并实际放过的格可以续建。
    private final Map<Integer, BitSet> installed = new HashMap<>();
    private final Map<Integer, Kind> installedKinds = new HashMap<>();
    private Kind model = Kind.DRIVE;
    private UUID builder;
    private int target;
    private String facing = "";
    private boolean active;
    private boolean cancelling;
    private String message = "";
    private List<Target> work;
    private int cursor;
    private long retry;

    record Target(BlockPos pos, CityPart part) {}
    record Stock(MEStorage inventory, IActionSource source) {}
    record Material(CityPart part, int need, long available) {}
    record Preview(List<Material> materials, String error) {}

    BuildSession(QianJiControllerBE frame) { this.frame = frame; }

    boolean canCancel(ServerPlayer player) { return player.getUUID().equals(builder); }
    boolean active() { return active; }
    Kind model() { return model; }
    int target() { return target; }
    String message() { return message; }
    int sum(ToIntFunction<BuildLedger> field) { return ledger.values().stream().mapToInt(field).sum(); }

    private Stock stock(ServerPlayer player) {
        var point = frame.access();
        var grid = point == null ? null : point.onlineGrid();
        if (grid == null) return null;
        return new Stock(grid.getStorageService().getInventory(), IActionSource.ofPlayer(player, point));
    }

    /** 城市按 CSV 顺序，模块按 JSON 层、行、列顺序。预置与强制留空格永不进入放置列表。 */
    private List<Target> plan(int slot, Kind kind) {
        var city = frame.validator();
        List<Target> list = new ArrayList<>();
        if (slot == 0) {
            TEMPLATE.solids().forEach((p, name) -> list.add(new Target(mc(city.toWorld(p)), CityPart.of(name))));
        } else {
            var site = TEMPLATE.slots().get(slot);
            var grid = TEMPLATE.modules().get(kind);
            grid.cells().forEach((p, name) -> {
                if (!grid.presets().contains(p) && !CityTemplate.AIR.equals(name)) {
                    list.add(new Target(mc(ModuleClaims.toWorld(city, site, p)), CityPart.of(name)));
                }
            });
        }
        return list;
    }

    private static String obstacle(Target t, BlockState state) {
        return "阻挡 " + t.pos.toShortString() + " 期望 " + t.part.design()
                + " 实际 " + BuiltInRegistries.BLOCK.getKey(state.getBlock());
    }

    Preview preview(ServerPlayer player, int slot, Kind kind) {
        var server = frame.server();
        var stock = stock(player);
        Map<CityPart, Integer> counts = new EnumMap<>(CityPart.class);
        String error = slot == 0 ? "" : clearanceError(slot, kind);
        for (var t : plan(slot, kind)) {
            if (!loaded(server, t.pos)) return new Preview(List.of(), "区块未加载，待复核");
            var state = server.getBlockState(t.pos);
            if (state.is(block(t.part))) continue;
            counts.merge(t.part, 1, Integer::sum);
            if (!error.isEmpty()) continue;
            if (!state.isAir()) error = obstacle(t, state);
            else if (!allowed(player, t.pos)) error = "权限拒绝或越界 " + t.pos.toShortString();
        }
        var materials = new ArrayList<Material>();
        for (var entry : counts.entrySet()) {
            var key = AEItemKey.of(block(entry.getKey()));
            int need = entry.getValue();
            long available = stock == null ? 0
                    : stock.inventory.extract(key, need, Actionable.SIMULATE, stock.source);
            if (stock != null && available == need) {
                available = stock.inventory.extract(key, Long.MAX_VALUE, Actionable.SIMULATE, stock.source);
            }
            if (error.isEmpty() && available < need) error = "缺料 " + entry.getKey().design();
            materials.add(new Material(entry.getKey(), need, available));
        }
        return new Preview(materials, stock == null ? "接入点未连 ME 网络或未供电" : error);
    }

    private boolean allowed(ServerPlayer player, BlockPos pos) {
        var server = frame.server();
        return server.isInWorldBounds(pos) && player.mayBuild() && server.mayInteract(player, pos);
    }

    boolean resumable(int slot, Kind kind) {
        return !active && slot > 0 && installedKinds.get(slot) == kind
                && frame.slot(slot) == CityValidator.SlotStatus.INVALID;
    }

    private boolean previousWorkOnly(int slot, Kind kind) {
        var paid = installed.get(slot);
        var server = frame.server();
        var list = plan(slot, kind);
        boolean found = false;
        for (int index = 0; index < list.size(); index++) {
            var t = list.get(index);
            if (!loaded(server, t.pos)) return false;
            var state = server.getBlockState(t.pos);
            if (state.isAir()) continue;
            if (!paid.get(index) || !state.is(block(t.part))) return false;
            found = true;
        }
        return found && clearanceError(slot, kind).isEmpty();
    }

    void siteChecked(int slot, CityValidator.SlotStatus status) {
        if ((status == CityValidator.SlotStatus.EMPTY || SlotKinds.attached(status) != null)
                && installed.remove(slot) != null) {
            installedKinds.remove(slot);
            frame.setChanged();
        }
    }

    String start(ServerPlayer player, int slot, Kind kind, boolean resume) {
        if (active || cancelling || sum(BuildLedger::pendingRefund) != 0) return "已有搭建会话";
        if (slot < 0 || slot > frame.maxModules() || !frame.canUse(player)) return "目标无效";
        if (stock(player) == null) return "接入点未连 ME 网络或未供电";
        frame.validateCity();
        if (slot == 0 && frame.isFrameFormed()) return "城市已成型";
        if (slot != 0) {
            if (!frame.isFrameFormed()) return "城市未成型";
            if (resume) {
                if (!resumable(slot, kind) || !previousWorkOnly(slot, kind)) return "续建范围不符，请检查槽位";
            } else if (frame.slot(slot) != CityValidator.SlotStatus.EMPTY) {
                return "槽位非空或待复核 " + frame.issue(slot);
            }
        }
        Preview check = preview(player, slot, kind);
        if (!check.error.isEmpty()) return check.error;
        ledger.clear();
        builder = player.getUUID();
        target = slot;
        model = kind;
        facing = frame.facing().name();
        active = true;
        work = plan(slot, kind);
        cursor = 0;
        retry = 0;
        record("搭建中");
        return "";
    }

    private void record(String text) {
        message = text;
        frame.setChanged();
        frame.menuRevision++;
    }

    private void pause(String error) {
        retry = frame.server().getGameTime() + 20;
        work = null;
        record(error);
    }

    private ServerPlayer player() {
        return builder == null ? null : frame.server().getServer().getPlayerList().getPlayer(builder);
    }

    void tick() {
        if (!refund()) return;
        if (cancelling) {
            cancel();
            return;
        }
        if (!active || frame.server().getGameTime() < retry) return;
        var player = player();
        if (player == null || player.isRemoved() || player.hasDisconnected()) {
            pause("搭建者离线");
            return;
        }
        if (!frame.facing().name().equals(facing)) {
            pause("主控朝向改变");
            return;
        }
        if (target != 0 && !frame.isFrameFormed()) {
            pause("城市未成型，待复核");
            return;
        }
        if (stock(player) == null) {
            pause("接入点未连 ME 网络或未供电");
            return;
        }
        if (work == null) {
            // 重载或暂停后只依赖当前实物，允许本次会话已放好的部分模块。
            Preview check = preview(player, target, model);
            if (!check.error.isEmpty()) {
                pause(check.error);
                return;
            }
            work = plan(target, model);
            cursor = 0;
            record("搭建中");
        }
        if (target != 0) {
            String error = clearanceError(target, model);
            if (!error.isEmpty()) {
                pause(error);
                return;
            }
        }
        for (int i = 0; i < BATCH && cursor < work.size(); i++) {
            if (!place(player, work.get(cursor))) return;
            cursor++;
        }
        if (cursor == work.size()) {
            active = false;
            work = null;
            frame.validateCity();
            boolean done = frame.isFrameFormed() && (target == 0
                    || SlotKinds.attached(frame.slot(target)) == model
                    && frame.cluster().contains(frame.moduleSlots().get(target - 1).controllerPos()));
            record(done ? "搭建完成" : "复核未通过 " + frame.issue(frame.isFrameFormed() ? target : 0));
            frame.refreshStorage();
        }
    }

    private String clearanceError(int slot, Kind kind) {
        var grid = TEMPLATE.modules().get(kind);
        var city = frame.validator();
        var site = TEMPLATE.slots().get(slot);
        var server = frame.server();
        for (var entry : grid.cells().entrySet()) {
            var local = entry.getKey();
            var p = mc(ModuleClaims.toWorld(city, site, local));
            if (!loaded(server, p)) return "区块未加载，待复核";
            var state = server.getBlockState(p);
            boolean air = CityTemplate.AIR.equals(entry.getValue());
            if (air ? !state.isAir() : !state.is(block(CityPart.of(entry.getValue())))
                    && (grid.presets().contains(local) || !state.isAir())) {
                return "模块阻挡 " + p.toShortString() + " 期望 " + entry.getValue()
                        + " 实际 " + BuiltInRegistries.BLOCK.getKey(state.getBlock());
            }
        }
        return "";
    }

    /** Forge 默认从世界读取已放置状态。预放置事件提供拟放状态，快照保留原空气，不试放。 */
    @Cancelable
    public static final class PlannedPlace extends BlockEvent.EntityPlaceEvent {
        private final BlockState planned;

        PlannedPlace(ServerLevel level, Target t, ServerPlayer player) {
            super(BlockSnapshot.create(level.dimension(), level, t.pos), level.getBlockState(t.pos.below()), player);
            planned = block(t.part).defaultBlockState();
        }

        @Override public BlockState getPlacedBlock() { return planned; }
        @Override public BlockState getState() { return planned; }
    }

    private boolean place(ServerPlayer player, Target t) {
        var server = frame.server();
        if (!loaded(server, t.pos)) {
            pause("区块未加载，待复核");
            return false;
        }
        var state = server.getBlockState(t.pos);
        var expected = block(t.part);
        if (state.is(expected)) return true;
        if (!state.isAir()) {
            pause(obstacle(t, state));
            return false;
        }
        // 两个手放锚点绝不自动补建。
        if (t.part == CityPart.CONTROLLER || t.part == CityPart.ACCESS_POINT) {
            pause("请先放置主控与接入点");
            return false;
        }
        if (!allowed(player, t.pos) || MinecraftForge.EVENT_BUS.post(new PlannedPlace(server, t, player))) {
            pause("权限拒绝 " + t.pos.toShortString());
            return false;
        }
        var stock = stock(player);
        if (!active || frame.isRemoved() || stock == null || !loaded(server, t.pos)
                || !server.getBlockState(t.pos).isAir()) {
            pause("场地或网络变化，待复核");
            return false;
        }
        var old = ledger.getOrDefault(t.part, BuildLedger.ZERO);
        var pending = old.reserve();
        ledger.put(t.part, pending);
        frame.setChanged();
        if (stock.inventory.extract(AEItemKey.of(expected), 1, Actionable.MODULATE, stock.source) != 1) {
            ledger.put(t.part, pending.rollback());
            pause("缺料 " + t.part.design());
            return false;
        }
        if (!loaded(server, t.pos) || !server.getBlockState(t.pos).isAir()
                || !server.setBlock(t.pos, expected.defaultBlockState(), Block.UPDATE_ALL)) {
            pause("放置失败，待退回 " + t.pos.toShortString());
            return false;
        }
        ledger.put(t.part, pending.commit());
        if (target > 0) {
            installedKinds.put(target, model);
            installed.computeIfAbsent(target, k -> new BitSet()).set(cursor);
        }
        frame.setChanged();
        return true;
    }

    private boolean refund() {
        for (var e : ledger.entrySet()) {
            if (e.getValue().pendingRefund() == 0) continue;
            var player = player();
            var stock = player == null ? null : stock(player);
            if (player == null) {
                var point = frame.access();
                var grid = point == null ? null : point.onlineGrid();
                if (grid != null) stock = new Stock(grid.getStorageService().getInventory(), IActionSource.ofMachine(point));
            }
            var item = block(e.getKey());
            if (stock == null || stock.inventory.insert(AEItemKey.of(item), 1, Actionable.MODULATE, stock.source) != 1) {
                if (!DeferredDrops.drop(frame.server(), frame.framePos(), e.getKey())) return false;
            }
            e.setValue(e.getValue().refund());
            frame.setChanged();
        }
        return true;
    }

    void broken() {
        active = false;
        if (!refund()) {
            ledger.forEach((part, count) -> {
                if (count.pendingRefund() > 0) DeferredDrops.defer(frame.server(), frame.framePos(), part);
            });
        }
        ledger.clear();
    }

    void cancel() {
        active = false;
        work = null;
        cancelling = !refund();
        if (!cancelling) {
            ledger.clear();
            builder = null;
            target = 0;
            record("已取消");
        } else record("掉落被阻止，待退回");
        frame.refreshStorage();
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        installed.forEach((slot, mask) -> tag.putLongArray("installed" + slot, mask.toLongArray()));
        installedKinds.forEach((slot, kind) -> tag.putString("model" + slot, kind.name()));
        tag.putString("model", model.name());
        tag.putBoolean("active", active);
        tag.putBoolean("cancelling", cancelling);
        if (builder != null) tag.putUUID("builder", builder);
        tag.putInt("target", target);
        tag.putString("facing", facing);
        tag.putString("message", message);
        ledger.forEach((part, count) -> {
            var row = new CompoundTag();
            row.putInt("withdrawn", count.withdrawn());
            row.putInt("placed", count.placed());
            row.putInt("returned", count.returned());
            row.putInt("pendingRefund", count.pendingRefund());
            tag.put(part.id(), row);
        });
        return tag;
    }

    private static Kind readKind(CompoundTag tag, String key) {
        return tag.contains(key) ? Kind.valueOf(tag.getString(key)) : Kind.DRIVE;
    }

    void load(CompoundTag tag) {
        model = readKind(tag, "model");
        installedKinds.clear();
        installed.clear();
        for (int i = 1; i <= frame.maxModules(); i++) {
            if (tag.contains("installed" + i)) {
                installed.put(i, BitSet.valueOf(tag.getLongArray("installed" + i)));
                installedKinds.put(i, readKind(tag, "model" + i));
            }
        }
        builder = tag.hasUUID("builder") ? tag.getUUID("builder") : null;
        target = tag.getInt("target");
        cancelling = tag.getBoolean("cancelling");
        facing = tag.getString("facing");
        active = tag.getBoolean("active") && builder != null && target >= 0 && target <= frame.maxModules();
        message = tag.getString("message");
        work = null;
        ledger.clear();
        for (var part : CityPart.values()) {
            if (!tag.contains(part.id())) continue;
            var row = tag.getCompound(part.id());
            ledger.put(part, new BuildLedger(row.getInt("withdrawn"), row.getInt("placed"), row.getInt("returned")));
        }
    }
}
