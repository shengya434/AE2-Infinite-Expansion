package com.ae2addon.block.multiblock.module;

/**
 * 模块被摘除的原因。决定善后做什么：退料、清缓存、只断开不退款。
 * <p>
 * 2026-12-14（二阶段 §6-1）：接口先定死"为什么被摘"，实现放
 * {@link IMultiblockModule#onDetachedFromFrame(DetachReason)}。
 */
public enum DetachReason {

    /** 玩家拆掉了模块方块 → 退料（成品/元件按模块自己的规则退） */
    MODULE_BROKEN("模块被拆除"),

    /** 框架被拆 → 母机解散，模块全部摘除（模块本身还在，只断开） */
    FRAME_BROKEN("主框架被拆除"),

    /** 框架改了形状/尺寸，该模块位不再合法 */
    FRAME_CHANGED("框架改动"),

    /** 模块自己结构不成型（拆了它 footprint 里的方块） */
    MODULE_UNFORMED("模块结构失效"),

    /** 同槽位重复认领，或归属冲突被强行摘除 */
    CONFLICT("归属冲突"),

    /** 区块卸载 / 服务器关闭：只断开，不触发退料（下次加载重连） */
    SERVER_UNLOAD("区块卸载"),

    /** 玩家手动拆下（扳手/钳子之类） */
    MANUAL("手动摘除");

    private final String displayName;

    DetachReason(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
