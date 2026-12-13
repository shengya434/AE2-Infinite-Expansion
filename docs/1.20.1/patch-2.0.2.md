# 2.0.2 补丁清单（阶段一的前置收尾）

> 定案依据：`roadmap-2.x.md` §0 版本号语义 + §5 里程碑「2.0.2 = 算法小修 + 仓库整理后续」。
> 阶段一边界已选「**先 2.0.2 收尾，紧接着 2.1.0**」，所以这版只做补丁，**不开新线**。
> 本清单 2026-12-13 起草，动手前 `git status` + `.\gradlew.bat build` 各核一遍。

---

## 0 一句话

`2.0.2` = **不改变玩家行为的补丁版**：仓库与文档收尾、版本号推进、
算法侧只做「同等结果、更快」的性能修复；新方块/模块化全部留给 `2.1.0`。

## 1 范围

**In**

| # | 项 | 类型 | 验收方式 |
|---|---|---|---|
| A | 仓库整理残项（worktree、旧目录、1.12.2 线） | 环境 | `git worktree list` 干净、目录体积下降、1.12.2 build 通过 |
| B | `order-sim` 收尾（分数线表、是否入库外部解、是否加 `shared_dag`） | 文档/评测 | `python sim.py` 结果与 README 表一致 |
| C | 版本号 `2.0.1 → 2.0.2`（`gradle.properties:6` 单一来源）+ `docs/release/2.x.md` 追加一节 | 版本 | jar 名与 manifest `Implementation-Version` 对得上 |
| D | 算法小修：见 §3 的收窄口径 | 源码 | 与 2.0.1 同输入同输出，耗时下降；`.\gradlew.bat build` 通过 |
| E | 本地 3 个未推提交（`b63045b`、`d7d291f`、`ebb2cfe`）+ 本轮提交一起推 | 发布 | 推送前过四项体检，且 user 点头 |

**Out**（明确不做，别顺手做）

- 主/次控制器模块化、`IMultiblockFrame` / `IMultiblockModule` → `2.1.0`；
- 第一批建筑方块与其材质/配方/掉落表 → `2.1.0`；
- GUI 整体重绘 → 按 `roadmap-2.x.md` §1 单独批次；
- 34 张材质重绘 → §3 单独批次；
- `cheapOrderAmount` 全量放开、巨型订单 `BigInteger` 下单 → `2.1.1`（§4.1 / §4.2）。

## 2 仓库整理残项（A）

上一轮 `docs/HANDOFF.md` 记了没做完的：

1. `D:\环境\ae2-addon-130fix` 是 worktree（`.git` 是 57 字节文件），还挂在旧提交 `360a989`。
   - 建议：切到 `1.20.1-1.x` 后 `git worktree remove`，不再保留；
   - 理由：1.x 存档已由 `1.20.1-1.x` 分支覆盖，worktree 只会继续挡 `git branch -D`。
2. 工作区 10 个 `ae2-addon*` 目录约 330MB（4 个旧 backup + `ae2-debug-trash` 24MB）。
   - 建议：先 `robocopy`/`Compress-Archive` 留一份到 `D:\环境\_archive\`，再删；
   - 只删有确认的：`ae2-addon.backup*`、`ae2-addon-backup-20260630-1201`、`ae2-debug-trash`；
   - `ae2-addon-1.1`、`ae2-addon-1.12.2`、`ae2-addon-neoforge` 不动（有独立用途）。
3. 1.12.2 线：`libs/*.jar` 全被 `.gitignore` 的 `*.jar` 挡住，`libs/README.md` 已写清单；
   本次只做「文档确认 + 拷 jar 后 build 通过」，不做代码整理。

### 2.1 执行结果（2026-12-13 20:20）

- **worktree**：`ae2-addon-130fix` 工作区干净、HEAD `9ed675f` 与 `origin/1.20.1-1.x` 同步，
  已 `git worktree remove`；目录已不存在，分支 `1.20.1-1.x` 保留并脱离 worktree。
  留下两个 worktree：主仓（`main`）与 `_ae2-rewrite/wt1122`（`mc1.12.2`，1.12.2 线在用）。
- **旧目录**：7 个目录合计 **207.1 MB** 已整目录移入 `D:\环境\_trash\2026-12-13-A\`（同卷移动，未删除），
  清单见该目录下 `MANIFEST.md`。三个带 `.git` 的备份，其 HEAD 提交都能在主仓解出（历史不依赖它们）。
  `ae2-addon-1.1`、`ae2-addon-1.12.2`、`ae2-addon-neoforge` 未动。
  **彻底删除这 207 MB 待另行点头。**
- **1.12.2 libs**：`libs/README.md` 的 8 个 jar 与目录实际内容逐个对上，`.gitignore:29` 仍是 `libs/*.jar`；
  `mc1.12.2` 工作区干净（HEAD `7e884ca`）。
- **1.12.2 构建新坑**：`gradlew build` 首跑因 `text2speech.jar` 下载被 BMCLAPI 302 到下线节点而整体失败，
  修法是在 `D:\环境\ae2-addon-1.12.2\build.gradle` 的 `repositories` 最前面加官方
  `maven { url = 'https://libraries.minecraft.net/' }`，之后 BUILD SUCCESSFUL。**该行改动尚未提交**（待定）。

### 2.2 执行结果（2026-12-13 21:00，B 与 C）

- **B（order-sim 收尾）**：分数线表加一行「外部解（未入库）7/7 / 6056 查询 / 6.06 虚拟毫秒」+ 三条思路要点；
  `lazy_pick.py` **不入库**（授权不明 + 维护债），只留记录。`scoreboard.json` 用仓库内三个解重跑，
  数值与旧文件完全一致（`git diff` 为空，说明评测是确定性的）。
- **shared_dag 用例：不加**。实测该拓扑搬进 `sim.py` 后 alice_memo / baseline_naive / lazy_pick
  **全是 37 次查询、全 PASS**——模拟器的解在单次 `estimate` 内按 key 去重，测不出 Java 旧实现
  「逐槽重复展开」的病（harness 里是 68891→37）。加了只会给出与 Java 相反的信号，
  已把这条边界写进 `order-sim/README.md` 的「已知边界」。
- **C（版本号）**：`gradle.properties:6` 与 `mods.toml:7` 双写升到 `2.0.2`；根 `README.md`、`docs/README.md`、
  `docs/HANDOFF.md`、`docs/release/2.x.md` 同步。构建 `BUILD SUCCESSFUL in 9s`，
  `build/libs/ae2-addon-2.0.2.jar` 1,681,608 B，jar 内 `mods.toml version=2.0.2`。

## 3 算法小修（D）的收窄口径 —— 已定 D1，已落地

外部 AI 的解 `order-sim/solutions/lazy_pick.py` 实测 7/7、6056 次查询、冷启动合计 18.55ms
（参考解 `alice_memo` 71.83ms）；共享 DAG 压测 `0.27ms` vs `652~667ms`。
可以吸收的做法：**按 `recipe_generation` 记忆化 + 惰性求值 + 相邻根合并**。

三个候选口径：

- **D1（已选，已实现）**：只把记忆化/惰性求值搬进 `RequirementCalculator`，
  `cheapOrderAmount` 与所有对外行为**一律不动**。风险最低，纯性能。
- **D2**：D1 + 把 `AE2AddonConfig.java:133-136` 的 `cheapOrderAmount` 默认值调小
  （让更多订单走估算）。会改行为，容易引出下单卡顿投诉，不建议放在补丁版。
- **D3**：算法一行不动，`2.0.2` 只做 A/B/C/E。

落地与验收：`12d0a94 perf: 需求估算加配方代记忆化与共享子树复用`（估算核心抽成零 `appeng.*`
依赖的 `RequirementEstimator`，7 个调用点零改动）；审核记录 `D:\环境\_ae2-rewrite\d1-review.md`，
九条门槛八条 ✓、一条 △ 接受。对拍 `tools\estimate-harness\run.ps1` → **8/8 PASS**
（`shared_dag 68891→37`、`deep_chain 12001→6000`）。

## 4 提交顺序（一步一个可验证提交）

1. ✓ `chore: 清理 worktree 与旧备份目录`（A，纯环境，无代码，未产生提交——只动了工作区外的目录）
2. ✓ `77f4aa2 docs(order-sim): 分数线补外部解一行，记录共享 DAG 测不出来的边界`（B）
3. ✓ `12d0a94 perf: 需求估算加配方代记忆化与共享子树复用`（D1，**唯一动源码**，单独提交）
4. ✓ `3b4b866 chore(release): 版本 2.0.2`（C）
5. ☐ 推送（E，先问 user + 四项体检）

## 5 风险

- **D 项误改行为**：估算结果必须与 2.0.1 逐例对拍（拿 `order-sim` 的 `sim.py` 当回归夹具）；
  对不上就回滚，不带病发版。
- **删目录误删**：删除前先压缩留档，路径逐条 `Resolve-Path` 核过再删。
- **版本号双写回潮**（实测确有两处）：`gradle.properties:6 mod_version` 与
  `src/main/resources/META-INF/mods.toml:7 version` 都要手改，`build.gradle` 读 `project.version` 别动。
  构建后用 `build/libs/ae2-addon-<ver>.jar` 里的 `mods.toml` 反查一遍最稳。
- **攒推送**：现在本地领先 7 个提交，若再攒太多，推送前体检与冲突面都会变大。

## 6 相关文档

- `docs/1.20.1/roadmap-2.x.md` §0（版本号语义）、§4（算法）、§5（里程碑）
- `docs/1.20.1/phase-1-kickoff.md`（2.1.0 开工单，2.0.2 完成后接这单）
- `docs/HANDOFF.md` §5（四件未决事项）
