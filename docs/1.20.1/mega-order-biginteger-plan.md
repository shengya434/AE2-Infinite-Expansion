# 巨型订单 BigInteger 改造清单（1.20.1 / AE2 15.4.10 / ae2-addon 2.0.1dev）

> 2026-10-25 与 sensei 讨论后落盘。**只做设计清单，不动代码。**
> 目标：让「单订单合成容量」不再受 `long` 限制；真实存储字节用 BigInteger 记账；不碰 Forge/AE2 的物品发配与网络发包路径。

## 0 已拍板的决策

| # | 决策 | 说明 |
|---|---|---|
| D1 | **真实存储口径 = 同时在跑的批次峰值占用** | 批次提交成功后 `usedBytes += 该批 plan.bytes()`；批次完成/失败/取消时减回。峰值用于面板显示与准入判断 |
| D2 | **超 Long.MAX 的交付记账，先按性能最高的写法** | `delivered` 用 BigInteger 累加，不做额外模拟、不二次扫描、不引入队列；后续按实机测试再调 |
| D3 | **单批上限不用 Long.MAX** | `Long.MAX` 会触发第三方 mixin 的数值一致性校验（`Applied Enhancements` 的 `CraftingServiceLongSafetyMixin` → `INCOMPLETE_PLAN`，2026-09-26 实测）。候选：维持 `Long.MAX/4`（现状）或放宽到 `Long.MAX/2` |

## 1 分层（三层分账）

```
订单层  BigInteger   total / delivered / remaining / 批次推进
存储层  BigInteger   峰值占用 = Σ(在跑批次 plan.bytes())
物理层  long          GenericStack / KeyCounter / insertItem / 网络包 / 元件面板
```

**硬约束**：进 `CraftingPlan` 的每批数量、`GenericStack.amount`、`KeyCounter` 值永远是 `long`。BigInteger 只在订单驱动器和存储账本里存在。

## 2 逐文件改动

### 2.1 `src/main/java/com/ae2addon/crafting/BatchedCraftingOrder.java`（43,494 B）

| 位置 | 现状 | 改成 |
|---|---|---|
| `:113` | `private final long totalAmount` | `private final BigInteger totalAmount` |
| `:116` | `private final List<Long> batchAmounts` | **删除预生成**，改 `private final long batchSize;` + `private BigInteger delivered = ZERO;` |
| `:150` | `private int completedCount` | 保留（仅批次计数，用于日志/进度文案） |
| `:171-181` | `BatchProgress{ long amount; Future<ICraftingPlan> pendingSimulation; ICraftingLink link; boolean waitingTemplate; }` | 加 `long bytes`（该批计划真实 bytes，入峰值账本用） |
| `:182-196` | 构造 `long totalAmount, List<Long> batchAmounts` | `BigInteger totalAmount, long batchSize` |
| `:210-219` | `splitBatches(long total, long perBatch)` | 删除；改 `private long nextBatch()`：`remaining = total - delivered`，`min(batchSize, remaining)`（`remaining` 超 long 时饱和到 `batchSize`） |
| `:234`（restore） | `splitBatches(snapshot.totalAmount, snapshot.perBatch)` | 直接由 BigInteger 的 `total - delivered` 推进，不再物化批次表 |
| `:249` `snapshot()` | 写 `totalAmount`/`perBatch` | 写 `totalAmount`(BigInteger) + `batchSize` |
| `:667` `fillWindow()` | `batchAmounts.get(nextBatchIndex)` | `nextBatch()` |
| `:879` `getTotalAmount()` | `long` | `BigInteger`（调用方见 2.6，都是显示） |

**新增**：`private BigInteger usedBytes = ZERO;` / `public BigInteger getUsedBytes()` / `public BigInteger getPeakUsedBytes()`。
提交成功时 `usedBytes = usedBytes.add(BigInteger.valueOf(plan.bytes()))` 并更新 `peakUsedBytes`；批次终结（成功/失败/取消/链路取消）时减回。

**不动**：`MAX_CONCURRENT` / `effectiveConcurrency()`（`:65-85`）、`simulatedPlans`/`simulatingAmounts`（`:100-107`，key 仍是 `long` 批次量）、`busySinceTick` 判死（`:158`）、`MAX_LINK_CANCEL_RETRIES`（`:168`）。

### 2.2 `src/main/java/com/ae2addon/crafting/RequirementCalculator.java`（32,685 B）

| 位置 | 改动 |
|---|---|
| `:186` `analyze(IGrid, AEKey, long amount, long safeLimit)` | 新增重载 `analyze(IGrid, AEKey, BigInteger amount, long safeLimit)`；原 long 版委托到它（`BigInteger.valueOf`） |
| `:216` `maxSafeBatch(IGrid, AEKey, long, long)` | 同上加重载 |
| `:230` `buildBatchPlan(IGrid, AEKey, long amount)` | **保持 long**——每批必须能塞进 `CraftingPlan`；补注释说明它是物理边界 |
| `:269-277` | `new CraftingPlan(..., Long.MAX_VALUE, ...)` 的 `bytes` 参数 → 见 §4 P2 |

### 2.3 `src/main/java/com/ae2addon/data/MegaOrderSavedData.java`

| 位置 | 现状 | 改成 |
|---|---|---|
| `:73-74` | `public final long totalAmount; public final long perBatch;` | `public final BigInteger totalAmount; public final long perBatch;` |
| `:80` | 构造器 `long totalAmount` | `BigInteger totalAmount` |
| `:97-98` | `tag.putLong("total", totalAmount)` | 保留旧键写 clamp 值（`min(Long.MAX)`），新增 `tag.putByteArray("total2", totalAmount.toByteArray())` + `tag.putInt("v", 2)` |
| `:110-128` | `long total = tag.getLong("total")` | 优先 `getByteArray("total2")` → `new BigInteger(bytes)`；没有则回落 `getLong("total")`（旧档迁移） |

迁移方向单向（旧档能读新档、新档不写回旧档）；`done`/`next` 两个 int 语义不变。

### 2.4 `src/main/java/com/ae2addon/crafting/BatchedCraftingQueue.java`（14,293 B）

| 位置 | 改动 |
|---|---|
| `:109-124` `findBestCpu` | `storage >= plan.bytes()` 保持 long（每批仍是 long；集成 CPU 返回 `Long.MAX_VALUE`）。**若将来要整单字节 > long 的准入判断，这里换成 BigInteger 比较**（P1） |
| `:56` `add` / `:227-266` `ensureRestored`/`saveAll` | 随订单构造签名变化（传 `batchSize` 而不是批次表） |
| `:169` 聊天播报 | `order.getTotalAmount()` 变 BigInteger → 用 `SizeFormat` 或 `toString()` |

### 2.5 `src/main/java/com/ae2addon/mixin/CraftingServiceMixin.java`

- 超限判定（`OVERFLOW_THRESHOLD`，需求 `> Long.MAX`）**保持不变**，仍在 long 域里判。
- 拦截后返回的仍是**真 `CraftingPlan`**（避免第三方 mixin 强转 `DeferredCraftingPlan` 崩溃，8/21 教训）。BigInteger 只活在 `BatchedCraftingOrder`。
- 本次不改这个文件；除非 P1 决定「单批可以超 long」。

### 2.6 显示侧（只改类型，不改观感）

- `gui/IntegratedCPUMenu.java:463` 订单面板：`getTotalAmount()` 变 BigInteger → 走已支持 BigInteger 的 `SizeFormat`。
- `crafting/BatchedCraftingQueue.java:169` 聊天播报：同上。
- `IntegratedCPUBE.java:1218-1226` `cpuDisplayBytes`（默认 `Long.MAX_VALUE`）是**显示用**，不动。
- `AssemblerCoreBE.java:268` 存储贡献返回 0（防同簇相加溢出），不动。
- `util/SizeFormat.java:14 bytes(BigInteger)` 已有，无需新增格式化。

### 2.7 新增（可选，供面板显示"真实占用"）

- `IntegratedCPUBE` 增加 `BigInteger getUsedBytes()` → 汇总该网格所有 `BatchedCraftingOrder.getUsedBytes()`；只读、不参与 AE2 的存储判定。

## 3 验收方法

1. **离线**：`tools/build-and-check.ps1` → gradle 成功 + reobf 一致性通过。
2. **实机（同一存档，先留回滚点 jar）**
   - 基线：`1e6` 单（sensei 常规测试量）→ 物理入网总量必须 == 1,000,000。
   - 单批边界：总量 `Long.MAX/2`、`Long.MAX/4` 各下一单 → 批次数与预期一致（`ceil(total/batchSize)`），无 `INCOMPLETE_PLAN`。
   - BigInteger 段：总量 `10^19`（> Long.MAX）→ 订单能建、批次持续推进、取消能停、重进能恢复。
   - 跨重启：下单到一半退出 → `MegaOrderSavedData` 恢复后 `delivered` 不丢不重。
   - 峰值账本：面板/日志里的 `usedBytes` 峰值 == Σ 在跑批次 `plan.bytes()`。
3. **断言口径**：物理入网量（long 批次累加）等于订单总量（BigInteger），中间层不多出、不少出（沿用 2026-08 那套压缩链验收法）。

## 4 待定 / 风险

- **P1（需 sensei 定）**：单批上限 `Long.MAX/2` 还是维持 `Long.MAX/4`？建议做成 config（`megaOrderBatchDivisor`），默认 `/4` 不动，实机确认兼容后再放宽。
- **P2（需 sensei 定）**：`buildBatchPlan` 里的 `bytes = Long.MAX_VALUE` 是否改成该批**真实** bytes？
  - 改：面板能看到真实占用，但普通 CPU 可能因此拒绝接单（原版会拿 bytes 与 `getAvailableStorage()` 比）。
  - 不改：零风险，真实占用只能靠我们自己的 `usedBytes` 账本显示。
  - 倾向：**不改**，真实值走自家账本。
- **P3**：超 Long.MAX 订单的「网络可见库存」仍是无限元件的 `long` 哨兵，交付落差不额外对齐（D2 性能优先）。
- **P4**：`MAX_BATCH_COUNT`（`config maxBatchCount`）仍是防呆上限；BigInteger 订单不再预生成批次表，但**实际执行窗口**仍受它限制——若订单需要更多批次，需确认是否放开。
- **风险**：`getTotalAmount()` 的两个调用方（`IntegratedCPUMenu`、`BatchedCraftingQueue`）都是显示，改动可控；但任何第三方 addon 若引用该类需要重新编译（本类是 `public final`，在 `com.ae2addon.crafting`，非 API 包，风险低）。

---

# 附录 A：下单层（入口）Int → BigInteger 改造清单

> 2026-10-25 追加（sensei：既然订单层要 BigInteger，下单层也一起计划；并要考虑动过下单上限的 AE2 附属兼容）。

## A0 现状卡点（javap 实证）

原版下单量在**三处**是 `int`，天花板 = **2,147,483,647**（21 亿）：

| 位置 | 签名 | 说明 |
|---|---|---|
| `appeng.menu.me.crafting.CraftAmountMenu` | `public static void open(ServerPlayer, MenuLocator, AEKey, int)` | 初始量 int |
| 同上 | `private void setWhatToCraft(AEKey, int)` / `public void confirm(int, boolean, boolean)` | 确认时 int |
| `appeng.core.sync.packets.ConfirmAutoCraftPacket` | `private final int amount`（构造 `(int, boolean, boolean)`） | 客户端→服务端的确认包 |
| `appeng.menu.me.crafting.CraftConfirmMenu` | `private int amount` / `public boolean planJob(AEKey, int, CalculationStrategy)` | 服务端真正发计划 |
| `CraftAmountMenu.confirm` 字节码 | `ldc2_w 2147483647L` + `Math.min(库存, 2147483647L)` | 服务端硬钳到 int 上限 |

`NumberEntryWidget` 客户端侧是 `long minValue/maxValue`，但最终被 `confirm` 的 int 收口。

## A1 已存在的第三方 long 桥（兼容重点）

**AppliedEnhancements 1.0.8**（`appliedenhancements-1.0.8-forge.jar`）已经实现 long 下单：

- `com.appliedenhancements.ae2.LongCraftingAmountMenuBridge`
  - `appliedenhancements$setWhatToCraftLong(AEKey, long)`
  - `appliedenhancements$confirmLong(long, boolean, boolean)`
- `com.appliedenhancements.mixin.CraftAmountMenuMixin implements LongCraftingAmountMenuBridge`（注入 `CraftAmountMenu`）
- `com.appliedenhancements.mixin.CraftAmountScreenMixin`：`appliedenhancements$enableLongAmounts(...)` / `$validateLongAmount` / `$confirmLongAmount`
- `com.appliedenhancements.ae2.LongCraftingConfirmMenuBridge`：`appliedenhancements$planLong(AEKey, long, CalculationStrategy)`，由 `CraftConfirmMenuMixin` 实现；该 mixin 还挂了进度追踪（`appliedenhancements$requestedAmount` 是 long）

**其它附属（本机 `versions_测试11\mods` 全量核对）**：`extendedae_plus-1.6.2` 只 mixin `CraftConfirmMenu` 的 force-start / go-back（`CraftConfirmMenuForceStartMixin`、`CraftConfirmMenuGoBackMixin`），不碰 amount；`ae2cs`、`ae2vm`、`AE2-Things`、`ae2omnicells`、`appliedcreate`、`applied-botanics`、`Applied-Mekanistics`、`AppliedFlux`、`appliedpneumatics`、`ExtendedAE`、`ae2wtlib` 里没有任何 `CraftAmount*`/`ConfirmAutoCraft*` 类。

**版本漂移**：实例跑 `appliedenergistics2-forge-15.4.11.jar`，我们编译依赖 `15.4.10`；`CraftAmountMenu` 的 `open/setWhatToCraft/confirm` 三个签名两边**完全一致**（已比对），mixin 目标稳定。

## A2 我们的方案（三层，互不踩）

1. **UI 层**：不替换原版 `CraftAmountScreen`。在它上面追加一个 `[巨量]` 按钮/热键，打开我们自己的输入框（复用 `util/NumberExpr.Quantity(BigInteger, boolean clamped)`，支持 `1e19`、`2^63`、表达式）。
2. **协议层**：新包 `BigCraftRequestPayload`（`playToServer`）
   - 字段：`ResourceLocation what` + `byte[] amount`（`BigInteger.toByteArray()`，几十字节）+ `boolean craftMissing` + `boolean autoStart`
   - **不用 long 字段**，彻底避开 Forge/AE2 的发包限制；包体比原版 `ConfirmAutoCraftPacket` 还小
3. **服务端层**：`BigCraftService.request(ServerPlayer, AEKey, BigInteger, boolean, boolean)`
   - 权限/节流：复用 `ServerPayloadHandler.allowRequest`（250ms）
   - 分析：`RequirementCalculator.analyze(grid, what, amountBI, SAFE_LIMIT)`（本清单 §2.2 的重载）
   - 下单：直接构造 `BatchedCraftingOrder`（`totalAmount` BigInteger、`batchSize` long），**完全跳过** `CraftConfirmMenu.planJob` 的 int 入口
   - 反馈：聊天栏播报 + 订单面板可见

## A3 兼容策略（关键）

- **不与 AppliedEnhancements 抢同一个注入点**：它的 mixin 已经 `@Inject` 到 `CraftAmountMenu.confirm` / `CraftConfirmMenu.planJob`。我们**不 mixin 这两个 int 方法**，只做「新增接口 + 独立入口 + 独立包」，物理隔离。
- 命名空间：它用 `appliedenhancements$`，我们用 `ae2addon$`，同一类上两个接口注入可以共存（Mixin 允许，但要注意都被 `@Unique` 标记、不冲突）。
- 分工建议：
  - `amount ≤ Long.MAX` → 两条路都能走（用户用谁的界面都行，结果一致）
  - `amount > Long.MAX` → 只有我们的通道能接（原版和 AE 都到顶）
- 若检测到 AppliedEnhancements 在场（`ModList.getModContainerById("appliedenhancements")` 或 `Class.forName` 探测 `LongCraftingAmountMenuBridge`），我们的 `[巨量]` 按钮文案改成「超长整型下单」，避免用户以为重复。

## A4 待定

- **P5**：跳过 `CraftConfirmMenu` 就没有「计划预览」界面。选项：(a) 复用原版 `CraftConfirmScreen`，由我们塞一个伪造的 `CraftingPlanSummary`；(b) 自建简化预览（材料表 + 批次数 + 峰值字节）。倾向 (b)，因为 BigInteger 的 usedItems 本身就是我们估算的。
- **P6**：包要不要带 `MenuLocator`？原版 `confirm` 用当前菜单的 locator 回到同一个 host。我们如果从任意界面（含集成 CPU 面板）都能下单，就需要显式 locator 或直接用玩家当前打开的菜单。
- **P7**：`OrderSnapshot` 持久化（§2.3）已覆盖 BigInteger；但**下单入口本身不持久化**，无需额外迁移。

---

# 附录 B：待定项拍板结果（2026-10-25 晚，sensei 定）

## B1 单批上限 → config，选项模式

- 配置项：`megaOrderBatchDivisor`，枚举 `HALF`（/2）/ `QUARTER`（/4），**默认 QUARTER**。
- `/4` = `Long.MAX_VALUE / 4`（现状，稳）；`/2` = `Long.MAX_VALUE / 2`（吞吐更高，但批次需求贴着溢出线，兼容风险大）。
- 落地位置：`BatchedCraftingOrder` 里把 `SAFE_LIMIT` 常量改成读 config；`D3` 的结论保持（**不要**用满 `Long.MAX`，9-26 `INCOMPLETE_PLAN` 就是撞上 AppliedEnhancements 的 `NativeCraftingLongSafety`）。

## B2 bytes 改成 BigInteger 真实估算（显示两位小数科学计数）

- `buildBatchPlan` 里的 `bytes = Long.MAX_VALUE` 哨兵**废弃**，改为按 AE2 口径估算出 BigInteger 真实值。
- 显示：`SizeFormat.bytes(BigInteger)` 已支持科学计数（`1.79e308` 这种 2 位小数样式，`util/SizeFormat.java:22-25`），无需新增格式化器。
- 进 `CraftingPlan`（AE2 字段是 `long bytes`）时**饱和**到 `Long.MAX_VALUE`（`estimated.min(BigInteger.valueOf(Long.MAX_VALUE))`），真实占用以我们账本里的 BigInteger 为准（§2.2）。
- 副作用（预期内）：普通 CPU 的 `findBestCpu` 用 `plan.bytes()` 比较，超大单会看到接近 `Long.MAX` 的字节数 → 普通 CPU 拒接、只有集成 CPU（无限存储）接单，正是「巨型订单只在本机执行」的设计。

### B2.1 AE2 的 bytes 口径（javap 实证，15.4.10）

1. `appeng.crafting.CraftingTreeProcess` 每次执行 pattern：`addCrafting(details, times)` 后 `addBytes((double) times)`（字节码 245-252，`lload_2; l2d; addBytes`）⇒ **每执行一次记 1 byte**。
2. `appeng.crafting.CraftingCalculation.runCraftAttempt` 收尾：`addBytes((double) (tree.getNodeCount() * 8L))`（字节码 87-95，`ldc2_w 8; lmul; l2d`）⇒ **节点数 × 8 bytes**。
3. 累加容器是 **`private double bytes`**（`appeng.crafting.inv.CraftingSimulationState`，`addBytes(double)` 就是 `this.bytes += x`）→ `buildCraftingPlan` 再 `l2i/l2l` 塞进 `CraftingPlan.bytes(long)`。

**结论**：AE2 自己用 double 记账，`1.79e308` 正是 `Double.MAX_VALUE`；超过 2^53 后先丢精度、到 double 上限变 `Infinity`，`(long) Infinity` 被钳成 `Long.MAX_VALUE`。我们的 BigInteger 版按同一公式精确复刻：

```
bytesBI = Σ(patternTimes[p])  +  8 × nodeCount
```

## B3 计划预览界面自建 + 无限取料用 ∞ 表示

- 不塞伪造的 `CraftingPlanSummary` 去复用原版 `CraftConfirmScreen`，自建轻量界面。
- 预览字段：材料表（每项 需求 / 可用 / 缺口）、pattern 执行次数、批次数、峰值占用、订单总量、当前进行中批次。
- **可无限取料的材料**（无限元件 `cell/UnlimitedCellInventory`、无限接口 `block/InfiniteInterfaceBE` 的 reservoir 等无限源）在「可用」列显示 `∞`，不再显示天文数字；缺口为 0 时不显示负数。
- 判定：估算前先向网格要一次库存快照，凡命中「无限源」标记的 key 直接 `infinite = true`；没有标记但库存 ≥ 需求也正常显示数字（不误标 ∞）。

## B4 仍待定

- 旧 **P3**（网络可见库存仍是 long 哨兵）与 **P4**（`MAX_BATCH_COUNT` 防呆）保持不变，按 §3 验收清单走。
