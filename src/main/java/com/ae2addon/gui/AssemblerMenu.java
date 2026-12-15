package com.ae2addon.gui;

import appeng.api.crafting.IPatternDetails;
import com.ae2addon.block.AssemblerCoreBE;
import com.ae2addon.block.multiblock.qianji.AssemblerControllerBE;
import com.ae2addon.block.multiblock.qianji.AssemblerPanel;
import com.ae2addon.init.ModMenuTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkHooks;

/**
 * 装配处理器样板槽菜单：每页 9×5 = 45 格，200 页翻页（5×9×200 规格）。
 * <p>
 * 槽直连核心（getSlot/setSlot 按全局下标 page×45+i），翻页由 AssemblerPagePacket
 * 改服务端 page，broadcastChanges 自动把新页槽内容推给客户端。
 */
public class AssemblerMenu extends AbstractContainerMenu {

    private final AssemblerPanel core;
    private int cityPage;
    private long cityRevision = -1;
    /** 当前页（服务端权威，IntDataSlot 同步——2026-09-04：翻页包异步会导致
     *  客户端页码与服务端页竞态，放样板被写进旧页 → 吞样板） */
    /** 客户端侧标记（playerInventory 的 level 判断）。 */
    private final boolean clientSide;
    /** 当前页窗口容器（45 槽）：服务端广播前从 core 重载，客户端渲染/拖拽走它。
     *  直连 core 的 PatternSlot 在客户端会读 stale 页 + 广播回写错位（2026-09-04）。 */
    private final SimpleContainer pageContainer = new SimpleContainer(AssemblerCoreBE.PAGE_SIZE);
    /** 首次同步标志：打开瞬间窗口为空，必须先加载再允许写回
     *  （否则空窗口会把 core 里已有样板清掉——2026-09-04 吞样板真凶）。 */
    private boolean windowInitialized;
    /** 窗口内容所属页（写回仅限同页——翻页后窗口是旧页残留，写回会把旧页样板
     *  复制进新页 = 每页样板同步，2026-09-04 23:05 反馈）。 */
    private int windowPage = -1;

    // 槽区几何
    private static final int COLS = 9;
    private static final int ROWS = 5;
    private static final int SLOT_X0 = 8;
    private static final int SLOT_Y0 = 30;
    private static final int PLAYER_Y = 118;

    private final net.minecraft.world.inventory.DataSlot pageData =
            addDataSlot(new net.minecraft.world.inventory.DataSlot() {
                @Override
                public int get() {
                    return core instanceof AssemblerCoreBE legacy ? legacy.getPage() : cityPage;
                }

                @Override
                public void set(int value) {
                    if (core instanceof AssemblerCoreBE legacy) legacy.setPage(value);
                    else cityPage = value;
                }
            });

    private AssemblerMenu(int id, Inventory playerInventory, AssemblerPanel core) {
        super(ModMenuTypes.ASSEMBLER.get(), id);
        this.core = core;
        this.clientSide = playerInventory.player.level().isClientSide;

        // 样板槽：当前页窗口容器 45 格（vanilla Slot 绑定，客户端由广播维护）
        for (int row = 0; row < ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                int i = row * COLS + col;
                addSlot(new Slot(pageContainer, i, SLOT_X0 + col * 18, SLOT_Y0 + row * 18) {
                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        // 只接受合成类样板（crafting pattern）
                        net.minecraft.world.level.Level lvl = core.panelEntity().getLevel();
                        return AssemblerCoreBE.isCraftingPatternItem(stack, lvl);
                    }

                    @Override
                    public int getMaxStackSize() {
                        return 1;
                    }
                });
            }
        }
        // 玩家背包 + 快捷栏
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInventory, col + row * 9 + 9,
                        8 + col * 18, PLAYER_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInventory, col, 8 + col * 18, PLAYER_Y + 58));
        }
    }

    public static AssemblerMenu fromNetwork(int id, Inventory playerInventory,
            FriendlyByteBuf buffer) {
        var pos = buffer.readBlockPos();
        if (playerInventory.player.level().getBlockEntity(pos)
                instanceof AssemblerPanel core) {
            return new AssemblerMenu(id, playerInventory, core);
        }
        throw new IllegalStateException("无法定位装配处理器核心");
    }

    public static void open(Player player, net.minecraft.core.BlockPos pos) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (!(player.level().getBlockEntity(pos) instanceof AssemblerPanel core)) return;
        if (core instanceof AssemblerControllerBE city && !city.canUse(player)) return;
        var provider = new SimpleMenuProvider((containerId, inventory, ignored) ->
                new AssemblerMenu(containerId, inventory, core),
                Component.translatable("gui.ae2addon.assembler.title"));
        NetworkHooks.openScreen(serverPlayer, provider,
                buffer -> buffer.writeBlockPos(pos));
    }

    public AssemblerCoreBE getCore() {
        return core instanceof AssemblerCoreBE legacy ? legacy : null;
    }

    public boolean cityPanel() { return core instanceof AssemblerControllerBE; }

    @Override public boolean clickMenuButton(Player player, int button) {
        if (clientSide || !cityPanel() || player.containerMenu != this || !stillValid(player)
                || (button != 0 && button != 1)) return false;
        cityPage = Math.floorMod(cityPage + (button == 0 ? -1 : 1), AssemblerCoreBE.PAGES);
        broadcastChanges();
        return true;
    }

    /** 客户端请求翻页（delta = ±1，循环）。只发包，目标页由服务端计算并写入
     *  DataSlot（客户端不本地猜页 → 消除与服务端页的竞态吞样板，2026-09-04）。 */
    public void changePage(int delta) {
        if (clientSide && !cityPanel()) {
            int current = Math.max(0, pageData.get()); // 客户端 DataSlot（服务端同步值）
            int next = Math.floorMod(current + delta, AssemblerCoreBE.PAGES);
            com.ae2addon.AE2Addon.NETWORK.sendToServer(
                    new com.ae2addon.network.AssemblerPagePacket(core.panelEntity().getBlockPos(), next));
        }
    }

    /** 当前页（客户端显示用：服务端权威值）。 */
    public int currentPage() {
        return Math.max(0, pageData.get());
    }

    @Override
    public void broadcastChanges() {
        if (!clientSide) {
            if (core instanceof AssemblerControllerBE city && cityRevision == city.revision()
                    && windowPage == cityPage) {
                super.broadcastChanges();
                return;
            }
            // 服务端权威同步。三个防错原则（2026-09-04）：
            // ① 首帧只加载不写回（空窗口清库）② 仅同页才写回（翻页后窗口是
            // 旧页残留，写回会把旧页样板复制进新页 = 每页同步）③ 先写回后重载
            int page = currentPage();
            int base = page * AssemblerCoreBE.PAGE_SIZE;
            if (!cityPanel() && windowInitialized && page == windowPage) {
                boolean dirty = false;
                for (int i = 0; i < AssemblerCoreBE.PAGE_SIZE; i++) {
                    if (!ItemStack.matches(core.getSlot(base + i), pageContainer.getItem(i))) {
                        dirty = true;
                        core.setSlot(base + i, pageContainer.getItem(i));
                    }
                }
                if (dirty && com.ae2addon.crafting.CraftingCompat.debugLogs) {
                    com.ae2addon.AE2Addon.LOGGER.info(
                            "[assembler][menu] broadcastChanges 写回: page={} dirty=true 槽0={} core槽0={}",
                            page,
                            pageContainer.getItem(0).getHoverName().getString(),
                            core.getSlot(base).getHoverName().getString());
                }
                if (dirty) {
                    core.onPatternsChanged();
                }
            }
            if (core instanceof AssemblerControllerBE city) cityRevision = city.revision();
            windowInitialized = true;
            windowPage = page;
            for (int i = 0; i < AssemblerCoreBE.PAGE_SIZE; i++) {
                pageContainer.setItem(i, core.getSlot(base + i));
            }
        }
        super.broadcastChanges();
    }

    @Override
    public void clicked(int slotId, int dragType, net.minecraft.world.inventory.ClickType clickType,
            Player player) {
        if (!clientSide && com.ae2addon.crafting.CraftingCompat.debugLogs) {
            com.ae2addon.AE2Addon.LOGGER.info(
                    "[assembler][menu] clicked slotId={} dragType={} type={} page={} carried={} 槽内={}",
                    slotId, dragType, clickType, currentPage(),
                    getCarried().getHoverName().getString(),
                    (slotId >= 0 && slotId < slots.size())
                            ? slots.get(slotId).getItem().getHoverName().getString() : "-");
        }
        if (!clientSide && core instanceof AssemblerControllerBE city) {
            if (player.containerMenu != this || !city.canUse(player)) return;
            // 模块窗口只在服务端点击期间写回，过期窗口不得覆盖另一位玩家的更新。
            if (cityRevision == city.revision() && windowPage == cityPage) {
                super.clicked(slotId, dragType, clickType, player);
                int base = cityPage * AssemblerCoreBE.PAGE_SIZE;
                for (int i = 0; i < AssemblerCoreBE.PAGE_SIZE; i++) {
                    ItemStack stack = pageContainer.getItem(i);
                    if (!ItemStack.matches(city.getSlot(base + i), stack)) city.setSlot(base + i, stack);
                }
                cityRevision = -1;
            }
            broadcastChanges();
            return;
        }
        super.clicked(slotId, dragType, clickType, player);
    }

    @Override
    public void removed(Player player) {
        // 关闭前落盘：窗口内容写回 core（玩家最后改动）。仅当窗口已初始化且
        // 未翻页（窗口内容属于当前页）才写回——否则跳过，防空窗口/旧页残留清库。
        if (!clientSide && !cityPanel() && windowInitialized
                && currentPage() == windowPage) {
            int base = currentPage() * AssemblerCoreBE.PAGE_SIZE;
            boolean dirty = false;
            for (int i = 0; i < AssemblerCoreBE.PAGE_SIZE; i++) {
                if (!ItemStack.matches(core.getSlot(base + i), pageContainer.getItem(i))) {
                    dirty = true;
                    core.setSlot(base + i, pageContainer.getItem(i));
                }
            }
            if (dirty) {
                core.onPatternsChanged();
            }
        }
        super.removed(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack copy = ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (slot != null && slot.hasItem()) {
            ItemStack inSlot = slot.getItem();
            copy = inSlot.copy();
            if (index < 45) {
                // 样板槽 → 背包
                if (!moveItemStackTo(inSlot, 45, 45 + 36, true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                // 背包 → 样板槽（仅有效样板可放）
                if (!moveItemStackTo(inSlot, 0, 45, false)) {
                    return ItemStack.EMPTY;
                }
            }
            if (inSlot.isEmpty()) {
                slot.set(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
        }
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        if (!clientSide && core instanceof AssemblerControllerBE city) return city.canUse(player);
        if (core == null || core.panelEntity().isRemoved()) return false;
        var pos = core.panelEntity().getBlockPos();
        return player.level().getBlockEntity(pos) == core && player.distanceToSqr(pos.getCenter()) <= 64.0;
    }
}
