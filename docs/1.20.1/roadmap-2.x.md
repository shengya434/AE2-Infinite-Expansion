# 2.x 更新规划（1.20.1 线）

状态：草案 v1（2026-12-13），五条方向由维护者指定，细节待逐条细化。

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

### 目标

成型方式从「单张固定结构图」改为「模块共存」：

- 控制器之外，各功能模块（合成存储、并行处理、装配处理器、接口等）有各自的小结构 / 占位规则，可独立成型、独立拆除。
- 相邻模块自动连通，组成一个逻辑结构；不再要求一张 23×47×33 的完整图逐格正确。
- 新增一批建筑方块，用于搭建这些模块（外壳、框架、端口、线缆通道、散热、结构连接件等）。

### 工作项

1. 定模块接口 `IMultiblockModule`：footprint、连接面、能力声明（存储/并行/样板/供料）、成型条件、拆除后果。
2. 结构判定从「整图匹配」改为「模块匹配 + 合并」：控制器收集相邻模块，校验每块 footprint，合并成一个逻辑结构；`StructureMatcher` 的逐格逻辑下沉到模块级复用。
3. 旧巨图保留为「经典结构」兼容路径，新旧可并存（老存档不炸）。
4. 建筑方块第一批 4~6 个：结构外壳 / 结构框架 / 模块端口 / 线缆通道（命名、外观、配方待定）。
5. 判定原则继续沿用既有约束：必须落到模板指定格、包围盒不算、空气格不记入检测、给方块加「必须在结构里才能用」时把每个对外接口逐一过一遍。

### 语义待确认

- 同类型结构相邻是否合并成一个大结构，还是各自独立但共享控制器？
- 模块能否脱离控制器单独工作（例如单放一个合成存储模块）？

## 3 材质统一

### 现状

- 34 张 16×16 PNG；来源分散：手工像素 + `tools/gen_wip_textures.py`、`tools/gen_integrated_cpu_tex.py` 生成。
- 既有约定（存储方块系列）：最外圈暗框 `#15121D`、内衬 `#221E30`、四角铆钉、主色紫 `#6B3FD4`、点缀金 `#D8B040`；128×128 发光方案已废弃。

### 目标

一套统一色板 + 统一轮廓规则，整体偏「混沌 / 科幻」。具体方向由维护者提供参考图后细化。

### 工作项

1. 写 `docs/art-style.md`：色板（主色/副色/发光色）、16×16 网格与描边规则、方块 / 物品 / 部件三类模板、允许的发光强度。
2. 按新规范重绘现有 34 张；新增建筑方块同步出图。
3. 更新生成脚本，避免新旧风格混出。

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

1. 材质「混沌、科幻」：给 2~3 张参考图或关键词（生物机械 / 黑紫水晶 / 能量纹路 / 其他）。
2. 模块共存化：同类型结构相邻是否合并？模块能否脱离控制器单独工作？
3. GUI 迁移优先级：终端 > 驱动器 > 接口 > 配置，这个顺序对吗？
4. 快速估算全量放开：可接受的单次下单延迟上限是多少（≤1 tick / ≤50ms / 其他）？
5. 1.12.2 线是否共用同一套版本号？
