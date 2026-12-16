# 千机固定城与多联机模块实现规范

**2.1.0 · §6-7**　基准 `3bd34b2`，核查于 2026-12-16。面向维护结构判定、世界接线、存档、菜单和离线夹具的开发者。

## 1 范围、读者与术语

依据：[开工单 §4–6](phase-1-kickoff.md)、[路线图 §2](roadmap-2.x.md)、`city/CityTemplate.java`、`city/CityValidator.java`、`qianji/QianJiControllerBE.java`、`qianji/CityBlock.java`。

本文的 Java 路径以 [src/main/java/com/ae2addon/](../../src/main/java/com/ae2addon/) 为根。`module/`、`city/`、`qianji/`、`preset/` 均相对其下的 [block/multiblock/](../../src/main/java/com/ae2addon/block/multiblock/)。下文的 `类.成员` 定位到所列目录的同名 `.java`，嵌套类型随外层类。BE 指方块实体。

**排查接入问题时依次看城市状态、槽位几何、实际归属、网络和菜单条件。** 例如，槽位返回 `ATTACHED_CPU` 只说明模板匹配。还要查主控的 `cluster().moduleAt` 和 CPU 的 `getActionableNode()`，才能判断能否打开面板（§4、§8）。经典预设的内部匹配规则见 [§6-5 交接](2.1.0-classic-preset-handoff.md)。七页外壳归 2.1.2，本文只定页面归属。

| 术语 | 实现含义与定位 |
|---|---|
| 框架、母机 | 固定城以唯一主控为锚，相邻主控各管各的。每个 `QianJiControllerBE` 构造自己的 `ModuleCluster`，不合并。 |
| 槽位、空位 | `CityTemplate.Slot` 定中心与朝向。1..36 各占 7×9×7 格。空位仍有 76 格预置件，其余格须为空气（`CityValidator.checkSlot`）。搭建目标和诊断 id 0 代表城市。 |
| 模块、链接器 | 模块是槽内完整的驱动器、装配处理器或 CPU。链接器在模块本地 `(+2,1,−2)`，控制器在 `(0,1,3)`（[模板坐标](city-data/README.md)、`city/ModuleClaims.java#CONTROL`）。 |
| Cluster、归属冲突 | `module/ModuleCluster.java#moduleAt` 用控制器世界坐标查成员。双认领两边都不认（`ModuleClaims.owns`）。CPU 的作业簇另见 §4。 |
| 接入点、权威侧 | 主控正上方是新城唯一 AE 接口（`QianJiControllerBE.access`）。服务端负责扫描、接入、取料和菜单动作（`CityBlock.getTicker`、`qianji/BuildMenu.java#clickMenuButton`）。 |
| 未成型、失效、待复核、已成型 | 主控 `status` 初值为 null。未成型泛指 `isFrameFormed()` 为假。确定失配为 `INVALID`，仅有未知为 `PENDING`，完整通过为 `FORMED`。菜单也会将未扫描显示成「待复核」（`BuildMenu.broadcastChanges`）。 |
| 保留、退料 | 摘除归属、拆除控制器和退还已取未放材料是三件事。前两者按 §4 的生命周期处理，搭建取消保留已放实物，只退账本欠料（`qianji/BuildSession.java#cancel`）。 |

## 2 方块、方块实体与职责

依据：`city/CityPart.java` 的 `design()/id()/of`、`init/ModBlocks.java#registerCity`、`init/ModBlockEntities.java` 的五个 `QIANJI_*` 注册项、`qianji/CityBlock.java#create/newBlockEntity` 和下表同名 BE 源文件。

### 2.1 注册表

下列 id 均省略 `ae2addon:`。注册按 `CityPart.values()` 遍历。表中「普通」的 15 件都由 `new Block(properties)` 创建，无 BE，无独立菜单。`CityTemplate.canonical` 把「预置框架」「预置链接器」归一为「框架构件」「千机链接器」，不新增注册项。

| CityPart | 设计名 | id | BE |
|---|---|---|---|
| CONTROLLER | 千机主控 | `qianji_controller` | QianJiControllerBE |
| ACCESS_POINT | 千机接入点 | `qianji_access_point` | QianJiAccessPointBE |
| LINKER | 千机链接器 | `qianji_linker` | 普通 |
| FRAME | 框架构件 | `qianji_frame` | 普通 |
| PLATE | 结构基板 | `qianji_plate` | 普通 |
| CONDUCTOR_PLATE | 导能基板 | `qianji_conductor_plate` | 普通 |
| SHELL | 结构外壳 | `qianji_shell` | 普通 |
| SPACETIME_MATRIX | 时空稳定矩阵 | `qianji_spacetime_matrix` | 普通 |
| GRAVITY_CONSTRAINT | 引力约束单元 | `qianji_gravity_constraint` | 普通 |
| SINGULARITY_CORE | 奇点核心 | `qianji_singularity_core` | 普通 |
| VOID_CONCENTRATOR | 虚空聚束器 | `qianji_void_concentrator` | 普通 |
| STORAGE_ARRAY | 存储阵列单元 | `qianji_storage_array` | 普通 |
| VOID_STORAGE_CORE | 虚空存储核心 | `qianji_void_storage_core` | 普通 |
| DRIVE_CONTROLLER | 驱动器控制器 | `qianji_drive_controller` | DriveControllerBE |
| PRECISION_ASSEMBLER | 精密装配单元 | `qianji_precision_assembler` | 普通 |
| MATTER_RECONSTRUCTOR | 物质重构核心 | `qianji_matter_reconstructor` | 普通 |
| ASSEMBLER_CONTROLLER | 装配控制器 | `qianji_assembler_controller` | AssemblerControllerBE |
| PARALLEL_UNIT | 并行单元 | `qianji_parallel_unit` | 普通 |
| SUPERCOMPUTE_CORE | 超算处理核心 | `qianji_supercompute_core` | 普通 |
| CPU_CONTROLLER | CPU 控制器 | `qianji_cpu_controller` | CpuControllerBE |

### 2.2 存档与运行时边界

| 文件（qianji/） | 职责 | 本链写入与恢复 |
|---|---|---|
| `QianJiControllerBE.java` | `validateCity` 管城、槽、归属，`tick` 推进搭建 | `saveAdditional/load` 存取 `build`，读后标脏。重扫登记成员，未调用 Cluster 的序列化接口。 |
| `QianJiAccessPointBE.java` | `createMainNode` 注册存储和样板服务 | 未添加专属 NBT 键。`exposed/refresh/lastGrid/revision` 是运行时字段。 |
| `DriveControllerBE.java` | 复用驱动库存，`changed` 通知主控刷新 | `saveAdditional/loadTag` 另存 `attached`、有值时存 `frame`。读到已接入仅恢复 `lastFrame` 提示，须重新认领。父类 `block/InfiniteDriveBE.java` 同名方法保留 `formed/facing` 和上层库存存档。 |
| `AssemblerControllerBE.java` | 持有实物样板并通过 `rebuildIndex` 重建解码和输出索引 | `saveAdditional/load` 存 `patterns` 列表，每项 `i` 槽号、`s` 物品。读时只收范围内非空项，已成型则重建并刷新。 |
| `CpuControllerBE.java` | 每台管理独立工作簇与网络登记 | `saveAdditional/loadTag` 存 `paused`（halted）和 `cityLanes`。主簇尚未建立时暂存列表，`restoreLanes` 在接入或释放内容时解码，首项主簇、后续虚拟 lane。 |

`ModBlocks.BLOCKS` 原有九项仍独立注册。`qianji`、`infinite_drive`、`integrated_cpu` 的旧判定经 §5 的 preset，`assembler_core` 仍由旧 CPU 结构约束（`block/AssemblerCoreBE.java#isFormed`）。另五项为 `infinite_crafting_storage`、`infinite_co_processing`、`infinite_interface`、`dense_storage_unit`、`blank_storage_unit`。旧链不经新城 Cluster，菜单身份见 §8。

## 3 接口契约

依据：`module/IMultiblockFrame.java`、`module/IMultiblockModule.java`、`module/FrameKind.java`、`module/ModuleFootprint.java`、`module/ModuleCluster.java`、§3.2 枚举文件、`city/CityTemplate.java`、`city/CityValidator.java`、`city/ModuleClaims.java`、`qianji/CityModule.java`、`qianji/QianJiControllerBE.java`。

### 3.1 框架与模块

- `IMultiblockFrame.frameKind()` 默认 `GENERIC`，`maxEdge()/maxModules()` 转取 `FrameKind`。`GENERIC` 引用 `MAX_EDGE=64`、`MAX_MODULES=32`，`QIANJI(67, 36)` 仅用于固定城。`FrameKind` 构造器校验两个上限为正。
- `IMultiblockFrame.FrameBounds(min,max)` 是世界闭区间，拒绝任一轴倒置。`contains` 含两端，`sizeX()/sizeY()/sizeZ()` 各按差加一，`volume()` 为 long。`withinEdgeLimit()` 按 64，千机应传 `maxEdge()` 给带参版本，各轴均须合格。此方法和 `FrameKind` 构造器在 `maxEdge <= 0` 时抛 `IllegalArgumentException("maxEdge 必须为正: " + maxEdge)`。
- `QianJiControllerBE.frameKind()` 返回 `QIANJI`。`framePos()/facing()` 取主控世界位置和 `CityBlock.FACING`（`CityBlock.Controller.getStateForPlacement` 取放置者水平反向）。`bounds()` 用 `validator().toWorld(new Pos(0, 0, 0))` 为中心，偏移 (−33,−1,−33) 至 (33,19,33)，实际 67×21×67。`isFrameBlock(p)` 逆变换后查 `TEMPLATE.solids()` 的键，只问模板位置。`isFrameFormed()` 要求 `FORMED` 且 BE 未移除。
- `IMultiblockFrame.ModuleSlot(controllerPos,attachFaces)` 存不可变控制器位置和世界方向集合，集合不能为 null，空集令 `usable()` 为假。主控 `moduleSlots()` 按 1..36 变换 `CONTROL`，含占用位，均给六面。`allowedModuleKinds()` 只含 §3.2 前三类。接口 `cluster()` 可空，主控始终持有构造时创建的对象。`attachModule(IMultiblockModule)` 返回接入结果，`detachModule(IMultiblockModule, DetachReason)` 委托 `cluster.remove`。
- `IMultiblockModule.modulePos()/moduleKind()` 标识世界位置和种类，`footprint()/attachFaces()/capabilities()` 描述局部结构、自身相对方向和能力。`isModuleFormed()` 查询当前状态。`validateAsModule(ServerLevel)` 只给校验结果。`cluster()/bindCluster(ModuleCluster)` 读写归属，`onAttachedToFrame(ModuleCluster)`、`onDetachedFromFrame(DetachReason)` 在绑定变动后做善后。
- `ModuleFootprint` 以最小角为零点。构造器要求正尺寸、盒内 `coreOffset`、非空 `solids` 且每格候选列表非空、非 null 的 `mustBeAir`，两类坐标须在盒内且互斥。`expectedAt/isAirRequired/isChecked` 区分允许实体、强制空气和未声明的忽略格。新城 `CityModule.footprint` 和驱动的 `qianji/CityData.java#footprint` 将对应网格逐格偏移 `(3,-1,3)`，得到 7×9×7、`coreOffset=(3,0,6)`，预置格也纳入。三模块均报六面，固定城以模板和控制器位置判定，不另扫贴附面。

### 3.2 种类、能力与返回值

| `module/ModuleKind.java` | `displayName()` | `CityModule.kind(module)` | 控制器 `capabilities()` |
|---|---|---|---|
| `INFINITE_DRIVE` | 无限驱动器 | DRIVE | STORAGE |
| `ASSEMBLER_CORE` | 装配处理器 | ASSEMBLER | PATTERN |
| `INTEGRATED_CPU` | 集成 CPU | CPU | CRAFTING、PARALLEL |
| `CLASSIC_STRUCTURE` | 经典结构（旧巨图） | null | 固定城不接入 |

`module/ModuleCapability.java#displayName` 的全值为 `STORAGE` 存储、`PARALLEL` 并行、`PATTERN` 样板、`SUPPLY` 供料、`CRAFTING` 合成、`ENERGY` 能量。各模块的声明见 §2 三个控制器的 `moduleKind/capabilities`。七个 `module/DetachReason.java` 值和显示名见 §4.3。

| `module/ModuleAttachResult.java` | `attached()` | `message()` |
|---|---|---|
| `ATTACHED` | true | 已并入母机 |
| `REJECTED_FRAME_NOT_FORMED` | false | 主框架未成型 |
| `REJECTED_NOT_TOUCHING` | false | 模块没有面贴框架 |
| `REJECTED_FOOTPRINT` | false | 模块自身结构校验未通过 |
| `REJECTED_WRONG_KIND` | false | 主框架不允许这种模块 |
| `REJECTED_SLOT_OCCUPIED` | false | 模块位已被占用 |
| `REJECTED_LIMIT` | false | 模块数超过上限 |
| `REJECTED_OTHER_CLUSTER` | false | 模块已属于其它母机 |
| `REJECTED_REMOVED` | false | 模块已不存在 |

### 3.3 Cluster 的唯一写入点

`ModuleCluster(framePos,maxModules)` 要求非空位置和正上限。服务端主线程按 `POS_ORDER` 的世界 **x → y → z** 顺序维护 `TreeMap`。`modules()/memberPositions()` 给有序快照，`moduleAt/contains` 按位置查。`countOf/moduleCounts` 计台数，`capabilities()` 取能力并集，同类并联也只出现一个能力标签。实物与作业仍由各 BE 保存。

1. `add` 依次拒绝 null（`REJECTED_REMOVED`）、已有其他 owner（`REJECTED_OTHER_CLUSTER`）、位置重复（`REJECTED_SLOT_OCCUPIED`）、容量满（`REJECTED_LIMIT`）。成功后依次登记、累加计数、重算并集、`bindCluster(this)`、`onAttachedToFrame(this)`，返回 `ATTACHED`。
2. `remove` 遇 null 或同位置非同一实例返回 false，不回调。命中则删除、减计数、重算并集、`bindCluster(null)`、`onDetachedFromFrame(reason)`，返回 true。null 原因按 `MANUAL`。`removeAt` 先按位置找实例。`dissolve` 遍历副本逐个移除，最后清空 `grid`。
3. `bindGrid(IGrid)` 仅保存引用，传 null 不摘成员。实际固定城在线判断走 §4.4 的接入点。`save()` 格式为 `format`（`FORMAT_VERSION=1`）、`frameX/frameY/frameZ`、`maxModules`、`modules`（每项 `x/y/z/kind`，种类用枚举名）。`readMembers` 只还原 `SavedMember(pos,kind)` 列表，未知种类跳过并告警（§6），不创建 BE。

### 3.4 模板与坐标

`qianji/TemplateLoader.java#open/load/grid` 从 `src/main/resources/ae2addon/qianji_data/` 对应的包内资源读取 `city.csv`、`slots.csv` 和 `drive/assembler/cpu` 各自的 JSON。`CityData.TEMPLATE` 在类初始化时加载。重复城市坐标、城市或槽数不符、网格格数或预置数不符会导致加载失败。`CityTemplate(controller,solids,slots,modules)` 要求空城实体表含主控且无 AIR，三种 `Kind` 齐备，非空网格的范围、预置位置与预置件一致。`ModuleGrid(cells,presets)` 要求预置位置均有实体，JSON 的点号转 `AIR`。

设主控世界位置为 W，城市锚点 C=(0,1,6)。`city/Facing.java#rotate/inverse` 对 (x,z) 按 SOUTH、EAST、NORTH、WEST 分别取 (x,z)、(z,−x)、(−x,−z)、(−z,x)，y 不变。

- 模块本地 p 先经 `CityTemplate.Slot.toCity` 按槽正面旋转，再加 (centerX,0,centerZ)，得城市坐标 L。
- `CityValidator.toWorld` 取 W + R(L−C)。`toLocal` 在候选朝向下取 C + R⁻¹(世界坐标−W)。`ModuleClaims.toWorld` 串联槽与城市两步。
- `city/BlockQuery.java#at` 返回 `Block(name)`、`Special.AIR` 或 `Special.UNKNOWN`。`CityData.query` 以 `getChunkNow` 读已加载区块，取不到返回 UNKNOWN，空气返回 AIR，已登记件返回设计名，其他块返回注册 id。`CityValidator` 对已知名做别名归一后比较。`Result<S>(status,errors,unknownCount)` 分开保存状态、有序 `Mismatch` 列表和未知数。未知不会生成错块，详见 §6。

### 3.5 认领与模块自检

`ModuleClaims.CONTROL=(0,1,3)`。`candidates` 按 `Facing.values()` × 升序槽号倒推 `Frame(pos,facing)`，主控位置等于模块世界位置减去 R(槽控制器城市坐标−C)。通过 `present` 后才对 `Candidate(frame,slot)` 调 `Query.check`。仅保留 `Status.city()==FORMED` 且槽状态匹配机型者。`owns(matches,frame)` 要求恰有一条且 frame 相等。零条无主，多条全部拒绝。

- `CityModule.validateAsModule` 默认用于装配和 CPU。世界为 null、与 BE 世界不同、BE 已移除、位置未加载或 BE 实例不符，返回 `REJECTED_REMOVED`。候选要求已加载、存活的主控 BE 朝向相符，重查城市，成型才查槽。零条返回 `REJECTED_FOOTPRINT`，多条返回 `REJECTED_OTHER_CLUSTER`，唯一则 `ATTACHED`。具体归哪台主控仍须核对 `owns`。
- `CityModule.frame()` 逐项检查 owner 存在、模块未移除、世界是 ServerLevel、主控位置已加载、owner 在该模块位置登记的正是自己、该处为持有同一 owner 且成型的主控 BE。否则返回 null。`isModuleFormed()` 以此为准，`point()` 再取主控 `access()`。`canUse` 要求同一世界、非旁观、已成型、距控制器中心 `distanceToSqr <= 64`、区块已加载、BE 实例相同。`detach(reason)` 只在有归属时调用 `remove`。
- `DriveControllerBE.validateAsModule` 单独核对同一服务端世界、未移除、区块可用、驱动控制器方块和同一 BE，通过返回 `ATTACHED`，否则 `REJECTED_REMOVED`。`isModuleFormed()` 只看 owner 非空且未移除。`isFormed()` 还要由 `lastFrame` 找到已加载且存活的主控、Cluster 同一、主控成型。`setFormed` 为空实现。

## 4 状态机

依据：`city/CityValidator.java`、`city/SlotKinds.java`、`module/DetachReason.java`、`module/IMultiblockModule.java#onDetachedFromFrame`、`qianji/CityBlock.java#onRemove`、§2 五个 BE 和 `qianji/BuildSession.java`。

### 4.1 城市与槽位

`CityValidator.checkCity` 遍历全部 `solids`。有确定错块即 `CityStatus.INVALID`，即使同时有未知也如此。无错有未知为 `PENDING`，其余为 `FORMED`。主控 `validateCity` 在未成型时清空 `slots`、从 `issues` 移除所有非 0 项、`cluster.dissolve(DetachReason.FRAME_CHANGED)`。0 号仅在本轮有错时留有首错。预置件也是城市实体，破坏链接器可以使整城失效。单独损坏非预置模块件只影响相应槽。

`CityValidator.checkSlot` 对未定义编号先抛 `IllegalArgumentException("未定义槽号 " + number)`。其余以 `Kind.DRIVE` 为共用网格，逐格采样 441 次。预置格直接比对，非预置已知格交 `closestModule` 计算各机型错格数。任一机型命中过非空气实体才选最少错格的机型，平手沿用 DRIVE → ASSEMBLER → CPU 的先后。完全无实体命中则按全空气比较非预置格。每个已知格都要符合期望，混搭或多放也能报错。

| `SlotStatus`（按判定优先级） | 条件 | `SlotKinds.attached` |
|---|---|---|
| `INVALID` | 至少一条确定失配 | null |
| `PENDING` | 无错且有未知 | null |
| `EMPTY` | 已知无错，仅有预置件 | null |
| `ATTACHED_DRIVE` | 完整匹配驱动 | DRIVE |
| `ATTACHED_ASSEMBLER` | 完整匹配装配 | ASSEMBLER |
| `ATTACHED_CPU` | 完整匹配 CPU | CPU |

未扫描的 null 输入也映射为 null。槽状态与 Cluster 归属分别维护，冲突不会改写 `SlotStatus`。

### 4.2 显式接入

`QianJiControllerBE.attachModule` 按以下顺序短路。自动扫描走 §5 的批量路径。

1. 框架未成型 → `REJECTED_FRAME_NOT_FORMED`，模块为 null → `REJECTED_REMOVED`。
2. `supported` 要求驱动或 `CityModule`、种类在允许集合、同世界且未移除的 BE。任一不符 → `REJECTED_WRONG_KIND`。
3. 调 `validateAsModule(server())`。失败原样返回。若为 `REJECTED_OTHER_CLUSTER` 且有 owner，先用 `CONFLICT` 从原 Cluster 移除。
4. 控制器不在任何 `moduleSlots()` 的位置 → `REJECTED_NOT_TOUCHING`。`claims(...,false)` 多于一条时同样摘除旧归属并返回 `REJECTED_OTHER_CLUSTER`。未被本框架唯一认领 → `REJECTED_FOOTPRINT`。
5. 仍属其他 Cluster → `REJECTED_OTHER_CLUSTER`，本位置已登记 → `REJECTED_SLOT_OCCUPIED`，否则返回 `cluster.add(module)` 的结果（含容量检查，§3.3）。

### 4.3 接入回调与七种脱离

接入后，每轮按 §5 复核。移除时先解绑再回调，以下动作见各控制器的 `onAttachedToFrame/onDetachedFromFrame`。

- 驱动记下 `lastFrame` 并 `changed()`。摘除时先通过旧位置刷新存储再清位置，回调不按原因掉落。
- 装配记下 `host`、重建索引、向 `AssemblerRegistry` 登记、刷新样板。摘除时注销、清 `decoded/outputs`、增加 revision、刷新原主控、清 host。
- CPU 恢复 lane、向 `IntegratedCPURegistry` 登记、`syncGrid()`。摘除时 `unregister()` 从原网格撤下各 lane，清 `pausedGrid` 并注销控制器。`CpuControllerBE.cluster()` 是归属，`getCluster()` 是本机主作业簇，`block/IntegratedCPUBE.java#allCpus` 包含本机各 lane。

| `DetachReason` | `displayName()` | 触发与额外副作用 |
|---|---|---|
| `MODULE_BROKEN` | 模块被拆除 | 控制器移除时摘除。实际退内容由 `CityBlock.onRemove` 分支处理，顺序见 §5.3。 |
| `FRAME_BROKEN` | 主框架被拆除 | 主控 `broken/setRemoved` 解散，模块只断开，保留实体及内容。主控自己的待退料另走 §7。 |
| `FRAME_CHANGED` | 框架改动 | 城市未成型、控制器不再位于槽位、切换归属或装配/CPU 丢失有效主控时断开，保留内容。 |
| `MODULE_UNFORMED` | 模块结构失效 | 槽位旧成员与本轮可接入实例不同（含无实例）时摘旧成员，不掉落。 |
| `CONFLICT` | 归属冲突 | 认领冲突时移除旧归属，不转交库存。自动扫描记 `归属冲突，未接入`。 |
| `SERVER_UNLOAD` | 区块卸载 | 清运行时归属、服务和索引，不退料、不掉落。 |
| `MANUAL` | 手动摘除 | 装配额外 `dropPatterns()`。CPU 额外 `releaseContents()`，逐 lane 取消作业、转换剩余库存为掉落、清库存并生成掉落。驱动回调只刷新并清位置。 |

接口约定 `MODULE_BROKEN/MANUAL` 退成品或元件，`FRAME_BROKEN/FRAME_CHANGED` 只断开，`SERVER_UNLOAD` 只清运行时引用。不要把约定当成 `ModuleCluster.remove` 自带的发料行为，尤其是驱动的 `MANUAL`。

### 4.4 从可连接到在线

`QianJiAccessPointBE.createMainNode` 设置空闲用电 20,000 AE/t，注册 `IStorageProvider` 与 `ICraftingProvider`，没有设置 `REQUIRE_CHANNEL`。零频道是设计要求，实机读数见 §9 的验证范围。

| 判定 | 条件和效果 |
|---|---|
| `frame()` | 世界非空、自身存活且区块可用、本块为接入点、正下为主控方块且 BE 是存活的主控。无需整城成型，故搭建前可取料。主控 `access()` 反查正上方已加载接入点并核对其 `frame()==this`。 |
| `getGridNode()/getGridNode(side)/getCableConnectionType(side)` | 无 frame 时分别为 null、null、NONE。有 frame 时取主节点或走父类。`getGridConnectableSides` 按 `exposed` 返回六面或空集。单纯失电不等于失去 frame。 |
| `onlineGrid()` | 节点非空且 `isActive() && isOnline() && isPowered()`，并且 `getConnections()` 非空，才返回节点网格。 |
| `mountInventories/getAvailablePatterns` | 主控成型且在线时，按成型驱动优先级挂载非空元件库存，按成型装配汇集并去重样板。`MountedCell.available` 复核 revision、网格同一、驱动成型和归属同一。接入点 `pushPattern/isBusy` 均返回 false。 |

`qianji/LocalDriveNode.java#getNode/addService` 不建真实节点、不留服务。`DriveControllerBE.getCapability` 还屏蔽 ITEM_HANDLER。装配 `getGrid` 只取接入点在线网格。`qianji/AccessNodeView.java#getNode` 只借 CPU 的 `getActionableNode`，其 `create/destroy/setFlags/addService` 不转发。三个控制器的 `getGridNode(Direction)` 均返回 null，线缆类型均为 NONE。

### 4.5 搭建会话

`BuildSession` 以布尔字段和计划进度表达状态。以下是字段组合，全部提示原文在 §6.2。

| 触发 | 转移与处理 |
|---|---|
| `start` | 空闲且无待退料才可进入。检查目标、主控使用权限、在线库存，立即复扫。城市已成型拒绝重复建城。模块要求城市成型且槽为空，或符合 §7 续建条件。预览通过后清旧账，记录 builder、target、model、facing，置 active，建立 work，cursor 和 retry 归零。 |
| `tick` 入口 | 先 `refund()`，失败即返回。若 cancelling 则再走 `cancel()`。无 active 或未到 retry 则停止本 tick。 |
| `tick/pause` | 检查搭建者在线且未移除、朝向未变、建模块时城市成型、可取料。暂停保留 active，置 `retry=gameTime+20`、清 work 并记录原因。到期或读档后若 work 为空，重新 preview、plan，从 cursor=0 开始。 |
| `tick/place` | 模块每批先过 `clearanceError`。`BATCH=16`，每 tick 最多推进 16 个目标（含跳过的已正确格），失败当场返回。 |
| 完成 | 游标到末尾清 active 和 work，复扫。须城市成型，若目标为模块还须槽状态对应 model 且 Cluster 含该控制器位置。记录完成或复核失败，刷新存储。 |
| `cancel/broken` | 取消时停止并清 work，退不尽则 cancelling 保持为真。拆主控时待退料按 §7 转维度存档。`installed/installedKinds` 记录模块实物，独立于 `ledger`。 |

## 5 判定时序

依据：`AE2Addon.java` 的事件注册、`qianji/CityEvents.java`、`qianji/CityBlock.java`、§2 五个 BE 的生命周期与 tick、`city/CityValidator.java`、`block/multiblock/StructureMatcher.java`。

### 5.1 谁触发扫描

`CityBlock.getTicker` 在客户端返回 null。服务端分别给主控、接入点、装配、CPU 调各自的 `tick()`，驱动无 ticker。装配与 CPU 在有 owner 但 `!isFormed()` 时以 `FRAME_CHANGED` 脱离，CPU 随后还执行 `syncGrid()`。这里的顺序限于各自方法内部。

`CityEvents.LOADED` 是主控弱集合。结构事件仅有 `place(BlockEvent.EntityPlaceEvent)` 和 `destroy(BlockEvent.BreakEvent)`，前者还遍历 `EntityMultiPlaceEvent.getReplacedBlockSnapshots()`。`changed` 只对同一 ServerLevel、未移除、`bounds().contains(pos)` 的主控调用 `markDirty()`。主控 `setBlockState` 在状态对象改变时也置脏。没有上述通知的世界改动靠 40 tick 全量复查。另一个事件 `refunds` 只管退料。

`QianJiControllerBE.tick` 先在 `dirty || level.getGameTime() >= nextScan` 时执行 `validateCity()`，再执行 `build.tick()`。搭建开始和完成也能直接触发复扫。一次 `validateCity` 内部按以下顺序执行。

1. `dirty=false`，`nextScan=gameTime+40`。`checkCity` 后比较并写入 status，`diagnose(0,...)`，再置 `scanning=true`。
2. 未成型按 §4.1 清槽、清非 0 问题并解散后返回，仍执行 finally。成型时先取 `moduleSlots()`，对 1..36 依次 `checkSlot → build.siteChecked → slots.put 并 diagnose`。
3. 从成员快照中摘除位置已不属于任何槽的成员（FRAME_CHANGED）。再按槽号查旧成员和 `SlotKinds.attached`。仅当有机型、位置已加载、BE 实现 `IMultiblockModule`、通过 `supported` 且 `CityModule.kind` 匹配时才得到候选实例。旧成员与新实例不同则以 MODULE_UNFORMED 摘旧。没有新实例就处理下一槽。
4. `claims(p,kind,true)` 复用本城状态与槽结果，跳过已确认的本城实体位置上的其他假设主控。其余候选须已加载，主控方块、朝向相符，再查候选城市，成型才查对应槽。若 `owns` 为假，从现有 Cluster 以 CONFLICT 移除并设该槽 `issues`。唯一归本城且尚未入本 Cluster 时，以 FRAME_CHANGED 退出旧 Cluster，直接 `cluster.add`。这条路径复用已完成的几何检查，不逐个调用 §4.2。
5. finally 清 `scanning`。城市状态有变或对应脏位为真时，分别调用 `refreshStorage/refreshPatterns`。扫描中这两个方法只置 `storageDirty/patternsDirty` 并返回，避免回调中途刷新网络。它们在扫描外清对应脏位，若主控未移除且能找到接入点就转发更新。存储刷新还推进 `menuRevision`。`scanning` 保护的是刷新时机，`validateCity` 入口没有据此拒绝嵌套调用。

**查询预算**（`CityValidator.checkCity/checkSlot`）按一次调用计。城表 9,581 格每格一次，成型后 36×441 次，基础合计 25,457 次。预置件在两个阶段各查一次。候选主控探测、外城复核、搭建和菜单预览另计。`tools/qianji-city/TestWorld.java#Guard.at/verify` 对越界或重复查询立即抛 AssertionError，并核对遗漏及次数。这是夹具保护，运行时已知错块仍收集到 Result。

### 5.2 网络更新

`QianJiAccessPointBE.onReady` 根据 frame 设置 exposed，通知连接面变化，调用父类并置 refresh。`onMainNodeStateChanged` 置 refresh。`tick` 先按 frame 是否存在变更 exposed 和连接面，再取 `onlineGrid()`。仅在 refresh 或与 lastGrid 不同时清 refresh、更新 lastGrid、有主控则 `networkChanged()`（增加 menuRevision），随后 `updateStorage()`、`updatePatterns()`，最后对当前主控的 CPU 逐台 `syncGrid()`。

`updateStorage` 先增加 revision 使旧挂载失效。两个 update 均在主节点有 grid 时向相应服务 `requestUpdate`。驱动的 `onReady/onChangeInventory/setPriority` 和归属回调可触发存储刷新，装配的 `onPatternsChanged` 和归属回调可触发样板刷新。

`CpuControllerBE.syncGrid` 在网格引用相同时返回。换网时先在掉线且有活动作业的情况下弱引用旧网格，否则清空 `pausedGrid`，随后撤销旧登记、写 `registeredGrid`，有新网格则 `refreshLanes`。`getActionableNode` 要求借到的在线节点属于 registeredGrid。`holdsJob` 只认原网格、仍成型且属于本机的忙 lane。

### 5.3 加载、卸载与拆除

| BE | 加载、就绪 | `onChunkUnloaded` / `setRemoved`（本类进入父类前） |
|---|---|---|
| 主控 | `load` 见 §2。`onLoad` 先调父类，服务端再 `CityEvents.add` 并标脏 | 服务端均先从 CityEvents 移除，再分别以 SERVER_UNLOAD / FRAME_BROKEN 解散 |
| 接入点 | `onReady` 见 §5.2 | 本类未覆写这两个方法，沿用父类 |
| 驱动 | `loadTag` 恢复提示，`onReady` 先调父类再 `changed` | 有 owner 时分别以 SERVER_UNLOAD / MODULE_BROKEN 移除 |
| 装配 | `load` 恢复实物，接入时再建索引 | 分别以 SERVER_UNLOAD / MODULE_BROKEN 调 `detach` |
| CPU | `loadTag` 暂存作业，`onReady` 为空，接入时才恢复并登记 | 同装配，随后 `block/IntegratedCPUBE.java` 的同名方法还会注销注册表 |

`CityBlock.onRemove` 在服务端且新块类型不同才处理内容，最后调用父类。按 BE 分支追踪：

- 主控 `broken` 先 `build.broken()`，再 FRAME_BROKEN 解散，最后若上方是接入点就调用其 `tick`。
- CPU 先 `releaseContents`，随后和装配一样走 `CityModule.detach(MODULE_BROKEN)`。装配在 detach 后 `dropPatterns`。
- 驱动有 owner 则先 MODULE_BROKEN 移除，再 `addAdditionalDrops` 收集并逐栈 `popResource`。即使早已脱离也执行收集。接入点没有独立的内容分支。

### 5.4 经典结构兼容入口

`block/IntegratedCPUBE.java#reevaluateStructure`、`block/QianJiBlock.java#checkStructure`、`block/InfiniteDriveBlock.java#checkStructure` 分别用 `preset/ClassicFamily.java` 的 INTEGRATED_CPU、QIANJI、INFINITE_DRIVE。`StructureMatcher.match` 委托 `preset/PresetMatcher.java#match`，由 `preset/BuiltinPresets.java#family` 提供 `preset/PresetTemplate.java#checks`。旧 CPU 的 `block/multiblock/IntegratedCpuStructure.java#loadVariant` 通过 `BuiltinPresets.cpu` 取模板。保留旧行为，细节见 [§6-5](2.1.0-classic-preset-handoff.md)。

## 6 失败日志格式与界面提示

依据：`qianji/QianJiControllerBE.java#diagnose/validateCity`、`city/CityValidator.java#Mismatch/Result/mismatch`、`city/Pos.java`、`module/ModuleCluster.java#readMembers`、`qianji/BuildSession.java`、`qianji/BuildMenu.java`、`qianji/CityBlock.java#use`、`qianji/DriveControllerBE.java#openMenu`。

### 6.1 结构诊断

`diagnose` 每次先更新 `issues`。无错误移除该 id，有错误取排序后首条，拼 `mc(m.world()).toShortString() + " 期望 " + m.expected() + " 实际 " + m.actual()`。只有传入的 changed 为真才打 INFO 并增加 menuRevision。城市看前后状态是否变化（含首次从 null 转入）。槽位还要求**新状态不是 EMPTY**。仅错误内容或未知数变化不重复打印。原始调用如下。

```java
AE2Addon.LOGGER.info("[ae2addon] 千机主控 pos={} slot={} status={} errors={} unknown={}",
        worldPosition, id, result.status(), result.errors().size(), result.unknownCount());
result.errors().stream().limit(3).forEach(m -> AE2Addon.LOGGER.info("[ae2addon] {}", m));
```

首行依次为主控 BlockPos、城市 0 或槽号、状态、全部失配数、未知数。`Result` 将 errors 按 **world.y → world.z → world.x** 升序排列，后续最多三条。`checkSlot` 的 `IllegalArgumentException("未定义槽号 " + number)` 在查询前抛出，没有专用日志。

**失配日志必须同时给出世界坐标、期望方块、实际方块和四种朝向的本地方块坐标。** `Mismatch(Pos world, String expected, String actual, Map<Facing, Pos> localByFacing)` 和 `Pos(int x, int y, int z)` 均用默认 record toString。`world` 为错格世界坐标，`expected/actual` 为方块名，空气写 `AIR`。`localByFacing` 按 §3.4 对同一世界位置分别逆算四种**城市**局部坐标，即使报的是槽错也不改用模块坐标。`Map.copyOf` 不保证打印键顺序。

**按代码格式合成，非实测日志**。主控 (0,1,6) 朝南，槽 3 的预置链接器缺失，城表先失败，故 slot=0。此例只展示一种键顺序。

```text
[ae2addon] 千机主控 pos=BlockPos{x=0, y=1, z=6} slot=0 status=INVALID errors=1 unknown=0
[ae2addon] Mismatch[world=Pos[x=27, y=1, z=13], expected=千机链接器, actual=AIR, localByFacing={SOUTH=Pos[x=27, y=1, z=13], EAST=Pos[x=-7, y=1, z=33], NORTH=Pos[x=-27, y=1, z=-1], WEST=Pos[x=7, y=1, z=-21]}]
```

`ModuleCluster.readMembers` 遇到未知 kind 以该字符串为参数打印 WARN 后跳过该项：

```text
[ae2addon][cluster] 读档遇到不认识的模块种类，已跳过: {}
```

### 6.2 搭建提示全集

按 `BuildSession` 产生位置列出。引号内保留源码空格，`+` 表示运行时拼接。`preview` 和 `start` 的拒绝可直接显示，不必经过 `record`。`pause(error)` 则调用 `record(error)`，更新 message、标记主控已改并增加 menuRevision。message 初值为 `""`，读档取已存文本。

| 来源及触发 | 固定文本或拼接表达式 |
|---|---|
| `clearanceError` 模块全格预检 | `"区块未加载，待复核"`、`"模块阻挡 " + p.toShortString() + " 期望 " + entry.getValue() + " 实际 " + BuiltInRegistries.BLOCK.getKey(state.getBlock())`，通过返回 `""` |
| `obstacle`，供 preview、place 使用 | `"阻挡 " + t.pos.toShortString() + " 期望 " + t.part.design() + " 实际 " + BuiltInRegistries.BLOCK.getKey(state.getBlock())` |
| `preview` | 模块先取 clearanceError。计划格未加载直接返回 `"区块未加载，待复核"`，另有 obstacle、`"权限拒绝或越界 " + t.pos.toShortString()`、`"缺料 " + entry.getKey().design()`。正常返回时无 stock 优先给 `"接入点未连 ME 网络或未供电"`，无错为 `""` |
| `start` 按拒绝顺序 | `"已有搭建会话"`、`"目标无效"`、`"接入点未连 ME 网络或未供电"`、`"城市已成型"`、`"城市未成型"`、`"续建范围不符，请检查槽位"`、`"槽位非空或待复核 " + frame.issue(slot)`，然后透传 preview 错误。成功记录 `"搭建中"`，返回 `""` |
| `tick` 暂停或恢复 | `"搭建者离线"`、`"主控朝向改变"`、`"城市未成型，待复核"`、`"接入点未连 ME 网络或未供电"`，或透传 preview、clearanceError 的错误。重建计划记录 `"搭建中"` |
| `place` 暂停 | `"区块未加载，待复核"`、obstacle、`"请先放置主控与接入点"`、`"权限拒绝 " + t.pos.toShortString()`、`"场地或网络变化，待复核"`、`"缺料 " + t.part.design()`、`"放置失败，待退回 " + t.pos.toShortString()` |
| `tick` 最终复核 | `"搭建完成"` 或 `"复核未通过 " + frame.issue(frame.isFrameFormed() ? target : 0)` |
| `cancel` | `"已取消"` 或 `"掉落被阻止，待退回"` |

`QianJiControllerBE.issue` 无记录时返回空串。`BuildMenu.clickMenuButton/broadcastChanges` 另有「仅搭建者可取消」「可继续上次未完工的模块」。接入点显示「未放置」「位置不对」「离线或无电」「已连接」。提示依次取未过期按钮通知（60 tick）、活动会话消息、预览错误、不可续建的非零槽问题、当前目标消息、续建提示，遇非空即止。

### 6.3 入口文案

| 来源 | key 或类型 | 简体中文 |
|---|---|---|
| `CityBlock.use`，CityModule 不可用 | `gui.ae2addon.city.detached` | 未接入千机，请检查槽位与结构 |
| `CityBlock.use`，CPU 无可操作节点 | `gui.ae2addon.city.offline` | 接入点未连 ME 网络或未供电 |
| `DriveControllerBE.openMenu`，未成型拒开 | action bar 字面量 | 未接入千机，请检查槽位与结构 |
| `QianJiControllerBE.getDisplayName` | 标题字面量 | 千机 · 结构搭建 |

两条翻译取自 `src/main/resources/assets/ae2addon/lang/zh_cn.json`，与驱动提示一样走 `displayClientMessage(..., true)`。驱动菜单打开后失效由 `gui/InfiniteDriveMenu.java#stillValid` 判定，该处不发送上述提示。

## 7 搭建账本与取料

依据：`qianji/BuildSession.java`、`city/BuildLedger.java`、`qianji/DeferredDrops.java`、`qianji/CityEvents.java#refunds`、[city-data/README.md](city-data/README.md)、[slots.csv](city-data/slots.csv)、`tools/qianji-city/WorldCases.java#ledger`。

### 7.1 预算与计划

`BuildSession.plan` 以 `Target(pos,part)` 表示一个目标。城市按 CSV 顺序，模块按 JSON 层、行、列顺序，剔除模块预置件及 AIR。以下为无额外已完工件且每块耗一件时的**理论净扣**，未实测网络库存。

| 目标 | 模板实体数 | 已有 | 需补 |
|---|---:|---:|---:|
| 城市 0 | 9,581 | 手放主控和接入点 2 | 9,579 |
| 驱动器 | 225 | 76 | 149 |
| 装配 | 168 | 76 | 92 |
| CPU | 189 | 76 | 113 |

三种模块每槽均查 441 格，预置 75 个框架构件和 1 个链接器已计入空城。东南槽 3 中心 (29,11)，槽正面朝北。主控按南向原型放在 (0,1,6) 时，驱动器控制器在 **(29,1,8)**、链接器在 **(27,1,13)**，增量 **+149**（`city-data/materials.csv`、`tools/qianji-city/CityHarness.java#LINK`、`tools/qianji-city/ModuleCases.java#site` 的槽 3 断言）。

`stock(player)` 经主控接入点的 `onlineGrid()` 得 `Stock(MEStorage inventory, IActionSource source)`，取网格存储服务库存和 `IActionSource.ofPlayer(player, point)`。`preview` 跳过已正确格，按 CityPart 汇总 need，按需 `extract(..., SIMULATE, ...)`，足额时再模拟取 Long.MAX_VALUE 以显示库存。预检不扣料。模块 `clearanceError` 逐格要求预置件正确、指定空气格为空、计划实体格为空或已经正确。

### 7.2 单件放置与守恒

`ledger` 按 CityPart 分账。`BuildLedger(withdrawn,placed,returned)` 记录已领料（含预留，取料失败即回滚）、已放置、已退回。**待退回 = withdrawn − placed − returned**。构造器限制 placed、returned 非负，每类 pendingRefund 只能是 0 或 1。`BuildMenu.broadcastChanges` 跨种类汇总已领料、已放置、待退回。

1. `place` 先验加载。目标已正确直接成功，不再扣料。异物暂停，不覆盖。两个手放锚点不自动补建。`allowed` 检查 `isInWorldBounds`、`player.mayBuild()`、`server.mayInteract`。
2. 向 Forge 事件总线发可取消的 `BuildSession.PlannedPlace`（继承 `BlockEvent.EntityPlaceEvent`）。快照保留原空气，`getPlacedBlock/getState` 给拟放默认状态，不试放。被取消则暂停。随后复查 active、主控未移除、库存可用、区块已加载、仍为空气。
3. `reserve()` 先将 withdrawn 加一并 `frame.setChanged()`，再 `extract` 一件（MODULATE）。不足一件则 `rollback()` 撤销预留并暂停。标脏不保证当场写盘，不能据此承诺跨存档崩溃原子性。
4. 再查加载和空气，`setBlock(..., Block.UPDATE_ALL)`。失败保留待退项，下一 tick 先退再考虑冷却。成功 `commit()` 将 placed 加一。模块还记录 `installedKinds[target]` 与 `installed` 位图中的 cursor，最后标脏。

### 7.3 退还、续建与重载

- `refund` 逐项优先向网络插回一件。能找到搭建者时用玩家来源，找不到且有在线网格才用 `IActionSource.ofMachine(point)`。无库存或插入失败就调用 `DeferredDrops.drop`，在主控中心上方 0.6 生成物品。交付成功才 `BuildLedger.refund()` 增加 returned 并标脏。掉落实体也被拦截则返回 false，保留欠项。
- `canCancel/cancel` 由菜单校验搭建者 UUID。取消保留已放格，退清后清账、清 builder、目标归零，否则在后续 tick 继续退。`broken` 先停工并尝试退款，失败把仍欠的单件交给 `DeferredDrops.defer` 后清账。维度 SavedData 键为 `ae2addon_qianji_refunds`，`drops` 每项存 `pos` 和设计名 `part`。`CityEvents.refunds` 在服务端 LevelTickEvent.END 且 `gameTime % 40 == 0` 时调 `retry`，仅已加载且掉落成功才删项。此 40 tick 周期与会话暂停的 20 tick 分开。
- `resumable` 要求非活动、正槽号、同机型且槽为 INVALID。`previousWorkOnly` 再验所有计划位置已加载，至少有一个已放件，现有非空气件均有记录且正确，整槽通过 clearanceError。`siteChecked` 见 EMPTY 或任一匹配机型时移除该槽安装位图，存在位图时一并清机型并标脏。不能把任意手搭半成品当作可续建。
- `save/load` 在 `build` 内存 `model/active/cancelling/builder`（UUID 可缺）、`target/facing/message`、`installed<槽号>` 长数组、`model<槽号>`，以及以 `part.id()` 为键的四个数量字段。读时从前三项重算 pendingRefund，缺机型默认 DRIVE。恢复 active 还要求有 builder 且目标在 0..36。卸载不主动取消。work、cursor、retry 不存档，恢复先处理欠料，再按 §4.5 重查实物与重排计划。重新预览和放置都跳过正确格。执行中检查玩家在线，不重复要求贴近主控。
- 旧「一键成型」沿用 `block/IntegratedCPUBE.java#startBuild` 和 `block/multiblock/StructureBuilder.java#plan/placeBatch`。旧千机与驱动走各自 `use/tryForm`。新城从 `BuildMenu.clickMenuButton` 进入 BuildSession，账本独立。`CpuControllerBE.startBuild/startRecycle` 分别返回 false / 0。

## 8 GUI 身份与区域归属

依据：[§6-7 交接 §4](2.1.0-doc-gui-handoff.md)、[开工单 §4](phase-1-kickoff.md)、`qianji/CityBlock.java#use`、`init/ModMenuTypes.java#MENUS`、`init/ClientSetup.java#onClientSetup`、下表各菜单及控制器。

> 「其余机器的 GUI 界面以千机内各自功能，各自区域身份继承。」

这是 2026-12-15 的页面归属定案。千机外壳只负责统一入口与框架。未来从总览选择模块时，应进入该模块的功能区域，沿用它自己的库存、样板或作业身份，不另造通用机器界面。**当前主控的 BuildMenu 是统一结构搭建入口。七页正式外壳留到 2.1.2，本步只定归属。**

### 8.1 当前入口与身份

`CityBlock.use` 首先对接入点直接返回 `InteractionResult.PASS`。其余 CityBlock 只有 `ServerPlayer` 且距方块中心 `distanceToSqr <= 64` 才进入 BE 分支，依次为主控、驱动器、CityModule。末尾返回 `InteractionResult.sidedSuccess(level.isClientSide)`，包括未命中 BE 的情形。其余 15 个普通 Block 不走本方法。

| 方块 id | BE 与身份 | 菜单 id、菜单 / 屏幕 | 规格与打开条件 |
|---|---|---|---|
| `qianji_controller` | QianJiControllerBE · IMultiblockFrame | `qianji_build` · BuildMenu / BuildScreen | 统一结构搭建入口。`NetworkHooks.openScreen`，未成型、未联网也能看清单和提示。 |
| `qianji_drive_controller` | DriveControllerBE · IMultiblockModule · INFINITE_DRIVE / STORAGE | `infinite_drive` · InfiniteDriveMenu / InfiniteDriveScreen | **存储区**，540 格 = 10 页 × 54。驱动独立分支，不实现 CityModule。`drive.openMenu` 再查同世界及距离，`isFormed()` 才 `super.openMenu`，否则显示 §6.3 的动作栏字面量。 |
| `qianji_assembler_controller` | AssemblerControllerBE · CityModule · ASSEMBLER_CORE / PATTERN | `assembler` · AssemblerMenu / AssemblerScreen | **样板区**，45 格/页 × 200 页 = 9,000。`canUse` 失败提示 detached，通过才 `AssemblerMenu.open(player,pos)`，内部复核。开页不单独要求在线，发布样板要求在线。 |
| `qianji_cpu_controller` | CpuControllerBE · CityModule · INTEGRATED_CPU / CRAFTING + PARALLEL | `integrated_cpu` · IntegratedCPUMenu / IntegratedCPUScreen | **合成区**，逐台独立条目和 lane。先 `canUse`，失败提示 detached。再 `cpu.syncGrid()`，`getActionableNode()==null` 提示 offline，否则 `MenuOpener.open`，使用 `MenuLocators.forBlockEntity(cpu)`。 |
| `qianji_access_point` | QianJiAccessPointBE · IStorageProvider + ICraftingProvider | 无 | 唯一 AE 接口，PASS，连接条件见 §4.4。 |
| 其余 15 件 | 普通 Block | 无 | 结构件或模块内部件，无独立 GUI。 |
| §2 旧九方块 | 原有身份 | 保留旧入口 | 不迁移、不重画，见 §8.2。 |

**服务端复核与界面定位**

- `qianji/BuildMenu.java#stillValid/clickMenuButton` 要求原查看者、服务端主控 `canUse`（同世界、未移除、距离合格、区块可用、同一 BE）。按钮还须为当前菜单且非旁观。选择 0..36，机型从 MODEL=37 起，开始为 START=40 加目标，取消 CANCEL=80，续建 RESUME=81 加槽号。`broadcastChanges` 每 10 tick 或修订变化时重算，快照变动才发送。`qianji/BuildSnapshot.java#handle` 把快照交给客户端，`qianji/BuildScreen.java#receive/containerTick/renderLabels` 按菜单 id 接收、调整按钮并显示材料与进度。
- `block/InfiniteDriveBE.java#CELL_SLOTS/openMenu/createMenu` 与 `gui/InfiniteDriveMenu.java#PAGE_SIZE/stillValid` 定义普通右键路径。打开写入 editorMode=false，普通模式持续检查 BE、成型和距离。分页显示见 `gui/InfiniteDriveScreen.java#render`。
- `block/AssemblerCoreBE.java#PAGE_SIZE/PAGES/TOTAL_SLOTS` 给出容量。`qianji/AssemblerPanel.java` 供两种装配 BE 共用。`gui/AssemblerMenu.java#open/stillValid` 对新城控制器复核 §3.5 的 `canUse`。`gui/AssemblerScreen.java#changePage` 区分两条路径，新城按钮由 `AssemblerMenu.clickMenuButton` 处理。
- `AE2Addon.java` 注册 `IntegratedCPUMenu::openMenu`。`gui/IntegratedCPUMenu.java#openMenu` 要求 ServerPlayer、定位到 IntegratedCPUBE，新城 CPU 再验 `canUse` 和非空 `getActionableNode()`。`stillValid` 在父类通过后还要求服务端新城面板的 cityGrid 非空、仍可用且当前网格与打开时相同。`syncCityOrders` 按本机 `allCpus()` 工作，`gui/IntegratedCPUScreen.java#init` 对 cityPanel 提前返回，跳过经典搭建控件。

### 8.2 旧身份与菜单注册

旧 3×3×3 千机 `qianji` 仍由 `block/QianJiBlock.java#use` 和 `block/QianJiBE.java#createMenu` 打开 QianJiMenu / QianJiScreen，`qianji_terminal` 仍是旧千机终端。旧 `infinite_drive`、`assembler_core`、`integrated_cpu` 继续用各自驱动、装配、CPU 菜单与屏幕。共用菜单类型不会把旧机器登记为新城成员。

`init/ModMenuTypes.java` 全部九个 `MENUS.register` 项如下，屏幕绑定见 `ClientSetup.onClientSetup`。

| 注册字段 | id | 菜单 / 屏幕 |
|---|---|---|
| MODE_SELECT | `mode_select` | ModeSelectMenu / ModeSelectScreen |
| MODE2_CONFIG | `mode2_config` | Mode2ConfigMenu / Mode2ConfigScreen |
| INTEGRATED_CPU | `integrated_cpu` | IntegratedCPUMenu / IntegratedCPUScreen |
| INFINITE_INTERFACE | `infinite_interface` | InfiniteInterfaceMenu / InfiniteInterfaceScreen |
| ASSEMBLER | `assembler` | AssemblerMenu / AssemblerScreen |
| QIAN_JI | `qianji` | QianJiMenu / QianJiScreen |
| INFINITE_DRIVE | `infinite_drive` | InfiniteDriveMenu / InfiniteDriveScreen |
| QIAN_JI_TERMINAL | `qianji_terminal` | QianJiTerminalMenu / QianJiTerminalScreen |
| QIANJI_BUILD | `qianji_build` | BuildMenu / BuildScreen |

### 8.3 七页正式外壳归属（2.1.2 规划）

| 页面 | 责任方 | 继承范围 |
|---|---|---|
| 总览 | 千机外壳 | 主控页、统一导航 |
| 样板 | 装配模块区域 | AssemblerMenu 的样板身份 |
| 存储 | 驱动模块区域 | InfiniteDriveMenu 的元件身份 |
| 合成 | CPU 模块区域 | IntegratedCPUMenu 的本机 lane 和订单身份 |
| 催化 | 千机外壳统筹 | 新城尚无此页 |
| 技术 | 千机外壳统筹 | 新城尚无此页 |
| 结构 | 千机外壳 | 当前由 BuildMenu 承担搭建入口，2.1.2 整理为结构页 |

## 9 实机验证现状与缺口

依据：[开工单 §5–6](phase-1-kickoff.md)、[世界侧验收 §7](2.1.0-world-handoff.md)、[装配与 CPU 验收](2.1.0-assembler-cpu-handoff.md)、`tools/qianji-city/WorldCases.java#overlap/conflicts`、`tools/qianji-city/ModuleCases.java#overlap`、[本步报告](2.1.0-modules-doc-report.md)。

§6-2 至 §6-6 现有证据限于静态核对、构建与离线夹具。**尚未在游戏内验证。** 双认领夹具用缩减城市实体表验证冲突规则。完整模板枚举的 899 个其他框架候选均有实体冲突，不能将夹具结果当作两座完整成型城市共享控制器的实测。

### 实机验证记录（待补）

在对应行填写版本、朝向、复现步骤及证据链接。日志应保留 §6 的完整坐标和状态变化。

| 最小拓扑 | 核对重点 | 截图位置 | 服务端日志位置 |
|---|---|---|---|
| 只有千机 | 手放两锚点、断线开页、四朝向、净扣 9,579、失配与恢复、频道和能耗 | 待补主控页与网络读数 | 待补 slot=0 状态及失配 |
| 千机 + 驱动器 | 槽 3 补 149，540 格翻页、真实元件读写、拆件、断网、重载 | 待补存储面板与库存前后对比 | 待补槽位、挂载与恢复过程 |
| 千机 + 驱动器 + 装配 | 补 92，9,000 槽翻页、样板发布撤销、同网结算、摘除与保留 | 待补样板页与终端 | 待补归属、发布和结算记录 |

另需单独覆盖 CPU 补 113、多台独立 lane、订单取消与掉线恢复、真实 AE 服务及 Mixin、权限事件拦截、跨区块暂停、取消续建、重启退料、掉落受阻重试和新旧结构同档共存。§6 合成示例不得填入实测栏。

## 10 维护规则

依据：[§6-7 交接](2.1.0-doc-gui-handoff.md)、[开工单](phase-1-kickoff.md)、[路线图 §2](roadmap-2.x.md)。基准提交 `3bd34b2b6676aa321fb7fef96b50c5f9b41b66e9`，核查日期 2026-12-16。

1. 代码与本文冲突时以代码为准，先修文档。变更接口、状态转移、时序或日志格式必须在同一 commit 更新本文，注明基准和核查日期。菜单条件或存档变化同步核查 §2、§7、§8。
2. 核对几何与材料先查 [数据说明](city-data/README.md) 和 [固定城判定](2.1.0-city-handoff.md)，接线及能力查 [主控与驱动](2.1.0-world-handoff.md) 和 [装配与 CPU](2.1.0-assembler-cpu-handoff.md)，旧入口查 [经典预设](2.1.0-classic-preset-handoff.md)，美术及配方边界查 [第一批结构件](2.1.0-first-blocks-handoff.md)。
3. 验证时分别记录离线夹具、构建产物与实机证据。只有真实运行产生的日志和截图才进入 §9。
