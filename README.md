<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> 经贸纪元 (Monetera)</h1>

**简体中文** · [English](README.en.md)

![经贸纪元 (Monetera) 项目封面](assets/brand/cover.jpg)

经贸纪元（`mnera`）是一个面向 Minecraft 的商业经营与宏观经济模组。模组把金属铸币与银行、村庄大宗贸易、宏观物价波动以及村庄自动扩建串成一条完整的经营线，在纯原版环境中就能独立游玩，不需要任何前置模组。

如果存档里同时安装了 [机电纪元（`mhera`）](https://github.com/spectrum527/Machinera) 或 [物流纪元（`trera`）](https://github.com/spectrum527/Transitera)，联动功能会自动启用：工业铸币机接入 EU 电网并支持机电纪元升级，`1x` 货币自动统一为 `mhera:coin`，村庄贸易池加入合金、铱碎片和机电纪元农林特产，合作枢纽也兼容物流纪元的区块加载升级与自动货运。

## 游戏画廊

中文界面截图启用了 Modern UI；点击图片可查看原图。

<table>
  <tr>
    <td align="center">
      <a href="docs/gallery/01-machine-wall.png"><img src="docs/gallery/01-machine-wall.png" alt="设备墙" width="260"></a><br>
      设备墙
    </td>
    <td align="center">
      <a href="docs/gallery/zh-cn/01-gui-cooperation-hub.png"><img src="docs/gallery/zh-cn/01-gui-cooperation-hub.png" alt="村庄合作枢纽（Modern UI）" width="260"></a><br>
      村庄合作枢纽（Modern UI）
    </td>
  </tr>
</table>

## 下载与安装

按当前 Minecraft 版本和加载器挑好对应的 JAR 文件，放进游戏实例的 `mods/` 目录即可。多人联机需要客户端和服务端同时安装。

[v3.1.0 正式版发布说明](https://github.com/Alexme9125/Monetera/releases/tag/v3.1.0) · [SHA-256 校验文件](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/SHA256SUMS.txt) · [附属扩展接入指南](docs/ADDON_INTEGRATION.md) · [四端实机联测报告](docs/FIELD_TEST_REPORT.md) · [设计规格文档](docs/DESIGN.md)

| Minecraft | 加载器 | Java | 下载 |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-forge-1.19.2-3.1.0.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-forge-1.20.1-3.1.0.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-neoforge-1.21.1-3.1.0.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-neoforge-26.1.2-3.1.0.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-neoforge-26.2-3.1.0.jar) |

> **v3.1.0 商业可扩展架构与生态正式版**：五层零 Mixin 商业内核（守恒账本、双阶段事件总线、可组合定价管线与宏观事件、声明式 ATM/终端金融服务面板、开放物流与外设 SPI），以零 Mixin / 零私有反射方式软联动 **机电纪元（`mhera` v3.1.0+）**，保持 100% 独立运行并原生支持 JEI / Jade / EMI / WTHIT / TOP 与百科纪元 SPI。

所有联动模组都按需安装，未安装时自动跳过，不会影响启动。

- **纪元生态联动**：[机电纪元（`mhera` v3.1.0+）](https://github.com/spectrum527/Machinera)、[环保纪元（`ecera`）](https://github.com/Alexme9125/Ecolera)、[冒险纪元（`avera`）](https://github.com/spectrum527/Advera)、[物流纪元（`trera`）](https://github.com/spectrum527/Transitera)、[百科纪元（`wikiera`）](https://github.com/spectrum527/Wikiera)
- **季节与农业**：静谧四季（Serene Seasons）、节气（Ecliptic Seasons）、农夫乐事（Farmer's Delight）、森罗物语：厨房（Kaleidoscope Cookery）
- **界面与配方查询**：The One Probe、Jade、WTHIT、JEI、EMI

## 新手上手教程

### 铸造第一批启动资金

模组提供 `1x` 到 `1000x` 共 9 档面额（`1x / 5x / 10x / 20x / 50x / 100x / 200x / 500x / 1000x`）。起步阶段先用纯原版材料合一台 **原始铸币机（`mnera:primitive_mint_machine`）**，只需要铁锭、铜锭、石砖、活塞和熔炉，不涉及任何工业零件。

把煤炭、木炭或木板这类熔炉燃料放进下方燃料格，上方两格放进铜锭、铁锭、金锭或绿宝石，机器就会开始铸币。原始铸币机无需接电，但不支持升级槽，耗时是工业版的 `1.5` 倍，只能铸造 `1x` 到 `100x` 的纯原版货币。

有了电力基础设施后，可以把原始铸币机升级成 **工业铸币机（`mnera:mint_machine`）**，合成配方会按是否安装机电纪元自动切换。

- 存档装了机电纪元时，升级配方自动使用机电纪元零件（`mhera:machine`、`mhera:circuit`、`mhera:electric_motor` 和 `mhera:iron_plate`）。
- 存档没装机电纪元时，升级配方自动换成高阶原版材料，方便搭配其他 FE 科技模组。

工业铸币机完全靠电运行，不烧煤炭，支持 机电纪元 EU 电网（基础缓存 `16,000 EU`，LV `32 EU/t`）、通用 FE（`1 EU = 4 FE`），槽位 3 也能放机电纪元电池或 FE 电池放电。它以 `1.0` 倍速度铸造全部 `1x` 到 `1000x` 货币与各类模组金属（自动识别 `#c:ingots/*` 和 `#forge:ingots/*` 标签），右侧 4 个升级槽兼容机电纪元常用机器升级（超频、高压、储能以及弹出和抽入），槽位 4 还能顺带给通讯终端充电。

如果安装了机电纪元，`1x` 货币会自动统一输出为 `mhera:coin`，`mhera:coin` 与 `mnera:coin_1` 全服 1:1 互认。默认配置下，机电纪元金属成型机切割铁壳制币的旧配方会被关闭（可在 `config/mnera/general.json` 中改回），让所有新发货币都经过铸币机并计入宏观货币总量。

### 存钱、建商会与给终端充电

用铁锭、金锭、玻璃板、箱子和红石即可合成 **工业 ATM 机（`mnera:atm_machine`）**。打开界面可以把硬币逐堆或一键全存入银行账户，也可以按指定面额取款，或者输入任意金额让机器按最优面额自动找零，存取和换钞都没有手续费。

每位玩家默认拥有一个个人账户。多人联机想合资经营，可以在 ATM 里创建商会共享账户并生成邀请码，把邀请码发给队友就能共同存取，平时在界面里一键切换个人或商会结算。ATM 还支持向任意玩家或商会直接转账，并保留最近 `32` 条流水。

下一步合成手持 **商业通讯终端（`mnera:comm_terminal`）**，最大电量 `20,000 EU`（`80,000 FE`）。把它放进 ATM 右侧的充电格就能补电。ATM 的充电位同时兼容 机电纪元 EU、FE 和煤炭红石燃料兜底，纯原版玩家也能随时给终端充电。装了机电纪元后，终端还能直接放进各级储电箱（BatBox 到 MFSU）或充电座里充电。

### 找村长签约，建立合作枢纽

带着刚铸好的货币去任意自然村庄。只要村里有原版村庄钟（`minecraft:bell`），且半径 `48` 格内至少有 `2` 名村民，系统会自动选出一名成年村民，头顶挂上金色 `[村长]` 称号。村里只有 0 到 1 名村民时不会产生村长；村长意外阵亡，剩下村民足够 2 人就会立刻重选。

准备好默认签约物资（`100 UC` 现金或银行余额、`32` 个任意原木、`16` 个铁锭和 `32` 份基础食物），右键村长打开谈判界面并点下签约按钮即可完成合作。

1. 村庄中的钟变成 **村庄合作枢纽（`mnera:cooperation_hub`）**。枢纽爆炸抗性为 `3,600,000` 且无法普通挖掘，只有拥有者、商会管理员或 OP 能在设置页无损打包迁移或解除合作。
2. 村里普通村民不再打开原版绿宝石交易界面，全村改用通用货币在合作枢纽，只接受大宗订单。
3. 枢纽立即刷新第一批 1 级收购单和出售单。就算以后发生袭击导致村民全部阵亡，合作数据也不会丢失，订单会暂时冻结，补回至少 2 名村民后自动重选村长恢复运转。

### 做买卖、接管道与远程自动化

打开合作枢纽可以看到村庄发布的出售单（你花钱向村里进货）和收购单（你把货交给村里赚钱）。在枢纽前既可以用现金格交易，也能直接扣银行账户。

合作枢纽内置 `1,000` 格分页仓库（支持按名称搜索），刻意拆成两个互不串货的 `500` 格区域，接漏斗、管道或物流纪元站点时不会把刚送进去的货又吸走。

- **交付收货区（0–499 格）**：外部管道、漏斗、机电纪元抽入升级以及物流纪元智能港口和货运基站**只能输入**。村庄收购单和扩建建材都从这里交货。
- **采购发货区（500–999 格）**：从村庄买到的物资自动落进这里，外部管道、漏斗、机电纪元弹出升级和物流纪元站点**只能抽出**。

在任意收购单或扩建单上打开 **自动履约（Auto-Fulfill）**，枢纽每 `40 tick` 会自动检查交付收货区，货齐就扣货打款进你的银行账户。

拿充好电的 **商业通讯终端** 潜行右键合作枢纽，即可绑定这座村庄（单台终端最多绑定 `16` 座村庄）。以后在世界任何角落右键终端，都能切换村庄并查看仓库余量和物价走势；远程银行买卖每笔消耗 `50 EU`，发起村庄升级或扩建每次消耗 `100 EU`，也能顺手开关自动履约。远程结算和订单刷新都支持跨未加载区块虚拟运行；如果你希望管道、物流纪元运输船或无人机在你离开后继续装卸货，把 `trera:chunk_loading_upgrade` 插进枢纽的 2 个升级槽，就能维持周围 `3×3` 区块常驻加载。

### 村庄升级、物价波动、季节套利与扩建

#### 村庄等级（1–10 级）

在枢纽的升级页同时达到人口、累计交易额和村庄余额三项要求就能升级，升级会花掉一笔村庄资金。低等级村庄（1–3 级）主要卖农产品、纺织品、皮革和怪物掉落，收购煤炭、矿石与基础金属锭；高等级村庄（7–10 级）反过来收购熟食与精致菜肴，出售高级附魔书和合金，升到 10 级后还会放出铱碎片（未装机电纪元时为远古残骸等稀有物资）。村庄开放的商品梯队默认低于玩家或商会当前的工业等级，防止直接跳过核心科技阶段。

#### 通胀与通缩

全服物价随宏观 CPI 实时浮动，CPI 由全服货币总量 `M` 与近期商品流通量 `Q` 共同决定，再叠加村庄现金储备、单品供需、季节和群系折扣（最终倍率限定在 `0.25` 到 `4.00` 倍）。只顾着大量铸币却不交易会把 CPI 推高，引发通货膨胀；频繁贸易配合村庄升级费、扩建开支和每日市政维护回笼货币，则会把物价拉回通缩区间。枢纽与终端内嵌了 `48` 个采样点的 CPI 走势折线图，随时能看清行情。

#### 季节套利与农业联动

安装静谧四季或节气后，农业村庄在丰收季会以 `0.75` 倍低价和双倍数量大量出售当季作物；进入反季或冬季后，村里停售这些作物，转而挂出 `1.45` 到 `1.75` 倍的高价收购单，你可以趁丰收囤仓、冬季出货赚差价。安装农夫乐事、森罗物语：厨房或机电纪元后，对应农作物、树脂与料理会自动进入目录，未安装的模组自动忽略。

#### 村庄扩建与防误拆

合作村庄会定期发布建材收购单。交齐木材、石头、沙子等建材后，村庄按自身生物群系风格（平原、沙漠、热带草原、针叶林、雪原、丛林、沼泽共 7 套配色）以每 `3 tick` 放 `2` 格的速度自底向上施工，逐步修建路面与路灯、农田、养殖场、民居和多层小楼；水边或高阶村庄还会留出适配物流纪元港口和无人机基站的广场。施工会避开所有玩家放过的方块、任意方块实体（箱子、机器、管道和 机电纪元/物流纪元 设备）以及已有建筑和道路，新房完工后会自动吸引新村民入住。如果想暂时停工或限制范围，在枢纽设置里可以随时暂停扩建，也能把扩建半径调在 `10` 到 `72` 格之间。

#### 村庄援建与低失业率增益

人口增长后，如果村里出现大批无业成年村民，可以在合作枢纽的 **成长 → 援建** 子页签（支持现金或银行）或通过商业通讯终端远程出资（银行 + `100 EU`）为村庄援建职业工作场所。

- **职业与规格**：覆盖全部 13 种原版村民职业，并自动扫描已安装模组注册的村民职业与工作方块；可选 **小型工作屋**（`7×6×7`，1 工位，1 级解锁）或 **大型工坊**（`9×7×9`，3 工位，3 级解锁），所有援建建筑均不放床、不额外刷人口。
- **定价、筹料与优先施工**：报价按全服 CPI 实时浮动并作为基建货币回笼销毁；下单后村民在后台筹集建材（未加载区块也可推进，且不受「暂停扩建」影响，失业村民越多筹料越快，最高 `2.0` 倍）。进入施工前随时可以取消并全额退款；筹满后优先于常规扩建渐进施工，完工时自动引导附近无业村民就职。
- **低失业率增益（`< 25%`）**：村内成年非傻子村民（村长计为已就业）失业率低于 `25%` 时自动生效，随失业率趋近 `0%` 平滑提升：**单笔可交易货物总量 `+25% ~ +50%`**（附魔书和终局稀有品温和提升 `+10% ~ +20%`），同时在职职业会轻微提高对应品类的贸易权重（周刷新周期固定为完整 `7` 游戏日，不因失业率缩短）。安装 Jade 或 The One Probe 时，指向合作枢纽与村长即可实时查看失业率、就业增益与援建进度。

## 常用指令与自定义扩展

游戏内提供 9 条常用管理与查询指令，后六条需要 OP 权限。

- `/mnera status`：查看全局 CPI、货币总量、季节与最近村庄状态（含失业率、增益与援建队列）
- `/mnera cpi`：查看当前物价指数与通胀状态
- `/mnera season`：查看当前识别到的季节
- `/mnera reload`：重载外部配置文件与数据表
- `/mnera refresh`：强制刷新附近合作村庄本周期的贸易订单
- `/mnera mint <数量>`：调试注入或扣减货币统计
- `/mnera expand [项目类型]`：手动触发附近合作村庄扩建
- `/mnera aid <职业> [small|large]`：为附近合作村庄立即发起指定职业的工作场所援建
- `/mnera bank balance` / `/mnera bank give <玩家> <金额>`：查询或调整玩家银行余额（同步宏观货币总量 `M`）
- `/mnera villages`：列出世界内所有已签约合作村庄与状态
- `/mnera market events [list|trigger|dismiss]`：查看、触发或结束宏观市场事件
- `/mnera levelup`：手动测试附近合作村庄升级

整合包作者和模组开发者可以通过数据包、外部配置和五层零 Mixin 公共 Java SPI / API 扩展全部商业机制，详见 [附属扩展接入指南](docs/ADDON_INTEGRATION.md)。

1. **数据包 JSON（支持 `/reload` 热重载与客户端 S2C 同步）**：在 `data/<命名空间>/mnera/` 下放置 `goods/*.json`、`mint_recipes/*.json`、`seasons/*.json`、`levels/*.json` 或 `workplaces/*.json`，分别扩展贸易目录、铸币配方（支持多原料与 `#ingots/*` 标签）、作物季节、升级门槛与援建工作场所。
2. **外部配置文件夹（首次启动自动生成）**：编辑 `config/mnera/general.json`（开关机电纪元压币拦截、谈判门槛、CPI 护栏、刷新与扩建间隔、援建与低失业率参数及模组职业黑名单等），或直接修改 `custom_goods.json`、`custom_mint_recipes.json`、`custom_workplaces.json` 后执行 `/mnera reload`。
3. **五层公共 Java SPI / API**：通过 `ServiceLoader` 实现 `com.monetera.mnera.api.MoneteraExtensionProvider` 或调用 `MoneteraApi` / `MneraRegistryApi`，零 Mixin 接入法币与汇率、守恒账本与 `EconomyEventBus`、可插拔 `PricingPipeline` 与宏观事件、开放目录与商业合约、跨版本声明式 ATM/终端金融服务 `CommercialServiceModule`、物流提供器 `LogisticsProvider` 与外设接口 `CommercialPeripheralApi`。

## 从源码构建教程

本仓库在统一根工程（Gradle 9.2.1 + ModDevGradle 2.0.148）下同时维护 **Forge 1.19.2 / 1.20.1** 与 **NeoForge 1.21.1 / 26.1.2 / 26.2** 五个版本。按下面步骤就能在本地全部打出来。

### 准备编译环境

| 工具 | 所需版本 | 用途 |
| --- | --- | --- |
| JDK 17 | OpenJDK / Liberica 17 | 编译并重混淆 Forge 1.19.2 / Forge 1.20.1 |
| JDK 21 | OpenJDK 21 | 编译纯 Java 公共层、运行 JUnit 5 单测、构建 NeoForge 1.21.1 |
| JDK 25 | OpenJDK 25 | 构建 NeoForge 26.1.2 与 NeoForge 26.2 |
| Python 3 | 3.10+ | 生成多版本资源文件、运行静态打包审计（重绘纹理需额外安装 Pillow） |

### 放入编译期机电纪元参考 JAR

虽然游戏运行时完全不需要机电纪元，但编译可选联动桥接代码时需要机电纪元 v3.1.0 的五个 JAR 作为 `compileOnly` 参考。请从 [Machinera (`mhera`) 发布页](https://github.com/spectrum527/Machinera/releases) 下载对应版本的 5 个文件，放到仓库根目录的 `.mhera-deps/` 文件夹下并保持如下文件名。

```text
.mhera-deps/
├── mhera-forge-1.19.2-3.1.0.jar
├── mhera-forge-1.20.1-3.1.0.jar
├── mhera-neoforge-1.21.1-3.1.0.jar
├── mhera-neoforge-26.1.2-3.1.0.jar
└── mhera-neoforge-26.2-3.1.0.jar
```

### 一键编译全部五个版本

在仓库根目录执行下面命令（Windows 把 `./gradlew` 换成 `gradlew.bat`）：

```sh
# 校验纯 Java 公共核心、运行全部 JUnit 5 单元测试，并打包与重混淆全部 5 个发行 JAR
./gradlew :checkCommonImports :test:test :forge:1.19.2:build :forge:1.19.2:reobfJar :forge:1.20.1:build :forge:1.20.1:reobfJar :neoforge:1.21.1:jar :neoforge:26.1.2:jar :neoforge:26.2:jar
```

编译完成后，五个发行 JAR 分别落在各自模块的 `build/libs` 目录。

- Forge 1.19.2：`src/forge/1.19.2/build/libs/mnera-forge-1.19.2-3.1.0.jar`
- Forge 1.20.1：`src/forge/1.20.1/build/libs/mnera-forge-1.20.1-3.1.0.jar`
- NeoForge 1.21.1：`src/neoforge/1.21.1/build/libs/mnera-neoforge-1.21.1-3.1.0.jar`
- NeoForge 26.1.2：`src/neoforge/26.1.2/build/libs/mnera-neoforge-26.1.2-3.1.0.jar`
- NeoForge 26.2：`src/neoforge/26.2/build/libs/mnera-neoforge-26.2-3.1.0.jar`

### 运行打包审计与实机测试（开发者可选）

打包完成后可以跑一遍静态审计，确认五个 JAR 资源完整、没有调试文件泄漏，也没有对机电纪元的非隔离硬引用。

```sh
python3 src/qa/audit_jars.py
```

如需运行 Forge 1.20.1 / 1.19.2 实机服务端冒烟测试（纯独立版与联动机电纪元）或 NeoForge 实机 QA，可执行：

```sh
# Forge 1.20.1 独立版与联动机电纪元冒烟测试（将 1.20.1 换成 1.19.2 可测 1.19.2）
python3 src/qa/smoke_forge_server.py --mc 1.20.1
python3 src/qa/smoke_forge_server.py --mc 1.20.1 --with-mhera

# NeoForge（将 1.21.1 替换为 26.1.2 或 26.2 可测对应版本；增强测试需将物流纪元 JAR 放入 .mhera-deps/ 或指定 -PtreraJar=<路径>）
./gradlew --init-script src/qa/neoforge-init.gradle :neoforge:1.21.1:mneraQaAll
```

## 许可证

- 源代码采用 [LGPL-3.0-only](LICENSE)（配套文本见 [COPYING](COPYING)）开源许可证。
- 原创像素美术与 GUI 图集采用 [CC BY-SA 4.0](LICENSE-ASSETS) 许可证。
- 生态维护与权利声明见 [NOTICE.md](NOTICE.md)。纪元（Era）科技模组生态各仓库（分布于 `spectrum527`、`Alexme9125` 与 `MongolslingoNavy` GitHub 账号下）均由同一作者与维护团队（Alex9125 / Era Ecosystem）统一创作与维护。
