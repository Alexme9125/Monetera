# Monetera (`mnera`) Addon & Datapack Integration Guide

## 4.x energy and freight

All energy fields use FE. Recompile against the 4.x API. `FreightQuote.estimatedEnergyFe()` and `ShipmentResult.estimatedEnergyFe()` report electrical demand. `freightCostUc` and `chargedFreightUc` remain UC. `FreightTariff.oneWayUc` rounds the FE cost of one actual trip divided by 800, with a 1 UC minimum. Two 12,000 FE legs quote 30 UC. Cargo volume affects whether a trip fits. The carrier rejects an overloaded request and does not invent a tracking number. A successful dispatch pays station energy or battery credits once. These API calls do not withdraw bank funds.

Mint recipe JSON uses `fe_cost` for a whole batch. A copper recipe with `fe_cost: 1200` and `durationTicks: 60` costs 20 FE/t. ATM fuel uses `ATM_AUXILIARY_FE`. Leave `PRIMITIVE_MINT_TICKS` in ticks. A terminal costs 80 FE to open, 200 FE per successful trade and 400 FE for an upgrade or expansion.

> **Target audience**: Modpack authors, datapack creators, and third-party Minecraft mod developers integrating with **Monetera (`mnera` 4.x)** across Forge 1.19.2 / 1.20.1 and NeoForge 1.21.1 / 26.1.2 / 26.2.

Monetera exposes five groups of extension points.

1. **Layer 1 — Currency Issuance & Legal Tender**: `LegalTenderRegistry`, `CurrencyExchangeRegistry`, `MintArbitrageRegistry`, `PrimitiveMintPolicyRegistry`.
2. **Layer 2 — Strong-Conservation Ledger & Event Bus**: `LedgerService` (atomic multi-leg zero-sum transfers, explicit issuance/sink flows), `AccountScopeRegistry`, `CompanyPermissionPolicy`, `EconomyEventBus`.
3. **Layer 3 — Composable Pricing & Macro Events**: `PricingPipeline` (`PriceFactor`), `MacroEventRegistry` (`MacroMarketEvent`).
4. **Layer 4 — Open Commerce & Village Progression**: `GoodsCategoryRegistry`, `TagGoodsRegistry`, `MilestoneRegistry`, `OrderExtensionRegistry`, `NegotiationRequirementRegistry`, `HubUpgradeRegistry`, `FuelRegistry`, `ProjectTypeRegistry`, `BiomeStyleRegistry`, `WorkplaceArchetypeRegistry`, extensible `VillageLevelTable`.
5. **Layer 5 — Declarative Commercial Services, Logistics & Peripherals**: `CommercialServiceModule` (mounted into ATM / Comm Terminal / Hub **Services** tab with zero client GUI code), `LogisticsProvider`, `CommercialPeripheralApi`, plus platform registries `MneraActionRegistry`, `MneraCommandRegistry`, and `MneraTelemetryProvider`.

All layered registries follow the deterministic four-tier precedence hierarchy:

```text
built-in  <  Java SPI / API  <  Datapack (data/<ns>/mnera/...)  <  External Config (config/mnera/custom_*.json)
```

Use `/reload` after editing datapacks and item tags. Use `/mnera reload` after editing external configuration files. The latter replays the datapack definitions already loaded on the server. Both preserve SPI/API registrations. See the [goods integration guide in Chinese](GOODS_INTEGRATION.zh-CN.md) for copyable templates and the [offline editor](goods-editor.html) for authoring JSON.

---

### Offline migration from Legacy 3.9.9

Keep the source world intact. Run the offline migration tool on a separate copy for the same Minecraft version and loader. Reject conflicting aliases and mixed old/new balances. Each entry below is converted once at four FE per old unit.

| Object | Forge source | NeoForge source | 4.x target |
| --- | --- | --- | --- |
| Industrial mint and ATM | `StoredEu` | `stored_eu` | `fe`, long |
| Remaining ATM fuel credit | `FuelRem` | `fuel_rem` | `fuel_remaining_fe`, int |
| Original ATM fuel credit | absent | `fuel_total` | `fuel_total_fe`, int on NeoForge |
| Commercial terminal | `mnera_energy_eu` and duplicate `energy_eu` | `energy_eu` in custom data | `mnera_fe` NBT on Forge or `mnera:fe` component on NeoForge, long |

Do not scale primitive fuel burn time, progress ticks, coin values, account balances, village funds, binding IDs or existing freight fees. Keep the terminal's other data in place.

## 1. Zero-Code Datapack Integration (`data/<namespace>/mnera/`)

Place JSON files under a mod or datapack namespace at `data/<your_ns>/mnera/<category>/*.json`. Each registry has its own fields. For goods and tag rules, use `"disabled": true` or `"remove": true` with the existing ID to remove an entry.

### 1.1 Supported Datapack Directories (14 Categories)

| Path | Registry | Notes |
|---|---|---|
| `data/<ns>/mnera/legal_tenders/*.json` | `LegalTenderRegistry` | Custom bearer notes, treasury bonds, foreign tender items |
| `data/<ns>/mnera/categories/*.json` | `GoodsCategoryRegistry` | Open namespaced trade categories (`yourmod:relics`, etc.) |
| `data/<ns>/mnera/precursors/*.json` | `MintArbitrageRegistry` | Metal precursor arbitrage mappings for CPI minting dampening |
| `data/<ns>/mnera/milestones/*.json` | `MilestoneRegistry` | Named progression gates (`mod_loaded`, `min_tier`, `min_village_level`) |
| `data/<ns>/mnera/market_events/*.json` | `MacroEventRegistry` | Triggerable macro shocks (category/item price & qty multipliers) |
| `data/<ns>/mnera/negotiation/*.json` | `NegotiationRequirementRegistry` | Village partnership signing requirements (currency, tag/item) |
| `data/<ns>/mnera/upgrades/*.json` | `HubUpgradeRegistry` | Machine & Hub upgrade item roles (`overclocker`, `chunk_loader`, etc.) |
| `data/<ns>/mnera/fuels/*.json` | `FuelRegistry` | Custom Primitive Minting Machine fuel burn ticks (item or tag) |
| `data/<ns>/mnera/tag_goods/*.json` | `TagGoodsRegistry` | Bulk tag-driven trade goods auto-expanded for installed mods |
| `data/<ns>/mnera/mint_recipes/*.json` | `MintRecipeRegistry` | 1..N-input minting recipes outputting built-in or custom legal tender |
| `data/<ns>/mnera/goods/*.json` | `GoodsCatalog` | Explicit village buy/sell trade goods (supports `requiredMilestoneId`) |
| `data/<ns>/mnera/seasons/*.json` | `GoodsCatalog` | Crop harvest season overlays |
| `data/<ns>/mnera/levels/*.json` or `levels.json` | `VillageLevelTable` | Partial per-level overrides or arbitrary max level (e.g. Lv 1–15) |
| `data/<ns>/mnera/workplaces/*.json` | `WorkplaceCatalog` | Aided villager workplace specs |

### 1.2 Example Datapack Templates

#### Custom Legal Tender (`data/myaddon/mnera/legal_tenders/gold_bond.json`)

```json
{
  "tenders": [
    {
      "tenderId": "myaddon:treasury_bond_5000",
      "itemId": "myaddon:treasury_bond",
      "faceValueUc": 5000,
      "dispensable": true,
      "depositable": true,
      "maxStackSize": 16
    }
  ]
}
```

Use `valueOf` to display face value and `depositValue` to check a stack for payment or deposit. A note marked `depositable: false` keeps its face value. The ATM resolves dispensable items and their stack limits before debiting an account. If no exact payout is possible, it leaves the account unchanged. Cash trades require exact change as well. The maximum ATM withdrawal is 4,096,000 UC. A physical payout may contain at most 4,096 stacks.

#### Individual goods and tag rules

This section describes the current source tree. Check that the server build exposes `/mnera goods` before relying on the new diagnostics.

[Download the offline editor](goods-editor.html) and open the file locally. Import or paste ordinary goods and tag rules separately. Download each tab before closing the page. The editor checks the current list offline. Use the server commands below to inspect installed mods, loaded tag members and effective prices.

| Editor tab | External file | Datapack directory | Array key |
|---|---|---|---|
| Ordinary goods | `config/mnera/custom_goods.json` | `data/<ns>/mnera/goods/` | `goods` |
| Tag rules | `config/mnera/custom_tag_goods.json` | `data/<ns>/mnera/tag_goods/` | `rules` |

Directions are relative to the village. With `buy`, the player delivers goods and gets paid. With `sell`, the village supplies the specified item. Use `both` to allow either direction. `price` is a positive whole number of UC per item. Ordinary goods default to `sell`, tag rules to `buy`. Keep `id` stable when updating existing entries. An ordinary good without an explicit ID uses its item ID.

```json
{
  "replace": false,
  "goods": [
    {"id":"local:honeycomb","item":"minecraft:honeycomb","price":4,"direction":"buy","longTerm":true,"weeklyLimit":32},
    {"id":"local:raw_copper","item":"minecraft:raw_copper","price":3,"direction":"buy","tag":"#c:raw_materials/copper","category":"METAL","minLevel":4,"industrialTier":1,"weeklyLimit":24},
    {"id":"local:ghast_tear","item":"minecraft:ghast_tear","price":60,"direction":"buy","category":"MONSTER_DROP","interchangeable":false,"minQty":1,"maxQty":2,"weeklyLimit":2}
  ]
}
```

Save the following tag rule in its own file.

```json
{
  "replace": false,
  "rules": [
    {"id":"local:planks","tag":"#minecraft:planks","price":1,"direction":"buy","category":"FORESTRY","excludeItems":["minecraft:crimson_planks","minecraft:warped_planks"],"weeklyLimit":48}
  ]
}
```

Ordinary goods accept an explicit delivery `tag`. If the primary item or provider mod is absent, another registered member may represent an uncovered trade direction. Without an explicit tag, an unenchanted item can acquire one unambiguous common material tag, such as `#c:ingots/tin`. Set `interchangeable` to `false` to require the exact item and suppress inference. A sale still supplies the item listed on the order.

Tag rules expand into item-specific entries. `local:planks/minecraft_oak_planks` is the generated ID for oak planks. By default, fine-grained material tags, selected common groups such as cobblestones and bread, selected vanilla tags such as logs, planks and wool, and tags in custom namespaces allow equivalent deliveries. Broad groups such as `#c:ingots` and `#c:gems` default to exact delivery. Check member values before enabling substitution. The [delivery tag rules](../src/common/src/main/java/com/monetera/mnera/core/DeliveryTags.java) list the recognized groups. Common `#forge:` and `#c:` aliases are expanded together.

Use `excludeItems`, `excludeItemIds` or the legacy `exclude` to prevent a member from expanding or being substituted under that rule. `skipIfItemAlreadyInCatalog` defaults to `true` and only controls expansion. A player may deliver compatible items from multiple mods against the same remaining quantity. Each delivered unit consumes one real item. Existing orders use their saved delivery tag when available. Orders missing a tag can recover it from the current definition, rule or an unambiguous material tag. Exact-only settings and rule exclusions still apply.

The long names `itemId`, `basePrice`, `isBuyableByVillage` and `isSellableByVillage` remain supported. Conflicting price or direction aliases invalidate the file. Leave `replace` off when adding goods. For ordinary goods it masks the previous catalog, including built-ins. For tag rules it resets the current source layer. Keep a backup before changing existing IDs or eligibility. Review outstanding orders and the next weekly renewal, as removed candidates may lose signed selections.

#### Server diagnostics

Both commands require permission level 2. The inspector expands up to four matching entries at once. Use the generated entry ID to narrow a broad query. The audit shows up to six findings per page.

```text
/mnera goods inspect minecraft:raw_copper
/mnera goods inspect local:raw_copper
/mnera goods inspect #minecraft:planks
/mnera goods inspect local:planks
/mnera goods audit
/mnera goods audit 2
```

`inspect` accepts an item ID, good ID, tag or rule ID. It reports the source chain, availability, village buy and sell reference prices, gates and equivalent deliveries. With no village context, estimates use a level 1 plains village. Orders already generated keep their own quotes.

`audit [page]` reviews available goods and suggests edits. It reports disabled directions, unreachable gates, invalid long-term settings, a weekly cap below the base minimum, excessive quantities and integer overflow. The quantity threshold is 32,000 units, assuming 500 slots of 64. Base batch values above 100,000 UC also warrant review. A village bid at least 1.5 times the sale price or a twofold price gap between equivalent entries can trigger a warning. The audit groups repeated tags, honors rule exclusions and compares representative extremes. It checks selected metals for nine-to-one nugget, ingot and block conversions in both directions. These are heuristic warnings. Verify the pack's actual recipes, seasonal premiums and progression before changing prices.

For Java integrations, use `ctx.registerTradeGood(...)` for a single good and `ctx.tagGoods().register(...)` for a batch rule. To include rule exclusions in a local audit, pass the active catalog to `GoodsAudit.review(available, tagMembers, catalog)`. Resolve the available goods and tag members again after each reload.

#### Village contracts and weekly limits

Set `harvestSeasons` to one to three seasons to designate a seasonal crop. With an active calendar and seasonal trade enabled, a village can stop selling that crop out of season and may buy it even when its ordinary direction is `sell`. A missing calendar leaves season-specific demand inactive. A restricted harvest list still disqualifies the entry from long-term selection. Define harvest overlays for ordinary goods in `data/<ns>/mnera/seasons/*.json`.

Set `longTerm` to true on year-round staples available from level 1 at industrial tier 0 without a milestone. Each village draws up to ten distinct candidates per side. Supply at least ten compatible items per direction when replacing the whole catalog. Overlapping delivery groups compete for the same shortlist. Signed goods are excluded from seasonal selection. Each side starts with three slots and gains one at levels 3, 5 and 7. Contract batches use a base-price scale and then apply level and employment modifiers. An existing contract can outlive its seasonal level range. Avoid enchanted variants because contract orders omit enchantment specifications.

`weeklyLimit` caps each generated order after quantity modifiers and works on both goods and tag rules. The minimum is one. Omit it for uncapped demand. `whenModLoaded` maps optional mod IDs to field overrides applied when the server loads the catalog. For example, `"whenModLoaded": {"avera": {"basePrice": 12}}` changes the price only when Advera is present.

In `config/mnera/general.json`, `contractChangeCostUc` sets the fee per village level, defaulting to 100 UC. The server multiplies this value by the current village level for each replacement and rejects an outdated quote before charging the partnership account. The default `orderPriceVariation` is 0.10. The variation is applied once before clamping and mint floors. Use zero for deterministic quotes.

#### Open Category + Tag-Driven Goods (`data/myaddon/mnera/categories/arcane.json` & `tag_goods/gems.json`)

```json
{
  "categories": [
    {
      "id": "myaddon:arcane_reagents",
      "displayNameKey": "category.myaddon.arcane_reagents",
      "rare": true,
      "accessibleStaple": false,
      "defaultQuantityScale": 0.75,
      "highLevelWeight": 2.0,
      "legacyCategory": "RARE_ALLOY"
    }
  ]
}
```

```json
{
  "rules": [
    {
      "id": "myaddon:modded_gems",
      "tagSpec": "#c:gems",
      "interchangeable": false,
      "category": "myaddon:arcane_reagents",
      "basePrice": 120,
      "minLevel": 5,
      "maxLevel": 10,
      "isSellableByVillage": false,
      "isBuyableByVillage": true,
      "baseMinQty": 2,
      "baseMaxQty": 6,
      "excludeItemIds": ["minecraft:emerald", "minecraft:diamond"]
    }
  ]
}
```

#### Partial Village Level Override (`data/myaddon/mnera/levels.json`)

You no longer need to supply all 10 levels—partial patches merge cleanly onto the active table, and extra levels (`11`, `12`, ...) extend the maximum village level automatically:

```json
{
  "levels": [
    {
      "level": 5,
      "upgradeCostSink": 900,
      "sellOrderCount": 7
    },
    {
      "level": 11,
      "minPopulation": 42,
      "minTradeVolume": 450000,
      "minVillageBalance": 90000,
      "upgradeCostSink": 50000,
      "sellOrderCount": 11,
      "buyOrderCount": 10,
      "qtyScale": 9.5,
      "maxPopulationCap": 48,
      "expansionRadiusMax": 80
    }
  ]
}
```

#### Macro Market Event (`data/myaddon/mnera/market_events/harvest_boom.json`)

```json
{
  "events": [
    {
      "eventId": "myaddon:harvest_boom",
      "titleKey": "event.myaddon.harvest_boom",
      "scopeType": "CATEGORY",
      "scopeTargets": ["mnera:agriculture", "mnera:food_basic"],
      "priceMultiplier": 0.75,
      "quantityMultiplier": 1.5,
      "durationTicks": 72000
    }
  ]
}
```

Only a global event can move the whole price index. For example, `{"eventId":"myaddon:shortage","scopeType":"GLOBAL","cpiMultiplier":1.5,"durationTicks":72000}` temporarily raises the ordinary CPI by 50% within the event limits of 0.25–4.00. The weekly model keeps running underneath. On expiry the effect disappears. Scoped events ignore `cpiMultiplier`. Use `priceMultiplier` for individual quotes. Setting both on a global event applies both effects.

Register shared templates through `MoneteraApi.macroEvents()`. Trigger, dismiss and inspect running events through the current world's `savedData.economy().macroEventRegistry()`. Each world restores its own events on load.

Trigger or dismiss at runtime via `/mnera market events trigger myaddon:harvest_boom` or `/mnera market events dismiss myaddon:harvest_boom`.

### 1.3 Built-in Tags for Cross-Mod Interop

- **Cooperation Hub Chunk-Loader Upgrades**: add your item to `#mnera:hub_chunk_loader_upgrades` (`data/mnera/tags/item/hub_chunk_loader_upgrades.json` on NeoForge 1.21+, `data/mnera/tags/items/hub_chunk_loader_upgrades.json` on Forge 1.19.2 / 1.20.1).
- Industrial mint and ATM power inputs use the platform FE capability on each external face. A block tag alone cannot authorize transfers.

---

## 2. Java SPI: `MoneteraExtensionProvider`

Register extensions synchronously through the context in `register`. The loader publishes persistent SPI registrations after a successful callback. A provider whose ID, priority or registration throws can retry on the next discovery pass. Successfully registered IDs run once. The loader cannot roll back changes to an addon's own external state.

For village buildings, register the theme with `biomeStyles()`, the workplace archetype with `workplaceArchetypes()`, and expansion projects with `projectTypes()`. Use namespaced keys such as `orchard:garden` in workplace JSON and `/mnera expand`. A project can reuse a built-in layout through `legacyType` or supply a `blueprintProvider` that returns a north-facing layout for the resolved style. Keep material and blueprint callbacks deterministic. The server can evaluate them when checking availability.

World data keeps the registered keys alongside legacy enum fields. If an addon is absent, affected orders and jobs keep their keys and wait for the corresponding definitions. Keep those keys stable across updates.

Add `com.monetera.mnera` (`common` JAR or mod JAR) as a `compileOnly` dependency and register a `ServiceLoader` provider in:

`src/main/resources/META-INF/services/com.monetera.mnera.api.MoneteraExtensionProvider`

```text
com.example.myaddon.MyMoneteraExtension
```

```java
package com.example.myaddon;

import com.monetera.mnera.api.MoneteraExtensionContext;
import com.monetera.mnera.api.MoneteraExtensionProvider;
import com.monetera.mnera.api.commerce.CategorySpec;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.api.ledger.AccountScopeSpec;
import com.monetera.mnera.core.GoodsCategory;

public final class MyMoneteraExtension implements MoneteraExtensionProvider {

    @Override
    public String extensionId() {
        return "myaddon:commercial_suite";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public void register(MoneteraExtensionContext ctx) {
        // Layer 1: High-denomination commercial bond
        ctx.legalTenders().register(
                LegalTenderSpec.of("myaddon:bond_5000", "myaddon:treasury_bond", 5000L, true, true));

        // Layer 2: Custom institutional escrow scope
        ctx.accountScopes().register(
                new AccountScopeSpec("myaddon:clearing", "scope.myaddon.clearing", true, true));

        // Layer 3: Composable pricing modifier
        ctx.pricingPipeline().registerFactor(new MyGuildDiscountFactor());

        // Layer 4: Custom category
        ctx.categories().register(new CategorySpec(
                "myaddon:arcane", "category.myaddon.arcane", true, false,
                0.8, 1.0, 1.0, 2.0, GoodsCategory.RARE_ALLOY));

        // Layer 5: Declarative ATM/Terminal app & freight carrier
        ctx.services().register(new MyLoanServiceModule());
        ctx.logistics().register(new MyRailLogisticsProvider());
    }
}
```

SPI registrations are discovered idempotently at mod startup and persist across `/reload`.

---

## 3. Strong-Conservation Ledger (`LedgerService`) & Two-Phase Events

Never mutate raw bank balances directly. Always route currency movements through `LedgerService` (obtained via `MneraWorldManager.ledgerService(serverLevel)` on NeoForge or `MoneteraSavedData.ledgerService()`), which enforces:

- **`MonetaryFlowKind.TRANSFER`**: sum of all `LedgerLeg` signed deltas **must equal `0`** (`Σ deltas == 0`). Zero money is created or destroyed; global money supply `M` stays invariant.
- **`MonetaryFlowKind.ISSUANCE`**: every leg must be positive (`credit`); increments global money supply `M` explicitly (minting, central-bank loans, municipal stipends).
- **`MonetaryFlowKind.SINK`**: every leg must be negative (`debit`); decrements global money supply `M` explicitly (village upgrades, upkeep, taxes, loan principal burn).

```java
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerLeg;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.world.MneraWorldManager;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

public final class EscrowCheckout {

    public static LedgerReceipt settleWithBrokerFee(
            ServerLevel level,
            UUID buyerUuid,
            UUID sellerUuid,
            long totalUc,
            long brokerFeeUc
    ) {
        LedgerService ledger = MneraWorldManager.ledgerService(level);
        AccountId buyer = AccountId.personal(buyerUuid);
        AccountId seller = AccountId.personal(sellerUuid);
        AccountId broker = AccountId.custom("myaddon:clearing", "broker_pool");

        // Ensure institutional pool account exists
        MneraWorldManager.getData(level).bank().getOrCreateCustomAccount(broker, "Broker Clearing Pool", buyerUuid);

        long sellerNet = totalUc - brokerFeeUc;
        LedgerTransaction tx = LedgerTransaction.transfer(
                null,
                List.of(
                        LedgerLeg.debit(buyer, totalUc, TransactionKind.ESCROW_RELEASE, seller.canonicalString(), "Escrow payment"),
                        LedgerLeg.credit(seller, sellerNet, TransactionKind.ESCROW_RELEASE, buyer.canonicalString(), "Escrow payout"),
                        LedgerLeg.credit(broker, brokerFeeUc, TransactionKind.TAX_OR_FEE, buyer.canonicalString(), "Brokerage fee")
                ),
                level.getGameTime(),
                "Escrow trade settlement"
        );
        return ledger.execute(tx);
    }
}
```

### Subscribing to Two-Phase `EconomyEventBus`

`EconomyEventBus` dispatches **Pre** (cancellable/adjustable) and **Post** (read-only audit) events for ledger commits, village trades, minting, upgrades, and market events:

```java
MoneteraApi.eventBus().subscribe(LedgerCommitEvent.Pre.class, 50, event -> {
    if (event.transaction().reason().contains("sanctioned")) {
        event.cancel("status.myaddon.sanctioned");
    }
});
```

---

## 4. Declarative Financial App (`CommercialServiceModule`)

Mount custom financial apps directly into the **Services** tab of Monetera's **Industrial ATM** and **Commerce Comm Terminal** without writing a single Minecraft client `Screen` class!

```java
package com.example.myaddon;

import com.monetera.mnera.api.service.CommercialServiceModule;
import com.monetera.mnera.api.service.ServiceActionButton;
import com.monetera.mnera.api.service.ServiceActionRequest;
import com.monetera.mnera.api.service.ServiceActionResult;
import com.monetera.mnera.api.service.ServiceInputField;
import com.monetera.mnera.api.service.ServiceMetric;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceRow;
import com.monetera.mnera.api.service.ServiceSection;
import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.api.service.ServiceViewContext;
import java.util.List;
import java.util.Set;

public final class MyLoanServiceModule implements CommercialServiceModule {

    @Override
    public String serviceId() {
        return "myaddon:loans";
    }

    @Override
    public String displayNameKey() {
        return "service.myaddon.loans";
    }

    @Override
    public Set<ServiceTarget> supportedTargets() {
        return Set.of(ServiceTarget.ATM, ServiceTarget.TERMINAL);
    }

    @Override
    public int terminalActionCostFe(String actionId) {
        return 400; // Deducted from handheld Comm Terminal automatically
    }

    @Override
    public ServicePanelView renderView(ServiceViewContext ctx) {
        ServiceSection summary = new ServiceSection(
                "overview",
                "service.myaddon.loans.overview",
                List.of(
                        new ServiceMetric("credit_limit", "service.myaddon.loans.limit", "10,000 UC", 0xFF4ADE80),
                        new ServiceMetric("apr", "service.myaddon.loans.rate", "2.5% / wk", 0xFFFACC15)
                ),
                List.of(new ServiceRow("active", "service.myaddon.loans.active", "0 UC", "", 0xFFE2E8F0)),
                List.of(new ServiceInputField("amount", "service.myaddon.loans.amount", ServiceInputField.InputType.INTEGER, "1000", List.of())),
                List.of(
                        new ServiceActionButton("borrow", "service.myaddon.loans.borrow", ServiceActionButton.ButtonTone.PRIMARY, true, ""),
                        new ServiceActionButton("repay", "service.myaddon.loans.repay", ServiceActionButton.ButtonTone.SECONDARY, true, "")
                )
        );
        return new ServicePanelView(serviceId(), displayNameKey(), "Commercial Credit Desk", List.of(summary), "", false);
    }

    @Override
    public ServiceActionResult handleAction(ServiceActionRequest req) {
        long amount = Long.parseLong(req.inputs().getOrDefault("amount", "0").trim());
        if (amount <= 0L) {
            return ServiceActionResult.fail("status.mnera.atm.invalid_amount");
        }
        // Commit via LedgerService (ISSUANCE for loan disburse / SINK for repayment)
        return ServiceActionResult.ok("status.myaddon.loans.settled", true);
    }
}
```

---

## 5. Custom Freight Carrier (`LogisticsProvider`)

Transitera (`trera`) integrates with Monetera by registering `trera:maritime_and_drone` into `MoneteraApi.logistics()`. Any rail, airship, or courier mod can register its own `LogisticsProvider`:

```java
public final class MyRailLogisticsProvider implements LogisticsProvider {

    @Override
    public String providerId() {
        return "myrail:freight_express";
    }

    @Override
    public Set<TransportMode> supportedModes() {
        return Set.of(TransportMode.RAIL);
    }

    @Override
    public List<LogisticsStationInfo> findStations(String dimensionId, BlockPos3i center, int radiusBlocks) {
        // Scan nearby freight stations and sort by distance
        return List.of();
    }

    @Override
    public FreightQuote quoteFreight(ShipmentRequest request) {
        return FreightQuote.deliverable(providerId(), TransportMode.RAIL, 150L, 400, 1200, "rail-line-1");
    }

    @Override
    public ShipmentResult dispatchShipment(ShipmentRequest request) {
        return ShipmentResult.accepted("rail-" + System.nanoTime(), 150L, 1200);
    }
}
```

---

## 6. Platform Hooks: Actions, Commands & HUD Telemetry

On NeoForge (and mirrored on Forge 1.19.2 / 1.20.1), addon mods can extend platform surfaces directly:

- **Custom UI Actions**: `MneraActionRegistry.register(ScreenType.ATM, "MY_ACTION", (player, level, screen, pos, payload) -> ...)`
- **Subcommands under `/mnera`**: `MneraCommandRegistry.register(root -> root.then(Commands.literal("myaddon")...))`
- **Dynamic Jade / WTHIT / TOP Telemetry**: `MneraTelemetryProvider.Registry.register(provider)` to append localized HUD lines to any block or entity inspected by Jade, WTHIT, or The One Probe.

---

## 7. Computera (`cpera`) & Peripheral Market-Wall Integration

External computer/peripheral mods can obtain the server's `CommercialPeripheralApi` with **zero hard dependency** (via direct call when `mnera` is on the classpath, or thin reflection in a `compat/` bridge):

```java
CommercialPeripheralApi api = MneraWorldManager.commercialPeripheralApi(serverLevel);
CommercialPeripheralApi.MacroSnapshot macro = api.getMacroSnapshot(serverLevel.getGameTime());
List<CommercialPeripheralApi.MarketQuoteView> quotes = api.listMarketQuotes(null, Season.NONE);
```

### Example: Computera Lua Market Ticker Display

```lua
-- Assuming Computera wraps CommercialPeripheralApi on a nearby Cooperation Hub or ATM
local mnera = peripheral.find("monetera_market")
local mon = peripheral.find("monitor")

while true do
    local macro = mnera.getMacroSnapshot()
    local quotes = mnera.listMarketQuotes()

    mon.clear()
    mon.setCursorPos(1, 1)
    mon.write(string.format("MONETERA MARKET | CPI: %.2f (%s)", macro.cpi, macro.inflationState))
    mon.setCursorPos(1, 2)
    mon.write(string.format("Money(M): %d UC | Villages: %d", macro.totalMoneySupply, macro.partneredVillageCount))

    for i = 1, math.min(8, #quotes) do
        local q = quotes[i]
        mon.setCursorPos(1, i + 3)
        mon.write(string.format("%-24s Buy:%5d UC  Sell:%5d UC", q.itemId, q.villageBuyPriceUc, q.villageSellPriceUc))
    end
    os.sleep(5)
end
```

All peripheral write methods (`transferFunds`, `executeVillageOrder`) enforce caller UUID authorization, real Cooperation Hub warehouse stock bounds, and `LedgerService` monetary conservation—automated scripts can never conjure currency or items.
