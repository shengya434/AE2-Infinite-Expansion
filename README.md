# AE2 Addon — Infinite Expansion · Minecraft 1.12.2

本分支是 **1.12.2（AE2-UEL）** 的移植线，与 `main`（Minecraft 1.20.1，当前 2.x）**代码不共享历史**，
两条线各自独立演进。1.20.1 侧为 `main`（2.x 主线）+ `1.20.1-1.x`（1.x 存档）两条分支；
本分支的移植规格（P1–P4）放在 `main` 的
[`docs/1.12.2/`](https://github.com/shengya434/AE2-Infinite-Expansion/tree/main/docs/1.12.2) 下。

1.12.2 侧目前包含：

- **万能无限存储元件**：无限制 / 自定义 / 全类型三种模式
- **六类存储通道**：物品、流体、气体、要素、魔力、能量（FE），同一元件按通道分别记账，面板可选「全部」或单一通道
- **阈值、白名单 / 黑名单、拒收规则**：按物品、矿物词典或 mod 批量增删，支持导入导出
- **世界存档持久化**：`CellWorldData` 保存通道与规则，重登/跨维度不丢
- **GUI 与网络**：模式选择界面、配置面板、JEI 幽灵槽，28 种 `Mode2ConfigPacket` 类型（0–27）
- **命令**：`/ae2addoncell`（`mode` / `wm` / `thr` / `wl` / `reject` / `rule` / `info` / `diag` / `cancel` 子命令）
- **中文拼音搜索**

## 环境

| 项 | 版本 |
|---|---|
| Minecraft | 1.12.2 |
| Forge | 14.23.5.2859 |
| AE2 | AE2-UEL 0.56.x（开发基线 0.56.7；0.56.8 的 fork 上也验证过兼容） |
| 前置 | **MixinBooter**（必需） |

## 构建

1. 按 [`libs/README.md`](libs/README.md) 把需要的依赖 jar 放进 `libs/`
   —— 本仓库**不转发**第三方模组的二进制（Mekanism / Thaumcraft / JEI / Botania 等版权归各自作者）
2. `gradlew.bat build`（Windows）或 `./gradlew build`
3. 产物：`build/libs/ae2-addon-1122-<版本>-1.12.2.jar`

## 许可

本项目以 **GNU LGPL-3.0** 发布，全文见 [`LICENSE`](LICENSE)。

> 说明：1.12.2 的 `mcmod.info` 规格里**没有** `license` 字段（`ModMetadata` 不含该字段），
> 所以许可只以本文件与 `LICENSE` 声明，不在 `mcmod.info` 里写无效键。

第三方依赖（Mekanism、Thaumcraft、JEI、Botania、Flux Networks、MixinBooter 等）的版权与许可归各自作者所有，
使用/分发它们请遵守各自的许可条款。
