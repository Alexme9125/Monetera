<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> Monetera (经贸纪元)</h1>

[简体中文](README.md) · **English**

![Monetera (经贸纪元) project cover](assets/brand/cover.jpg)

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

[v3.1.0 Release Notes](https://github.com/Alexme9125/Monetera/releases/tag/v3.1.0) · [SHA-256 Checksums](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/SHA256SUMS.txt) · [Addon Integration Guide](docs/ADDON_INTEGRATION.md) · [Live Server & Client-Server Field Test Report](docs/FIELD_TEST_REPORT.md) · [Design Specification](docs/DESIGN.md)

| Minecraft | Loader | Java | Download |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-forge-1.19.2-3.1.0.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-forge-1.20.1-3.1.0.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-neoforge-1.21.1-3.1.0.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-neoforge-26.1.2-3.1.0.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.1.0/mnera-neoforge-26.2-3.1.0.jar) |

> **v3.1.0 Commercial Extensibility & Zero-Mixin Release**: Built around a five-layer commercial extensibility core (conserved ledger, dual-phase event bus, composable pricing pipeline & macro market events, declarative ATM/Terminal financial service panels, and open logistics/peripheral SPIs) with 100% zero-Mixin, zero-private-reflection integration against **Machinera (`mhera` v3.1.0+)**, native JEI / Jade / EMI / WTHIT / TOP & Wikiera SPI support, and full standalone playability.

Monetera detects optional companion mods at startup and ignores any you do not install.

- Era ecosystem companions: [Machinera (`mhera` v3.1.0+)](https://github.com/spectrum527/Machinera), [Ecolera (`ecera`)](https://github.com/Alexme9125/Ecolera), [Advera (`avera`)](https://github.com/spectrum527/Advera), [Transitera (`trera`)](https://github.com/spectrum527/Transitera), [Wikiera (`wikiera`)](https://github.com/spectrum527/Wikiera)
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

Next, craft a handheld Commerce Comm Terminal (`mnera:comm_terminal`, capacity `20,000 EU` or `80,000 FE`). Recharge it in the ATM's right-side charging slot. Because the ATM accepts EU, FE, and coal or redstone fuel as a fallback, standalone Vanilla players can always recharge their terminal. With Machinera installed, the terminal also charges inside BatBoxes, CESUs, MFEs, MFSUs, and charge pads.

### Negotiate with a village mayor

Visit any village that has a Bell (`minecraft:bell`) and at least `2` villagers within a `48`-block radius. The village automatically elects an adult villager who carries a golden `[Mayor]` tag. Villages with zero or one villager never elect a Mayor. If a Mayor dies and at least `2` villagers remain, the village elects a replacement.

Bring the default startup package: `100 UC` (cash or bank balance), `32` logs, `16` iron ingots, and `32` basic food items. Right-click the Mayor and sign the partnership:

1. The village Bell turns into a blast-proof Cooperation Hub (`mnera:cooperation_hub`, resistance `3,600,000`, protected against normal mining so explosions or misclicks cannot spill `1,000` slots onto the ground). Only the owner, a company admin, or an OP can pack up the Hub for relocation or end the partnership from its Settings tab.
2. Normal villagers in that village stop offering emerald trades, moving all village commerce to the Cooperation Hub.
3. The first Lv 1 buy and sell orders appear right away. If a raid wipes out every villager later, the partnership record stays safe and orders pause until at least `2` villagers return.

### Automate trade and run remote orders

Open the Cooperation Hub to browse village sell orders (goods you buy from the village) and buy orders (goods you deliver for payment). In person, you can settle orders with physical coins or your bank account.

The Hub's `1,000`-slot paginated warehouse (with search) is divided into two separate `500`-slot halves so pipes and logistics blocks never pull back what they just delivered:

- Inbound zone (slots `0` to `499`): external pipes, hoppers, Machinera Pulling Upgrades, and Transitera Smart Ports or Cargo Stations can insert here only. Delivered goods satisfy village buy orders and expansion material requests.
- Outbound zone (slots `500` to `999`): goods you buy from the village land here, and external pipes, hoppers, Machinera Ejector Upgrades, and Transitera stations can extract from here only.

Turn on Auto-Fulfill for any buy or expansion order and the Hub checks the Inbound zone every `40` ticks, consuming delivered items and paying your active bank account automatically.

To manage villages from anywhere, sneak and right-click a Hub with a charged Comm Terminal to bind it (up to `16` villages per terminal). Right-click the terminal in the air to switch villages, check stock counts, run bank-settled trades (`50 EU` per trade), toggle Auto-Fulfill, read the CPI chart, or trigger upgrades and expansions (`100 EU`). Remote banking and order timers run virtually even when the village chunk is unloaded. If you also want pipes or Transitera boats and drones to keep moving cargo while you are away, place `trera:chunk_loading_upgrade` in one of the Hub's two upgrade slots to keep a `3x3` chunk area loaded.

### Village levels, inflation, seasons, and expansion

Villages grow from Lv 1 to Lv 10 once they meet three targets in the Hub's Growth tab: population, cumulative trade volume, and village treasury balance (upgrading spends part of the village treasury). Low-level villages (Lv 1 to 3) mostly sell crops, wool, leather, and mob drops while buying coal, ores, and basic ingots. High-level villages (Lv 7 to 10) buy cooked meals and gourmet dishes while selling high-tier enchanted books and alloys, with Lv 10 unlocking Iridium Shards (or Ancient Debris when Machinera is absent). By default, offered goods stay below the player's or company's current industrial tier so villages do not skip your progression.

Prices move with a global Consumer Price Index (CPI) driven by total money supply `M` against rolling goods circulation `Q`, adjusted by each village's cash reserve, per-item supply and demand, season, and biome specialty (clamped between `0.25x` and `4.00x`). Heavy minting without trade pushes CPI up into inflation. Steady trading combined with village upgrade costs, expansion budgets, and daily municipal upkeep drains excess money and brings prices down. Both the Hub and the Comm Terminal display a `48`-point CPI line chart.

When Serene Seasons or Ecliptic Seasons is installed, farming villages sell in-season harvests at `0.75x` price and double volume. Once a crop goes out of season, especially in winter, villages stop selling it and post `1.45x` to `1.75x` buy orders instead, so you can stockpile harvests and sell them in the off-season. Farmer's Delight, Kaleidoscope Cookery, and Machinera crops and dishes join the catalog automatically when those mods are present.

Partnered villages also post periodic expansion material orders. Once supplied, the village builds outward `2` blocks every `3` ticks from the ground up using templates tailored to its biome (Plains, Desert, Savanna, Taiga, Snowy, Jungle, or Swamp — 7 biome palettes): roads and streetlights, crop farms, animal ranches, cottages, larger homes, multi-story townhouses, and open waterfront piers or helipad plazas sized for Transitera ports and drone stations. The builder checks live terrain and a player-placed block tracker so it never overwrites player builds, chests, machines, pipes, or existing village structures. Finished houses attract new villagers automatically. You can pause expansion or adjust the allowed radius (`10` to `72` blocks) anytime in the Hub settings.

#### Village Aid Construction and Low-Unemployment Bonus

As village population grows, you can fund dedicated profession workplaces from the Cooperation Hub (**Growth → Aid** sub-tab, cash or bank) or remotely through the Comm Terminal (bank + `100 EU`):

- **Professions and sizes**: Covers all 13 Vanilla villager professions plus automatically discovered modded villager professions and their POI workstations. Choose a **Small Workplace** (`7x6x7`, 1 workstation, Lv 1+) or a **Large Workshop** (`9x7x9`, 3 workstations, Lv 3+). Aid buildings place zero beds so they create jobs without inflating population.
- **Pricing, gathering, and priority building**: Quotes scale with live CPI and burn currency as an infrastructure money sink. After funding, villagers gather materials virtually in the background (works in unloaded chunks, unaffected by Pause Expansion, up to `2.0x` faster with more unemployed adults). Cancelling before block placement begins issues a full refund and restores global money supply `M`. Ready aid projects build ahead of queued regular expansion and automatically assign nearby unemployed adult villagers upon completion.
- **Low-unemployment bonus (`< 25%`)**: Keeping adult non-nitwit unemployment below `25%` (with the Mayor counted as employed) activates a smooth bonus scaling toward `0%`: `+25%` to `+50%` larger order quantities (`+10%` to `+20%` on rare enchanted books and endgame items), plus gentle trade weighting for active village professions, while preserving the full `7` in-game-day weekly refresh interval. Jade and The One Probe HUDs display unemployment, active bonus rates, and aid construction progress on both the Hub and Mayor.

## Commands and customization

Built-in commands (the last six require OP):

- `/mnera status`: show global CPI, money supply, active season, and nearest village info (including unemployment, bonus, and aid queue)
- `/mnera cpi`: show the current price index and inflation state
- `/mnera season`: show the detected season
- `/mnera reload`: reload external config files and data overrides
- `/mnera refresh`: force-refresh trade orders on the nearest partnered village
- `/mnera mint <amount>`: debug helper to adjust tracked money supply
- `/mnera expand [projectType]`: trigger an expansion project on the nearest partnered village
- `/mnera aid <profession> [small|large]`: immediately launch an aided workplace build on the nearest partnered village
- `/mnera bank balance` / `/mnera bank give <player> <amount>`: inspect or adjust a player's bank balance while keeping global money supply `M` conserved
- `/mnera villages`: list all partnered villages and their status
- `/mnera market events [list|trigger|dismiss]`: inspect, trigger, or dismiss macro market events
- `/mnera levelup`: test upgrading the nearest partnered village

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

Machinera is optional at runtime, but compiling the isolated soft-integration bridges requires the five Machinera `v3.1.0` JARs as `compileOnly` dependencies. Download them from the [Machinera (`mhera`) releases](https://github.com/spectrum527/Machinera/releases) and place them in `.mhera-deps/` at the repository root with these exact filenames:

```text
.mhera-deps/
├── mhera-forge-1.19.2-3.1.0.jar
├── mhera-forge-1.20.1-3.1.0.jar
├── mhera-neoforge-1.21.1-3.1.0.jar
├── mhera-neoforge-26.1.2-3.1.0.jar
└── mhera-neoforge-26.2-3.1.0.jar
```

### Build all five targets

Run this single command from the repository root (on Windows, replace `./gradlew` with `gradlew.bat`):

```sh
# Pure-Java import check, all JUnit 5 tests, and all 5 release JARs (including Forge 1.19.2 / 1.20.1 SRG reobfJar)
./gradlew :checkCommonImports :test:test :forge:1.19.2:build :forge:1.19.2:reobfJar :forge:1.20.1:build :forge:1.20.1:reobfJar :neoforge:1.21.1:jar :neoforge:26.1.2:jar :neoforge:26.2:jar
```

Built JARs appear at:

- Forge 1.19.2: `src/forge/1.19.2/build/libs/mnera-forge-1.19.2-3.1.0.jar`
- Forge 1.20.1: `src/forge/1.20.1/build/libs/mnera-forge-1.20.1-3.1.0.jar`
- NeoForge 1.21.1: `src/neoforge/1.21.1/build/libs/mnera-neoforge-1.21.1-3.1.0.jar`
- NeoForge 26.1.2: `src/neoforge/26.1.2/build/libs/mnera-neoforge-26.1.2-3.1.0.jar`
- NeoForge 26.2: `src/neoforge/26.2/build/libs/mnera-neoforge-26.2-3.1.0.jar`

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
