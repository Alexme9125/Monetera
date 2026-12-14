<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> Monetera (经贸纪元)</h1>

[简体中文](README.md) · **English**

![Monetera (经贸纪元) project cover](assets/brand/cover.jpg)

> 3.9.9 is the final 3.x release of the Era mods. Future versions will overhaul the power system.

Monetera (`mnera`) is a Minecraft mod built around currency minting, personal and company banking, village trade hubs, dynamic macro prices, and automated village expansion. It runs standalone in plain Vanilla Minecraft with no required dependencies.

If you also install [Machinera (`mhera`)](https://github.com/spectrum527/Machinera) or [Transitera (`trera`)](https://github.com/spectrum527/Transitera), optional integration activates automatically: the Industrial Minting Machine connects directly to EU cables and accepts Machinera upgrades, `1x` coins unify onto `mhera:coin`, Machinera alloys, iridium shards, and crops enter village trade, and the Cooperation Hub supports Transitera chunk loading and automated cargo routes.

## Gallery

Click an image to view it at full size.

<table>
  <tr>
    <td align="center">
      <a href="docs/gallery/01-machine-wall.png"><img src="docs/gallery/01-machine-wall.png" alt="Machine wall" width="260"></a><br>
      Machine wall
    </td>
    <td align="center">
      <a href="docs/gallery/en/02-gui-industrial-mint.png"><img src="docs/gallery/en/02-gui-industrial-mint.png" alt="Industrial Minting Machine" width="260"></a><br>
      Industrial Minting Machine
    </td>
    <td align="center">
      <a href="docs/gallery/en/03-gui-cooperation-hub.png"><img src="docs/gallery/en/03-gui-cooperation-hub.png" alt="Village Cooperation Hub" width="260"></a><br>
      Village Cooperation Hub
    </td>
  </tr>
</table>

## Downloads and installation

Pick the JAR that matches your Minecraft version and mod loader, then drop it into your instance's `mods/` folder. Multiplayer requires the mod on both client and server.

[v3.9.9 Release Notes](https://github.com/Alexme9125/Monetera/releases/tag/v3.9.9) · [SHA-256 Checksums](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/SHA256SUMS.txt) · [Addon Integration Guide](docs/ADDON_INTEGRATION.md) · [Live Server & Client-Server Field Test Report](docs/FIELD_TEST_REPORT.md) · [Design Specification](docs/DESIGN.md)

| Minecraft | Loader | Java | Download |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-forge-1.19.2-3.9.9.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-forge-1.20.1-3.9.9.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-1.21.1-3.9.9.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-26.1.2-3.9.9.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-26.2-3.9.9.jar) |

> **v3.9.9 Commercial Extensibility & Zero-Mixin Release**: Built around a five-layer commercial extensibility core (conserved ledger, dual-phase event bus, composable pricing pipeline & macro market events, declarative ATM/Terminal financial service panels, and open logistics/peripheral SPIs) with 100% zero-Mixin, zero-private-reflection integration against **Machinera (`mhera` v3.9.9+)**, native JEI / Jade / EMI / WTHIT / TOP & Wikiera SPI support, and full standalone playability.

Monetera detects optional companion mods at startup and ignores any you do not install.

- Era ecosystem companions: [Machinera (`mhera` v3.9.9+)](https://github.com/spectrum527/Machinera), [Ecolera (`ecera`)](https://github.com/Alexme9125/Ecolera), [Advera (`avera`)](https://github.com/spectrum527/Advera), [Transitera (`trera`)](https://github.com/spectrum527/Transitera), [Cultivera (`cvera`)](https://github.com/spectrum527/Cultivera), [Wikiera (`wikiera`)](https://github.com/spectrum527/Wikiera)
- Seasons and farming: Serene Seasons, Ecliptic Seasons, Farmer's Delight, Kaleidoscope Cookery
- HUD and recipe viewers: The One Probe, Jade, WTHIT, JEI, EMI

## Gameplay tutorial

Follow these five stages in a new world to go from your first coins to an automated multi-village trade network.

### Mint your starting capital

The currency comes in nine denominations: `1x`, `5x`, `10x`, `20x`, `50x`, `100x`, `200x`, `500x`, and `1000x`. Start by crafting a Primitive Minting Machine (`mnera:primitive_mint_machine`) from plain Vanilla materials (iron ingots, a copper ingot, pistons, a furnace, and stone bricks), with no industrial parts required.

Place furnace fuel such as coal, charcoal, or planks in the bottom fuel slot and put copper, iron, gold, or emeralds in the top two input slots. The Primitive Minting Machine runs on fuel alone, takes no electricity or upgrades, works at `1.5x` the Industrial Minting Machine's base time, and mints Vanilla `1x` to `100x` coins only. If you put diamonds, netherite, or modded metals inside, the screen shows an amber warning telling you to upgrade.

Once you have power generation, upgrade the Primitive Minting Machine into an Industrial Minting Machine (`mnera:mint_machine`):

- With Machinera installed, the crafting recipe switches to Machinera parts (`mhera:machine`, `mhera:circuit`, `mhera:electric_motor`, and `mhera:iron_plate` around your Primitive Minting Machine).
- Without Machinera, the crafting recipe switches to iron blocks, redstone blocks, a diamond, gold ingots, and pistons around your Primitive Minting Machine, ready for FE tech mods.

The Industrial Minting Machine is strictly electric and does not burn coal. It accepts Machinera EU cables (`16,000 EU` base buffer, LV `32 EU/t`), standard Forge/NeoForge FE (`1 EU = 4 FE`), and rechargeable or single-use Machinera/FE batteries in Slot 3. It runs at full `1.0x` speed, mints every denomination from `1x` to `1000x` along with Machinera and tagged `#c:ingots/*` or `#forge:ingots/*` alloys, accepts four Machinera upgrades (Overclocker, Transformer, Energy Storage, Ejector, Pulling), and charges a Comm Terminal in Slot 4.

When Machinera is installed, both minting machines and the ATM output `mhera:coin` as the standard `1x` coin, while still accepting `mnera:coin_1` at 1:1. Machinera's Metal Former cutting recipe from iron casing to `mhera:coin` is disabled by default (configurable in `config/mnera/general.json`) so all newly minted money is counted in the world's money supply.

### Set up banking and a comm terminal

Craft an Industrial ATM (`mnera:atm_machine`) from iron ingots, glass panes, gold ingots, a chest, and redstone. Use it to deposit stacks or all coins from your inventory, withdraw specific denominations, or withdraw any custom amount with automatic change and zero fees.

Every player gets a personal bank account automatically. On multiplayer servers, you can also create a named company account, generate an invite code for teammates, switch your active settlement account between personal and company, send 1:1 transfers to players or companies, and inspect the last `32` transactions.

Next, craft a handheld Commerce Comm Terminal (`mnera:comm_terminal`, capacity `20,000 EU` or `80,000 FE`). Recharge it in the ATM's right-side charging slot. Because the ATM accepts EU, FE, and coal or redstone fuel as a fallback, standalone Vanilla players can always recharge their terminal. With Machinera installed, the terminal also charges inside storage units and charge pads of any tier.

### Negotiate with a village mayor

Visit any village that has a Bell (`minecraft:bell`) and at least `2` villagers within a `48`-block radius. The village automatically elects an adult villager who carries a golden `[Mayor]` tag. Villages with zero or one villager never elect a Mayor. If a Mayor dies and at least `2` villagers remain, the village elects a replacement.

Bring the default startup package: `100 UC` (cash or bank balance), `32` logs, `16` iron ingots, and `32` basic food items. Right-click the Mayor and sign the partnership:

1. The village Bell turns into a blast-proof Cooperation Hub (`mnera:cooperation_hub`, resistance `3,600,000`, protected against normal mining so explosions or misclicks cannot spill `1,000` slots onto the ground). Only the owner, a company admin, or an OP can pack up the Hub for relocation or end the partnership from its Settings tab.
2. Normal villagers in that village stop offering emerald trades, moving all village commerce to the Cooperation Hub.
3. The first Lv 1 buy and sell orders appear right away. If a raid wipes out every villager later, the partnership record stays safe and orders pause until at least `2` villagers return.

### Long-term and seasonal projects

Open Orders at a Cooperation Hub or on a Comm Terminal and choose **Pick**. Each village draws 10 permanent buying candidates and 10 selling candidates. Sign three per side for free. Levels 3, 5 and 7 each unlock one more slot per side, up to six. Upgrading keeps the week's progress. Moving the Hub or renewing a partnership keeps the shortlist and selections.

The signing player, company owner and server operators can choose goods. Company members can trade. To change a contract, choose **Replace**, select a new good on the same side and confirm the fee. By default, each replacement costs the partnership account 100 UC per village level at confirmation. Replacements start next week. An existing seasonal order for a newly signed good runs to the end of the week.

Every seven game days, contracts keep their goods and Auto-Fulfill settings and receive fresh quotes and quantities. Unused quantities expire. Seasonal offers reflect biome, season and industrial progress, growing from 2 buy and 3 sell orders to 9 buy and 10 sell orders. Each quote gets up to 10% additional variation and stays fixed for the week. Cross-village resale is allowed. Deliveries pause when a village runs out of funds and resume when it can pay. Villages reject damaged goods and worn reactor components.

### Automate trade and run remote orders

Open the Cooperation Hub to browse village sell orders (goods you buy from the village) and buy orders (goods you deliver for payment). In person, you can settle orders with physical coins or your bank account.

The Hub's `1,000`-slot paginated warehouse (with search) is divided into two separate `500`-slot halves so pipes and logistics blocks never pull back what they just delivered:

- Inbound zone (slots `0` to `499`): external pipes, hoppers, Machinera Pulling Upgrades, and Transitera Smart Ports or Cargo Stations can insert here only. Delivered goods satisfy village buy orders and expansion material requests.
- Outbound zone (slots `500` to `999`): goods you buy from the village land here, and external pipes, hoppers, Machinera Ejector Upgrades, and Transitera stations can extract from here only.

Turn on Auto-Fulfill for any buy or expansion order and the Hub checks the Inbound zone every `40` ticks, consuming delivered items and paying your active bank account automatically.

To manage villages from anywhere, sneak and right-click a Hub with a charged Comm Terminal to bind it (up to `16` villages per terminal). Right-click the terminal in the air to switch villages, check stock counts, run bank-settled trades (`50 EU` per trade), toggle Auto-Fulfill, read the CPI chart, or trigger upgrades and expansions (`100 EU`). Remote banking and order timers run virtually even when the village chunk is unloaded. If you also want pipes or Transitera boats and drones to keep moving cargo while you are away, place `trera:chunk_loading_upgrade` in one of the Hub's two upgrade slots to keep a `3x3` chunk area loaded.

### Village levels, inflation, seasons, and expansion

Villages grow from Lv 1 to Lv 10 once they meet three targets in the Hub's Growth tab: population, cumulative trade volume, and village treasury balance (upgrading spends part of the village treasury). Low-level villages (Lv 1 to 3) mostly sell crops, wool, leather, and mob drops while buying coal, ores, and basic ingots. High-level villages (Lv 7 to 10) buy cooked meals and gourmet dishes while selling high-tier enchanted books and alloys, with Lv 10 unlocking Iridium Shards (or Ancient Debris when Machinera is absent). By default, offered goods stay below the player's or company's current industrial tier so villages do not skip your progression.

The Consumer Price Index (CPI) updates weekly. Existing money can lift the long-term price level by at most 10%. The extra pressure from newly issued money halves every two weeks. Net player purchases push prices up and net deliveries push them down. The ordinary index stays between 0.50 and 2.00, moving at most 5% up or about 4.76% down per week. Explicit world events can temporarily extend that range to 0.25–4.00. Local cash reserves, supply, seasons and specialties still affect unit prices.

The Hub and Comm Terminal adapt to the available screen space. Hover over the 48-point market chart for earlier readings. The panel shows the latest weekly change, net issuance and player trade balance across all villages. A positive balance means players earned more from deliveries than they spent on purchases.

With Serene Seasons or Ecliptic Seasons, the harvest season multiplies the village sale price by `0.75` and the quantity by `1.5` before weekly limits. Out of season, villages stop selling the crop and can offer a premium to buy it. Farmer's Delight, Kaleidoscope Cookery and Machinera add their own goods when installed.

The current source adds 16 Cultivera products without requiring Farmer's Delight. Villages at levels 1–6 can sell corn and sorghum, while those at levels 7–10 can buy them. Flax Fiber can appear in long-term contracts. Levels 5–7 buy Standard Wheat Beer and levels 8–10 buy Premium Red Wine. Only the listed grade counts. The village keeps the packaging. You can check the source and limits with `/mnera goods inspect cvera:corn`.

#### Village revenue and employment

The village receives the 100 UC partnership payment. A one-time grant brings the initial treasury up to 500 UC. Sales and wages add funds. Purchases, upgrades and regular expansion draw from the treasury. Weekly resident tax shares the issuance cap with low-reserve stipends. A public fund purchases goods already acquired by the village. Seasonal purchases with a base price of 100 UC or more scale to recent income and excess reserves, with at least one item per order. See the [treasury calculations in Chinese](docs/VILLAGE_FINANCE.md).

The Mayor shows the village’s permanent specialty before signing. Each village starts with mining, farming or crafts. Level 7 unlocks switching between the original specialty and manufacturing. The signing player, company owner or an operator can adjust staffing in **Growth → Industry** at the Hub or on the terminal. Hiring starts disabled. Confirm the displayed daily cost to start.

- Each shift lasts one in-game day. Before work begins, the partnership bank account pays the village 5 UC per worker, or 10 UC for manufacturing. Only adult villagers other than nitwits and mayors can work. Residents within range of multiple hubs count toward the nearest one.
- Production needs no supplied materials. Output arrives gradually in outbound storage. More workers increase quantity and higher levels increase the chance of better goods. Manufacturing supplies empty fluid cells, cables and plates, with vanilla materials as a fallback.
- A new shift waits for enough money, workers and storage. Paid goods remain due even if storage fills or you stop hiring. Changes affect the next shift. Loading a village again never bills multiple missed days.
- Set a payroll reserve under **Growth → Industry**. The default is zero. All villages paid by the same bank account share the reserve. Renewals pause before a debit would breach it and resume once funded. The panel shows estimated daily payroll and remaining days.
- Hired output stacks by origin. Selling it to any village draws on the remaining wages paid for that product at its source. Only sales to players and confirmed aid receipts can fund additional profit. Tax, stipends and public purchases cannot.

Choose **Net** on the Hub or terminal to match one delivery from inbound storage against up to 16 purchases. Check the totals and confirm a single bank transfer for the difference. An even exchange needs no cash. A successful remote settlement costs 50 EU.

#### Expansion and civic works

Regular expansion requires building supplies, treasury funds and a safe site. Houses need solid foundations, a clear entrance and a walkable approach. Builders recheck placements and pause when obstructed. They resume once the site is safe. Protection includes newly tracked player blocks placed before village discovery. Unrecorded blocks in old saves can be indistinguishable from natural terrain.

Choose **Growth → Aid** to commission housing, workplaces, factories, offices and public works. A village can have three orders in total, including work awaiting a site or under construction. The Hub accepts cash or bank payments. Remote orders use the bank and 100 EU. Cancel before the first placement for a full refund. The first successful placement returns 30% of the actual payment, rounded down, to the treasury. The rest leaves circulation, with 20% of the original fee available to fund external purchases.

- Small workplaces provide one job and large workshops provide three. Civic projects do not count against profession limits.
- Townhouses and villas add 3 to 6 beds and welcome new residents up to the current population cap. Factories and office buildings provide 3 to 6 workstations. Each building uses local materials and colors.
- From level 2, commission black concrete resurfacing, stone brick shoulders or roadside lamps. Larger orders unlock at level 4. Desert paving requires a confirmed village street with natural support.
- Lamps target dim sites, repairs reconnect existing paths, leveling fills shallow enclosed pits and house extensions add a lit porch without removing the door or steps.
- Loaded villages check the site before payment. Materials can accumulate while unloaded. Orders with no safe site wait for another survey and can be cancelled.

- **Low-unemployment bonus (`< 25%`)**: Keeping adult non-nitwit unemployment below `25%` (with the Mayor counted as employed) activates a smooth bonus scaling toward `0%`: `+25%` to `+50%` larger order quantities (`+10%` to `+20%` on rare enchanted books and endgame items), plus gentle trade weighting for active village professions, while preserving the full `7` in-game-day weekly refresh interval. Jade and The One Probe HUDs display unemployment, active bonus rates, and aid construction progress on both the Hub and Mayor.

## Commands and customization

Server permissions apply to administration and catalog diagnostics.

- `/mnera status`: show global CPI, money supply, active season, and nearest village info (including unemployment, bonus, and aid queue)
- `/mnera cpi`: show the current price index and inflation state
- `/mnera season`: show the detected season
- `/mnera goods inspect <item, good, tag or rule ID>` shows sources, delivery options, progression gates and nearby village price estimates.
- `/mnera goods audit [page]` checks base prices, reverse trades, common metal conversions and order limits without changing prices.
- `/mnera reload` reloads external files. Use `/reload` for datapacks and item tags.
- `/mnera refresh`: force-refresh trade orders on the nearest partnered village
- `/mnera mint <amount>`: debug helper to adjust tracked money supply
- `/mnera expand [projectType]`: trigger an expansion project on the nearest partnered village
- `/mnera aid <profession> [small|large]`: immediately launch an aided workplace build on the nearest partnered village
- `/mnera bank balance` / `/mnera bank give <player> <amount>`: inspect or adjust a player's bank balance while keeping global money supply `M` conserved
- `/mnera villages`: list all partnered villages and their status
- `/mnera market events [list|trigger|dismiss]`: inspect, trigger, or dismiss macro market events
- `/mnera levelup`: test upgrading the nearest partnered village

### Adding trade goods

Download the [offline goods editor](docs/goods-editor.html) and open it in a browser. Import existing lists or start with `{"item":"minecraft:honeycomb","price":4,"direction":"buy"}` in the `goods` array of `config/mnera/custom_goods.json`. The direction is relative to the village. See the [integration guide](docs/ADDON_INTEGRATION.md) for batch rules and examples.

Village purchases accept mixed stacks from equivalent tags such as `#forge:ingots/tin` and `#c:ingots/tin` against one quota. Automatic detection requires an unambiguous material tag. Set `interchangeable` to `false` to require exact IDs. Place batch rules in `config/mnera/custom_tag_goods.json` or `data/<namespace>/mnera/tag_goods/*.json`.

Modpack authors and developers can extend every commercial layer through datapacks, external configs, and the five-layer zero-Mixin Java SPI/API — see [docs/ADDON_INTEGRATION.md](docs/ADDON_INTEGRATION.md).

1. Datapack JSON (supports `/reload` and S2C catalog sync): add or override `data/<namespace>/mnera/goods/*.json`, `mint_recipes/*.json` (supports multi-ingredient recipes and `#ingots/*` tags), `seasons/*.json`, `levels/*.json`, and `workplaces/*.json`.
2. External config folder (created on first launch): edit `config/mnera/general.json` (toggle Machinera Metal Former coin blocking, negotiation costs, CPI bounds, refresh/expansion timers, aid/unemployment tuning, and modded profession blacklist), or add entries to `custom_goods.json`, `custom_mint_recipes.json`, and `custom_workplaces.json` and run `/mnera reload`.
3. Five-Layer Java SPI / API: implement `com.monetera.mnera.api.MoneteraExtensionProvider` via `ServiceLoader` or call `MoneteraApi` / `MneraRegistryApi` to add legal tenders, exchange providers, conserved ledger flows & `EconomyEventBus` hooks, composable `PricingPipeline` factors & macro market events, open catalogs & contracts, cross-version declarative ATM/Terminal `CommercialServiceModule` apps, `LogisticsProvider` transports, and `CommercialPeripheralApi` bridges without Mixins.

## Building from source

This repository builds all five targets from one unified Gradle 9.2.1 + ModDevGradle 2.0.148 root project: Forge `1.19.2`, Forge `1.20.1`, and NeoForge `1.21.1`, `26.1.2`, and `26.2`.

### Prerequisites

| Tool | Version | Used for |
| --- | --- | --- |
| JDK 17 | OpenJDK / Liberica 17 | Forge `1.19.2` and Forge `1.20.1` build and reobfuscation |
| JDK 21 | OpenJDK 21 | Pure-Java common module, JUnit 5 tests, NeoForge `1.21.1` |
| JDK 25 | OpenJDK 25 | NeoForge `26.1.2` and NeoForge `26.2` |
| Python 3 | 3.10+ | Cross-version resource generation and JAR audit (install Pillow only if regenerating textures) |

### Place compile-only Machinera JARs in `.mhera-deps/`

Machinera is optional at runtime, but compiling the isolated soft-integration bridges requires the five Machinera `v3.9.9` JARs as `compileOnly` dependencies. Download them from the [Machinera (`mhera`) releases](https://github.com/spectrum527/Machinera/releases) and place them in `.mhera-deps/` at the repository root with these exact filenames:

```text
.mhera-deps/
├── mhera-forge-1.19.2-3.9.9.jar
├── mhera-forge-1.20.1-3.9.9.jar
├── mhera-neoforge-1.21.1-3.9.9.jar
├── mhera-neoforge-26.1.2-3.9.9.jar
└── mhera-neoforge-26.2-3.9.9.jar
```

### Build all five targets

Run this single command from the repository root (on Windows, replace `./gradlew` with `gradlew.bat`):

```sh
# Pure-Java import check, all JUnit 5 tests, and all 5 release JARs (including Forge 1.19.2 / 1.20.1 SRG reobfJar)
./gradlew :checkCommonImports :test:test :forge:1.19.2:build :forge:1.19.2:reobfJar :forge:1.20.1:build :forge:1.20.1:reobfJar :neoforge:1.21.1:jar :neoforge:26.1.2:jar :neoforge:26.2:jar
```

Built JARs appear at:

- Forge 1.19.2: `src/forge/1.19.2/build/libs/mnera-forge-1.19.2-3.9.9.jar`
- Forge 1.20.1: `src/forge/1.20.1/build/libs/mnera-forge-1.20.1-3.9.9.jar`
- NeoForge 1.21.1: `src/neoforge/1.21.1/build/libs/mnera-neoforge-1.21.1-3.9.9.jar`
- NeoForge 26.1.2: `src/neoforge/26.1.2/build/libs/mnera-neoforge-26.1.2-3.9.9.jar`
- NeoForge 26.2: `src/neoforge/26.2/build/libs/mnera-neoforge-26.2-3.9.9.jar`

### Run static audits and live QA (optional)

Verify assets, conditional recipes, and zero hard Machinera dependencies across all five built JARs:

```sh
python3 src/qa/audit_jars.py
```

To run Forge 1.20.1 / 1.19.2 live dedicated-server smoke tests (both standalone and with Machinera) or NeoForge live QA:

```sh
# Forge 1.20.1 standalone and Machinera integration smoke tests (swap 1.20.1 for 1.19.2 if needed)
python3 src/qa/smoke_forge_server.py --mc 1.20.1
python3 src/qa/smoke_forge_server.py --mc 1.20.1 --with-mhera

# NeoForge (swap 1.21.1 for 26.1.2 or 26.2; enhanced QA also needs matching Transitera JAR in .mhera-deps/ or -PtreraJar=...)
./gradlew --init-script src/qa/neoforge-init.gradle :neoforge:1.21.1:mneraQaAll
```

## License

- Source code is licensed under [LGPL-3.0-only](LICENSE) (see companion text in [COPYING](COPYING)).
- Original pixel art textures and GUI atlases are licensed under [CC BY-SA 4.0](LICENSE-ASSETS).
- See [NOTICE.md](NOTICE.md) for attribution details. All Era tech mod ecosystem repositories (hosted across `spectrum527`, `Alexme9125`, and `MongolslingoNavy` on GitHub) are authored and maintained by the same maintainer team (Alex9125 / Era Ecosystem).
