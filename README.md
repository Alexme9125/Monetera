<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> 经贸纪元 (Monetera)</h1>

**简体中文** · [English](README.en.md)

![经贸纪元 (Monetera) 项目封面](assets/brand/cover.jpg)

> `main` 分支仅维护 4.x，3.9.9 保留在 `Legacy` 分支。升级旧存档前请先保留原档，仅在相同 Minecraft 与加载器版本的副本上迁移。机电纪元 4.0.0 首次打开 3.2.5 或 3.9.9 世界时会[自动备份并迁移](https://github.com/Alexme9125/Machinera/blob/v4.0.0/tools/migration/README.md)，4.x 世界无法降级。

经贸纪元（Monetera，Mod ID：`mnera`）是纪元（Era）科技模组生态的货币银行、村庄贸易与动态宏观经济模组。模组围绕通用货币（Universal Currency，`UC`）涵盖铸币与商业银行、村庄合作枢纽大宗订单，并包含宏观物价波动以及村庄产业雇佣与扩建，在纯原版环境中即可独立运行，无需任何前置模组。

同时安装 [机电纪元（`mhera`）](https://github.com/Alexme9125/Machinera) 或 [物流纪元（`trera`）](https://github.com/Alexme9125/Transitera) 时，软联动会自动启用：工业铸币机接入 FE 电网并兼容机电纪元机器升级，`1x` 硬币统一使用 `mhera:coin`，村庄贸易目录纳入工业材料与农林产物，合作枢纽也支持物流纪元的区块加载升级与自动船运、空运收发。

## 游戏画廊

点击图片可查看原图。[村庄建筑图鉴](docs/VILLAGE_ARCHITECTURE.md)收录了七种群系的 21 款小屋和自然村庄实景。通过[建造信标与土地勘察](docs/VILLAGE_FINANCE.md#土地勘察与建造信标)可以指定村庄扩建位置、划定禁建区并管理迁灯和整地权限。1 至 5 级的合作村庄还可以用[搬迁信标](docs/VILLAGE_FINANCE.md#村庄搬迁)清点村民与建筑，在新址重建。

<table>
  <tr>
    <td align="center">
      <a href="docs/gallery/01-machine-wall.png"><img src="docs/gallery/01-machine-wall.png" alt="设备墙" width="260"></a><br>
      设备墙
    </td>
    <td align="center">
      <a href="docs/gallery/zh-cn/01-gui-cooperation-hub.png"><img src="docs/gallery/zh-cn/01-gui-cooperation-hub.png" alt="村庄合作枢纽的订单页" width="260"></a><br>
      村庄合作枢纽的订单页
    </td>
    <td align="center">
      <a href="docs/gallery/zh-cn/02-gui-long-term.png"><img src="docs/gallery/zh-cn/02-gui-long-term.png" alt="商业通讯终端的长期选品页" width="260"></a><br>
      商业通讯终端的长期选品页
    </td>
    <td align="center">
      <a href="docs/gallery/zh-cn/03-gui-shopping-cart.png"><img src="docs/gallery/zh-cn/03-gui-shopping-cart.png" alt="村庄购物车与差额结算" width="260"></a><br>
      购物车与差额结算
    </td>
  </tr>
</table>

## 下载与安装

按当前 Minecraft 版本与加载器选择对应的 JAR 文件，放入游戏实例的 `mods/` 目录。多人联机需在客户端与专服同时安装。

### Legacy · 3.9.9 历史下载

下列发行说明、校验文件与安装包仅适用于 `Legacy`（3.x）分支，不可与 4.x 混用。

[v3.9.9 发行说明](https://github.com/Alexme9125/Monetera/releases/tag/v3.9.9) · [SHA-256 校验文件](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/SHA256SUMS.txt) · [设计规格文档](docs/DESIGN.md) · [村库收支与行情](docs/VILLAGE_FINANCE.md) · [附属扩展接入指南](docs/ADDON_INTEGRATION.md)

| Minecraft | 加载器 | Java | Legacy 3.9.9 |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-forge-1.19.2-3.9.9.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-forge-1.20.1-3.9.9.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-1.21.1-3.9.9.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-26.1.2-3.9.9.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-26.2-3.9.9.jar) |

### 4.x 可选联动

下列联动模组均为按需选装，未安装时自动跳过。

- 纪元生态联动：[机电纪元（`mhera` 4.x）](https://github.com/Alexme9125/Machinera)、[环保纪元（`ecera`）](https://github.com/Alexme9125/Ecolera)、[冒险纪元（`avera`）](https://github.com/Alexme9125/Advera)、[物流纪元（`trera`）](https://github.com/Alexme9125/Transitera)、[农厨纪元（`cvera`）](https://github.com/Alexme9125/Cultivera)、[百科纪元（`wikiera`）](https://github.com/Alexme9125/Wikiera)
- 季节与饮食联动：静谧四季（Serene Seasons）、节气（Ecliptic Seasons）、农夫乐事（Farmer's Delight）、森罗物语：厨房（Kaleidoscope Cookery）
- 界面与配方查询：JEI、EMI、Jade、WTHIT、The One Probe

## 核心内容

1. 潜行右击尚未签约的村长，领取银行提供的首批币坯。原始铸币机用熔炉燃料，工业铸币机用电。交回待验币箱可抵扣第一笔签约费，原木、铁锭和食物仍需备齐。签约后在枢纽申请常规或发展委托。九档旧币仍可在工业 ATM 机存取、兑换，个人和商会账户支持转账和查询流水。
2. 村庄合作枢纽与远程贸易：在拥有村庄钟且成年村民不少于两名的自然村庄与村长签约后，村庄钟将转化为村庄合作枢纽，统管长期合作选品与每周刷新的时令大宗订单。枢纽内置 `1,000` 格收发分区仓库，支持管道与货运站点自动化装卸和自动履约。枢纽和商业通讯终端都能查看行情，也能将买卖订单加入购物车，勾选后由银行结算差额，买入的货物送到发货区。
3. 宏观物价波动与季节市场：全服物价指数（`CPI`）按周结合货币存量与全服买卖差额动态浮动，合作枢纽与终端界面均可查看最近 48 期物价曲线。安装四季或农业饮食模组后，当季与反季作物的供货量及价格会随之变化，联动模组的农产、罐头、酒类与料理也会自动进入贸易池。
4. 村庄升级、产业雇佣与市政援建：合作村庄满足人口、累计交易额与村库余额条件后可由 `1` 级升至 `10` 级，逐步解锁高阶商品梯队。签约方可按游戏日班次雇佣村民从事矿业、农业、手工业或制造业，也可交付建材推进村庄自动扩建，或出资援建工坊、住宅、厂房与道路照明等市政设施。
5. 潜行右击合作枢纽，选择店铺蓝图、大小和建筑风格，按材料清单交料。完工后查看建筑清单，按坐标找到柜台，主手拿货潜行右击。电子店和工具铺承接常供与临时订单，餐厅和酒馆收现货。正式订单预留村款，跨周保留余单，送到商业配送中心的货物抵店后才付款。
6. 化工纪元提供手机、手提电脑、显卡和公共水电站。服务站紧邻枢纽可供电供水。酒馆按农厨纪元的瓶装酒品质收货，标准、佳品和典藏每瓶分别支付 12、20 和 32 UC。

详细的起步流程、村库核算公式与建筑规格见 [设计规格文档](docs/DESIGN.md) 与 [村库收支与行情](docs/VILLAGE_FINANCE.md)，也可在游戏内通过百科纪元（Wikiera）查阅。

## 指令与自定义扩展

服务器提供 `/mnera` 命令用于查看宏观行情与管理合作村庄（如 `status`、`cpi` 与 `season` 状态查询，`villages`、`goods inspect <ID>` 与 `goods audit` 诊断，以及限管理员使用的铸币、村庄扩建和重新加载配置等命令）。

整合包作者与附属开发者可通过外部配置、数据包或 Java 接口扩展贸易与金融机制。

1. 商品配置与离线编辑器：下载 [离线商品配置台](docs/goods-editor.html) 在浏览器中编辑并导出配置，或直接修改 `config/mnera/` 下的 `general.json`、`custom_goods.json`、`custom_tag_goods.json`、`custom_mint_recipes.json` 与 `custom_workplaces.json` 后执行 `/mnera reload`，详见 [商品接入指南](docs/GOODS_INTEGRATION.zh-CN.md)。
2. 数据包扩展：在 `data/<命名空间>/mnera/` 下放置 `goods`、`tag_goods`、`mint_recipes`、`seasons`、`levels` 或 `workplaces` JSON 文件，支持 `/reload` 重载与客户端目录同步。
3. Java SPI 与公开 API：通过 `ServiceLoader` 实现 `com.monetera.mnera.api.MoneteraExtensionProvider`，或调用 `MoneteraApi` / `MneraRegistryApi` 扩展货币汇率、账本事件、定价因子、终端服务模块与物流接口，详见 [附属扩展接入指南](docs/ADDON_INTEGRATION.md)。

## 从源码构建

仓库采用统一根工程（Gradle 9.2.1 + ModDevGradle 2.0.148）同时维护 Forge `1.19.2` / `1.20.1` 与 NeoForge `1.21.1` / `26.1.2` / `26.2` 五个平台。

### 环境与编译期依赖

| 工具 | 所需版本 | 用途 |
| --- | --- | --- |
| JDK 17 | OpenJDK 17 | 编译并重混淆 Forge 1.19.2 与 1.20.1 |
| JDK 21 | OpenJDK 21 | 编译纯 Java 公共层、运行单元测试与构建 NeoForge 1.21.1 |
| JDK 25 | OpenJDK 25 | 构建 NeoForge 26.1.2 与 26.2 |
| Python 3 | 3.10+ | 生成多版本资源与执行发行 JAR 静态审计 |

构建可选联动桥接代码前，请先构建机电纪元 4.2.0 并将下列五个 JAR 放入本仓 `.mhera-deps/` 目录（运行时机电纪元仍为可选依赖）。

```text
.mhera-deps/
├── mhera-forge-1.19.2-4.2.0.jar
├── mhera-forge-1.20.1-4.2.0.jar
├── mhera-neoforge-1.21.1-4.2.0.jar
├── mhera-neoforge-26.1.2-4.2.0.jar
└── mhera-neoforge-26.2-4.2.0.jar
```

### 构建与校验命令

在仓库根目录执行以下命令（Windows 请将 `./gradlew` 替换为 `gradlew.bat`），各端产物输出至 `src/<加载器>/<游戏版本>/build/libs/`。

```sh
# 校验公共层零平台依赖、运行单元测试并构建全部五端发行 JAR
./gradlew :checkCommonImports :test:test build :forge:1.19.2:reobfJar :forge:1.20.1:reobfJar

# 校验五端发行 JAR 资源完整性与可选依赖字节码隔离
python3 src/qa/audit_jars.py

# 可选：运行 Forge 1.20.1 独立版与机电纪元联动专服冒烟测试
python3 src/qa/smoke_forge_server.py --mc 1.20.1
python3 src/qa/smoke_forge_server.py --mc 1.20.1 --with-mhera
```

## 开源协议与声明

- 源代码采用 [LGPL-3.0-only](LICENSE) 许可（配套文本见 [COPYING](COPYING)）。
- 原创像素美术与界面图集采用 [CC BY-SA 4.0](LICENSE-ASSETS) 许可。
- 权利声明见 [NOTICE.md](NOTICE.md)。纪元生态各仓库分布在 `spectrum527`、`Alexme9125` 与 `MongolslingoNavy` 三个 GitHub 账号下，均由同一维护团队（Alex9125 / Era Ecosystem）开发维护。
