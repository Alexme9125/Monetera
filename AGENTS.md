# Agent 工作指引 — 经贸纪元 / Monetera (`mnera`)

> 本文件是参与 `Monetera` 开发与重构的所有 AI Agent 的权威工程约束。**一读即开工的分阶段施工计划见 [`REFACTOR-PLAN.md`](./REFACTOR-PLAN.md)**，遗留项审计明细见 [`REFACTOR-REPORT.md`](./REFACTOR-REPORT.md)。

## 1. 项目与生态定位

- **经贸纪元 / Monetera（`mnera`）** 是 **纪元（Era）科技模组生态** 的工业铸币、商业银行、商会账户、村落合作枢纽与动态宏观经济模组（采用通用货币 **Universal Currency / `UC`**）。
- **运行模式**：支持 **100% 独立游玩**，同时在检测到同生态模组（`mhera`、`ecera`、`trera`、`wikiera`）时通过隔离软桥接自动激活联动（全五端零 Mixin）。
- **严禁事项**：
  1. 严禁在新代码、配置键、数据包字段、翻译键或文档中引入旧代号 `TycoonCraft` / `tyc2`、`Industrial Credit` / `Ic`、`ic2`、`lc2`、`ecc2`。
  2. **当前阶段保留项**：游戏内现有**机器与道具显示名称**（及充电说明中引用的 `Machinera` 设备名如 `BatBox`、`MFE`、`MFSU`）**暂不修改**。

## 2. 纪元（Era）模组生态统一规范表

行文中禁止将 `mhera` / `trera` 全大写写作 `MHERA` / `TRERA`（中文写 `机电纪元` / `物流纪元`，英文写 `Machinera` / `Transitera`，指代 ID 时写 `` `mhera` `` / `` `trera` ``）：

| 正式中文名 | 正式英文名 | Mod ID | Maven Group / 目标 Java 根包名 | 主入口类 (`@Mod`) | 与本仓关系 |
|---|---|---|---|---|---|
| **机电纪元** | **Machinera** | `mhera` | `com.machinera.mhera` | `Machinera` | 可选软联动（编译期依赖置于 `.mhera-deps/`） |
| **环保纪元** | **Ecolera** | `ecera` | `com.ecolera.ecera` | `Ecolera` | 可选联动（通用标签 `#c:ingots/iridium` 等） |
| **物流纪元** | **Transitera** | `trera` | `com.transitera.trera` | `TransiteraMod` / `TransiteraForgeMod` | 可选软联动（港口/货运站扫描与区块加载升级） |
| **经贸纪元** | **Monetera** | `mnera` | `com.monetera.mnera`（待由 `com.tycooncraft.tyc2` 迁移） | `MoneteraMod` / `MoneteraForgeMod` | **本仓** |
| **计算纪元** | **Computera** | `cpera` | `com.computera.cpera` | `Computera` | 同生态计算与自动化模组 |
| **百科纪元** | **Wikiera** | `wikiera` | `com.wikiera` | `WikieraNeoForgeMod` / `WikieraForgeMod` | 自动加载 `assets/mnera/era_wiki/` |

## 3. 多平台架构与软联动隔离规范

- **五端统一构建工程结构**（Gradle `9.2.1` + ModDevGradle `2.0.148`，全五端零 Mixin）：
  - 根工程统一管理 `:common`（纯 Java 17 宏观经济与商品核心，严禁引入 Minecraft/加载器类）、`:test`（JUnit 5 单测）、`:forge:1.19.2`（`net.neoforged.moddev.legacyforge` / Forge `43.5.0` / Java 17）、`:forge:1.20.1`（`net.neoforged.moddev.legacyforge` / Forge `47.4.28` / Java 17）及 `:neoforge:1.21.1`（Java 21）、`:neoforge:26.1.2` / `:neoforge:26.2`（Java 25）。
  - Forge 共享代码置于 `src/forge/shared/`，公共元数据置于 `src/forge/metadata/`，`src/forge/1.19.2/` 与 `src/forge/1.20.1/` 仅保留极薄版本适配层（`ForgeCompat`、`ForgeUiCompat`、`ForgeCompatButton`、`ForgeContainerScreen`、Jade/JEI 插件），通过 `src/forge/platform.gradle` 消费 `.mhera-deps/` 下的 `mhera-forge-*-3.0.0.jar` 并由 `reobfJar` 输出 SRG 发行包。
- **软联动隔离铁律**：
  - 全五端零 Mixin；非 `compat/` 包下的任何生产类严禁引用 `com.machinera.mhera.*`（由 `src/qa/audit_jars.py` 字节码静态门禁强制检查），保持未安装 `mhera` 时 100% 独立启动与游玩。
  - `Transitera` 软桥接（`TreraSoftBridge`）仅通过加载器 `ModList.isLoaded("trera")` 与方块/物品注册 ID（`trera:smart_port`、`trera:cargo_station`、`trera:chunk_loading_upgrade`）交互，零 Java 类耦合。
- **资源生成与五端同步**：修改 `src/datagen/generate_resources.py` 后必须重新生成并校验 `zh_cn.json`、`en_us.json` 及数据包 JSON，保持 Forge 1.19.2 / 1.20.1 与 NeoForge 三端行为、命令（`/mnera`）与配置完全一致。

## 4. 常用构建与验证命令

```bash
# 纯 Java 门禁、单测与五端全量构建 + Forge 1.19.2 / 1.20.1 SRG 重混淆
./gradlew :checkCommonImports :test:test build :forge:1.19.2:reobfJar :forge:1.20.1:reobfJar

# 五端发行 JAR 静态与隔离性审计
python3 src/qa/audit_jars.py

# Forge 1.20.1 独立版与联动机电纪元实机服务端冒烟测试
python3 src/qa/smoke_forge_server.py --mc 1.20.1
python3 src/qa/smoke_forge_server.py --mc 1.20.1 --with-mhera
```
