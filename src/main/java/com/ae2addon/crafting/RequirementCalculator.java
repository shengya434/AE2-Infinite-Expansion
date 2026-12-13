package com.ae2addon.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * BigInteger 需求树估算器（带每单位需求缓存）。
 * <p>
 * 用途：下单前用 BigInteger 完整展开配方树，算出「最坏情况下」每个材料的
 * 总需求量（纯合成路径，不抵扣库存）。当任一材料需求超过 long 记账上限时，
 * AE2 原版模拟（long 记账）会溢出/卡死——本计算器在拦截点重新估算需求，
 * 从而把订单拆成多个安全批次。
 * <p>
 * 重要设计决策（2026-08-20 教训）：
 * <b>不抵扣库存</b>——无限存储（Mode 3）会把库存报告成 Long.MAX_VALUE 哨兵值，
 * 若按库存抵扣，需求树会因「库存全覆盖」而提前终止，链式配方（9a→1b→…）的
 * 指数级需求永远算不出来，导致拦截失效。纯配方树展开给出最坏上界，
 * 对「库存充足」的订单最多造成多余的拆批（每批快速从库存提取完成，无害）。
 * <p>
 * 性能优化（2026-08-22）：
 * <ul>
 *   <li><b>每单位需求缓存</b>：同一物品的「每单位最坏需求」只展开一次
 *       （按网格缓存，LRU 4096），下单时校验快照 + BigInteger 乘法缩放，
 *       不再每次请求都全量展开配方树（原实现：每次合成请求都展开一次）。</li>
 *   <li><b>单趟分析</b>：一次 {@link #analyze} 同时产出「是否超限 + 每单位需求 +
 *       最大安全批 + 需求明细」，替代原来的 isOversized + maxSafeBatch 双重展开。</li>
 *   <li><b>懒失效</b>：缓存条目保存展开时使用的配方列表快照；查询时逐个比对
 *       getCraftingFor 返回的列表（包含选配方时探测的候选），配方变了才重算。</li>
 *   <li><b>截断即超限</b>：展开预算耗尽时标记 truncated——需求少算不能当作
 *       「安全」，调用方必须拒绝订单而不是放行原版模拟（原实现静默截断 =
 *       低估 → 放行 → long 溢出卡死，正确性 bug，2026-08-22 修复）。</li>
 *   <li><b>EMC 忽略（2026-08-22 兼容计划撤回）</b>：AppliedE 的 TransmutationPattern
 *       （EMC 转换）输入是 EMCKey 假键——按 key 类型识别后跳过，不参与展开
 *       （是「忽略 EMC」不是「兼容 EMC」）。EMC 链的性能级拦截（系统 B）已撤回，
 *       拦截只按 SAFE_LIMIT 溢出级（系统 A）；EMC 链的非溢出订单走原版。
 *       教训：EMC 的存在让优化系统复杂度爆炸（双系统/优先级/假计划），
 *       定案：不为 EMC 做兼容优化。</li>
 * </ul>
 * 保守策略（宁高勿低，保证拆批后每批都安全）：
 * - 多配方优先选可展开且非 EMC 的最省配方
 * - 多选输入槽（possibleInputs）取数量最大的选项
 * - 忽略副产物抵扣
 * <p>
 * 防爆：显式 DFS 栈防环，按逻辑调用次数限制展开预算。
 * 每层只沿选中的配方展开，不会因多候选配方分支爆炸。
 */
public final class RequirementCalculator {

    /** 每网格缓存（grid 弱键：网格卸载/世界关闭后自动回收，不跨世界泄漏） */
    private static final WeakHashMap<IGrid, GridCache> CACHES = new WeakHashMap<>();

    private RequirementCalculator() {}

    private static final class GridCache extends RequirementEstimator<
            AEKey, IPatternDetails, IPatternDetails.IInput, GenericStack> {
        @Override
        IPatternDetails.IInput[] inputs(IPatternDetails pattern) {
            return pattern.getInputs();
        }

        @Override
        GenericStack[] candidates(IPatternDetails.IInput input) {
            return input.getPossibleInputs();
        }

        @Override
        long multiplier(IPatternDetails.IInput input) {
            return input.getMultiplier();
        }

        @Override
        AEKey key(GenericStack stack) {
            return stack.what();
        }

        @Override
        long amount(GenericStack stack) {
            return stack.amount();
        }

        @Override
        boolean isEmcKey(AEKey key) {
            try {
                String typeName = key.getType().getClass().getName();
                return typeName.contains("EMC") || typeName.contains("Emc");
            } catch (RuntimeException e) {
                return false;
            }
        }

        @Override
        long outputAmount(IPatternDetails pattern, AEKey key) {
            for (var out : pattern.getOutputs()) {
                if (out != null && out.what() != null && out.what().equals(key)) {
                    return out.amount();
                }
            }
            return 0;
        }

        @Override
        void onComputed(AEKey what, Plan<AEKey, IPatternDetails> plan) {
            if (!CraftingCompat.debugLogs) return;
            if (plan.rootOutAmount > 1) {
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug] 根样板一次出 {} 个（{}）→ 缩放时按 /{} 修正",
                        plan.rootOutAmount, plan.rootPattern.getClass().getSimpleName(), plan.rootOutAmount);
            }
            com.ae2addon.AE2Addon.LOGGER.info(
                    "[ae2addon][debug] 每单位需求 {}: {} 种材料, 截断={}",
                    what, plan.perUnit.size(), plan.truncated);
            int printed = 0;
            for (var e : plan.perUnit.entrySet()) {
                if (printed++ >= 20) {
                    com.ae2addon.AE2Addon.LOGGER.info(
                            "[ae2addon][debug]   ...共 {} 种", plan.perUnit.size());
                    break;
                }
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug]   {} = {}", e.getKey(), e.getValue());
            }
        }
    }

    private static RequirementEstimator.Plan<AEKey, IPatternDetails> cachedPerUnit(IGrid grid, AEKey what) {
        var cache = CACHES.computeIfAbsent(grid, ignored -> new GridCache());
        return cache.unit(what, grid.getCraftingService()::getCraftingFor);
    }

    /** 一次分析的结果（单趟产出全部答案）。 */
    public static final class Analysis {
        /** 是否超限（截断时强制视为超限） */
        public final boolean oversized;
        /** 配方树展开被预算截断：需求少算，无法证明安全，调用方必须拒绝订单 */
        public final boolean truncated;
        /** 安全单批产物量（未超限时 = amount） */
        public final long maxSafeBatch;
        /** 按 amount 缩放后的材料需求（BigInteger，供确认界面饱和显示） */
        public final Map<AEKey, BigInteger> needs;
        /** 每单位产物需求（缓存主数据） */
        public final Map<AEKey, BigInteger> perUnit;

        Analysis(boolean oversized, boolean truncated, long maxSafeBatch,
                 Map<AEKey, BigInteger> needs, Map<AEKey, BigInteger> perUnit) {
            this.oversized = oversized;
            this.truncated = truncated;
            this.maxSafeBatch = maxSafeBatch;
            this.needs = needs;
            this.perUnit = perUnit;
        }
    }

    /**
     * 单趟分析（缓存加速）：估算下单 (what, amount) 的最坏材料需求，
     * 并给出是否超限、最大安全单批产物量。
     * <p>
     * 2026-08-22 双系统拆分：
     * <ul>
     *   <li><b>系统 A（巨型订单，溢出级）</b>：任一材料需求 > overflowLimit（SAFE_LIMIT）
     *       → 拦截，按 overflowLimit 拆批（CPU long 记账安全；高单单位需求物品也能拆）。</li>
     *   <li><b>系统 B（性能保护，EMC 级）</b>：需求 > perfLimit（PERF_LIMIT）且链含 EMC
     *       配方 → 拦截，按 perfLimit 拆批（批次小、EMC 模拟快，原版计算卡死的真凶）。</li>
     *   <li>其余（含测试样板撑爆但无 EMC 的）→ 不拦截，放行原版（报缺料或执行）。</li>
     * </ul>
     */
    public static Analysis analyze(IGrid grid, AEKey what, long amount, long safeLimit) {
        var cached = cachedPerUnit(grid, what);
        var result = cached.analyze(amount, safeLimit);
        return new Analysis(result.oversized(), cached.truncated, result.maxSafeBatch(),
                result.needs(), cached.perUnit);
    }

    /** 兼容入口（BatchedCraftingOrder 用）：只算最大安全单批产物量。 */
    public static long maxSafeBatch(IGrid grid, AEKey what, long amount, long safeLimit) {
        return analyze(grid, what, amount, safeLimit).maxSafeBatch;
    }

    /**
     * 2026-08-27 方案2：用 BigInteger 估算直接构造批次真计划（simulation=false），
     * 完全绕过原版 AE2 模拟（long 累加在 999999×999999×batch 中间溢出 → 损坏计划）。
     * <p>
     * 由每单位需求 + 每单位样板执行次数缩放得到批次需求，饱和到 long 填充计划。
     * 注意：估算不抵扣库存（纯配方树最坏上界）——批次提交后由 CPU 按计划提取，
     * 库存足够时正常执行；缺料时 CPU 报缺料（与模拟拦截的饱和计划行为一致）。
     *
     * @return 真 CraftingPlan（simulation=false）；网格/节点不可用时返回 null
     */
    public static appeng.api.networking.crafting.ICraftingPlan buildBatchPlan(
            IGrid grid, AEKey what, long amount) {
        if (grid == null || what == null || amount <= 0) {
            return null;
        }
        var cached = cachedPerUnit(grid, what);
        if (cached.truncated) {
            // 估算被截断：无法证明安全，不能构造计划（调用方应拒绝）
            return null;
        }
        BigInteger amountBI = BigInteger.valueOf(amount);

        var used = new appeng.api.stacks.KeyCounter();
        // 只放叶子材料（无配方/外部提供）的<b>总需求</b>：中间产物（奇异点等）由 CPU
        // 按 patternTimes 执行样板合成，不能出现在 usedItems——否则原版
        // tryExtractInitialItems 尝试从网络提取中间物 → 无库存 → MISSING_INGREDIENT。
        // 2026-08-27 19:30 修复：此前用「缺口=总需求−库存」，用户无限模式库存巨大 →
        // gap=0 → usedItems 空 → tryExtractInitialItems 无事可做 → CPU inventory 空
        // → executeCrafting 所有 task 提取失败（1x提取 null，日志实锤）→ 订单卡死。
        // 原版语义：usedItems = 需从网络提取注入 CPU inventory 的初始材料（叶子总需求），
        // 库存不够时 tryExtractInitialItems 自然报 MISSING_INGREDIENT（正确缺料行为）。
        for (var e : cached.perUnitLeafNeeds.entrySet()) {
            // ⚠ 2026-09-19：必须 scaleToAmount（除以根样板单次产出），否则"64 出 64"的
            // 样板会把叶子需求算成 64 倍 —— 那是"真实合成数量比请求多 64 倍"的直接成因
            BigInteger need = cached.scaleToAmount(e.getValue(), amountBI);
            long needLong = need.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
            if (needLong > 0) {
                used.add(e.getKey(), needLong);
            }
        }
        Map<appeng.api.crafting.IPatternDetails, Long> patternTimes = new HashMap<>();
        for (var e : cached.perUnitPatternTimes.entrySet()) {
            // ⚠ 同上：不除 rootOut 的话，一次出 64 个的样板会被要求执行 64 倍的次数
            // （实测：每批 1.44e17 个产物，CPU 任务值却也是 1.44e17 次执行 → 多产 64 倍）
            BigInteger scaled = cached.scaleToAmount(e.getValue(), amountBI);
            patternTimes.put(e.getKey(), scaled
                    .min(BigInteger.valueOf(Long.MAX_VALUE)).longValue());
        }

        return new appeng.crafting.CraftingPlan(
                new appeng.api.stacks.GenericStack(what, amount),
                Long.MAX_VALUE,   // bytes（集成 CPU 无限存储；原版 CPU 也接受哨兵）
                false,            // simulation
                false,            // multiplePaths
                used,             // usedItems（缺口 = 总需求 - 库存）
                new appeng.api.stacks.KeyCounter(), // emittedItems
                new appeng.api.stacks.KeyCounter(), // missingItems
                patternTimes);
    }
}
