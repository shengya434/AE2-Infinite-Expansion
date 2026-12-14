# 阶段一开工单：模块共存化 + 第一批建筑方块

> 对应 `roadmap-2.x.md` 的 `2.1.0`。边界若被改成 `2.0.2`，见 §1 末尾的收窄说明。
> 本单里的路径与行数均为 2026-12-13 实测，动手前再 `git status` 核一遍。

---

## 0 目标（一句话）

把「一张 23×47×33 的巨图逐格匹配」换成「**主控制器搭框架、次控制器当模块**」，
并出第一批用于搭框架的建筑方块。

语义来源（user 原话口径）：**多控制器，分主次**——主控制器搭框架类结构，
次控制器搭「此框架的模块类结构」；**主框架 = 千机**，驱动器、装配处理器属于模块。

## 1 范围

**In**
- `block/multiblock/` 判定层从「单张整图」改成「框架 + 模块」两级。
- 新接口：`IMultiblockFrame`（主控制器）、`IMultiblockModule`（次控制器）、
  以及合并后的运行时对象（暂名 `ModuleCluster`，即「母机」）。
- 框架闭合判定、模块位登记、模块与框架的归属/退料。
- 旧巨图**保留**为「经典结构」（一种内建预设），保证已有存档仍能成型。
- 第一批建筑方块 4~6 个（结构件/装饰件，无特殊属性），带配方与掉落表。

**Out**（另两条线，不在本次）
- GUI 整体重绘（`roadmap-2.x.md` §1）。
- 材质全面重绘（§3，规范已就绪在 `art-style.md`）。
- 快速估算全量放开 / 巨型订单 BigInteger（§4）。

**若边界改成 `2.0.2`**：只做「旧巨图兼容 + 判定层不回归 + 补丁」，不做模块化与方块。

## 2 现状代码地图（实测）

| 位置 | 规模 | 说明 |
|---|---|---|
| `src/main/java/com/ae2addon/block/multiblock/IntegratedCpuStructure.java` | 571 行 | 整图判定主逻辑（四朝向、簇、能量球） |
| `.../block/multiblock/StructureMatcher.java` | 175 行 | 逐格匹配 |
| `.../block/multiblock/StructureBuilder.java` | 410 行 | 一键成型/回收（SIMULATE 预检、每 tick 256 块） |
| `.../block/multiblock/MultiblockPattern.java` | 159 行 | 模板解析 |
| `.../block/multiblock/StickFormHandler.java` | 120 行 | 粘贴成型 |
| `.../block/multiblock/MultiblockPreviewDef.java` / `defs` | 81 / 72 行 | 客户端预览定义 |
| `src/main/resources/data/ae2addon/integrated_cpu_structure.txt` | 41 916 B | `size 23 47 33`、`core 11 23 16`，16 个 palette 符号 |
| `.../integrated_cpu_structure_noexpand.txt` | 41 848 B | 无拓展形态 |
| `tools/gen_structure_def.py` | — | 从 Building Gadgets 2 模板生成上面两份 |

控制器（都在 `src/main/java/com/ae2addon/block/`）：
`QianJiBE.java`（主框架）、`InfiniteDriveBE.java`、`AssemblerCoreBE.java`、
`IntegratedCPUBE.java`。方块注册共 9 个（`init/ModBlocks.java`）：
`infinite_crafting_storage`、`infinite_co_processing`、`integrated_cpu`、
`infinite_interface`、`assembler_core`、`infinite_drive`、`qianji`、
`dense_storage_unit`、`blank_storage_unit`。

已知行为（上轮实测，本次仍要复核）：
- 成型入口：控制器 `onPlace` + ticker 每 60 tick 轮询；
- 一键成型全程 `SIMULATE` 核对材料 → 按 Y 升序每 tick 放 256 块；一键回收先退料→退成型→拆方块；
- 朝向：玩家站在控制器东/南/西/北则正面朝对应方向，GUI 循环按钮存 NBT；
- 服务端只推 `(坐标, 是否成型, 形态, 朝向)`，客户端自算包围盒 8 角点。

## 3 目标模型（按 user 口径展开）

```
ModuleCluster（母机，运行时）
├─ frame: 千机（主控制器，唯一候选）—— 判定框架闭合、登记模块位
├─ modules: 驱动器 / 装配处理器 / …（次控制器，各自 footprint）
└─ 共享：频道、能量、存储池（具体共享粒度见 §4.6）
```

旧模型 = 一张图逐格命中；新模型 = 框架（千机 + 结构件）先立起来，模块再往框架里插。

## 4 必须先拍板的 6 个问题（2026-12-14 已拍板，全部按建议）

> **定案（2026-12-14）**：用户确认六问全部按下列建议执行，作为 2.1.0 的记账口径。
> 后续若实测证明某条不可行，改的是实现，不是这条口径——要改口径先单独立项。

1. **主控制器唯一：是。** 一个母机只能有一个千机；两个千机相邻 → 都成型、各管各的，
   不合并（合并会引出通道归属与存档拆分问题）。
2. **框架尺寸上限：有。** 模块化后框架不再是固定尺寸，但设上限
   （实现取「每边 ≤64 且包围盒体积上限」，见 `IMultiblockFrame.MAX_EDGE`），否则判定扫描会成 tick 杀手。
3. **模块必须贴附框架：是。** 模块 footprint 必须与框架方块相邻（面接触），
   禁止浮空在框架内部——判定简单，玩家也看得懂。
4. **同类型多模块：并联。** 两台驱动器共享存储池与频道配额，容量相加
   （`ModuleCluster.countOf`/`capabilities()` 累加，这也是玩家期望）。
5. **旧巨图：永久保留。** 做成「经典结构」内建模块方案，不设下线期限；新老结构可共存。
6. **样板池冲突：归母机统一记账。** 模块只管「能力」，存储与样板池仍归母机，
   否则会出现两份库存。

## 5 验收标准（可执行）

- 3 种最小拓扑各跑一次：① 只有千机；② 千机 + 驱动器；③ 千机 + 驱动器 + 装配处理器。
- 判定失败时日志必须给出**四种朝向的局部坐标 + 期望方块**（沿用现有约定，别退化成包围盒）。
- 拆任一模块或拆框架 → 立即解除成型并退料；重放一次材料与方块数量对得上。
- 旧巨图仍能一键成型，且与新结构在同存档共存。
- `.\gradlew.bat build` 通过；实机 3 组截图 + 日志（日志贴进 `docs/1.20.1/multiblock-modules.md`）。

## 6 开工顺序（每步一个可独立验证的提交）

1. ✅ **接口与数据结构**（`f452769`，2026-12-14）：`IMultiblockFrame`、`IMultiblockModule`、
   `ModuleCluster`、模块 footprint 描述，位于 `block/multiblock/module/`。
   不接线、不改变现行为；`.\gradlew.bat build` 通过。
2. **千机框架扫描骨架**：框架闭合判定（六面通达 + 内部无洞），只打日志不生效。
   用现有两份 41KB 结构文件当夹具做单测。
3. **驱动器接入**：第一个模块，走通「框架 + 模块 → 成型」；覆盖拓扑 ① ②。
4. **装配处理器接入**：复用模块位，验证多模块；覆盖拓扑 ③。
5. **旧巨图包装**：把整图判定降级为「内建模块预设」，保证兼容。
6. **第一批建筑方块 4~6 个**：注册、模型、掉落表、配方、创造标签。
7. **文档**：新建 `docs/1.20.1/multiblock-modules.md`（接口、状态机、判定时序、失败日志格式）。

## 7 风险

- **合并语义**：模块一旦并入母机，通道/能量/存储归属就变了；先定账本，再写判定。
- **客户端同步**：现在只推 4 个字段；模块化后要推模块列表，网络包要扩（27 个包之外的）。
- **存档兼容**：已成型巨图的 NBT 里存的是旧模型数据，必须能读。
- **性能**：框架扫描频率（现在 60 tick）在模块化后要重新评估，别让整合包卡 tick。
- **迁移顺序**：先接口再接线，别一边改判定一边加方块。

## 8 相关文档

- `docs/1.20.1/roadmap-2.x.md` §2（语义与目标）、§5（里程碑）
- `docs/art-style.md`（新方块材质必须走这套色板）
- `docs/1.20.1/v03-virtual-crafting-multiblock-design.md`（装配处理器的虚拟合成设计，模块化的下游）
- `docs/HANDOFF.md`（仓库状态、环境坑、未决事项）
