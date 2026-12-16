package com.ae2addon.block.multiblock;

import com.ae2addon.AE2Addon;
import com.ae2addon.block.multiblock.preset.BuiltinPresets;
import com.ae2addon.block.multiblock.preset.PresetTemplate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 经典 CPU 预设的方块视图，供搭建、回收、处理器扫描和客户端预览共用。 */
public final class IntegratedCpuStructure {
    private static final Map<PresetTemplate, Pattern> PATTERNS = new HashMap<>();

    private IntegratedCpuStructure() {}

    public static Pattern get() {
        return loadVariant(BuiltinPresets.EXPANDED);
    }

    public static Pattern loadVariant(String resourcePath) {
        return from(BuiltinPresets.cpu(resourcePath));
    }

    public static synchronized Pattern from(PresetTemplate template) {
        return PATTERNS.computeIfAbsent(template, Pattern::new);
    }

    public static final class Pattern {
        private final PresetTemplate template;
        private final BlockPos coreOffset;
        private final Map<Character, List<Block>> groups;
        private final List<PlanCell> plan;
        private final Extent extent;

        private Pattern(PresetTemplate template) {
            this.template = template;
            coreOffset = StructureMatcher.blockPos(template.coreOffset());
            var palette = new HashMap<Character, List<Block>>();
            template.declared().forEach((symbol, ids) -> {
                var blocks = new ArrayList<Block>();
                for (String id : ids) {
                    Block block = byName(id);
                    if (block == null) AE2Addon.LOGGER.warn("[ae2addon] 结构定义里的方块不存在，已跳过: {}", id);
                    else blocks.add(block);
                }
                if (!blocks.isEmpty()) palette.put(symbol, List.copyOf(blocks));
            });
            groups = Map.copyOf(palette);
            var cells = new ArrayList<PlanCell>();
            for (var cell : template.planCells()) {
                var p = cell.local();
                var accepted = expectedAt(p.x(), p.y(), p.z());
                if (accepted != null) cells.add(new PlanCell(p.x(), p.y(), p.z(), accepted));
            }
            plan = List.copyOf(cells);
            extent = computeExtent();
        }

        public int width() { return template.width(); }
        public int height() { return template.height(); }
        public int depth() { return template.depth(); }
        public BlockPos coreOffset() { return coreOffset; }
        public Map<Character, List<Block>> groups() { return groups; }
        public List<String> rows() { return template.rows(); }
        public String row(int y, int z) { return rows().get(y * depth() + z); }
        public List<PlanCell> plan() { return plan; }
        @Nullable public Extent occupiedExtent() { return extent; }

        public char symbolAt(int x, int y, int z) {
            if (x < 0 || x >= width() || y < 0 || y >= height() || z < 0 || z >= depth()) return '.';
            return template.symbolAt(x, y, z);
        }

        public boolean isIgnored(int x, int y, int z) {
            return symbolAt(x, y, z) == '~';
        }

        @Nullable
        public List<Block> expectedAt(int x, int y, int z) {
            return groups.get(symbolAt(x, y, z));
        }

        /** 轮廓沿用原网格的实体范围，核心若有实体符号也计入。 */
        @Nullable
        private Extent computeExtent() {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = -1, maxY = -1, maxZ = -1;
            for (int y = 0; y < height(); y++) {
                for (int z = 0; z < depth(); z++) {
                    for (int x = 0; x < width(); x++) {
                        if (expectedAt(x, y, z) == null) continue;
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                        minZ = Math.min(minZ, z);
                        maxZ = Math.max(maxZ, z);
                    }
                }
            }
            return maxX < 0 ? null : new Extent(minX, minY, minZ, maxX, maxY, maxZ);
        }
    }

    public record PlanCell(int x, int y, int z, List<Block> accepted) {}
    public record Extent(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}

    /** 注册名 → 方块；不存在返回 null（不抛异常，缺方块只跳过该符号） */
    @Nullable
    public static Block byName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id.contains(":") ? id : "minecraft:" + id);
        if (rl == null || !BuiltInRegistries.BLOCK.containsKey(rl)) {
            return null;
        }
        return BuiltInRegistries.BLOCK.get(rl);
    }

    /** 搭建器按原顺序在资源声明组之后追加替代品。 */
    public static List<Block> replacementsOf(Block base) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(base);
        if (key == null) return List.of();
        return PresetTemplate.replacementsOf(key.toString()).stream()
                .map(IntegratedCpuStructure::byName).filter(java.util.Objects::nonNull).toList();
    }

    public static boolean matches(BlockState state, @Nullable List<Block> expected) {
        if (expected == null) return state.isAir();
        for (Block block : expected) {
            if (block == state.getBlock() || replacementsOf(block).contains(state.getBlock())) return true;
        }
        return false;
    }

    /**
     * **结构覆盖到的世界坐标集合**（四种朝向都试，取并集）。
     * <p>
     * 用途：一键回收（2026-09-25）——把所有属于本结构的位置找出来，逐个拆掉。
     * 不要求"完全匹配"（结构可能已经缺块/被别的东西顶了），所以这里是**并集**：
     * 只要某个朝向下这一格落在模板的非空格上，就算结构的一格。
     * <p>
     * ⚠ 只返回**世界坐标非空气**的格：空气格本来就没东西可拆。
     * 控制器自己那一格永远不会出现（见 {@link Pattern#plan()} 里对 coreOffset 的排除）。
     *
     * @param level   服务端世界
     * @param corePos 控制器世界坐标
     * @param body    结构朝向；{@code null} = 四种朝向全试、取并集
     */
    public static List<BlockPos> coveredPositions(ServerLevel level, BlockPos corePos,
                                                  @Nullable Direction body) {
        return coveredPositions(level, corePos, get(), body);
    }

    /**
     * 同 {@link #coveredPositions(ServerLevel, BlockPos, Direction)}，但**用指定的结构定义**。
     * <p>
     * 2026-09-25：无拓展单元结构也要能成型后，一键回收必须按**实际匹配到的那份**来拆 ——
     * 否则按无拓展搭的建筑会被当成含拓展那份去拆，拆错格子。
     */
    public static List<BlockPos> coveredPositions(ServerLevel level, BlockPos corePos,
                                                  Pattern p,
                                                  @Nullable Direction body) {
        List<PlanCell> plan = p.plan();
        BlockPos core = p.coreOffset();
        List<BlockPos> out = new ArrayList<>();
        java.util.HashSet<BlockPos> seen = new java.util.HashSet<>();

        int first = 0;
        int last = body == null ? 3 : 0;
        for (int turn = first; turn <= last; turn++) {
            Direction dir = body != null ? body
                    : StructureMatcher.rotateAroundY(Direction.SOUTH, turn);
            Direction right = dir.getCounterClockWise();
            for (PlanCell cell : plan) {
                BlockPos pos = corePos.offset(
                        right.getStepX() * (cell.x() - core.getX()) + dir.getStepX() * (cell.z() - core.getZ()),
                        cell.y() - core.getY(),
                        right.getStepZ() * (cell.x() - core.getX()) + dir.getStepZ() * (cell.z() - core.getZ()));
                if (pos.equals(corePos) || !seen.add(pos)) {
                    continue;
                }
                if (level.getBlockState(pos).isAir()) {
                    continue;   // 空气没什么可拆的
                }
                out.add(pos);
            }
        }
        return out;
    }

    public static int placementCount() {
        return get().plan().size();
    }

    public static Map<Block, Integer> materialCounts() {
        Map<Block, Integer> counts = new HashMap<>();
        for (var cell : get().plan()) counts.merge(cell.accepted().get(0), 1, Integer::sum);
        return counts;
    }
}
