package com.ae2addon.block.multiblock.module;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * 主控制器（框架）侧接口：围空间、登记模块位、把次控制器并成一台母机。
 * <p>
 * 2026-12-14（二阶段 §6-1，roadmap 2.1.0）：千机是**唯一**的主控制器候选。
 * 纯接口，**不接线**——{@code QianJiBE} 在 step 2/3 才实现它。
 * <p>
 * 拍板口径（2026-12-14，phase-1-kickoff §4）：
 * <ul>
 *   <li>一个母机只能有一个主控制器；两个千机相邻 → 都成型、各管各的，**不合并**；</li>
 *   <li>框架尺寸上限与模块数上限按结构类型定（{@link FrameKind}）：通用/经典为 {@link #MAX_EDGE}³ 与
 *       {@link #MAX_MODULES}，千机固定城为 {@link FrameKind#QIANJI} 的 67³ 与 36；超限拒绝成型；</li>
 *   <li>模块必须面贴框架方块（禁止浮空在框架内部）；</li>
 *   <li>同类型多模块并联，能力累加；</li>
 *   <li>旧巨图永久保留为 {@link ModuleKind#CLASSIC_STRUCTURE} 内建预设；</li>
 *   <li>存储池/样板池统一归母机记账，模块只报能力。</li>
 * </ul>
 * 判定失败时的日志格式沿用现有约定：给出**四种朝向下的局部坐标 + 期望方块**，不许退化成"包围盒不对"。
 */
public interface IMultiblockFrame {

    /** 通用 / 经典结构每轴最大边长。2026-12-14 定：64（不是固定尺寸，但要有上限，否则扫描成 tick 杀手） */
    int MAX_EDGE = 64;

    /** 通用 / 经典结构单台母机的模块数上限。超限 {@link ModuleAttachResult#REJECTED_LIMIT} */
    int MAX_MODULES = 32;

    /** 本框架的结构类型；实现按实际结构覆写（千机返回 {@link FrameKind#QIANJI}） */
    default FrameKind frameKind() {
        return FrameKind.GENERIC;
    }

    /** 本框架每轴最大边长，取结构类型的边界 */
    default int maxEdge() {
        return frameKind().maxEdge();
    }

    /** 主控制器的世界坐标 */
    BlockPos framePos();

    /** 结构朝向（正面 / GUI 朝向，沿用现有 {@code Formable} 语义） */
    Direction facing();

    /** 框架包围盒（世界坐标闭区间） */
    FrameBounds bounds();

    /** 框架是否已闭合/成型（等价于旧的 {@code Formable#isFormed()}） */
    boolean isFrameFormed();

    /** 该世界坐标是不是框架件（框架柱/梁/外壳）——用于模块贴附判定 */
    boolean isFrameBlock(BlockPos worldPos);

    /** 可放模块控制器的槽位（世界坐标；含已被占用的） */
    List<ModuleSlot> moduleSlots();

    /** 这种模块是否允许装进本框架 */
    Set<ModuleKind> allowedModuleKinds();

    /** 模块数上限（按结构类型取默认值，实现可更严或按类型覆写） */
    default int maxModules() {
        return frameKind().maxModules();
    }

    /** 当前母机（未成型 / 无模块时可以为空对象，但不返回 null？见实现约定） */
    @Nullable
    ModuleCluster cluster();

    /**
     * 把一个次控制器并入母机。实现方负责：槽位占用、上限、允许类型、贴附面、footprint 校验。
     * <p>
     * 成功时 {@code module} 的 {@link IMultiblockModule#cluster()} 指向本母机，
     * 并回调 {@link IMultiblockModule#onAttachedToFrame(ModuleCluster)}。
     */
    ModuleAttachResult attachModule(IMultiblockModule module);

    /** 摘除一个模块（幂等：不在本母机里就什么都不做） */
    void detachModule(IMultiblockModule module, DetachReason reason);

    /** 框架包围盒：世界坐标闭区间（含 min/max 两端） */
    record FrameBounds(BlockPos min, BlockPos max) {

        public FrameBounds {
            if (max.getX() < min.getX() || max.getY() < min.getY() || max.getZ() < min.getZ()) {
                throw new IllegalArgumentException("FrameBounds 的 max 不能小于 min: " + min + " / " + max);
            }
            min = min.immutable();
            max = max.immutable();
        }

        public int sizeX() {
            return max.getX() - min.getX() + 1;
        }

        public int sizeY() {
            return max.getY() - min.getY() + 1;
        }

        public int sizeZ() {
            return max.getZ() - min.getZ() + 1;
        }

        /** 包围盒格数（long 防溢出：64³ 还好，但别赌后续放宽） */
        public long volume() {
            return (long) sizeX() * sizeY() * sizeZ();
        }

        public boolean contains(BlockPos p) {
            return p.getX() >= min.getX() && p.getX() <= max.getX()
                    && p.getY() >= min.getY() && p.getY() <= max.getY()
                    && p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
        }

        /** 是否在通用上限 {@link #MAX_EDGE} 内（每轴都要满足） */
        public boolean withinEdgeLimit() {
            return withinEdgeLimit(MAX_EDGE);
        }

        /** 是否在指定每轴上限内（按框架结构类型传 {@link IMultiblockFrame#maxEdge()}） */
        public boolean withinEdgeLimit(int maxEdge) {
            if (maxEdge <= 0) {
                throw new IllegalArgumentException("maxEdge 必须为正: " + maxEdge);
            }
            return sizeX() <= maxEdge && sizeY() <= maxEdge && sizeZ() <= maxEdge;
        }
    }

    /**
     * 一个模块位。
     *
     * @param controllerPos 允许放模块控制器的世界坐标
     * @param attachFaces   这一槽位允许模块从哪几面贴上来（世界方向；空集 = 该槽位不可用）
     */
    record ModuleSlot(BlockPos controllerPos, Set<Direction> attachFaces) {

        public ModuleSlot {
            if (attachFaces == null) {
                throw new IllegalArgumentException("ModuleSlot.attachFaces 不能为 null");
            }
            controllerPos = controllerPos.immutable();
            attachFaces = Set.copyOf(attachFaces);
        }

        public boolean usable() {
            return !attachFaces.isEmpty();
        }
    }
}
