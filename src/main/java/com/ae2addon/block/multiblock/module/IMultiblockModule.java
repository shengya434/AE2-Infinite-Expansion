package com.ae2addon.block.multiblock.module;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * 次控制器（模块）侧接口：模块描述自己、校验自己、并入/退出母机时善后。
 * <p>
 * 2026-12-14（二阶段 §6-1，roadmap 2.1.0）：这是"主控制器搭框架、次控制器当模块"里的模块半边。
 * 纯接口，**不接线**——已实现的方块实体（驱动器 / 装配处理器 / 集成 CPU）在 step 3/4 才逐个实现它。
 * <p>
 * 拍板口径（2026-12-14，phase-1-kickoff §4）：
 * <ul>
 *   <li>模块 footprint 必须与框架方块**面接触**（{@link #attachFaces()} 里至少一面贴到框架）；</li>
 *   <li>同类型多模块**并联**：不报错，母机按 {@link #moduleKind()} 累加能力（见 {@link ModuleCluster}）；</li>
 *   <li>模块只声明**能力**，存储池/样板池统一归母机记账（{@link ModuleCapability}）。</li>
 * </ul>
 */
public interface IMultiblockModule {

    /** 模块控制器的世界坐标 */
    BlockPos modulePos();

    /** 模块种类（母机按它统计 / 允许列表比对） */
    ModuleKind moduleKind();

    /** 模块自身的小结构（含 footprint 与控制器偏移） */
    ModuleFootprint footprint();

    /**
     * 允许贴附框架的面（**相对模块自身朝向**，不是世界方向）。
     * <p>
     * 模块实现自己决定哪几面能贴：比如驱动器只有正面能贴、装配处理器 6 面都行。
     * 空集 = 不允许贴附（永远不会被认领），用于临时禁用某个模块。
     */
    Set<Direction> attachFaces();

    /** 模块能提供的能力（合并后挂在母机上，模块本身不单独对外提供） */
    Set<ModuleCapability> capabilities();

    /** 模块自己是否已成型（结构搭对 / 装在合法位置） */
    boolean isModuleFormed();

    /**
     * 被主框架认领前的校验：footprint 是否命中、是否隔壁有框架方块、是否已被别的母机占住。
     * <p>
     * 实现方可以返回 {@link ModuleAttachResult#ATTACHED} 表示"我这边没问题"，
     * 最终是否并网由 {@link IMultiblockFrame#attachModule(IMultiblockModule)} 决定。
     *
     * @param level 服务端世界（客户端调用直接返回 REJECTED_REMOVED）
     */
    ModuleAttachResult validateAsModule(ServerLevel level);

    /** 并入母机成功后回调：记录 owner、刷新网络可见性/耗电等 */
    void onAttachedToFrame(ModuleCluster cluster);

    /**
     * 被摘除时回调（善后）。**不保证存档已保存**：区块卸载也会走这里，按原因区分。
     * 约定：
     * <ul>
     *   <li>{@link DetachReason#MODULE_BROKEN} / {@link DetachReason#MANUAL}：退回成品或元件；</li>
     *   <li>{@link DetachReason#FRAME_BROKEN} / {@link DetachReason#FRAME_CHANGED}：断开即可，模块方块还在；</li>
     *   <li>{@link DetachReason#SERVER_UNLOAD}：只清运行时引用，不触发任何掉落/退料。</li>
     * </ul>
     */
    void onDetachedFromFrame(DetachReason reason);

    /** 当前所属母机（未并入 = null）。由 {@link ModuleCluster} 维护，实现方不要自己赋值。 */
    @Nullable
    ModuleCluster cluster();

    /**
     * 母机登记/摘除时写回归属（由 {@link ModuleCluster#add} / {@link ModuleCluster#remove} 调用）。
     * 实现方只需要存下这个引用；**不要**在这里做善后（善后走 {@link #onDetachedFromFrame}）。
     *
     * @param cluster 新所属母机；null = 已脱离
     */
    void bindCluster(@Nullable ModuleCluster cluster);
}
