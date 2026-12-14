package com.ae2addon.block.multiblock.module;

/**
 * 模块向母机声明的**能力**（不是容量）。
 * <p>
 * 2026-12-14 拍板（§4-Q6）：存储池与样板池**统一由母机记账**，模块只报"我能提供哪类能力"，
 * 避免同一份库存被母机和模块各记一份。容量（格数 / 线程数 / 样板数）由模块在
 * {@link IMultiblockModule#capabilities()} 之外自行上报数字，合并口径见
 * {@code docs/1.20.1/multiblock-modules.md}（step 7 写）。
 */
public enum ModuleCapability {

    /** 存储池（物品/流体/气体等 AEKey 库存） */
    STORAGE("存储"),

    /** 并行 / 线程（合成 CPU 线程、协同处理） */
    PARALLEL("并行"),

    /** 样板槽（可被终端访问的样板容器） */
    PATTERN("样板"),

    /** 供料（接口 / 导出 / 自动补料） */
    SUPPLY("供料"),

    /** 合成执行（真正跑合成的机器） */
    CRAFTING("合成"),

    /** 能量（供能或耗能） */
    ENERGY("能量");

    private final String displayName;

    ModuleCapability(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
