package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.AE2Addon;
import com.ae2addon.block.multiblock.city.*;
import com.ae2addon.block.multiblock.city.CityTemplate.Kind;
import com.ae2addon.init.ModMenuTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.PacketDistributor;

import static com.ae2addon.block.multiblock.qianji.CityData.*;

public final class BuildMenu extends AbstractContainerMenu {
    static final int MODEL = 37;
    private Kind model = Kind.DRIVE;
    static final int START = 40;
    static final int CANCEL = 80;
    static final int RESUME = 81;
    private final QianJiControllerBE frame;
    private final Player viewer;
    private int selected;
    private long nextSync;
    private int revision = -1;
    private String notice = "";
    private long expires;
    BuildSnapshot snapshot;

    public BuildMenu(int id, Inventory inventory, FriendlyByteBuf data) {
        this(id, inventory, (QianJiControllerBE) null);
        data.readBlockPos();
    }

    BuildMenu(int id, Inventory inventory, QianJiControllerBE frame) {
        super(ModMenuTypes.QIANJI_BUILD.get(), id);
        this.frame = frame;
        viewer = inventory.player;
        if (frame != null && frame.build.active()) selected = frame.build.target();
    }

    @Override public boolean stillValid(Player player) {
        return player == viewer && (player.level().isClientSide || frame != null && frame.canUse(player));
    }
    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }

    @Override public boolean clickMenuButton(Player player, int button) {
        if (!(player instanceof ServerPlayer server) || server.containerMenu != this || !stillValid(player)
                || player.isSpectator()) return false;
        notice = "";
        if (button >= 0 && button <= frame.maxModules() && !frame.build.active()) {
            selected = button;
            var attached = SlotKinds.attached(frame.slot(selected));
            if (attached != null) model = attached;
        } else if (button >= MODEL && button < MODEL + Kind.values().length && !frame.build.active()) {
            model = Kind.values()[button - MODEL];
            selected = Math.max(1, selected);
        } else if (button == START + selected && !frame.build.active()) {
            notice = frame.build.start(server, selected, model, false);
        } else if (button == RESUME + selected && selected > 0 && !frame.build.active()) {
            notice = frame.build.start(server, selected, model, true);
        } else if (button == CANCEL && frame.build.active()) {
            if (!frame.build.canCancel(server)) notice = "仅搭建者可取消";
            else frame.build.cancel();
        } else return false;
        expires = frame.server().getGameTime() + 60;
        nextSync = 0;
        broadcastChanges();
        return true;
    }

    private String site() {
        if (selected == 0) return "固定城 · " + frame.facing().getName();
        var site = TEMPLATE.slots().get(selected);
        var v = frame.validator();
        var p = ModuleClaims.toWorld(v, site, ModuleClaims.CONTROL);
        var center = v.toWorld(site.toCity(new Pos(0, 1, 0)));
        String dir = p.x() > center.x() ? "东" : p.x() < center.x() ? "西" : p.z() > center.z() ? "南" : "北";
        return "#" + selected + " 朝" + dir + "  " + mc(p).toShortString()
                + "  " + (frame.slot(selected) == null ? "待复核" : frame.slot(selected).name());
    }

    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if (!(viewer instanceof ServerPlayer server) || server.containerMenu != this || !stillValid(viewer)) return;
        long now = frame.server().getGameTime();
        if (now < nextSync && revision == frame.menuRevision) return;
        nextSync = now + 10;
        revision = frame.menuRevision;
        var build = frame.build;
        if (build.active()) {
            selected = build.target();
            model = build.model();
        }
        var preview = build.preview(server, selected, model);
        var point = frame.access();
        String access = point == null
                ? (frame.server().getBlockState(frame.framePos().above()).isAir() ? "未放置" : "位置不对")
                : point.onlineGrid() == null ? "离线或无电" : "已连接";
        String status = "城市 " + (frame.status() == null ? "待复核" : frame.status())
                + "   接入点 " + access + "   已接入 " + frame.cluster().size() + "/36";
        String progress = "已领料 " + build.sum(BuildLedger::withdrawn) + "   已放置 " + build.sum(BuildLedger::placed)
                + "   待退回 " + build.sum(BuildLedger::pendingRefund);
        String note = now < expires ? notice : "";
        if (note.isEmpty() && build.active()) note = build.message();
        if (note.isEmpty()) note = preview.error();
        if (note.isEmpty() && !build.resumable(selected, model) && selected != 0) note = frame.issue(selected);
        if (note.isEmpty() && selected == build.target()) note = build.message();
        if (note.isEmpty() && build.resumable(selected, model)) note = "可继续上次未完工的模块";
        var packet = new BuildSnapshot(containerId, selected, model, build.active(), build.resumable(selected, model),
                status, site(), progress, note, preview.materials());
        if (!packet.equals(snapshot)) {
            snapshot = packet;
            AE2Addon.NETWORK.send(PacketDistributor.PLAYER.with(() -> server), packet);
        }
    }
}
