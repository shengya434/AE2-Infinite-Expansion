# 2.x 更新规划（1.20.1 线）

状态：草案 v2（2026-12-13），五条方向由维护者指定；本节已并入材质参考图结论、
主/次控制器语义，并拆出可交给外部解题者的算法题面（`docs/1.20.1/order-sim/`）。

## 0 版本号语义

`2.x.y`：

- **x+1**：有物品 / 方块 / 内容加入（内容版本），y 归零。
- **y+1**：算法更新、性能优化、补丁修复、兼容适配、纯界面与材质调整。
- 判据是「玩家能不能拿到新东西」：新方块、新元件、新配方 → x；只改行为/观感 → y。

现行状态：`2.0.1`。下一版按内容排期决定是 `2.1.0` 还是 `2.0.2`。

## 1 GUI 重绘：转向 AE2 原版风格

### 现状（实测）

| 项 | 事实 |
|---|---|
| 界面数量 | 8 个 Screen：`AssemblerScreen`、`InfiniteDriveScreen`、`InfiniteInterfaceScreen`、`IntegratedCPUScreen`、`Mode2ConfigScreen`、`ModeSelectScreen`、`QianJiScreen`、`QianJiTerminalScreen` |
| 基类 | 除 `IntegratedCPUScreen extends CraftingCPUScreen` 外，全部 `AbstractContainerScreen` 自绘（`fill` / `blit`），没有 `textures/guis/` 背景图 |
| AE2 现成设施 | AE2 15.4.10 自带 `appeng.client.gui.style.ScreenStyle` + `StyleManager` + `assets/ae2/screens/*.json` + `common/palette.json` + `BackgroundGenerator`，控件库 25 个（`AETextField`、`Scrollbar`、`TabButton`、`VerticalButtonBar`、`UpgradesPanel`、`NumberEntryWidget` 等） |
| 现状贴图 | 本模组只有 34 张：block 15 / item 14 / part 5，无界面贴图 |

### 目标

界面风格回归 AE2：背景走 AE2 调色板生成或同风格贴图，控件尽量用 AE2 现成件，布局用 `ScreenStyle` JSON 描述，减少手绘坐标。

**GUI 继承（2026-12-15 定案）**：其余机器的 GUI 以千机内各自功能、各自区域身份继承——驱动器/装配处理器/集成 CPU 不另造一套通用界面，保留原本的功能认同，作为千机内对应功能区域（存储区/样板区/合成区）进入；千机外壳只负责统一入口与框架。

### 工作项

1. 建统一基类（暂名 `Ae2StyleScreen extends AEBaseScreen`）：加载本模组 `assets/ae2addon/screens/<id>.json`、统一 tooltip 与搜索行为。
2. 每界面一份 style JSON；先做三个高频界面：`qianji_terminal`、`infinite_drive`、`integrated_cpu`。
3. 逐个迁移，迁移时保留：JEI 幽灵槽、`Mode2ConfigScreen` 的搜索结果过滤、终端「打开下一个终端」按钮、1296 槽样板网格。
4. `QianJiScreen` 的 1296 槽布局 AE2 样式 JSON 未必够用 → 允许「AE2 风格外壳 + 自定义网格绘制」混合。
5. 界面数量多，按批次推进，每批一次提交 + 截图验收。

### 风险

- AE2 的 `AEBaseScreen` 要求 `AEBaseMenu` 配套；现有 `Menus` 多以 `AbstractContainerMenu` 派生，迁移时逐个确认能否改基类（`QianJiTerminalMenu` 已是 `AEBaseMenu`）。
- 自绘界面里有大量坐标常量与交互逻辑，迁移必须逐屏核对命中区，不能只换背景。

## 2 建筑方块与「模块共存化」

### 现状（实测）

- 结构定义是两份完整巨图：`data/ae2addon/integrated_cpu_structure.txt` 与 `integrated_cpu_structure_noexpand.txt`，均为 `size 23 47 33`、`core 11 23 16`，由 `tools/gen_structure_def.py` 从 Building Gadgets 2 模板生成。
- palette 16 个符号：AE2 方块（石英、暗星石、玻璃、能量元件等）+ 本模组 5 种（`blank_storage_unit`、`dense_storage_unit`、`infinite_crafting_storage`、`infinite_co_processing`、`integrated_cpu`、`assembler_core`）。
- 成型判定在 `block/multiblock/IntegratedCpuStructure.java`（571 行）+ `StructureMatcher`：整图逐格匹配，空气格必须空气，装配处理器必须落在模板指定格，否则「未成型也能用」的漏洞会复现。
- 现有唯一「模块」语义：`assembler_core` 是集成 CPU 的拓展模块，必须装进结构才可用。

### 目标：千机固定城 + 逐空位校验（2026-12-15 定稿）

维护者 2026-12-13 定的「多控制器，分主次」语义保留，2026-12-15 交接包把千机定为**固定城**：

- **主控制器（框架）= 千机·阿比舒**：固定 67×67 占地（X/Z −33..+33、Y −1..19）、主塔 13×19×13
  （755 格）、四个 25×25 街区各 9 槽共 **36 个 7×9×7 预置空位**；开放式电路板城，无城墙；
  主控 (0,1,6)、接入点 (0,2,6)（朝南基准）；**不再做闭合腔/六面泛洪扫描**。
- **成型判定**：城市本体按空城模板（`city-data/city.csv`，9,581 格）逐格核对；每个空位按模块模板
  （7×9×7 = 441 格）逐格核对（预置 76 格 + 模块实体 + `'.'` 必须为空），链接器必须对位（右上角 `(+2,1,−2)`）；
  主控放下后在主控 GUI 点一键成型搭建（经千机接入点 + AE2 线缆从网络取料），成型态换专用外观。
- **次控制器（模块）**：驱动器/装配处理器/集成 CPU 在空位内规范搭建，结构正确、预置链接器对位
  即算接入并「融入」框架；模块不另造界面——**GUI 以千机内各自功能、各自区域身份继承**（2026-12-15）。
- **Cluster**：共享频道/能量/存储池；任一模块失效只摘掉该模块，母机其余部分继续工作。
- 旧巨图保留为「经典结构」兼容路径；新老结构并存。

执行规格见 `docs/1.20.1/2.1.0-city-handoff.md`（§6-2 离线核心+夹具，已交付）、
`docs/1.20.1/2.1.0-world-handoff.md`（§6-3 世界侧接线与驱动器接入，已交付）、
`docs/1.20.1/2.1.0-assembler-cpu-handoff.md`（§6-4 装配处理器与集成 CPU，已交付）与
`docs/1.20.1/2.1.0-classic-preset-handoff.md`（§6-5 内建模块预设统一判定，已交付），
数据见 `docs/1.20.1/city-data/`。

### 工作项

1. ✅ **两层接口**（`f452769`、`486940c`）：`IMultiblockFrame`、`IMultiblockModule`、`ModuleCluster` 等；
   `a45dace` 新增 `FrameKind`（通用 64/32、千机 67/36），按结构类型设边界。
2. ✅ **千机固定城模板与逐空位校验（离线）**（`544ce7b`、`af2f47c`）：纯 Java 核心 +
   `tools/qianji-city/` 夹具 PASS 22/22；不写旧 FrameScanner。
3. ✅ **世界侧接线与驱动器接入**（`e1ab0ec`，审核通过）：方块注册（20 设计名）、
   一键成型取料（主控 GUI + 千机接入点 + AE2 线缆）、驱动器接入；执行规格见
   `2.1.0-world-handoff.md`，夹具 PASS 28/28。
4. ✅ **装配处理器与集成 CPU 接入**（§6-4，`048e231` 交付、审核通过）：装配模块 9,000 槽样板经接入点发布、
   同网虚拟结算白名单、每台 CPU 模块独立条目/lane；执行规格见 `2.1.0-assembler-cpu-handoff.md`。
5. ✅ **旧巨图 / 旧千机 / 旧驱动器收敛为「内建模块预设」统一判定**（§6-5，`329743b` 交付、审核通过）：
   `block/multiblock/preset` 纯逻辑唯一判定入口，三处旧判定入口委托；行为/NBT/资源不变，旧链回归。
   执行规格见 `2.1.0-classic-preset-handoff.md`（两项拍板见其 §4.1）；
   夹具 PASS 14/14、原城夹具 PASS 33/33、build 通过。
6. Cluster 数据结构（既定约束）：主控制器持有 ModuleCluster，记录成员（方块位置 → 模块实例）、
   合并后的能力汇总、频道绑定；存档序列化要能容忍「模块顺序变化」。
7. 旧巨图保留为「经典结构」兼容路径，新旧可并存（老存档不炸）。
8. ✅ **第一批建筑方块 5 个结构件**（`b533016` 交付、审核修订，2026-12-16；贴图 + 初版工作台配方；
   规格见 `2.1.0-first-blocks-handoff.md`，报告见 `2.1.0-block-art-report.md`；框架/基板配方改为 3×3 围圈避免与
   原版 `iron_trapdoor` / `stone_bricks` 撞形）；模块专属件与其余功能件的贴图/配方留到后续步骤。
9. 判定原则继续沿用既有约束：必须落到模板指定格、包围盒不算、空气格必须为空（多余块报错）、
   给方块加「必须在结构里才能用」时把每个对外接口逐一过一遍。

### 语义待确认（2026-12-15 更新）

- 千机是否唯一主控制器？→ **是**（2026-12-14 Q1 定案；相邻两个千机各自成型不合并）。
- 框架尺寸上限？→ **固定城 67×67、36 槽**；按结构类型设边界（`FrameKind.QIANJI`，`a45dace`），不全局放大。
- 次控制器是否必须贴附框架面？→ 改为**模块必须落在 7×9×7 预留空位内**并在空位内按模板搭好
  （预置链接器对位才算接入）；不再有「贴附面」。
- 一个次控制器被两个框架同时认领？→ **冲突时两边都不认**（2026-12-15 拍板）：该模块不接入任何一个千机，
  直到拆掉或移开；结果与区块加载/校验顺序无关。

## 3 材质统一

### 现状

- 34 张 16×16 PNG；来源分散：手工像素 + `tools/gen_wip_textures.py`、`tools/gen_integrated_cpu_tex.py` 生成。
- 既有约定（存储方块系列）：最外圈暗框 `#15121D`、内衬 `#221E30`、四角铆钉、主色紫 `#6B3FD4`、点缀金 `#D8B040`；128×128 发光方案已废弃。

### 目标

一套统一色板 + 统一轮廓规则，整体偏「混沌 / 科幻」。

参考图已给出（维护者 2026-12-13）：`紫晶方匣封印黑洞核心.png`（1585×992）。
实测结论：近黑底（82.5% 像素亮度 < 26）+ 单一紫罗兰色带（255–285° 占 74.2%）+ 极小荧光高光
（最亮 400 像素均值 `#F1DBF7`，峰值纯白）；无金、无青、无灰。

规范已落到 `docs/art-style.md`（草案 v1），要点：

| 用途 | Hex |
|---|---|
| 虚空底 | `#05010B` |
| 深紫面板 / 亮面 | `#150229` / `#20053D` |
| 结构紫（棱线） | `#370F5F` / `#420670` |
| 发光紫 | `#7D30A5` / `#842BC2` |
| 荧光紫粉高光 | `#C88AD9` |
| 近白紫 / 纯白核 | `#F1DBF7` / `#FFFFFF`（各 1 px） |

面积配额：暗部 70%–80%、结构紫 10%–15%、发光紫 5%–8%、高光 1%–2%。

### 工作项

1. `docs/art-style.md` 已完成草案（色板、硬规则、方块/物品/部件三类模板、旧色对照）。
2. 写 `tools/check_palette.py`：扫贴图色相直方图与发光面积占比，超阈值报警。
3. 按新规范重绘现有 34 张；新增建筑方块同步出图。
4. 更新生成脚本（`tools/gen_wip_textures.py`、`tools/gen_integrated_cpu_tex.py`）的色板常量，
   避免新旧风格混出。

## 4 功能与算法

### 4.1 下单板块

按 `docs/1.20.1/mega-order-biginteger-plan.md` 执行：三层分账、下单入口 `Int → BigInteger`、`MegaOrderSavedData`、显示侧只改类型不改观感、单批上限进 config。

### 4.2 快速计算合成订单放宽至所有订单

现状（实测）：

- `AE2AddonConfig.java:133-136`：`cheapOrderAmount` 默认 `1_000_000`。
- `CraftingServiceMixin.java:324-327`：下单量 ≤ 该值走原版免估算路径；原因是估算整棵配方树会让普通订单下单瞬间卡死（实测 17:31），大单才估算（带缓存）。

目标：所有订单都走 BigInteger 快速估算，`cheapOrderAmount` 退化为「仅调试用」或直接移除。

关键前提（估算必须便宜到能全量跑）：

- 需求树按配方 hash 记忆化，跨订单复用；
- 增量重算：只重算变化的分支；
- tick 预算切片：单 tick 只算固定预算，剩下排队；
- 常规订单的预估结果缓存到订单对象，避免重复展开。

风险：全量估算把下单延迟从「瞬时」推到「若干 tick」，需要定一个可接受上限（见待确认）。

## 5 里程碑（建议）

| 版本 | 内容 | 依据 |
|---|---|---|
| 2.0.2 | 算法小修 + 本轮仓库整理后续 | 纯补丁 → y |
| 2.1.0 | 建筑方块第一批 + 模块共存化 MVP | 有新方块 → x |
| 2.1.1 | 快速估算全量放开 + 下单 BigInteger 落地 | 算法 → y |
| 2.1.2 | GUI 迁移第一批（终端 / 驱动器 / 集成 CPU） | 纯界面 → y |
| 2.2.0 | 第二批建筑方块 + 材质全面统一 + GUI 全量迁移 | 有新方块 → x |

顺序可按依赖调整；模块共存化与 GUI 迁移互相独立，可并行。

## 6 待细聊（问题清单）

1. 主控制器语义（见 2 节「语义待确认」4 问）：是否允许多主控制器、框架上限、贴附位置要求、归属冲突。
2. GUI 迁移优先级：终端 > 驱动器 > 接口 > 配置，这个顺序对吗？
3. 快速估算全量放开：可接受的单次下单延迟上限（≤1 tick / ≤50ms / 其他）？
   题面已备：`docs/1.20.1/order-sim/problem.md`，可直接交给外部解题者。
4. 1.12.2 线是否共用同一套版本号？
5. 材质：34 张全量重绘，还是只重绘不一致的部分（存储方块系列已有旧约定）？
