package com.ae2addon.block.multiblock.module;

/**
 * 模块种类（次控制器的类型标签）。
 * <p>
 * 2026-12-14（二阶段 §6-1）：接口层先固定"有哪些模块"，具体实现各自在
 * {@code block/} 下的 BE 里 {@link IMultiblockModule}。新增模块**只加枚举值**，
 * {@link ModuleCluster} 的统计按种类自动展开，不需要改判定层。
 */
public enum ModuleKind {

    /** 驱动器·无限级（5×5×5 自建结构） */
    INFINITE_DRIVE("无限驱动器"),

    /** 装配处理器（单格，装进集成 CPU / 母机里才生效） */
    ASSEMBLER_CORE("装配处理器"),

    /** 集成型 CPU（两份巨图结构之一；新模型里它也能作为母机的模块） */
    INTEGRATED_CPU("集成 CPU"),

    /**
     * 经典结构（旧巨图）预设。
     * <p>
     * 2026-12-14 拍板（§4-Q5）：旧 23×47×33 巨图**永久保留**为一种内建预设，
     * 不设下线期限；新框架结构与老存档在同存档共存。
     */
    CLASSIC_STRUCTURE("经典结构（旧巨图）");

    private final String displayName;

    ModuleKind(String displayName) {
        this.displayName = displayName;
    }

    /** 中文显示名（日志 / 提示用；内部逻辑一律用枚举本身） */
    public String displayName() {
        return displayName;
    }
}
