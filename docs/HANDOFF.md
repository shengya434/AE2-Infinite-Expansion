# 交接：仓库整理收尾 → 阶段一模组制作

> 上一会话（2026-12-13）结束时写的开工包。下个会话先读这一页，再读
> `1.20.1/phase-1-kickoff.md`（阶段一开工单）。

---

## 1 一分钟读完

- 仓库 `D:\环境\ae2-addon`，分支 `main`，本地 `d7d291f`，远程 `873a5d9` →
  **本地领先 2 个提交（`b63045b`、`d7d291f`），一个都没推**。
- 本会话做完：版本线/tag 重整 + 历史话术清洗 + 文档结构 + 注释人称 + 2.x 规划 +
  材质规范 + 下单估算评测题。
- 下阶段：**阶段一 = 模块共存化 + 第一批建筑方块**（按 `roadmap-2.x.md` 的 `2.1.0`，
  边界待 user 确认，见开工单 §0）。
- 未决 4 件在 §5，开场先问。

## 2 仓库现状

| 项 | 值 |
|---|---|
| 远程 | `github.com:shengya434/AE2-Infinite-Expansion`（公开，SSH 走 `shengya434`） |
| 分支 | `main`（2.x 主线）、`1.20.1-1.x`（1.x 存档，255 提交）、`mc1.12.2`（独立 100 提交） |
| tag | `v1.1.0 1.2.0 v1.2.1 v1.2.2 v1.3.0 v1.3.1 v2.0.0 v2.0.1`（`v2.0.1` → `22dcb66`） |
| 版本号 | `gradle.properties:6 mod_version` 是主源；`src/main/resources/META-INF/mods.toml:7 version` 必须同步手改（`build.gradle` 用 `version = project.mod_version`）。当前 `2.0.2` |
| 构建 | `.\gradlew.bat build`（约 1~2 分钟）→ `build/libs/ae2-addon-2.0.2.jar` |
| 未跟踪 | `docs/1.20.1/order-sim/solutions/lazy_pick.py`（外部解，有意不入库，见 `order-sim/README.md` 的「外部解」行） |

历史已用 `git filter-repo` 重写并强推过（提交身份统一 `Tendo Alice <tendo-alice@ae2-addon.dev>`，
原始历史备份留在 `D:\环境\_ae2-rewrite\repo.git`）。**不要再对已推历史做二次重写**。

## 3 本会话产出（可直接点开）

| 文件 | 内容 |
|---|---|
| `docs/1.20.1/roadmap-2.x.md` | 2.x 规划 v2：版本号语义、GUI 重绘、主/次控制器、材质、算法、里程碑 |
| `docs/art-style.md` | 材质规范 v1：九档紫罗兰色板、面积配额、16×16 模板、旧→新色对照 |
| `docs/art-style-swatch.png` | 色板样张（`tools/gen_palette_swatch.py` 生成） |
| `docs/1.20.1/order-sim/` | 下单估算评测题：`problem.md`、`sim.py`、`solutions/`、`scoreboard.json` |
| `docs/1.20.1/mega-order-biginteger-plan.md` | 巨型订单 BigInteger 改造清单（仅清单，未动代码） |

## 4 环境坑（照做，别重新踩）

- **`read_image` 工具在本机坏了**：`sharp` 模块 `ERR_DLOPEN_FAILED`
  （`sharp-win32-x64-0.35.5.node`）。看图片/取色改用 Pillow（已装 12.3.0）。
- **PowerShell 控制台是 GBK**：跑 Python 一定
  `$env:PYTHONIOENCODING='utf-8'; python x.py 2>&1 | Out-File out.txt -Encoding utf8`，
  再用 read 工具看文件；直接看最后几行 `Get-Content -Encoding utf8`。
- **1.12.2 的 worktree**：`D:\环境\_ae2-rewrite\wt1122`（`git worktree`）。
  `libs/*.jar` 全部未跟踪（被 `.gitignore` 的 `*.jar` 挡住），编译前必须
  `Copy-Item D:\环境\ae2-addon-1.12.2\libs\*.jar D:\环境\_ae2-rewrite\wt1122\libs`，
  否则满屏「找不到符号 / mixinbooter 不存在」。1.12.2 用 ForgeGradle 3 + Gradle 4.9。
- **临时脚本目录** `D:\环境\_ae2-rewrite\`：`fuzz4.py`（v3 对拍）、`bench4.py`（冷启动 CPU）、
  `bench_diamond.py`（共享 DAG 压测）、`order-sim-prompt.md`（给外部 AI 的题面）。
  **不进仓库**。
- **记忆文件**：`D:\环境\memory\2026-12-13.md`（本会话全过程）。

## 5 未决事项（开场先问 user）

### 5.1 `lazy_pick.py` 是否入库
外部 AI 的解，实测 7/7、6056 次查询、冷启动合计 18.55ms（`alice_memo` 71.83ms）。
入库：
```
git add docs/1.20.1/order-sim/solutions/lazy_pick.py
```
入库同时应更新 `order-sim/README.md` 的分数线表（6056 查询 / 18.55ms 一行）。
**user 前两轮都把这个决定搁置了，别自己拍。**

### 5.2 是否给 `sim.py` 加共享 DAG 用例
现有 7 例全是链和简单树。我另做的压测（9 层 × 4 子 × 8 产出，每层节点被 3 个父节点共享）：
`alice_memo` 652~667ms（**超 8ms 单次预算 → FAIL**），`lazy_pick` 0.27ms。
加一个 `shared_dag` 用例能防住「只在链上快」的解，代价是参考解 `alice_memo` 会挂。

### 5.3 是否推送（本地领先 2 个提交）
按规矩：推送前先问 user，并过四项体检（敏感文件名 / 未跟踪文件 / >512KB 大文件 /
构建产物是否被跟踪）。本会话唯一未推内容就是文档与规划，无源码改动。

### 5.4 阶段一的边界
「阶段一」在代码里没定义。按 `roadmap-2.x.md` 有两个候选入口：
- `2.0.2`（纯补丁，无新方块）
- `2.1.0`（第一批建筑方块 + 模块共存化 MVP）
开工单按 `2.1.0` 写；若 user 要的是 `2.0.2`，直接把开工单 §1 的范围砍到「旧结构兼容 + 补丁」。

## 6 交给外部 AI 的材料（已给过）

- 题面可直接发：`D:\环境\_ae2-rewrite\order-sim-prompt.md`（自包含）；
  能连仓库就再给 `problem.md`、`sim.py`、`solutions/`。
- 运行：`python sim.py` / `python sim.py --case deep_chain --verbose` /
  `python sim.py --json scoreboard.json` / `--repeat 3`。
- 候选解契约：模块级 `estimate(ctx, root, amount, safe_limit, *, include_leaves=False)`
  + 可选 `reset()`；预算 8ms/单、40ms/例，超了算失败。
- 移植注意（已随解一起交代）：`truncated` 要有原因码；上限（8000/40000/2e6）必须配置化；
  `recipes`/`steps`/`nodes` 在同代内无界要加界；`pending` 以绝对数量为键会膨胀；
  相邻根优化只对「单出边、数量 1」的链生效。

## 7 下个会话第一步

1. 先答 §5 四问（尤其 5.3 推不推、5.4 阶段一边界）。
2. 再按 `1.20.1/phase-1-kickoff.md` §6 的顺序开工。
3. 动手前跑一遍 `.\gradlew.bat build` 确认基线可构建，并 `git status` 确认工作区只剩
   `lazy_pick.py` 未跟踪。
