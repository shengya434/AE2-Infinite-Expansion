# 文档索引

本目录收纳本项目的设计与任务规格。1.20.1 主线与已封存的 1.12.2 移植线分开存放。

---

## 交接与开工

| 文件 | 内容 | 状态 |
|---|---|---|
| `HANDOFF.md` | 仓库现状、环境坑、4 件未决事项、外部 AI 材料清单 | 2026-12-13 |
| `1.20.1/phase-1-kickoff.md` | 阶段一开工单：模块共存化 + 第一批建筑方块（范围 / 代码地图 / 待拍板 6 问 / 验收 / 开工顺序） | 待 user 确认边界 |

## 1.20.1 主线 · 设计（`1.20.1/`）

| 文件 | 内容 | 状态 |
|---|---|---|
| `universal-cell-features.md` | 万能无限盘功能规格（三模式 / 阈值 / 白名单 / 逐条目数量 / 拒收） | 实现规格，持续更新 |
| `qianji-recipe-pipeline.md` | 千机「归一化配方 + 自有样板模式」设计 | 已定稿（2026-09-15） |
| `qianji-compat-implementation-20261011.md` | 千机五模组兼容实施记录 | 实施记录（2026-10-11） |
| `closed-loop-design.md` | 闭环循环样板（Closed-Loop Pattern）兼容设计 | 设计稿（2026-09-08） |
| `v03-virtual-crafting-multiblock-design.md` | 无限级装配处理器（合成类巨型订单多方块） | 核心决策已定稿，未开工 |
| `v03-m1-cpu-virtual-settle-design.md` | CPU 虚拟结算模式技术设计（上述多方块的 M1） | 设计稿（2026-09-04） |
| `mega-order-biginteger-plan.md` | 巨型订单 BigInteger 改造清单 | 仅设计清单，未动代码（2026-10-25） |
| `roadmap-2.x.md` | 2.x 更新规划（界面重绘 / 建筑方块与主次控制器 / 材质统一 / 算法 / 版本号语义） | 草案 v2（2026-12-13） |

## 视觉规范（`art-style.md`）

| 文件 | 内容 | 状态 |
|---|---|---|
| `art-style.md` | 材质统一规范：单色相紫罗兰色板（近黑底 + 荧光紫粉高光）、面积配额、方块/物品/部件 16×16 模板、旧→新色对照 | 规范 v1（2026-12-13） |
| `art-style-swatch.png` | 色板样张（`tools/gen_palette_swatch.py` 生成） | 图 |

## 评测题（`1.20.1/order-sim/`）

| 文件 | 内容 | 状态 |
|---|---|---|
| `1.20.1/order-sim/problem.md` | 题面：配方树最坏材料估算 + 拆批，虚拟查询预算 | 可运行（2026-12-13） |
| `1.20.1/order-sim/sim.py` | 评测器：世界模型 + 参考真值 + 计分（7 个用例） | 可运行 |
| `1.20.1/order-sim/solutions/` | 参考解 1 份（7/7）+ 基线 2 份（6/7） | 分数线与已知边界见 README |

## 1.20.1 主线 · 任务规格（`1.20.1/specs/`）

2.0.1 期间的逐项任务规格，任务代号即文件名前缀。

| 文件 | 任务 | 状态 |
|---|---|---|
| `universal-reject-spec.md` | R1 通用「禁止存入（拒收）」开关 | 已实施 |
| `r2-fluid-and-pourer-spec.md` | R2 流体映射 B2 + 灌入分派 C1 | 已实施 |
| `r3-reject-list-and-pb-input-spec.md` | R3 拒收列表两界面 + Productive Bees 方块转换输入 | 已实施 |
| `r4-cell-navigation-spec.md` | R4 元件界面导航状态机 | 已实施 |
| `r5-tabs-and-back-spec.md` | R5 配置页返回 + 页签数据共用与热键隔离 | 已实施 |
| `r5b-category-sharing-spec.md` | R5b 规则分类列表纳入两页共用 | 已实施 |
| `r6-reject-hotkeys-spec.md` | R6 收取页只留「左键切拒/允」 | 已实施（顶部有 2026-10-13 口径更新） |
| `c2-retire-batch-channel-plan.md` | C2 退役「批量通道」 | 仅侦察，未动代码 |

## 1.12.2 移植线（`1.12.2/`，已封存）

1.12.2 / Forge 14.23.5.2859 / AE2-UEL 的移植规格。与 1.20.1 主线分开维护，顺序建议先读 `port-1.12.2-plan.md`。

| 文件 | 内容 |
|---|---|
| `port-1.12.2-plan.md` | 总体移植方案（范围：无限存储元件 + 跨 mod 兼容层） |
| `p1-minimal-cell-spec.md` | P1 最简无限存储元件（规格冻结，已验收） |
| `p2-modes-and-persistence-spec.md` | P2 三模式 + 阈值/白名单/臻藏 + 持久化（已验收） |
| `p3-handoff-COVER.md` | P3 外包开工封面（先读这份） |
| `p3-gui-network-handoff.md` | P3 外包交接包：配置界面 + 网络包 |
| `p3-judgement-api-spec.md` | P3 判定层接口规格（调用契约） |
| `p4-multichannel-plan.md` | P4 多存储类型方案 |

## 版本说明（`release/`）

| 文件 | 覆盖 |
|---|---|
| `release/2.x.md` | 2.0.0 / 2.0.1 / 2.0.2（当前版本） |
| `release/1.x.md` | 1.x 线存档（正文停在 v1.1.0，其余以 tag 提交为准） |

---

## 约定

- 文件名小写连字符；任务规格用任务代号做前缀（`r2-`、`c2-`、`p1-`）。
- 规格里写「实测通过」的，必须真的在游戏里跑过并被日志或截图佐证。
- 分线维护：1.20.1 的文档不要往 `1.12.2/` 混，反之亦然。
