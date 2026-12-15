package com.ae2addon.block.multiblock.module;

/**
 * 模块并入母机的结果。
 * <p>
 * 判定层（step 2/3）按这个枚举逐条报原因，日志与聊天栏都用 {@link #message()}，
 * 不再各自拼字符串——失败原因要能在四种朝向下都看懂。
 */
public enum ModuleAttachResult {

    ATTACHED(true, "已并入母机"),

    /** 主框架还没闭合/没成型 */
    REJECTED_FRAME_NOT_FORMED(false, "主框架未成型"),

    /** 2026-12-14 拍板（§4-Q3）：模块 footprint 必须和框架方块**面接触**，禁止浮空在框架内部 */
    REJECTED_NOT_TOUCHING(false, "模块没有面贴框架"),

    /** 模块自己的小结构没搭对（逐格原因走 StructureMatcher.Problem） */
    REJECTED_FOOTPRINT(false, "模块自身结构校验未通过"),

    /** 主框架的允许列表里没有这种模块 */
    REJECTED_WRONG_KIND(false, "主框架不允许这种模块"),

    /** 该模块位已被别的模块占住 */
    REJECTED_SLOT_OCCUPIED(false, "模块位已被占用"),

    /** 超过 IMultiblockFrame#maxModules()（通用 32，千机 36） */
    REJECTED_LIMIT(false, "模块数超过上限"),

    /** 该模块已经属于另一个母机（2026-12-14 拍板 §4-Q1：两台千机相邻也各管各的，不合并） */
    REJECTED_OTHER_CLUSTER(false, "模块已属于其它母机"),

    /** 模块实体已被移除（拆方块后延迟 tick 的那一瞬） */
    REJECTED_REMOVED(false, "模块已不存在");

    private final boolean attached;
    private final String message;

    ModuleAttachResult(boolean attached, String message) {
        this.attached = attached;
        this.message = message;
    }

    public boolean attached() {
        return attached;
    }

    /** 中文人话（日志 / 聊天栏） */
    public String message() {
        return message;
    }
}
