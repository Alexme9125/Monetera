# 经贸纪元商品接入指南

整合包作者可以用 [离线商品编辑器](goods-editor.html) 或直接编辑 JSON。附属模组可以把相同的 JSON 随数据包发布。需要注册自定义分类、工业阶段或定价因子时，参见 [英文扩展接口指南](ADDON_INTEGRATION.md)。

**交易方向从村庄看。** `buy` 表示村庄收购，玩家交货收款。`sell` 表示村庄出售，玩家付款取货。`both` 允许两种订单参与抽选。`price` 是每件商品的基价，单位为 UC，填写正整数。市场、当地供需、季节、报价浮动和价格保护都会影响最终报价。

## 先接入一件商品

在服务端的 `config/mnera/custom_goods.json` 中加入一笔蜜脾收购。单机请使用当前游戏实例的 `config` 目录。若已有文件，先备份，再把对象并入原有 `goods` 数组。

```json
{
  "replace": false,
  "goods": [
    {"item": "minecraft:honeycomb", "price": 4, "direction": "buy"}
  ]
}
```

执行 `/mnera reload`，再用 `/mnera goods inspect minecraft:honeycomb` 检查生效来源、收购方向和门槛。目录中可用的商品仍需经过村庄选品或时令抽选。当前订单是否出现，可以在下一个刷新周期核对。

## 普通商品和标签规则分开导出

| 用途 | 编辑器页签 | 外部配置文件 | 数据包中的文件 | 数组键 |
|---|---|---|---|---|
| 逐件定价，允许为一件商品指定代交标签 | 普通商品 | `config/mnera/custom_goods.json` | `data/<命名空间>/mnera/goods/*.json` | `goods` |
| 按物品标签批量生成条目 | 标签规则 | `config/mnera/custom_tag_goods.json` | `data/<命名空间>/mnera/tag_goods/*.json` | `rules` |
| 单独调整丰收季节 | 手写 JSON | 随数据包发布 | `data/<命名空间>/mnera/seasons/*.json` | `seasons` |

1. 将 [goods-editor.html](goods-editor.html) 保存到本机，用浏览器打开。普通商品与标签规则各有一张清单，分别导入旧文件或从表格粘贴。
2. 普通商品按“物品 ID、基价、方向、可选代交标签”排列。标签规则按“规则 ID、标签、基价、方向”排列。行内可用空格、逗号或制表符分隔。高级字段可在“编辑本条 JSON”中修改。
3. 查看“配置检查”和“导出预览”，在两个页签各点一次“下载文件”。检查下载文件名，避免浏览器加上 `(1)`。刷新或关闭页面前保存两个清单。
4. 每种定义选外部配置或数据包中的一个位置安装。发布数据包时，使用目标 Minecraft 版本适用的 `pack.mcmeta`。新的物品标签放在 Forge 1.19.2、1.20.1 的 `data/<命名空间>/tags/items/` 或 NeoForge 1.21.1、26.x 的 `data/<命名空间>/tags/item/` 下。

粘贴普通商品时可使用以下两行。文本行只供编辑器导入，游戏读取导出的 JSON。

```text
minecraft:honeycomb 4 buy
minecraft:raw_copper 3 buy #c:raw_materials/copper
```

切到“标签规则”后可粘贴一条木板收购规则。

```text
local:planks #minecraft:planks 1 buy
```

编辑器只检查本机当前清单，无法读取服务端注册表、物品标签、其他数据包或实际合成配方。以重载后的服务端查询为准。

## 可直接采用的模板

以下模板使用原版物品。价格与数量用于展示写法，发布前请结合整合包中的产量和加工成本调整。如果已经使用了最小示例，请用下面的蜜脾条目替换它，避免给同一种物品建两条收购记录。

### 普通商品

将以下内容保存到 `custom_goods.json`，或数据包的 `data/local/mnera/goods/trade.json`。

```json
{
  "replace": false,
  "goods": [
    {
      "id": "local:honeycomb",
      "item": "minecraft:honeycomb",
      "price": 4,
      "direction": "buy",
      "category": "AGRICULTURE",
      "longTerm": true,
      "weeklyLimit": 32
    },
    {
      "id": "local:beetroot_seeds",
      "item": "minecraft:beetroot_seeds",
      "price": 1,
      "direction": "sell",
      "category": "AGRICULTURE",
      "harvestSeasons": ["SPRING", "SUMMER"],
      "biomeAffinities": ["plains"],
      "minQty": 8,
      "maxQty": 24,
      "weeklyLimit": 64
    },
    {
      "id": "local:raw_copper",
      "item": "minecraft:raw_copper",
      "tag": "#c:raw_materials/copper",
      "price": 3,
      "direction": "buy",
      "category": "METAL",
      "minLevel": 4,
      "industrialTier": 1,
      "minQty": 4,
      "maxQty": 12,
      "weeklyLimit": 24
    },
    {
      "id": "local:ghast_tear",
      "item": "minecraft:ghast_tear",
      "price": 60,
      "direction": "buy",
      "category": "MONSTER_DROP",
      "minLevel": 6,
      "minQty": 1,
      "maxQty": 2,
      "weeklyLimit": 2,
      "interchangeable": false
    }
  ]
}
```

- **农业。** 蜜脾全年可进长期收购候选。甜菜种子设置了春夏丰收，并偏向平原。若要限定出售地，再开启 `biomeExclusive`。
- **工业。** 粗铜的门槛同时包含村庄等级和工业阶段。默认启用工业阶段限制时，还要看签约方的工业进度和村庄可开放的阶段。安装了其他铜矿模组后，检查其粗铜是否属于指定标签。
- **魔法与炼制材料。** 恶魂之泪只收指定物品，周限两件。改成附属模组材料时，将 `item` 换成实际注册 ID，按需填写 `requiredModId` 或 `requiredMilestoneId`。保留 `interchangeable` 为 `false` 可防止低价同标签物品代交。

### 标签规则

将以下内容另存到 `custom_tag_goods.json`，或数据包的 `data/local/mnera/tag_goods/wood.json`。

```json
{
  "replace": false,
  "rules": [
    {
      "id": "local:planks",
      "tag": "#minecraft:planks",
      "price": 1,
      "direction": "buy",
      "category": "FORESTRY",
      "weeklyLimit": 48,
      "interchangeable": true,
      "excludeItems": ["minecraft:crimson_planks", "minecraft:warped_planks"]
    }
  ]
}
```

这条规则会为已注册的木板生成独立商品定义。橡木木板对应的商品 ID 为 `local:planks/minecraft_oak_planks`。如果某笔收购展示橡木木板，允许代交的云杉木板也能计入这笔订单，二者共用订单剩余量。绯红木板和诡异木板被这条规则排除，不参与展开或代交。

## 如何选择物品和标签

### 只定一件商品的价格

- `item` 指定实际注册物品，`id` 标识商品定义。省略 `id` 时沿用物品 ID。调整内置条目时先查询原商品 ID，例如使用 `mnera:iron_ingot` 覆盖原条目。另起一个 ID 会新增条目。
- 普通商品可填 `tag` 指定代交范围。若主物品或其模组缺失，而且该标签尚有未覆盖的交易方向，目录可能采用标签内已注册的其他物品作为代表。要严格绑定原物品，可设 `interchangeable` 为 `false`。
- 省略 `tag` 时，允许互通且未指定附魔的普通商品会尝试从实际物品标签推断。仅当能识别出唯一细分材料标签时才自动采用，例如 `#c:ingots/tin`、`#c:plates/steel`、`#c:crops/tomato`。若有多个不同的候选标签，或只有 `#c:ingots`、工具、泛食品等大类，系统保留按原物品交货。
- 游戏接受 `#c:ingots/tin`、`#forge:ingots/tin` 和 `#ingots/tin` 等常用写法。已知的跨版本名称也会尝试互认，例如 `#forge:stone` 与 `#c:stones`。自定义命名空间的标签需要在相应环境中实际存在。

### 让一条规则覆盖多个物品

`tag_goods` 先按当前标签成员展开，再按每个成员的物品 ID 建立商品。建议明确填写稳定的规则 `id`。默认 `skipIfItemAlreadyInCatalog` 为 `true`，普通商品已覆盖的物品会跳过展开。多个批量规则遇到同一物品、同一组买卖方向时，只保留先展开的记录。

| 标签规则的 `tag` | 不指定 `interchangeable` 时的交付 |
|---|---|
| `#c:ingots/tin`、`#c:gems/ruby` 等可识别的细分材料 | 同标签可代交 |
| `#c:stones`、`#c:cobblestones`、`#c:foods/bread` 等已识别的通用组 | 同标签可代交 |
| `#minecraft:logs`、`#minecraft:planks`、`#minecraft:wool`、`#minecraft:coals`、`#minecraft:stone_crafting_materials`、`#minecraft:logs_that_burn` 以及 `#minecraft:*_logs` | 同标签可代交 |
| `#c:ingots`、`#c:gems`、其他未识别的通用大类和未列入互通范围的原版标签 | 按各自物品交货 |
| `#local:reagents` 等其他自定义命名空间 | 默认可代交，需核对每个成员的价值 |

`interchangeable` 为 `false` 时只认指定物品。设为 `true` 会明确开启标签互通，混合了高低价货物的标签应先拆分。`excludeItems` 也接受 `excludeItemIds` 和旧字段 `exclude`，任选一种。排除仅影响该规则。仅跳过某个物品的展开，仍可能允许它代交其他成员的订单。要禁止该物品代交，应将其明确列入排除项。

### 交付和旧订单

村庄收购按玩家实际交出的物品逐件扣减。用 3 个 A 模组锡锭和 5 个 B 模组锡锭交付同一笔允许互通的收购时，合计消耗 8 个实物并推进 8 件进度。村庄出售时，玩家拿到订单指定的物品。标签互通不提供兑换其他成员的功能。

旧订单会优先使用已保存的交付标签。没有标签的旧单会根据当前定义、对应批量规则或可识别的材料标签尝试补全。当前定义禁止互通、相关规则列出排除项等情况仍会限制代交。改动前先用旧单的商品 ID 检查覆盖来源和代表物品，保留存档备份。

## 数量、季节和长期合作

| 字段 | 配置建议 |
|---|---|
| `price`、`direction` | 明确写出两者。普通商品省略方向时默认村出，批量规则省略方向时默认村收。省略基价时两者都默认为 10 UC。 |
| `minQty`、`maxQty` | 时令订单的基础数量区间，默认 4 至 16。等级、就业、类别、季节和事件等因素还会调整数量。 |
| `weeklyLimit` | 数量修正后对单笔订单设上限，最小为 1，省略时不额外限量。每个村庄独立生成订单。 |
| `minLevel`、`maxLevel` | 默认 1 至 10。长期候选必须从 1 级开放。一般时令商品按等级区间筛选，部分基础品会在高等级候选不足时补位。 |
| `industrialTier` | 取 0 至 5。默认限制下，通常按村庄目标阶段和签约方已解锁阶段减一的较低值开放。签约方达到 5 阶且村庄达到 10 级时可开放 5 阶。 |
| `harvestSeasons` | 可用 `SPRING`、`SUMMER`、`AUTUMN`、`WINTER`。省略、空列表或四季齐全表示全年。 |
| `demandSeasons`、`demandBiomes` | 表示需求偏好。收购地用 `demandBiomes`，出售地用 `biomeAffinities`。启用 `biomeExclusive` 时请核对各交易方向的可用地区。 |
| `longTerm` | 默认为 `false`。设为 `true` 仅进入抽选。必须从 1 级、工业 0 阶可用，全年供应，无里程碑要求。长期订单不携带附魔条件。 |

启用季节联动和季节交易后，非丰收季通常暂停村庄出售该作物，并可能额外出现反季收购，即使普通交易方向只设了 `sell`。没有有效季节来源时，时令订单按全年环境生成。只要定义里仍配置 1 至 3 个丰收季，该商品就无法进入长期候选。普通商品也可在 `data/local/mnera/seasons/harvest.json` 单独设置丰收季。同一条目同时命中商品 ID 与物品 ID 时，商品 ID 的覆盖优先。

```json
{"seasons": {"local:beetroot_seeds": ["SPRING", "SUMMER"]}}
```

长期合作每村最多抽取 10 项收购和 10 项出售。相同物品、同标签或有共同可交付成员的项目会互相排除，整包替换时每个方向都要留足独立候选。初始每侧可签 3 项，村庄达到 3、5、7 级时每侧各多 1 项。已签项目占用的货物会从时令候选中排除。若签约时已有冲突订单，新项目可能到下周才开始。

长期数量按基价分档。1、2、3 至 4、5 至 8、9 UC 及以上分别以 64、32、16、12、8 件起算，叠加等级和就业修正，再由 `weeklyLimit` 截断。换约在下周生效，默认费用为每级 100 UC。刷新时优先保留仍符合条件的旧候选。修改商品 ID、交易方向、代表物品或移除规则可能导致旧候选失效，已有签约也可能随之丢失。重载后请同时检查当周旧单和下周新单。

## 覆盖与重载

普通商品与标签规则都支持单对象、对象数组及上面的带数组键格式。按内置定义、Java 接口注册、数据包、外部配置的顺序加载，后层同 ID 定义覆盖前层。覆盖一条商品时要写出希望保留的字段，省略的字段会采用默认值。

- 删除单项可用 `{"id":"local:honeycomb","disabled":true}`。`remove` 也可用于删除。普通商品与批量规则分别管理。
- `replace` 默认关闭。普通商品开启后会屏蔽此前可见的整份普通商品目录，包括内置条目。标签规则开启后重置当前来源层的规则。编辑器导入时的“替换此清单”只影响本地清单，与游戏加载时的 `replace` 分开。
- 旧配置中的 `itemId`、`basePrice`、`optionalTag`、`isBuyableByVillage`、`isSellableByVillage` 等长字段仍可用。短字段与长字段表达的价格或方向冲突时，该文件会报错。普通商品的 `whenModLoaded` 覆盖也应使用一致的价格字段。
- 修改 `config/mnera/` 下的外部配置后执行 `/mnera reload`。修改数据包、物品标签或季节覆盖后执行 `/reload`，让服务器重新读取这些文件。`/mnera reload` 会沿用上次加载的数据包内容。

## 查错与数值审计

商品诊断命令需要权限等级 2。可用物品 ID、商品 ID、标签或批量规则 ID 查询。没有可参考的村庄时，会按 1 级平原村庄给出示意报价。

```text
/mnera goods inspect minecraft:raw_copper
/mnera goods inspect local:raw_copper
/mnera goods inspect #minecraft:planks
/mnera goods inspect local:planks
/mnera goods audit
/mnera goods audit 2
```

`inspect` 显示来源及覆盖顺序、当前是否可用、各交易方向的参考价区间、选品门槛和同标签可交付范围。匹配商品较多时只展开前 4 项，每项最多展示 5 个其他成员。需要核对某条展开记录时，可以改用 `/mnera goods inspect local:planks/minecraft_oak_planks`。参考价会随市场变化，已生成订单以订单上的价格和剩余量为准。

`audit` 按当前可用商品检查配置，每页最多列出 6 条提示，页码从 1 开始。它列出涉及的条目和修改建议，不会自动改价、删货或更改已签项目。

| 诊断 | 触发条件及处理方法 |
|---|---|
| `disabled`、`level`、`biome`、`long_term` | 核对两侧都关闭、最低等级超过村庄上限、限定产区未填出售地，或长期候选不符合上述条件的条目。 |
| `weekly_limit`、`quantity` | 周限低于基础最小量，或受周限截断后的基础最大量、显式周限超过 32,000 件。后者按单区 500 格、每格 64 件估算。不可堆叠货物更早占满仓库。 |
| `order_value`、`overflow` | 基价乘以基础最大量和周限中的较小值超过 100,000 UC，或基础货值、按默认最高 4 倍报价估算的金额超出有符号 64 位整数范围。先核对单件价格与批量单位。 |
| `inverted`、`spread` | 同物或可交付成员中，村庄收购基价至少是出售基价的 1.5 倍，或高价至少为低价的 2 倍。请检查收购溢价、同物重复定价和标签边界。不同附魔规格分开比较。 |
| `compress_9`、`decompress_9` | 对铁、金、铜、锡、铅、钢等有限金属族，按 9 粒合 1 锭、9 锭合 1 块及反向拆解估算。按交易方向换算后，回售基价达到购入成本的 1.5 倍时提示。 |

这些阈值用于筛选。审计按组挑出有代表性的极端报价，不逐对列出全部组合。金属换算是启发式检查，不会读取整合包的实际配方。审核时还要核对加工损耗、充能和容器、附魔、季节和地区差异，以及两笔订单能否同时出现。需要精确交付时，可把高价值商品拆出并关闭互通。

### 常见问题

| 现象 | 优先检查 |
|---|---|
| 重载后还是旧价 | 确认改的是服务端文件，检查 `inspect` 的生效来源和日志中对应文件名。普通商品根键为 `goods`，标签规则为 `rules`。出现 `goods[1]` 等错误时从第 2 条开始排查该文件。 |
| 查询有商品，村里没有订单 | 核对等级、工业阶段、季节和产区，再查是否已被长期合同占用或与现有条目重合。等待周刷新后再判断。 |
| 两个模组的同名材料不能代交 | 核对实际物品标签、规则排除项、`interchangeable`、附魔及旧单标签。用同一订单分两次交付，确认收货仓实物数量和订单剩余量同步减少。 |
| 标签规则没有生成条目 | 核对注册成员、物品标签路径、`skipIfItemAlreadyInCatalog`、`excludeItems`，以及其他规则是否已展开同方向的相同成员。 |


## 附属模组的 Java 注册方式

如果要由附属模组提供默认商品，可通过 `MoneteraExtensionProvider` 注册。下例与上文的蜜脾和木板配置使用相同的 ID，服务器仍可通过数据包或外部配置覆盖这些默认值。把实现类的完整类名 `local.integration.LocalGoods` 写入 `src/main/resources/META-INF/services/com.monetera.mnera.api.MoneteraExtensionProvider`。

```java
package local.integration;

import com.monetera.mnera.api.MoneteraExtensionContext;
import com.monetera.mnera.api.MoneteraExtensionProvider;
import com.monetera.mnera.api.commerce.TagGoodsRule;
import com.monetera.mnera.core.GoodsCategory;
import com.monetera.mnera.core.TradeGood;
import java.util.List;

public final class LocalGoods implements MoneteraExtensionProvider {
    @Override
    public String extensionId() {
        return "local:trade";
    }

    @Override
    public void register(MoneteraExtensionContext ctx) {
        ctx.registerTradeGood(TradeGood.builder("local:honeycomb", "minecraft:honeycomb",
                        GoodsCategory.AGRICULTURE, 4)
                .buyable(true).sellable(false).longTerm(true).weeklyLimit(32).build());
        ctx.tagGoods().register(TagGoodsRule.builder("local:planks", "#minecraft:planks",
                        "mnera:forestry", 1)
                .buyable(true).sellable(false).weeklyLimit(48).interchangeable(true)
                .excludeItems(List.of("minecraft:crimson_planks", "minecraft:warped_planks"))
                .build());
    }
}
```

需要与服务器一致的审计结果时，使用当前目录的 `getAvailableGoods(itemExists, modLoaded, firstTagItem, tagMembers)` 取得已激活条目，再调用 `GoodsAudit.review(available, tagMembers, catalog)`。标签成员解析器接收不带 `#` 的具体标签 ID，例如 `c:ingots/tin`。传入对应的 `catalog` 后，审计才能识别各条规则的排除项。物品注册表与标签随重载更新，每次查询都应使用当时有效的数据。
