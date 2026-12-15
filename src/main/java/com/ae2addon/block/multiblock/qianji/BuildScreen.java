package com.ae2addon.block.multiblock.qianji;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class BuildScreen extends AbstractContainerScreen<BuildMenu> {
    private static final int TEXT = 0xF4EFFF;
    private static final int ACCENT = 0xB7E9FF;

    private Button model;
    private Button start;
    private Button cancel;

    public BuildScreen(BuildMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 300;
        imageHeight = 232;
    }

    static void receive(BuildSnapshot snapshot) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu instanceof BuildMenu menu
                && menu.containerId == snapshot.menuId()) menu.snapshot = snapshot;
    }

    @Override protected void init() {
        super.init();
        button("固定城", 9, 41, 0);
        button("‹", 53, 18, -1);
        model = button("", 74, 45, -3);
        button("›", 122, 18, -2);
        start = button("一键搭建", 151, 83, BuildMenu.START);
        cancel = button("取消", 238, 53, BuildMenu.CANCEL);
    }

    @Override protected void containerTick() {
        if (menu.snapshot == null) return;
        model.setMessage(Component.translatable("gui.ae2addon.city.model."
                + menu.snapshot.model().name().toLowerCase(java.util.Locale.ROOT)));
        start.setMessage(Component.literal(menu.snapshot.resume() ? "继续搭建" : "一键搭建"));
        for (var child : children()) {
            if (child instanceof Button button) button.active = (button == cancel) == menu.snapshot.active();
        }
    }

    private Button button(String text, int x, int w, int action) {
        return addRenderableWidget(Button.builder(Component.literal(text), b -> {
            if (menu.snapshot == null || minecraft.gameMode == null) return;
            int slot = menu.snapshot.target();
            int id = switch (action) {
                case -1 -> slot <= 1 ? 36 : slot - 1;
                case -2 -> slot % 36 + 1;
                case -3 -> BuildMenu.MODEL + (slot == 0 ? menu.snapshot.model().ordinal()
                        : (menu.snapshot.model().ordinal() + 1) % 3);
                case BuildMenu.START -> (menu.snapshot.resume() ? BuildMenu.RESUME : BuildMenu.START) + slot;
                default -> action;
            };
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }).bounds(leftPos + x, topPos + 206, w, 19).build());
    }

    @Override protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF80659F);
        g.fill(leftPos + 1, topPos + 1, leftPos + 299, topPos + 231, 0xFF181422);
        g.fill(leftPos + 6, topPos + 47, leftPos + 294, topPos + 60, 0xFF392D51);
    }

    @Override protected void renderLabels(GuiGraphics g, int x, int y) {
        g.drawString(font, title, 10, 7, 0xD9B6FF);
        var data = menu.snapshot;
        if (data == null) return;
        g.drawString(font, data.status(), 10, 21, TEXT);
        g.drawString(font, data.site(), 10, 34, ACCENT);
        g.drawString(font, "材料", 10, 49, TEXT);
        right(g, "需要", 146, 49, TEXT);
        right(g, "网络可用", 237, 49, TEXT);
        right(g, "缺少", 288, 49, TEXT);
        int row = 63;
        for (var material : data.rows()) {
            int need = material.need();
            long stock = material.available();
            long missing = Math.max(0, need - stock);
            g.drawString(font, material.part().design(), 10, row, TEXT);
            right(g, String.valueOf(need), 146, row, TEXT);
            right(g, stock > 999999999999L ? "999999999999+" : String.valueOf(stock), 237, row, ACCENT);
            right(g, String.valueOf(missing), 288, row, missing > 0 ? 0xFF927C : TEXT);
            row += 10;
        }
        g.drawString(font, data.progress(), 10, 176, ACCENT);
        g.drawString(font, font.plainSubstrByWidth(data.note(), 280), 10, 190, 0xFFCA8B);
    }

    private void right(GuiGraphics g, String value, int x, int y, int color) {
        g.drawString(font, value, x - font.width(value), y, color);
    }

    @Override public void render(GuiGraphics g, int x, int y, float partialTick) {
        renderBackground(g);
        super.render(g, x, y, partialTick);
        if (menu.snapshot != null && y >= topPos + 188 && y < topPos + 204 && !menu.snapshot.note().isEmpty()) {
            g.renderTooltip(font, Component.literal(menu.snapshot.note()), x, y);
        }
    }
}
