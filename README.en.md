<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> Monetera (经贸纪元)</h1>

[简体中文](README.md) · **English**

![Monetera (经贸纪元) project cover](assets/brand/cover.jpg)

> `main` tracks 4.x, and `Legacy` retains 3.9.9. Keep your original world and upgrade only a copy on the same Minecraft and loader versions. Machinera 4.0.0 [backs up and migrates the copy](https://github.com/Alexme9125/Machinera/blob/v4.0.0/tools/migration/README.md) on first opening a 3.2.5 or 3.9.9 save, and 4.x worlds cannot be downgraded.

Monetera (`mnera`) is the currency, banking, village trade, and dynamic macroeconomy mod of the Era tech mod ecosystem. Built around Universal Currency (`UC`), it connects coin minting, personal and company bank accounts, bulk village trade hubs, weekly price fluctuations, and village employment and construction. It runs standalone in vanilla Minecraft with no required dependencies.

When [Machinera (`mhera`)](https://github.com/Alexme9125/Machinera) or [Transitera (`trera`)](https://github.com/Alexme9125/Transitera) is also installed, soft integrations activate automatically: the Industrial Minting Machine connects to FE power grids and accepts Machinera upgrades, `1x` coins unify onto `mhera:coin`, industrial materials and modded crops join village trade catalogs, and Cooperation Hubs support Transitera chunk loading and automated boat or drone freight.

## Gallery

Click an image to view it at full size. The [village architecture gallery](docs/VILLAGE_ARCHITECTURE.md) shows all 21 cottage designs across seven biome styles, along with homes built in naturally generated villages. Use the [Relocation Beacon](docs/VILLAGE_FINANCE.md#村庄搬迁) to move a partnered village of level 1 to 5 and choose between the local biome and the original building style.

Use a Construction Beacon to survey a site, rotate the building and mark districts. Confirm reservations in **Growth / Land survey** on the Hub or the handheld terminal. Standing torches can move to nearby ground or return to Outbound storage. Clearing trees, extra grading and building on player-laid ground are opt-in.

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

## Download and install

Pick the JAR matching your Minecraft version and mod loader and place it in your instance's `mods/` folder. Multiplayer requires the mod on both the client and the dedicated server.

### Legacy · 3.9.9 archive

The release notes, checksums, and downloads below apply only to the `Legacy` (3.x) branch and cannot be mixed with 4.x builds.

[v3.9.9 release notes](https://github.com/Alexme9125/Monetera/releases/tag/v3.9.9) · [SHA-256 checksums](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/SHA256SUMS.txt) · [Design specification](docs/DESIGN.md) · [Village finance notes (Chinese)](docs/VILLAGE_FINANCE.md) · [Addon integration guide](docs/ADDON_INTEGRATION.md)

| Minecraft | Loader | Java | Legacy 3.9.9 |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-forge-1.19.2-3.9.9.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-forge-1.20.1-3.9.9.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-1.21.1-3.9.9.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-26.1.2-3.9.9.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/Alexme9125/Monetera/releases/download/v3.9.9/mnera-neoforge-26.2-3.9.9.jar) |

### Optional 4.x integrations

Monetera detects optional companion mods at startup and skips any that are not installed.

- Era ecosystem companions: [Machinera (`mhera` 4.x)](https://github.com/Alexme9125/Machinera), [Ecolera (`ecera`)](https://github.com/Alexme9125/Ecolera), [Advera (`avera`)](https://github.com/Alexme9125/Advera), [Transitera (`trera`)](https://github.com/Alexme9125/Transitera), [Cultivera (`cvera`)](https://github.com/Alexme9125/Cultivera), [Wikiera (`wikiera`)](https://github.com/Alexme9125/Wikiera)
- Seasons and farming: Serene Seasons, Ecliptic Seasons, Farmer's Delight, Kaleidoscope Cookery
- HUD and recipe viewers: JEI, EMI, Jade, WTHIT, The One Probe

## Core features

1. Sneak-use an unsigned mayor to collect a free bank blank. Press it in a furnace-fueled primitive mint or a powered industrial mint. Return the sealed case to cover your first partnership fee. You still need logs, iron and food. Request later jobs at the hub. All nine denominations remain valid at the Industrial ATM, which handles deposits, withdrawals, exchange, transfers and account history.
2. Village Cooperation Hubs and remote trade: Signing a partnership with an elected village Mayor converts the village Bell into a Cooperation Hub managing long-term contracts and weekly seasonal bulk orders. Its `1,000`-slot warehouse separates inbound deliveries from outbound purchases for pipe and freight automation, supports auto-fulfillment and binds to the handheld Commerce Comm Terminal for remote trading across dimensions or unloaded chunks. Both screens let you add purchases and sales to a cart. Once you confirm the selected items, the bank settles the difference and the Hub sends purchases to Outbound.
3. Macro price index and seasonal markets: The global Consumer Price Index (`CPI`) updates weekly from money supply and net player trade volume, plotted on a 48-period market chart in the Hub and terminal. Installing season or cooking mods adjusts crop supply and pricing by season and adds modded produce, canned goods, brewed drinks, and cooked meals to village catalogs.
4. Village levels, employment, and civic construction: Partnered villages advance from level `1` to `10` as population, trade volume, and treasury reserves grow, unlocking higher-tier goods. Partners can hire adult villagers for daily mining, farming, craft, or manufacturing shifts, supply materials for treasury-funded expansion, or commission aided housing, workshops, factories, roads, and street lighting.
5. Sneak-use a hub to pick a shop, size and style. Supply the listed materials and check the building list for counter coordinates. Sneak-use a completed counter with goods in your main hand. Electronics and tool shops place regular and special orders. Restaurants and taverns buy on the spot. Orders retain their reserves across weeks. Deliveries through a distribution center pay on arrival.
6. Chemiera supplies phones, laptops, graphics cards and a service station. Place the station beside the hub to supply power and water. Taverns pay 12, 20 and 32 UC for standard, premium and reserve bottles from Cultivera.

Progression rules, treasury formulas, and building specifications are documented in [docs/DESIGN.md](docs/DESIGN.md), [docs/VILLAGE_FINANCE.md](docs/VILLAGE_FINANCE.md), and the in-game Wikiera handbook.

## Commands and customization

Servers provide `/mnera` subcommands for market diagnostics and village administration (including `/mnera status`, `/mnera cpi`, `/mnera season`, `/mnera villages`, `/mnera goods inspect <id>`, `/mnera goods audit`, and operator commands for minting coins, expanding villages and reloading configuration).

Modpack authors and addon developers can extend trade catalogs and economic rules through external configuration, datapacks, or Java interfaces.

1. External configuration and offline editor: Use the browser-based [offline goods editor](docs/goods-editor.html) or edit `general.json`, `custom_goods.json`, `custom_tag_goods.json`, `custom_mint_recipes.json`, and `custom_workplaces.json` under `config/mnera/`, then run `/mnera reload`.
2. Datapack JSON: Add or override `goods`, `tag_goods`, `mint_recipes`, `seasons`, `levels`, and `workplaces` definitions under `data/<namespace>/mnera/` with `/reload` and client catalog sync support.
3. Java SPI and public API: Implement `com.monetera.mnera.api.MoneteraExtensionProvider` via `ServiceLoader` or call `MoneteraApi` / `MneraRegistryApi` to register currencies, ledger hooks, pricing factors, terminal service modules, and logistics providers; see [docs/ADDON_INTEGRATION.md](docs/ADDON_INTEGRATION.md).

## Build from source

This repository builds all five targets from a single Gradle 9.2.1 + ModDevGradle 2.0.148 root project covering Forge `1.19.2` / `1.20.1` and NeoForge `1.21.1` / `26.1.2` / `26.2`.

### Requirements and compile-only Machinera JARs

| Tool | Version | Purpose |
| --- | --- | --- |
| JDK 17 | OpenJDK 17 | Compile and reobfuscate Forge `1.19.2` and `1.20.1` |
| JDK 21 | OpenJDK 21 | Pure-Java common module, JUnit 5 tests, and NeoForge `1.21.1` |
| JDK 25 | OpenJDK 25 | NeoForge `26.1.2` and `26.2` |
| Python 3 | 3.10+ | Cross-version resource generation and release JAR audits |

Build Machinera 4.2.0 first and place the five JARs below in `.mhera-deps/` for optional bridge compilation (Machinera remains optional at runtime).

```text
.mhera-deps/
├── mhera-forge-1.19.2-4.2.0.jar
├── mhera-forge-1.20.1-4.2.0.jar
├── mhera-neoforge-1.21.1-4.2.0.jar
├── mhera-neoforge-26.1.2-4.2.0.jar
└── mhera-neoforge-26.2-4.2.0.jar
```

### Build and verification commands

Run these commands from the repository root (replace `./gradlew` with `gradlew.bat` on Windows). Built JARs are written to `src/<loader>/<mc_version>/build/libs/`.

```sh
# Check pure-Java imports, run unit tests, and build all five release JARs
./gradlew :checkCommonImports :test:test build :forge:1.19.2:reobfJar :forge:1.20.1:reobfJar

# Verify assets, conditional recipes, and optional-dependency bytecode isolation
python3 src/qa/audit_jars.py

# Optional: run Forge 1.20.1 dedicated-server smoke tests standalone and with Machinera
python3 src/qa/smoke_forge_server.py --mc 1.20.1
python3 src/qa/smoke_forge_server.py --mc 1.20.1 --with-mhera
```

## License and notice

- Source code is licensed under [LGPL-3.0-only](LICENSE) (companion text in [COPYING](COPYING)).
- Original pixel art textures and GUI atlases are licensed under [CC BY-SA 4.0](LICENSE-ASSETS).
- Attribution notices are listed in [NOTICE.md](NOTICE.md). All Era ecosystem repositories across the `spectrum527`, `Alexme9125`, and `MongolslingoNavy` GitHub accounts are developed and maintained by the same team (Alex9125 / Era Ecosystem).
