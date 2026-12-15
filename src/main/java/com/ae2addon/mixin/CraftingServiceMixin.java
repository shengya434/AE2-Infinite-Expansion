package com.ae2addon.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.CraftingSubmitErrorCode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.ae2addon.api.IntegratedCraftingServiceBridge;
import com.ae2addon.block.IntegratedCPURegistry;
import com.ae2addon.block.AssemblerRegistry;
import com.ae2addon.block.multiblock.qianji.CpuControllerBE;
import com.ae2addon.crafting.BatchedCraftingOrder;
import com.ae2addon.crafting.BatchedCraftingQueue;
import com.ae2addon.crafting.CraftingCompat;
import com.ae2addon.crafting.RequirementCalculator;
import com.ae2addon.util.ChatLog;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.math.BigInteger;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/**
 * 量子分裂线程（虚拟 CPU lane）：把集成 CPU 的虚拟 lane 注册进 AE2 的
 * CraftingService CPU 集合，实现多订单并行；目标 CPU 忙时自动改用空闲 lane。
 * 思路来自 OmniSequence-Transfinite 的 OmniCraftingServiceMixin。
 */
@Mixin(value = CraftingService.class, remap = false, priority = 1200)
public abstract class CraftingServiceMixin implements IntegratedCraftingServiceBridge {

    /**
     * 2026-08-27 重要修正：priority 语义 = 高者后应用、后执行。
     * 此前设 2500（> AE2-VM 的 2000）想让模拟拦截抢在 VM 前，实际相反：
     * 本模组后执行，VM 先 cancel → 本模组让路 → 巨型订单绕过拆批（实测
     * 20:25：有 AE2-VM 时无「模拟拦截」日志、patternTimes=Long.MAX 的
     * oak_stairs/blackstone 订单未拆批）。改回 1200（< VM 2000）：
     * 本模组先应用先执行 → 超限拦截 cancel → VM 后执行看到 isCancelled 尊重（
     * VM 字节码第 3 步 callback.isCancelled() → return，反编译确认）。
     */

    @Shadow
    @Final
    private Set<CraftingCPUCluster> craftingCPUClusters;

    @Shadow
    @Final
    private IGrid grid;

    /**
     * 超限订单上下文缓存（2026-08-21）：模拟拦截返回真 CraftingPlan 后，
     * 用 IdentityHashMap 按实例缓存 grid/level/simNode/perBatch/truncated
     * （[5]=uuid 去重，[6]=截断标志），
     * submitJob 时取出识别为巨型订单（原 DeferredCraftingPlan 类型识别
     * 已被 GTL 界面 mixin 强转 CraftingPlan 崩溃，废弃）。
     * key 是模拟拦截创建的真 CraftingPlan 实例（提交时同实例传入）。
     */
    @Unique
    private static final java.util.IdentityHashMap<ICraftingPlan, Object[]>
            ae2addon$deferredContexts = new java.util.IdentityHashMap<>();

    /**
     * 上下文缓存容量上限（防泄漏：计划被取消/requester 消失时条目永不 remove，
     * 超限直接清空——条目生命周期短，偶尔重拦截一次无害）。
     */
    @Unique
    private static final int AE2ADDON_DEFERRED_CONTEXT_MAX = 4096;

    /** 虚拟 CPU 刷新节流：至少间隔 tick 数（submitJob/updateCPUClusters 高频触发，
     *  批量订单每秒提交数百次，每次全量刷新注册表太浪费）。 */
    @Unique
    private static final long AE2ADDON_CPU_REFRESH_INTERVAL_TICKS = 20;

    @Unique
    private long ae2addon$lastCpuRefreshTick = Long.MIN_VALUE;

    @Inject(method = "updateCPUClusters", at = @At("RETURN"), require = 0)
    private void ae2addon$registerVirtualCpus(CallbackInfo callback) {
        // 事件驱动（updateList 脏标记）触发，不节流：CPU 列表变化时全量刷新。
        ae2addon$refreshIntegratedCpus(false);
    }

    /**
     * 每 tick lane 维护（2026-08-22）：必须在 craftingCPUClusters 迭代（
     * tickCraftingLogic）<b>之前</b>执行——迭代中 add/remove 会
     * ConcurrentModificationException（15:26 崩溃实锤：把 refreshLanes 挂进
     * tickCraftingLogic HEAD 导致 onServerEndTick 迭代期间改集合）。
     * updateCPUClusters 是事件驱动的（updateList），稳态不触发，所以这里
     * 是唯一的每 tick 钩子。
     */
    @Inject(method = "onServerEndTick", at = @At("HEAD"), require = 0)
    private void ae2addon$tickLaneMaintenance(CallbackInfo callback) {
        for (var blockEntity : IntegratedCPURegistry.all()) {
            if (blockEntity.isRemoved() || !blockEntity.isFormed()) {
                continue;
            }
            if (blockEntity instanceof CpuControllerBE city) {
                city.syncGrid();
                if (city.getMainNode().getGrid() != grid) continue;
            }
            blockEntity.refreshLanes();
        }
    }

    @Inject(method = "submitJob", at = @At("RETURN"), require = 0)
    private void ae2addon$keepSpareCpuAfterSubmit(ICraftingPlan job,
            ICraftingRequester requestingMachine, ICraftingCPU target,
            boolean prioritizePower, IActionSource source,
            CallbackInfoReturnable<ICraftingSubmitResult> callback) {
        // 批量提交高频路径：节流到 20 tick 一次（提交前 updateCPUClusters 已刷新过）
        ae2addon$refreshIntegratedCpus(true);
    }

    /**
     * 巨型订单自动分批：下单材料需求超 long 记账上限（模拟已溢出为负值）
     * 时，取消原提交，用 BigInteger 需求树重新估算并拆成多个安全批次，
     * 首批立即提交（返回真实 link），剩余批次入队串行执行。
     * 也处理模拟阶段拦截产生的 DeferredCraftingPlan（延迟计划）。
     */
    @Inject(method = "submitJob", at = @At("HEAD"), cancellable = true, require = 0)
    private void ae2addon$batchOversizedOrder(ICraftingPlan job,
            ICraftingRequester requestingMachine, ICraftingCPU target,
            boolean prioritizePower, IActionSource source,
            CallbackInfoReturnable<ICraftingSubmitResult> callback) {
        if (target instanceof CraftingCPUCluster lane && CpuControllerBE.controllerOf(lane) != null
                && (lane.getGrid() != grid || !lane.isActive() || IntegratedCPURegistry.ownerOf(lane) == null)) {
            callback.setReturnValue(CraftingSubmitResult.CPU_OFFLINE);
            return;
        }
        if (job == null || BatchedCraftingQueue.dispatchInProgress) {
            if (CraftingCompat.debugLogs) {
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug] submitJob早退 job={} sim={} dispatch={}",
                        job == null ? "null" : job.getClass().getSimpleName(),
                        job != null && job.simulation(), BatchedCraftingQueue.dispatchInProgress);
            }
            return;
        }
        // AE2-VM 等第三方 mod 接管模拟计算后，返回的模拟计划 simulation=true。
        // 普通模拟计划放行原版；超限的模拟计划也必须拆批（防溢出级订单绕过拆批）。
        if (job.simulation() && !ae2addon$isOversized(job)) {
            if (CraftingCompat.debugLogs) {
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug] submitJob模拟计划放行(不超限) job={}",
                        job.getClass().getSimpleName());
            }
            return;
        }

        // 2026-09-09：增殖样板计划替换——AE2-VM 在模拟期（beginCraftingCalculation）
        // 永远先接管（priority 2000 > 本模组 1200，本类模拟期拦截实际轮不到，实锤：
        // v31 启动后模拟拦截日志 0 次）且把「产物=输入」的增殖配方算成 missing 自身
        // （CRAFT END missing={模板}）→ VM 生成的增殖计划残缺：网络只有 1 颗种子时
        // UI 显示可用 1、提交后 CPU 卡进度 100%（10M 单实测）。
        // VM 不注入 submitJob，这里是本模组独占拦截点：finalOutput 命中模块白名单
        // 自指增殖样板时，用 buildModuleSettlePlan 的正确计划（种子1+材料链展开+
        // 增殖样板 safeTimes 次）替换 VM 的坏计划再走原版提交。
        if (!job.simulation() && job.finalOutput() != null
                && job.finalOutput().what() != null) {
            try {
                AEKey finalKey = job.finalOutput().what();
                if (AssemblerRegistry.moduleForGrid(this.grid) != null) {
                    // 是否模块白名单自指增殖样板（只替换增殖：普通合成 VM 算得对）
                    var patterns = grid.getCraftingService().getCraftingFor(finalKey);
                    boolean isModuleSelfRef = false;
                    if (patterns != null) {
                        for (var p : patterns) {
                            if (ae2addon$isCraftingPattern(p) && AssemblerRegistry.declares(grid, p)
                                    && ae2addon$isSelfReferentialPatternLocal(p)) {
                                isModuleSelfRef = true;
                                break;
                            }
                        }
                    }
                    if (isModuleSelfRef) {
                        long amount = job.finalOutput().amount();
                        ICraftingPlan replacement = ae2addon$buildModuleSettlePlan(
                                this.grid, finalKey, amount);
                        // ⚠ 2026-09-26 与 tryModuleSettlePlan 同一道闸门：需求乘爆 long 时
                        // expandMaterial 会把缺口兜底成 Long.MAX_VALUE/2（≈4.61e18，恰好等于
                        // OVERFLOW_THRESHOLD），这种已损坏的替换计划绝不能提交给 CPU ——
                        // 否则 CPU 拿假需求去网络提货，报「无法从网络取出」（伪装成缺料）。
                        // 这里改成不替换，让流程继续往下走到巨型订单拆批。
                        if (replacement != null
                                && (ae2addon$isOversized(replacement)
                                        || ae2addon$hasOverflow(replacement))) {
                            com.ae2addon.AE2Addon.LOGGER.warn(
                                    "[ae2addon] submitJob增殖替换计划超限（需求超出 long 记账范围）"
                                            + "→ 不替换，交给巨型订单拆批: what={} amount={}",
                                    finalKey, amount);
                            replacement = null;
                        }
                        if (replacement != null) {
                            com.ae2addon.AE2Addon.LOGGER.warn(
                                    "[ae2addon] submitJob替换增殖计划: what={} amount={}（VM计划缺失自身种子，改用模块即时结算计划）",
                                    finalKey, amount);
                            // 直接提交替换计划（@Inject 无法改原方法参数）。
                            // target 为集成 CPU 簇时直接提交；target==null（终端
                            // 自动选 CPU）时从注册表挑本网格空闲 lane 提交。
                            CraftingCPUCluster submitTo = null;
                            if (target instanceof CraftingCPUCluster selectedCpu) {
                                var city = CpuControllerBE.controllerOf(selectedCpu);
                                submitTo = city != null && selectedCpu.isBusy()
                                        ? city.createAndRegisterLane() : selectedCpu;
                            } else {
                                submitTo = ae2addon$findIdleIntegratedCpu();
                            }
                            if (submitTo != null) {
                                ICraftingSubmitResult replaced = submitTo.submitJob(
                                        grid, replacement, source, requestingMachine);
                                callback.setReturnValue(replaced);
                                callback.cancel();
                                return;
                            }
                            com.ae2addon.AE2Addon.LOGGER.warn(
                                    "[ae2addon] submitJob增殖替换：无可用集成CPU({})，放行原提交",
                                    target == null ? "null" : target.getClass().getSimpleName());
                        }
                    }
                }
            } catch (RuntimeException replaceError) {
                com.ae2addon.AE2Addon.LOGGER.warn(
                        "[ae2addon] submitJob增殖替换异常，按原计划继续: {}", replaceError.toString());
            }
        }

        // 巨型订单识别：从上下文缓存取（模拟拦截创建的真 CraftingPlan 实例）
        Object[] ctx = ae2addon$deferredContexts.remove(job);
        if (ctx != null) {
            if (CraftingCompat.debugLogs) {
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug] submitJob收到超限计划(上下文) what={} total={} perBatch={} truncated={}",
                        job.finalOutput() == null ? null : job.finalOutput().what(),
                        ctx[3], ctx[4], ctx[6]);
            }
            // 截断订单：配方树展开超预算（树过深/配方环），无法证明安全拆批 → 拒绝
            if (Boolean.TRUE.equals(ctx[6])) {
                ChatLog.err(ae2addon$levelOf(requestingMachine), null,
                        "配方树展开超预算（树过深或配方环），无法安全拆分，已拒绝");
                callback.setReturnValue(CraftingSubmitResult.simpleError(
                        CraftingSubmitErrorCode.CPU_TOO_SMALL));
                return;
            }
            // 去重：机器 requester 会反复提交同一计划，已受理的直接返回 CPU 忙
            if (BatchedCraftingQueue.isPlanAccepted((java.util.UUID) ctx[5])) {
                callback.setReturnValue(CraftingSubmitResult.simpleError(
                        CraftingSubmitErrorCode.CPU_BUSY));
                return;
            }
            var deferredOrder = BatchedCraftingOrder.createFromContext(
                    job, (appeng.api.networking.IGrid) ctx[0],
                    (net.minecraft.server.level.ServerLevel) ctx[1],
                    (appeng.api.networking.IGridNode) ctx[2],
                    (Long) ctx[3], (Long) ctx[4],
                    requestingMachine, source);
            if (deferredOrder == null) {
                ChatLog.err(ae2addon$levelOf(requestingMachine), null,
                        "订单需求超限且无法拆分，已拒绝");
                callback.setReturnValue(CraftingSubmitResult.simpleError(
                        CraftingSubmitErrorCode.CPU_TOO_SMALL));
                return;
            }
            try {
                ae2addon$acceptBatchedOrder(deferredOrder, requestingMachine, callback);
                BatchedCraftingQueue.markPlanAccepted((java.util.UUID) ctx[5]);
            } catch (RuntimeException e) {
                com.ae2addon.AE2Addon.LOGGER.error(
                        "[ae2addon] 超限计划受理异常", e);
                ChatLog.err(ae2addon$levelOf(requestingMachine), null,
                        "巨型订单受理异常，请查看日志");
                callback.setReturnValue(CraftingSubmitResult.simpleError(
                        CraftingSubmitErrorCode.NO_CPU_FOUND));
            }
            return;
        }

        boolean oversized = ae2addon$isOversized(job);
        if (CraftingCompat.debugLogs) {
            com.ae2addon.AE2Addon.LOGGER.info(
                    "[ae2addon][debug] submitJob检查超限 plan={} 超限={}",
                    job.getClass().getSimpleName(), oversized);
        }
        if (!oversized) {
            return;
        }

        var order = BatchedCraftingOrder.create(job, requestingMachine, source);
        if (order == null && requestingMachine == null) {
            // 2026-08-27 修复：VM 提交路径 requester 可能为 null → create 直接失败。
            // 用本 CraftingService 的 grid 兜底构造（requester 只用于拿网格/level）。
            order = BatchedCraftingOrder.createFromGrid(job, this.grid, source);
        }
        if (order == null) {
            if (ae2addon$hasOverflow(job)) {
                ChatLog.err(ae2addon$levelOf(requestingMachine), null,
                        "订单材料需求超出 CPU 记账上限且无法拆分，已拒绝");
                callback.setReturnValue(CraftingSubmitResult.simpleError(
                        CraftingSubmitErrorCode.CPU_TOO_SMALL));
            }
            // 巨大但有效且无法拆分（如残留测试样板导致 perBatch=1）：放行原版提交，
            // 由 CPU 报缺料或正常执行，避免误导性报错（2026-08-22）。
            return;
        }
        ae2addon$acceptBatchedOrder(order, requestingMachine, callback);
    }

    /**
     * 模拟阶段拦截：需求超限时不让 AE2 原版模拟器去算（会卡死在反复重试），
     * 直接用 BigInteger 估算需求、计算安全批次，返回真 CraftingPlan
     * （饱和估算值填充；submitJob 分支靠 isOversized 识别后拆批）。
     * <p>
     * 2026-08-21 修复：原来返回自定义 DeferredCraftingPlan（ICraftingPlan 伪实现），
     * GTL 整合包的界面 mixin（gtlcore/EAE 等）会把 ICraftingPlan 强转成
     * appeng.crafting.CraftingPlan（final Record 不可继承）→ ClassCastException。
     * 改为直接构造真 CraftingPlan，任何 cast 都能通过。
     */
    /**
     * 小额订单免估算阈值（2026-08-22）：下单量 ≤ 10^6 的物品不可能达到溢出级
     * （除非每单位需求病态到 ≥2.3×10^12，那种放行原版也会快速报缺料）。
     * 跳过 analyze/首次配方树展开——首次展开在服务端线程上跑，复杂配方图
     * 会让普通订单下单瞬间卡死游戏（实测 17:31）。大单才估算（缓存）。
     */
    @Unique
    private long ae2addon$cheapOrderAmount() {
        return com.ae2addon.crafting.CraftingCompat.cheapOrderAmount;
    }

    @Inject(method = "beginCraftingCalculation", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ae2addon$deferOversizedSimulation(Level level,
            ICraftingSimulationRequester simRequester, AEKey what, long amount,
            CalculationStrategy strategy,
            CallbackInfoReturnable<Future<ICraftingPlan>> callback) {
        // 2026-08-27：handler 是否被调用的诊断（VM 环境下曾出现 handler 完全不执行/被抢先，
        // debug 日志看不到，所以用 WARN 定位）。2026-09-22 v285：收进 debugLogs 开关 ——
        // 每次合成模拟都会打一行，平时太吵。
        if (com.ae2addon.config.AE2AddonConfig.debugLogs()) {
            com.ae2addon.AE2Addon.LOGGER.warn(
                    "[ae2addon] 模拟拦截被调用 what={} amount={} isCancelled={}",
                    what, amount, callback.isCancelled());
        }
        // 2026-08-29 诊断已清理：此前打印 getCraftingFor/getProviders 定位
        // 「用成品合成成品」，根因是接口 getEmitableItems 重写导致 canEmit=true，
        // 与第三方 mixin 无关，诊断代码已移除。
        // 2026-08-27：AE2-VM 等更高/同优先级 mod 已接管（cancel+setReturnValue）→ 让路，
        // 避免覆盖对方的计算结果（本类 priority=1200 低于 VM 的 2000，正常本模组先执行）。
        if (callback.isCancelled()) {
            if (CraftingCompat.debugLogs) {
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug] 模拟拦截让路: 已被其他mod接管(cancelled) what={} amount={}",
                        what, amount);
            }
            return;
        }
        if (level == null || level.isClientSide || what == null || amount <= 0) {
            if (CraftingCompat.debugLogs) {
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug] 模拟拦截早退 level={} what={} amount={}",
                        level, what, amount);
            }
            return;
        }
        // 装配模块即时结算（2026-09-06，2026-09-09 改为不看金额）：合成族 + 模块
        // 白名单请求直接在模拟期返回成功计划——AE2-VM 把模板复制(a+b=2a)等
        // 「产物=输入」增殖配方当递归判缺料/死循环（missing 自己），任务死在模拟期。
        // 无论金额大小都必须绕开 VM：小额(≤cheapOrderAmount)本是免估算路径，
        // 大额(>cheapOrderAmount)如 10M 增殖单会被 RC.analyze 判定不超限后放行
        // 原版/VM 模拟 → 卡死在「正在计算」（实测 21:30）。因此先无条件
        // 尝试即时结算，仅当目标不是模块白名单样板（结算失败）才回落金额分流。
        if (ae2addon$tryModuleSettlePlan(what, amount, callback)) {
            return;
        }
        // 小额订单免估算：直接走原版（不展开配方树，避免服务端线程卡顿）
        if (amount <= ae2addon$cheapOrderAmount()) {
            return;
        }
        long t0 = System.nanoTime();
        // 2026-08-27：拆批基准 = OVERFLOW_THRESHOLD (Long.MAX = 2^63-1，真溢出线)。
        // 需求 2^63 → 拆 (2^63-1)+1；2^64 → (2^63-1)×2+2。
        // 不用 SAFE_LIMIT (Long.MAX/4)——那是执行层保守余量，作拆批基准会
        // 把 10^16~10^18 级合法订单误判超限、拆出天文数字批次（定案）。
        var analysis = RequirementCalculator.analyze(
                grid, what, amount, BatchedCraftingOrder.OVERFLOW_THRESHOLD);
        // 2026-08-27：analyze 结果非 debug（VM 环境下曾判定未超限/异常，需无条件可见）
        com.ae2addon.AE2Addon.LOGGER.warn(
                "[ae2addon] 模拟拦截结果: what={} amount={} 超限={} 截断={} perBatch={} perUnit数={}",
                what, amount, analysis.oversized, analysis.truncated,
                analysis.maxSafeBatch,
                analysis.perUnit == null ? -1 : analysis.perUnit.size());
        if (CraftingCompat.debugLogs) {
            com.ae2addon.AE2Addon.LOGGER.info(
                    "[ae2addon][debug] 模拟拦截: what={} amount={} 超限={} 截断={} perBatch={} 耗时={}ms",
                    what, amount, analysis.oversized, analysis.truncated,
                    analysis.maxSafeBatch,
                    (System.nanoTime() - t0) / 1_000_000L);
        }
        if (!analysis.oversized) {
            return; // 需求安全，走原版模拟
        }
        if (!analysis.truncated && analysis.maxSafeBatch <= 1) {
            // 2026-08-22：perBatch=1（单单位需求 ≥ PERF_LIMIT，通常被残留测试样板/
            // 异常配方撑爆）且非截断 → 无法安全拆批，放行原版模拟。其计划若 long 溢出
            // 会被 submitJob 拒绝（见 ae2addon$hasOverflow）；若有效则报缺料或正常执行
            // ——都比误导性的「CPU 存储不足」好（实测 15:47：dark_oak_log 1kw
            // 单被测试样板撑爆，误报 CPU_TOO_SMALL）。
            if (CraftingCompat.debugLogs) {
                com.ae2addon.AE2Addon.LOGGER.info(
                        "[ae2addon][debug] 模拟拦截放行: perBatch<=1 无法拆批 what={} amount={}",
                        what, amount);
            }
            return;
        }
        // ⚠ 2026-09-26（反馈：拆批第 1 批提交被第三方 mod 判 INCOMPLETE_PLAN）：
        // 上面的 analysis 是用 OVERFLOW_THRESHOLD（Long.MAX）算的，它的 maxSafeBatch 会让
        // "最底层材料需求正好贴着 Long.MAX"（实测 perBatch=2.38e10，× 每单位 9^9 ≈ 9.22e18）。
        // 而 Applied Enhancements 的 CraftingServiceLongSafetyMixin 在 submitJob 里用
        // NativeCraftingLongSafety.validatePlan 做数值一致性校验，这种贴着溢出线的 plan 被判
        // "不安全" → 直接返回 INCOMPLETE_PLAN（跟缺料无关）。
        // 所以**拆批粒度另按 SAFE_LIMIT（Long.MAX/4）重算一次**，取两者较小的：
        // 判定"是否要拆批"仍用真溢出线（不能用 SAFE_LIMIT，会误伤 10^16~10^18 合法订单），
        // 而"每批多大"用留了余量的安全线。
        long perBatch = analysis.maxSafeBatch;
        try {
            perBatch = Math.min(perBatch, RequirementCalculator.maxSafeBatch(
                    grid, what, amount, BatchedCraftingOrder.SAFE_LIMIT));
        } catch (RuntimeException ignored) {
            // 重算失败 → 退回 analysis 的值（旧的贴线行为，不会更差）
        }

        // 超限：估算需求（饱和到 long 供确认界面显示）并返回真 CraftingPlan
        var used = new KeyCounter();
        for (var entry : analysis.needs.entrySet()) {
            used.add(entry.getKey(), entry.getValue()
                    .min(BigInteger.valueOf(Long.MAX_VALUE)).longValue());
        }
        var realPlan = new appeng.crafting.CraftingPlan(
                new appeng.api.stacks.GenericStack(what, amount),
                Long.MAX_VALUE,   // bytes
                false,            // simulation
                false,            // multiplePaths
                used,             // usedItems（饱和估算）
                new KeyCounter(), // emittedItems
                new KeyCounter(), // missingItems
                java.util.Map.of()); // patternTimes
        // 缓存上下文供 submitJob 识别（按实例 IdentityHashMap）
        ServerLevel serverLevel = level instanceof ServerLevel sl ? sl : null;
        appeng.api.networking.IGridNode simNode = null;
        try {
            simNode = simRequester == null ? null : simRequester.getGridNode();
        } catch (RuntimeException e) {
            com.ae2addon.AE2Addon.LOGGER.warn(
                    "[ae2addon] 模拟拦截: simRequester节点获取失败", e);
        }
        ae2addon$deferredContexts.put(realPlan, new Object[]{
                grid, serverLevel, simNode, amount, perBatch,
                java.util.UUID.randomUUID(), analysis.truncated});
        if (ae2addon$deferredContexts.size() > AE2ADDON_DEFERRED_CONTEXT_MAX) {
            // 防泄漏：超限清空（条目生命周期短，偶尔重拦截无害）
            ae2addon$deferredContexts.clear();
        }
        callback.setReturnValue(CompletableFuture.completedFuture(realPlan));
        if (CraftingCompat.debugLogs) {
            com.ae2addon.AE2Addon.LOGGER.info(
                    "[ae2addon] 模拟拦截：需求超限，改为真 CraftingPlan what={} amount={} perBatch={} truncated={}",
                    what, amount, perBatch, analysis.truncated);
        }
    }

    /**
     * 装配模块模拟期即时结算（2026-09-06）：目标产物被本网格装配模块白名单声明且属
     * 合成族时，直接返回成功计划（绕开 AE2-VM——VM 把模板复制 a+b=2a 这类
     * 「产物=输入」增殖配方当递归判缺料，任务死在模拟期，push 前结算轮不到）。
     * 计划按真实配方展开（used=单次输入×执行次数、patternTimes 全量），提交后由
     * 集成 CPU 的 push 前虚拟结算正常执行；预览/模拟调用不扣料不产料，无副作用。
     *
     * @return true = 已接管（caller 需 return）
     */
    @Unique
    private boolean ae2addon$tryModuleSettlePlan(AEKey what, long amount,
            CallbackInfoReturnable<Future<ICraftingPlan>> callback) {
        try {
            if (grid == null || what == null || amount <= 0) {
                return false;
            }
            if (AssemblerRegistry.moduleForGrid(grid) == null) {
                return false;
            }
            ICraftingPlan plan = ae2addon$buildModuleSettlePlan(grid, what, amount);
            if (plan == null) {
                return false;
            }
            // ⚠ 2026-09-26 修复（反馈：溢出对象本该由「巨型订单」自动拆批，而不是报缺料）：
            // 即时结算在这条路径上是**无条件优先**的（见 beginCraftingCalculation 里
            // 「先无条件尝试即时结算」那段注释），代价是它**绕过了紧随其后的
            // RequirementCalculator.analyze + 拆批判定**。
            // 于是当 buildModuleSettlePlan 里的 expandMaterial 递归展开把 needPer×times
            // 乘爆 long（兜底塞 Long.MAX_VALUE/2 ≈ 4.61e18，恰好等于 OVERFLOW_THRESHOLD），
            // 这个已损坏的计划会被直接提交给 CPU —— CPU 拿着 4.6e18 的假需求去网络提货，
            // 必然失败，表现为实测的「4.6E原石无法从网络取出」（伪装成缺料的算术溢出）。
            // 现在：计划一旦超限就不接管，返回 false 让调用方自然回落到后面的拆批路径
            // （RequirementCalculator.analyze → BatchedCraftingOrder 自动分批）。
            // 不超限时行为完全不变，增殖单绕开 VM 卡死的那条老路照旧。
            if (ae2addon$isOversized(plan) || ae2addon$hasOverflow(plan)) {
                com.ae2addon.AE2Addon.LOGGER.warn(
                        "[ae2addon] 模块即时结算计划超限（需求超出 long 记账范围）"
                                + "→ 不接管，回落到巨型订单拆批: what={} amount={}",
                        what, amount);
                return false;
            }
            callback.cancel();
            callback.setReturnValue(CompletableFuture.completedFuture(plan));
            return true;
        } catch (RuntimeException e) {
            com.ae2addon.AE2Addon.LOGGER.warn(
                    "[ae2addon] 模块即时结算异常，放行原路径: {}", e.toString());
            return false;
        }
    }

    /**
     * 构造装配模块即时结算计划（2026-09-09 从 tryModuleSettlePlan 拆出）：
     * 目标为模块白名单合成族样板时，绕过 AE2-VM 模拟（VM 把「产物=输入」的
     * 增殖配方当递归判缺料/死循环）直接构造正确计划。供两处使用：
     * ① 模拟期 beginCraftingCalculation（VM 先接管时实际轮不到，2026-09-09 实锤）；
     * ② submitJob 提交期（VM 不注入 submitJob，这里是本模组独占拦截点——
     *    10M 增殖单卡死方案：检测到 VM 生成的增殖坏计划时在此替换）。
     * 含自指种子 1 份起手 + 非自指材料递归展开（expandMaterial，库存不足自动
     * 走材料配方链）+ 增殖主样板 safeTimes 次。
     */
    @Unique
    private appeng.api.networking.crafting.ICraftingPlan ae2addon$buildModuleSettlePlan(
            appeng.api.networking.IGrid grid,
            AEKey what, long amount) {
        if (grid == null || what == null || amount <= 0) {
            return null;
        }
        // 找 what 的合成族样板且被模块声明
        java.util.Collection<appeng.api.crafting.IPatternDetails> patterns =
                grid.getCraftingService().getCraftingFor(what);
        if (patterns == null || patterns.isEmpty()) {
            return null;
        }
        appeng.api.crafting.IPatternDetails chosen = null;
        for (var p : patterns) {
            if (ae2addon$isCraftingPattern(p) && AssemblerRegistry.declares(grid, p)) {
                chosen = p;
                break;
            }
        }
        if (chosen == null) {
            return null;
        }
        var outs = chosen.getOutputs();
        long outPer = outs != null && outs.length > 0 && outs[0] != null
                ? Math.max(1, outs[0].amount()) : 1;
        long times = Math.max(1, (amount + outPer - 1) / outPer);
        var used = new KeyCounter();
        // 2026-09-09：去掉 Integer.MAX 截断——TaskProgress.value 是 long（反编译
        // 字节码实证 getfield value:J），100 亿级增殖单（times=5e9）此前被砍到
        // 21.4 亿次 → 任务值归零但产物不足 → 首次卡 100% 不完成（实测：
        // 100 亿单要下两次才出 200 亿）。long 域完整执行；ScaledPattern 批量
        // N× 乘法溢出由 multiplyExact 异常自动回退 1×（已有保护）。
        long safeTimes = times;
        // 自指种子集合（产物=输入的增殖配方，如模板复制）：种子 used 按
        // 「需要量 ∩ 网络库存」登记（2026-09-26 起；原来写死 1 份，导致合成界面的
        // 材料需求与真实库存完全脱节，100M 库存也只显示 1）；不足的部分由 CPU
        // 逐次结算靠产物倍增滚雪球补足。
        java.util.Set<AEKey> selfKeys = new java.util.HashSet<>();
        if (outs != null) {
            for (var o : outs) {
                if (o != null && o.what() != null) {
                    selfKeys.add(o.what());
                }
            }
        }
        java.util.Map<appeng.api.crafting.IPatternDetails, Long> patternTimes =
                new java.util.HashMap<>();
        patternTimes.put(chosen, safeTimes);
        // 2026-09-09 递归材料展开：非自指输入若网络库存不足，展开其合成配方链
        // （材料自己的配方样板，可能多级），只有真叶子才进 used。
        java.util.Set<AEKey> materialGuard = new java.util.HashSet<>(selfKeys);
        for (var inputGroup : chosen.getInputs()) {
            if (inputGroup == null || inputGroup.getPossibleInputs() == null
                    || inputGroup.getPossibleInputs().length == 0) {
                continue;
            }
            var gs = inputGroup.getPossibleInputs()[0];
            if (gs == null || gs.what() == null) {
                continue;
            }
            long mult = Math.max(1, inputGroup.getMultiplier());
            long needPer = gs.amount() * mult;
            if (needPer <= 0) {
                continue;
            }
            if (selfKeys.contains(gs.what())) {
                // ⚠ 2026-09-26 修正（反馈：合成界面输入 100M，材料需求却显示 1）：
                // **顶层**自指种子登记在这里，界面显示的就是这一条（上一轮改的
                // expandMaterial#subSelf 只管子输入递归，所以完全不生效）。
                // 原来写死 1 份（"1 份起手，其余靠滚雪球"），副作用是材料需求与真实库存脱节。
                // 现在按「需要量 ∩ 网络库存」登记：
                //   · 库存 ≥ 需要量 → 登记需要量（数字准确；每轮实际执行量仍被 taskRemaining
                //     夹住，不会过产）；
                //   · 库存 < 需要量 → 只登记库存（不误判缺料，缺口由产物倍增滚雪球补足）；
                //   · 至少 1 → 保住"1 份起手"的滚雪球语义。
                long seedNeed;
                try {
                    seedNeed = Math.multiplyExact(needPer, safeTimes);
                } catch (ArithmeticException overflow) {
                    used.add(gs.what(), Long.MAX_VALUE);
                    continue;
                }
                long seedStock = 0;
                try {
                    var seedStorage = grid.getStorageService().getInventory();
                    seedStock = seedStorage.extract(gs.what(), seedNeed,
                            appeng.api.config.Actionable.SIMULATE,
                            appeng.api.networking.security.IActionSource.empty());
                } catch (RuntimeException ignored) {
                    seedStock = 0;
                }
                long seedReg = Math.max(1L, Math.min(seedNeed, seedStock));
                used.add(gs.what(), seedReg);
                if (CraftingCompat.debugLogs) {
                    com.ae2addon.AE2Addon.LOGGER.info(
                            "[ae2addon][settle] 自指种子按库存登记: key={} 需要={} 库存={} 登记={}",
                            gs.what(), seedNeed, seedStock, seedReg);
                }
                continue;
            }
            // 库存抵扣：网络可提取的先用库存，缺口才展开配方链
            long needTotal;
            try {
                needTotal = Math.multiplyExact(needPer, safeTimes);
            } catch (ArithmeticException overflow) {
                // ⚠ 2026-09-26 修正（反馈：1e11 仍报「4.6E原石无法从网络取出」）：
                // 这里原来塞 Long.MAX_VALUE/2（≈4.61e18），而 isOversized 的阈值
                // OVERFLOW_THRESHOLD = Long.MAX_VALUE（BatchedCraftingOrder:54）——
                // 哨兵**比阈值小一半**，于是 `value >= OVERFLOW_THRESHOLD` 判 false，
                // 这个已损坏的计划被判成"正常"，绕过拆批直接提交给 CPU →
                // CPU 拿 4.61e18 假需求去网络提货，报「无法从网络取出」（伪装成缺料）。
                // 改成 Long.MAX_VALUE：与阈值一致，也与 AE2-VM 自己的 cap 哨兵同形
                // （见 ae2addon$isOversized 里"用 > 会漏判"那段注释）。
                used.add(gs.what(), Long.MAX_VALUE);
                continue;
            }
            if (needTotal <= 0) {
                continue;
            }
            ae2addon$expandMaterial(grid, gs.what(), needTotal,
                    used, patternTimes, materialGuard, 0);
        }
        var plan = new appeng.crafting.CraftingPlan(
                new appeng.api.stacks.GenericStack(what, amount),
                Long.MAX_VALUE,
                false,            // simulation
                false,            // multiplePaths
                used,
                new KeyCounter(), // emittedItems
                new KeyCounter(), // missingItems（自指种子由 used 提取，网络有即可）
                patternTimes);
        com.ae2addon.AE2Addon.LOGGER.warn(
                "[ae2addon] 模块即时结算: what={} amount={} 配方={} times={} 输入={}种（绕开 VM 模拟）",
                what, amount, chosen.getClass().getSimpleName(), safeTimes, used.size());
        return plan;
    }

    // ── 增殖材料递归展开（2026-09-09）──

    /**
     * 递归展开材料的配方链：非自指输入若网络库存不足，则把缺口转交该材料的
     * 合成配方（子任务），直到叶子（无配方/库存充足）。支持多级：增殖要钻石、
     * 钻石没货但钻石有配方（材料链 A→B→C…层层合成）。
     *
     * @param used 需要从网络库存提取的叶子材料（真库存/无配方才进 used）
     * @param patternTimes 合成配方执行次数（增殖样板 + 材料子配方共享）
     * @param guard 防环：已展开过的材料 key 集合（自身种子已处理）
     * @param depth 递归深度上限（防配方环 A→B→A 死循环）
     */
    @Unique
    private void ae2addon$expandMaterial(appeng.api.networking.IGrid grid,
            AEKey material, long need,
            KeyCounter used,
            java.util.Map<appeng.api.crafting.IPatternDetails, Long> patternTimes,
            java.util.Set<AEKey> guard, int depth) {
        try {
            if (need <= 0 || material == null) {
                return;
            }
            if (depth > 12) {
                // 展开深度超限（疑似配方环）：剩余缺口退回叶子，由库存/缺料自然处理
                used.add(material, need);
                return;
            }
            if (!guard.add(material)) {
                // 已在展开链上：配方环（A→B→A）。缺口无法自举，当叶子处理。
                used.add(material, need);
                return;
            }
            try {
                // 1) 库存抵扣：网络能直接提取的先用库存（含无限元件哨兵）
                long inStock = 0;
                try {
                    var storage = grid.getStorageService().getInventory();
                    // SIMULATE 探活可提取量（不真实扣库）；返回 min(need, 实际可得)
                    inStock = storage.extract(material, need,
                            appeng.api.config.Actionable.SIMULATE,
                            appeng.api.networking.security.IActionSource.empty());
                } catch (RuntimeException inventoryError) {
                    inStock = 0;
                }
                if (inStock >= need) {
                    used.add(material, need); // 库存够：整需求进 used（CPU 从网络提取）
                    return;
                }
                if (inStock > 0) {
                    used.add(material, inStock);
                    need -= inStock;
                }
                // 2) 剩余缺口：找材料的合成配方（合成族 + 模块白名单）
                java.util.Collection<appeng.api.crafting.IPatternDetails> recipes =
                        grid.getCraftingService().getCraftingFor(material);
                if (recipes == null || recipes.isEmpty()) {
                    used.add(material, need); // 无配方叶子：缺口回 used（库存不够自然缺料）
                    return;
                }
                appeng.api.crafting.IPatternDetails sub = null;
                for (var p : recipes) {
                    if (ae2addon$isCraftingPattern(p) && AssemblerRegistry.declares(grid, p)
                            && !ae2addon$isSelfReferentialPatternLocal(p)) {
                        sub = p;
                        break;
                    }
                }
                if (sub == null) {
                    // 无可用配方：叶子（虚拟结算只认模块白名单合成族；真实机器配方
                    // 不在白名单的走原版模拟路径，这里不展开避免误判）
                    used.add(material, need);
                    return;
                }
                // 3) 子配方执行次数 = ceil(need / 单次产出 material 量)
                long subOut = 0;
                for (var o : sub.getOutputs()) {
                    if (o != null && o.what() != null && o.what().equals(material)) {
                        subOut = Math.max(subOut, o.amount());
                    }
                }
                if (subOut <= 0) {
                    used.add(material, need);
                    return;
                }
                long subTimes = Math.max(1, (need + subOut - 1) / subOut);
                patternTimes.merge(sub, subTimes, Long::sum);
                // 4) 递归子配方的输入
                for (var inputGroup : sub.getInputs()) {
                    if (inputGroup == null || inputGroup.getPossibleInputs() == null
                            || inputGroup.getPossibleInputs().length == 0) {
                        continue;
                    }
                    var subGs = inputGroup.getPossibleInputs()[0];
                    if (subGs == null || subGs.what() == null) {
                        continue;
                    }
                    // 子配方输入若与子配方产物同种（子增殖/环），跳过（种子交给上层自指逻辑）
                    boolean subSelf = false;
                    for (var so : sub.getOutputs()) {
                        if (so != null && so.what() != null
                                && so.what().equals(subGs.what())) {
                            subSelf = true;
                            break;
                        }
                    }
                    if (subSelf) {
                        // ⚠ 2026-09-26 修正（反馈：网络里有 100M 叶子材料，自指增殖的材料需求却写 1）：
                        // 这里原来写死 `used.add(what, 1)`（"1 份起手，其余靠滚雪球"）。用意是避免
                        // "全量种子需求备不齐 → AE2 直接判缺料"，但副作用是**材料需求 / 可用判断与真实
                        // 库存完全脱节**（100M 库存也只显示 1）。
                        // 现在按「需要量 ∩ 网络库存」登记：
                        //   · 库存 ≥ 需要量 → 登记需要量（数字准确；每轮实际执行量仍被 taskRemaining
                        //     夹住，所以不会过产）；
                        //   · 库存 < 需要量 → 只登记库存（不会误判缺料，缺口由产物倍增滚雪球补足）；
                        //   · 至少 1：保住"1 份起手"的滚雪球语义。
                        long seedMult = Math.max(1, inputGroup.getMultiplier());
                        long seedNeed;
                        try {
                            seedNeed = Math.multiplyExact(
                                    Math.multiplyExact(subGs.amount(), seedMult), subTimes);
                        } catch (ArithmeticException overflow) {
                            used.add(subGs.what(), Long.MAX_VALUE);
                            continue;
                        }
                        if (seedNeed <= 0) {
                            used.add(subGs.what(), 1L);
                            continue;
                        }
                        long seedStock = 0;
                        try {
                            var seedStorage = grid.getStorageService().getInventory();
                            seedStock = seedStorage.extract(subGs.what(), seedNeed,
                                    appeng.api.config.Actionable.SIMULATE,
                                    appeng.api.networking.security.IActionSource.empty());
                        } catch (RuntimeException ignored) {
                            seedStock = 0;
                        }
                        used.add(subGs.what(), Math.max(1L, Math.min(seedNeed, seedStock)));
                        continue;
                    }
                    long subMult = Math.max(1, inputGroup.getMultiplier());
                    long subNeed;
                    try {
                        subNeed = Math.multiplyExact(
                                Math.multiplyExact(subGs.amount(), subMult), subTimes);
                    } catch (ArithmeticException overflow) {
                        used.add(subGs.what(), Long.MAX_VALUE);
                        continue;
                    }
                    if (subNeed > 0) {
                        ae2addon$expandMaterial(grid, subGs.what(), subNeed,
                                used, patternTimes, guard, depth + 1);
                    }
                }
            } finally {
                guard.remove(material);
            }
        } catch (RuntimeException e) {
            com.ae2addon.AE2Addon.LOGGER.warn(
                    "[ae2addon] 材料递归展开异常（material={}）: {}", material, e.toString());
        }
    }

    /** 自指配方本地判定（产物=输入同种；与 CraftingCpuLogicMixin 同语义，mixin 间不互引用）。 */
    @Unique
    private static boolean ae2addon$isSelfReferentialPatternLocal(
            appeng.api.crafting.IPatternDetails pattern) {
        if (pattern == null) {
            return false;
        }
        var outs = pattern.getOutputs();
        if (outs == null || outs.length == 0) {
            return false;
        }
        for (var inGroup : pattern.getInputs()) {
            if (inGroup == null || inGroup.getPossibleInputs() == null) {
                continue;
            }
            for (var gs : inGroup.getPossibleInputs()) {
                if (gs == null || gs.what() == null) {
                    continue;
                }
                for (var out : outs) {
                    if (out != null && out.what() != null
                            && out.what().equals(gs.what())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 合成族判定（与 CraftingCpuLogicMixin 同逻辑，mixin 间不互相引用）。 */
    @Unique
    private static boolean ae2addon$isCraftingPattern(appeng.api.crafting.IPatternDetails pattern) {
        if (pattern == null) {
            return false;
        }
        String name = pattern.getClass().getName();
        return !name.endsWith("AEProcessingPattern")
                && (name.endsWith("AECraftingPattern")
                        || name.endsWith("AEStonecuttingPattern")
                        || name.endsWith("AESmithingTablePattern")
                        || name.contains("CraftingPattern"));
    }

    /** 受理拆批订单：入队异步执行，返回成功（无 link，调用方按受理处理）。 */
    @Unique
    private static void ae2addon$acceptBatchedOrder(BatchedCraftingOrder order,
            ICraftingRequester requestingMachine,
            CallbackInfoReturnable<ICraftingSubmitResult> callback) {
        BatchedCraftingQueue.add(order);
        ChatLog.info(ae2addon$levelOf(requestingMachine), null,
                "订单需求超限，已受理并拆分为 " + order.getBatchCount()
                        + " 批逐批执行");
        // 成功受理：errorCode=null → successful()=true；link 为 null（真实批次由队列提交）
        callback.setReturnValue(new CraftingSubmitResult(null, null, null));
    }

    /**
     * 目标集成 CPU 忙时，自动把任务重定向到空闲虚拟 lane。
     */
    @Inject(method = "submitJob", at = @At("HEAD"), cancellable = true, require = 0)
    private void ae2addon$redirectBusyIntegratedCpu(ICraftingPlan job,
            ICraftingRequester requestingMachine, ICraftingCPU target,
            boolean prioritizePower, IActionSource source,
            CallbackInfoReturnable<ICraftingSubmitResult> callback) {
        if (job == null || job.simulation()
                || !(target instanceof CraftingCPUCluster selected)
                || !selected.isBusy()) {
            return;
        }
        var owner = IntegratedCPURegistry.ownerOf(selected);
        if (owner == null || !owner.isFormed() || selected.getGrid() != grid) {
            return;
        }
        var replacement = owner instanceof CpuControllerBE
                ? owner.createAndRegisterLane() : owner.getOrCreateIdleCpu();
        if (replacement == null || replacement == selected) {
            return;
        }
        if (!ae2addon$diagLogged) {
            ae2addon$diagLogged = true;
            com.ae2addon.AE2Addon.LOGGER.info(
                    "[ae2addon] 量子分裂生效！busy CPU={} → 重定向到空闲 lane={}",
                    selected.getCoProcessors(), replacement.getCoProcessors());
        }
        callback.setReturnValue(replacement.submitJob(grid, job, source, requestingMachine));
        owner.ensureOneIdleCpu();
    }

    @Unique
    private static boolean ae2addon$diagLogged;

    /**
     * 计划是否已 long 溢出（出现负值）：溢出计划已损坏，绝不能提交给 CPU。
     * 与 ae2addon$isOversized 区分：负值=损坏必须拒；正值巨大=有效（可能缺料/可执行）。
     */
    @Unique
    private static boolean ae2addon$hasOverflow(ICraftingPlan plan) {
        try {
            for (var entry : plan.usedItems()) {
                if (entry.getLongValue() < 0) {
                    return true;
                }
            }
            for (var times : plan.patternTimes().values()) {
                if (times < 0) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            return true;
        }
        return false;
    }

    /**
     * 超限检测：usedItems/patternTimes 出现负值（long 溢出损坏）
     * 或超过 OVERFLOW_THRESHOLD（Long.MAX/2 ≈ 4.6×10^18，接近真溢出 2^63）
     * → 判定为巨型订单（拦截拆批）。
     * <p>
     * 2026-08-27 修正：原用 SAFE_LIMIT (Long.MAX/4) 太保守，AE2-VM 精确计算
     * 的 10^16~10^18 级订单（远未到 2^63 溢出）会被误判超限强行拆批，
     * 批数超上限反而拆批失败（实测「溢出拆批没成功」）。
     */
    @Unique
    private static boolean ae2addon$isOversized(ICraftingPlan plan) {
        try {
            for (var entry : plan.usedItems()) {
                long value = entry.getLongValue();
                // >= 而非 >：AE2-VM 把超限需求 cap 成 Long.MAX_VALUE 哨兵（正好等于阈值），
                // 用 > 会漏判（Long.MAX > Long.MAX = false）→ 订单按 cap 值提交只发 Long.MAX 材料
                // （实测 16:00：真实需求 2^64 只发出 9223372036854775807）。
                if (value < 0 || value >= BatchedCraftingOrder.OVERFLOW_THRESHOLD) {
                    return true;
                }
            }
            for (var times : plan.patternTimes().values()) {
                if (times < 0 || times >= BatchedCraftingOrder.OVERFLOW_THRESHOLD) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            return true;
        }
        return false;
    }

    /**
     * 找一个同网格的空闲集成 CPU lane（增殖计划替换提交用，2026-09-09）：
     * 终端自动选 CPU 提交时 target=null，此处理选空闲 lane。
     * 先 ensureOneIdleCpu 确保有空闲 lane，再取之；找不到返回 null。
     */
    @Unique
    private CraftingCPUCluster ae2addon$findIdleIntegratedCpu() {
        try {
            for (var blockEntity : IntegratedCPURegistry.all()) {
                if (blockEntity.isRemoved() || !blockEntity.isFormed()) {
                    continue;
                }
                // 只认本网格（跨网络误提交=任务永远不动）
                appeng.api.networking.IGrid beGrid = null;
                try {
                    var node = blockEntity.getMainNode() == null
                            ? null : blockEntity.getMainNode().getNode();
                    if (node != null) {
                        beGrid = node.getGrid();
                    }
                } catch (RuntimeException ignored) {
                    // 网格未就绪：跳过
                }
                if (beGrid != this.grid) {
                    continue;
                }
                blockEntity.ensureOneIdleCpu();
                var cpu = blockEntity.getOrCreateIdleCpu();
                if (cpu != null && !cpu.isDestroyed() && cpu.isActive() && !cpu.isBusy()) {
                    return cpu;
                }
            }
        } catch (RuntimeException e) {
            com.ae2addon.AE2Addon.LOGGER.warn(
                    "[ae2addon] 查找空闲集成CPU异常: {}", e.toString());
        }
        return null;
    }

    @Unique
    private static ServerLevel ae2addon$levelOf(ICraftingRequester requester) {
        try {
            if (requester != null && requester.getActionableNode() != null) {
                return requester.getActionableNode().getLevel();
            }
        } catch (RuntimeException ignored) {
            // 节点未就绪
        }
        return null;
    }

    private void ae2addon$refreshIntegratedCpus(boolean throttled) {
        // 节流（仅 submitJob 高频路径）：至少间隔 20 tick 才全量扫描一次注册表
        if (throttled) {
            long tick = appeng.hooks.ticking.TickHandler.instance().getCurrentTick();
            if (tick - ae2addon$lastCpuRefreshTick < AE2ADDON_CPU_REFRESH_INTERVAL_TICKS) {
                return;
            }
            ae2addon$lastCpuRefreshTick = tick;
        }
        int registered = 0;
        for (var blockEntity : IntegratedCPURegistry.all()) {
            if (blockEntity.isRemoved() || !blockEntity.isFormed()) {
                continue;
            }
            // 2026-08-27 修复：只注册本网格的 lane。此前遍历全局注册表，
            // 把其他网络的 lane 也注册进当前 CraftingService → AE2 终端可看到
            // 其他网络的 CPU 并跨网络下单（实测 20:15：未连接其他网络
            // 的 CPU，也能用本网络终端给别的网络 CPU 下单）。
            appeng.api.networking.IGrid beGrid = null;
            try {
                var node = blockEntity.getMainNode() == null
                        ? null : blockEntity.getMainNode().getNode();
                if (node != null) {
                    beGrid = node.getGrid();
                }
            } catch (RuntimeException ignored) {
                // 网格未就绪：跳过（下轮刷新再试）
            }
            if (beGrid != this.grid) {
                continue;
            }
            // 提交任务后主簇可能已忙：确保有空闲虚拟 lane 再注册，
            // 否则自动模式选 CPU 时看不到可用的 lane（量子分裂失效的根因）
            blockEntity.ensureOneIdleCpu();
            for (var cpu : blockEntity.allCpus()) {
                if (!cpu.isDestroyed() && cpu.isActive()) {
                    ae2addon$registerCpu(cpu);
                    registered++;
                }
            }
        }
        if (registered != ae2addon$lastRegisteredCount) {
            ae2addon$lastRegisteredCount = registered;
            com.ae2addon.AE2Addon.LOGGER.info(
                    "[ae2addon] 虚拟CPU注册: 当前注册{}个lane（注册表内方块{}个）",
                    registered, IntegratedCPURegistry.all().size());
        }
    }

    @Unique
    private static int ae2addon$lastRegisteredCount = -1;

    // CraftingLinkNexus.isDead 通过 hasCpu 判断作业是否失去执行者。
    // 暂停时保留关联，CPU 仍已从可选列表和 tick 集合中撤下。
    @Inject(method = "hasCpu", at = @At("RETURN"), cancellable = true)
    private void ae2addon$keepPausedLink(ICraftingCPU cpu, CallbackInfoReturnable<Boolean> callback) {
        if (!callback.getReturnValue() && cpu instanceof CraftingCPUCluster lane) {
            var city = CpuControllerBE.controllerOf(lane);
            if (city != null && city.holdsJob(grid, lane)) callback.setReturnValue(true);
        }
    }

    // ── IntegratedCraftingServiceBridge 实现 ──

    @Override
    public void ae2addon$unregisterCpu(CraftingCPUCluster cluster) {
        if (cluster != null) {
            craftingCPUClusters.remove(cluster);
        }
    }

    @Override
    public void ae2addon$registerCpu(CraftingCPUCluster cluster) {
        if (cluster != null && !cluster.isDestroyed() && craftingCPUClusters.add(cluster)
                && CpuControllerBE.controllerOf(cluster) != null
                && cluster.craftingLogic.getLastLink() instanceof appeng.crafting.CraftingLink link) {
            ((CraftingService) (Object) this).addLink(link);
        }
    }
}
