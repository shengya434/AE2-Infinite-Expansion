# libs/

可选联动的依赖 jar，**不入库**（体积大、且受各自许可证约束），需要时自行下载放这里。
缺任何一个都只是少一项联动功能，编译不会因此失败以外的路径——见下方说明。

| 文件 | 用在哪 | 缺失后果 |
|---|---|---|
| `Mekanism-1.20.1-10.4.16.80.jar` | 气体/化学品通道、气体样板喂出 | 编译时报找不到 Mekanism 类 |
| `Applied-Mekanistics-1.4.3.jar` | AE2 ↔ Mekanism 气体 key 桥接 | 同上 |
| `AppliedFlux-1.20-1.3.7-forge.jar` | 能量（FE）通道、接口感应卡 | 编译时报找不到 AppliedFlux 类 |
| `extendedae_plus-1.5.5.jar` | 频道卡无线连网、虚拟合成卡 | 编译时报找不到 ExtendedAE+ 类 |
| `ae2wtlib-15.3.3-forge.jar` | 千机·样板终端的无线形态 | 编译时报找不到 AE2WTLib 类 |

`build.gradle` 里这 5 个都是 `compileOnly`：只参与编译，不随 jar 发布、不进 jarJar。
运行时靠 `ModList` 探测，没装对应 mod 就整段跳过。

版本号必须和 `build.gradle` 的 `files("libs/...")` 里写的一致，否则会报找不到文件。
