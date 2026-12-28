# 银行委托与商店联测

在经贸纪元根目录运行下列命令。测试使用独立的本地平坦世界，目录在相应端的 `build` 下。所有交货、计量和铸币都由服务端执行。模拟玩家会收到测试材料，测试不衡量从采矿到建厂需要的时间。

## 通用规则与发行包

```sh
./gradlew --offline --max-workers=2 :checkCommonImports :test:test build :forge:1.19.2:reobfJar :forge:1.20.1:reobfJar
python3 -B src/qa/audit_jars.py
```

`TradeDistrictTest` 覆盖编号补发、额度占用、订单预留、跨周补差、取消、解约和在途交付。还测试了五类建筑的两种规模与七种风格、道路的装载边界、供水供电计量和稳定供给奖励。

## NeoForge 专用服务器

请先准备相同 Minecraft 版本的机电纪元、化工纪元、农厨纪元和物流纪元发行包。脚本从同级仓库的 `src/neoforge/<MC>/build/libs` 复制文件，再加载经贸纪元本次构建的 JAR。机电纪元需包含当前农厨纪元使用的田间育种接口。可以通过 `--mhera`、`--chera` 和 `--cvera` 指定包路径。

```sh
./gradlew --offline --max-workers=2 -I src/qa/neoforge-init.gradle :neoforge:1.21.1:prepareClientServerPlay :neoforge:26.1.2:prepareClientServerPlay :neoforge:26.2:prepareClientServerPlay
python3 -B src/qa/run_commerce.py --mc 1.21.1
python3 -B src/qa/run_commerce.py --mc 26.1.2
python3 -B src/qa/run_commerce.py --mc 26.2
```

脚本打印 `qa-report-enhanced-commission.json` 的位置，服务器日志在测试运行目录的 `server.log`。服务端试验入口为 `src/qa/neoforge/shared/src/main/java/com/monetera/mnera/qa/CommerceTrial.java`。

1. 选出村长，用模拟玩家领取银行币坯。验证原始铸币机只压制有效币坯，交回币箱后可在没有现金的情况下签约。
2. 调整测试村等级，按菜单选择小型建筑，交付背包中的材料并加速执行原有施工逻辑。依次检查电子店、酒馆、餐厅、工具铺和配送中心。
3. 交付化工纪元手机，收购农厨纪元的三种品质酒，验证完好石镐可交货、损坏石镐被拒收。
4. 在枢纽签订稳定合同，在相邻公共水电站输入 FE 和水。拆除水电站后，仍在运行的枢纽应继续计量需求。
5. 登记专用收货桶。测试道路中断、可交货数量、到店付款与换桶失效。测试直接在收货桶放入货物，物流纪元货站到木桶的弹出动作未在此脚本内执行。

## Forge 开发专服

`--shops` 从同级仓库的 `src/forge/<MC>/build/devlibs` 复制四个联动模组的开发包，使用隔离构建目录启动 Forge 开发专服。经贸纪元的收货柜台由测试存档提供。覆盖银行委托处理和压制、商店菜单、手机和三档酒瓶、面包收购以及工具耐久检查。省略 `--shops` 可跑独立模式的商品、账本和存档检查。

```sh
python3 -B src/qa/run_goods_checks.py --mc 1.19.2 --shops
python3 -B src/qa/run_goods_checks.py --mc 1.20.1 --shops
python3 -B src/qa/run_goods_checks.py --mc 1.19.2
python3 -B src/qa/run_goods_checks.py --mc 1.20.1
```

通过后日志应含 `MNERA_COMMISSION_CHECKS_OK`，加装联动时还应含 `MNERA_STORE_CHECKS_OK`。Forge 本项使用开发环境。发行包另由构建与静态审计覆盖。以上命令均未启动图形客户端。
