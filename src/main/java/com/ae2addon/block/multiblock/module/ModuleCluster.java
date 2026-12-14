package com.ae2addon.block.multiblock.module;

import appeng.api.networking.IGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 母机（运行时）：一台主框架 + 它认领的若干次控制器。
 * <p>
 * 2026-12-14（二阶段 §6-1，roadmap 2.1.0）：这是"主控制器搭框架、次控制器当模块"的合并产物。
 * 本步只建**数据结构 + 存档形态**，不接线：现有判定路径（{@code IntegratedCpuStructure} 等）
 * 一行不改，母机暂时没有任何人 new 出来。
 * <p>
 * 记账口径（2026-12-14 拍板）：
 * <ul>
 *   <li>模块按<b>世界坐标</b>登记，遍历时按坐标排序 → 存档顺序稳定，不依赖认领先后；</li>
 *   <li>同类型多模块**并联**，能力按种类累加（{@link #countOf} / {@link #capabilities()}）；</li>
 *   <li>存储池、样板池**只在母机这里记一份**，模块只报能力（见 {@link ModuleCapability}）；</li>
 *   <li>频道绑定：AE2 的网格节点挂在主框架上，这里只存 {@link IGrid} 引用，不放任何网络逻辑。</li>
 * </ul>
 * 线程约定：只在服务端主线程读写（Minecraft 方块实体 / ticker 都在主线程）；
 * {@link #modules()} 等读方法返回快照，调用方可以随便遍历。
 */
public final class ModuleCluster {

    /** 存档格式版本。改结构时 +1，并在 {@link #readMembers} 里做兼容 */
    public static final int FORMAT_VERSION = 1;

    /** 按坐标排序：x → y → z（存档稳定 + 日志可读） */
    private static final Comparator<BlockPos> POS_ORDER = Comparator
            .<BlockPos>comparingInt(p -> p.getX())
            .thenComparingInt(p -> p.getY())
            .thenComparingInt(p -> p.getZ());

    private final BlockPos framePos;
    private final int maxModules;

    /** 世界坐标 → 模块实例；TreeMap 保证遍历顺序与存档顺序一致 */
    private final TreeMap<BlockPos, IMultiblockModule> modules = new TreeMap<>(POS_ORDER);

    /** 按种类计数（懒计算？直接维护，增删都便宜） */
    private final EnumMap<ModuleKind, Integer> counts = new EnumMap<>(ModuleKind.class);

    /** 能力并集（增删时重算；模块数上限 32，重算成本可忽略） */
    private final EnumSet<ModuleCapability> capabilities = EnumSet.noneOf(ModuleCapability.class);

    /** 频道绑定（AE2 网格）；未成型/未联网时 null。只存引用，不做网络逻辑 */
    @Nullable
    private IGrid grid;

    public ModuleCluster(BlockPos framePos, int maxModules) {
        if (framePos == null) {
            throw new IllegalArgumentException("framePos 不能为 null");
        }
        if (maxModules <= 0) {
            throw new IllegalArgumentException("maxModules 必须为正: " + maxModules);
        }
        this.framePos = framePos.immutable();
        this.maxModules = maxModules;
    }

    public BlockPos framePos() {
        return framePos;
    }

    public int maxModules() {
        return maxModules;
    }

    public boolean canAcceptMore() {
        return modules.size() < maxModules;
    }

    /** 成员数 */
    public int size() {
        return modules.size();
    }

    public boolean isEmpty() {
        return modules.isEmpty();
    }

    /** 成员快照（按世界坐标排序） */
    public List<IMultiblockModule> modules() {
        return List.copyOf(modules.values());
    }

    /** 成员坐标快照（按世界坐标排序） */
    public List<BlockPos> memberPositions() {
        return List.copyOf(modules.keySet());
    }

    @Nullable
    public IMultiblockModule moduleAt(BlockPos worldPos) {
        return modules.get(worldPos);
    }

    public boolean contains(BlockPos worldPos) {
        return modules.containsKey(worldPos);
    }

    /** 某种模块有几台 */
    public int countOf(ModuleKind kind) {
        return counts.getOrDefault(kind, 0);
    }

    /** 种类计数快照（只读） */
    public Map<ModuleKind, Integer> moduleCounts() {
        return Collections.unmodifiableMap(new EnumMap<>(counts));
    }

    /** 能力并集快照（只读） */
    public Set<ModuleCapability> capabilities() {
        return Collections.unmodifiableSet(EnumSet.copyOf(capabilities));
    }

    public boolean hasCapability(ModuleCapability capability) {
        return capabilities.contains(capability);
    }

    /**
     * 并入一个模块。
     * <p>
     * 校验顺序（与 {@link ModuleAttachResult} 一一对应）：已属于别的母机 → 坐标重复 →
     * 台数上限。类型/贴附面/footprint 校验由 {@link IMultiblockFrame#attachModule} 在调用本方法前做。
     */
    public ModuleAttachResult add(IMultiblockModule module) {
        if (module == null) {
            return ModuleAttachResult.REJECTED_REMOVED;
        }
        ModuleCluster owner = module.cluster();
        if (owner != null && owner != this) {
            return ModuleAttachResult.REJECTED_OTHER_CLUSTER;
        }
        if (modules.containsKey(module.modulePos())) {
            return ModuleAttachResult.REJECTED_SLOT_OCCUPIED;
        }
        if (!canAcceptMore()) {
            return ModuleAttachResult.REJECTED_LIMIT;
        }
        modules.put(module.modulePos(), module);
        counts.merge(module.moduleKind(), 1, Integer::sum);
        recalcCapabilities();
        module.bindCluster(this);
        module.onAttachedToFrame(this);
        return ModuleAttachResult.ATTACHED;
    }

    /**
     * 摘除一个模块（幂等：不在本母机里返回 false，不回调）。
     *
     * @param reason 摘除原因，原样传给模块的 {@link IMultiblockModule#onDetachedFromFrame}
     */
    public boolean remove(IMultiblockModule module, DetachReason reason) {
        if (module == null || modules.get(module.modulePos()) != module) {
            return false;
        }
        modules.remove(module.modulePos());
        decrement(module.moduleKind());
        recalcCapabilities();
        module.bindCluster(null);
        module.onDetachedFromFrame(reason == null ? DetachReason.MANUAL : reason);
        return true;
    }

    /** 按坐标摘除（拆方块时只有位置是可靠的） */
    public boolean removeAt(BlockPos worldPos, DetachReason reason) {
        return remove(modules.get(worldPos), reason);
    }

    /** 解散整台母机（框架被拆 / 未成型）：所有模块按同一原因摘除 */
    public void dissolve(DetachReason reason) {
        for (IMultiblockModule module : new ArrayList<>(modules.values())) {
            remove(module, reason);
        }
        grid = null;
    }

    /** 绑定频道（AE2 网格）；传 null = 断网但模块还在（例如区块卸载/网络重建） */
    public void bindGrid(@Nullable IGrid grid) {
        this.grid = grid;
    }

    @Nullable
    public IGrid grid() {
        return grid;
    }

    public boolean isGridBound() {
        return grid != null;
    }

    // ── 存档 ──────────────────────────────────────────────────────────────

    /**
     * 成员记录（存档用）。只存"坐标 + 种类"，**不存模块实例**：
     * 加载时由各个方块实体按坐标重新登记（方块实体先加载，再认领）。
     */
    public record SavedMember(BlockPos pos, ModuleKind kind) {

        public SavedMember {
            if (pos == null || kind == null) {
                throw new IllegalArgumentException("SavedMember 的 pos/kind 不能为 null");
            }
            pos = pos.immutable();
        }
    }

    /** 当前成员快照（排序后），给主框架写 NBT 用 */
    public List<SavedMember> savedMembers() {
        List<SavedMember> out = new ArrayList<>(modules.size());
        for (IMultiblockModule m : modules.values()) {
            out.add(new SavedMember(m.modulePos(), m.moduleKind()));
        }
        return out;
    }

    /** 写 NBT（格式版本 + 框架坐标 + 上限 + 成员列表，成员按坐标排序 → 顺序稳定） */
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("format", FORMAT_VERSION);
        tag.putInt("frameX", framePos.getX());
        tag.putInt("frameY", framePos.getY());
        tag.putInt("frameZ", framePos.getZ());
        tag.putInt("maxModules", maxModules);
        ListTag list = new ListTag();
        for (SavedMember m : savedMembers()) {
            CompoundTag e = new CompoundTag();
            e.putInt("x", m.pos().getX());
            e.putInt("y", m.pos().getY());
            e.putInt("z", m.pos().getZ());
            e.putString("kind", m.kind().name());
            list.add(e);
        }
        tag.put("modules", list);
        return tag;
    }

    /**
     * 读成员列表（只读结构，不建实例）。对**不认识的种类**跳过并告警：
     * 新版本加的模块在老版本读档时只丢那一条，不会把整台母机读崩。
     */
    public static List<SavedMember> readMembers(CompoundTag tag) {
        ListTag list = tag.getList("modules", Tag.TAG_COMPOUND);
        List<SavedMember> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            ModuleKind kind = byNameOrNull(e.getString("kind"));
            if (kind == null) {
                com.ae2addon.AE2Addon.LOGGER.warn(
                        "[ae2addon][cluster] 读档遇到不认识的模块种类，已跳过: {}", e.getString("kind"));
                continue;
            }
            out.add(new SavedMember(
                    new BlockPos(e.getInt("x"), e.getInt("y"), e.getInt("z")), kind));
        }
        return out;
    }

    @Nullable
    private static ModuleKind byNameOrNull(String name) {
        for (ModuleKind kind : ModuleKind.values()) {
            if (kind.name().equals(name)) {
                return kind;
            }
        }
        return null;
    }

    // ── 内部 ──────────────────────────────────────────────────────────────

    private void decrement(ModuleKind kind) {
        Integer n = counts.get(kind);
        if (n == null || n <= 1) {
            counts.remove(kind);
        } else {
            counts.put(kind, n - 1);
        }
    }

    private void recalcCapabilities() {
        capabilities.clear();
        for (IMultiblockModule m : modules.values()) {
            Set<ModuleCapability> caps = m.capabilities();
            if (caps != null) {
                capabilities.addAll(caps);
            }
        }
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("ModuleCluster{frame=")
                .append(framePos.toShortString()).append(", modules=").append(modules.size()).append('/')
                .append(maxModules).append('[');
        boolean first = true;
        for (Map.Entry<ModuleKind, Integer> e : counts.entrySet()) {
            if (!first) {
                sb.append(", ");
            }
            first = false;
            sb.append(e.getKey()).append('x').append(e.getValue());
        }
        return sb.append("]}").toString();
    }
}
