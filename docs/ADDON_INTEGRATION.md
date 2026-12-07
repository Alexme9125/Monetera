# Monetera (`mnera`) 3.0.0 Addon & Datapack Integration Guide

> **Target audience**: Modpack authors, datapack creators, and third-party Minecraft mod developers integrating with **Monetera (`mnera` >= 3.0.0)** across Forge 1.19.2 / 1.20.1 and NeoForge 1.21.1 / 26.1.2 / 26.2.

Monetera 3.0.0 is designed as an **extensible five-layer commercial operating system**:

1. **Layer 1 — Currency Issuance & Legal Tender**: `LegalTenderRegistry`, `CurrencyExchangeRegistry`, `MintArbitrageRegistry`, `PrimitiveMintPolicyRegistry`.
2. **Layer 2 — Strong-Conservation Ledger & Event Bus**: `LedgerService` (atomic multi-leg zero-sum transfers, explicit issuance/sink flows), `AccountScopeRegistry`, `CompanyPermissionPolicy`, `EconomyEventBus`.
3. **Layer 3 — Composable Pricing & Macro Events**: `PricingPipeline` (`PriceFactor`), `MacroEventRegistry` (`MacroMarketEvent`).
4. **Layer 4 — Open Commerce & Village Progression**: `GoodsCategoryRegistry`, `TagGoodsRegistry`, `MilestoneRegistry`, `OrderExtensionRegistry`, `NegotiationRequirementRegistry`, `HubUpgradeRegistry`, `FuelRegistry`, `ProjectTypeRegistry`, `BiomeStyleRegistry`, `WorkplaceArchetypeRegistry`, extensible `VillageLevelTable`.
5. **Layer 5 — Declarative Commercial Services, Logistics & Peripherals**: `CommercialServiceModule` (mounted into ATM / Comm Terminal / Hub **Services** tab with zero client GUI code), `LogisticsProvider`, `CommercialPeripheralApi`, plus platform registries `MneraActionRegistry`, `MneraCommandRegistry`, and `MneraTelemetryProvider`.

All layered registries follow the deterministic four-tier precedence hierarchy:

```text
built-in  <  Java SPI / API  <  Datapack (data/<ns>/mnera/...)  <  External Config (config/mnera/custom_*.json)
```

Running `/reload` or `/mnera reload` rebuilds the reloadable datapack and config layers **without wiping SPI/API registrations or active datapack overlays**, and broadcasts an S2C catalog sync packet to all connected clients.

---

## 1. Zero-Code Datapack Integration (`data/<namespace>/mnera/`)

Place JSON files under any mod or datapack namespace `data/<your_ns>/mnera/<category>/*.json`. Every entry supports optional `"requiredModId"` (silently skipped when that mod is absent) and `"disabled": true` / `"remove": true` to disable built-in entries.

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
      "tagSpec": "#gems",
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
      "displayNameKey": "event.myaddon.harvest_boom",
      "categoryPriceMultipliers": {
        "mnera:agriculture": 0.75,
        "mnera:food_basic": 0.85
      },
      "categoryQtyMultipliers": {
        "mnera:agriculture": 1.5
      },
      "durationTicks": 72000
    }
  ]
}
```

Trigger or dismiss at runtime via `/mnera market events trigger myaddon:harvest_boom` or `/mnera market events dismiss myaddon:harvest_boom`.

### 1.3 Built-in Tags for Cross-Mod Interop

- **Cooperation Hub Chunk-Loader Upgrades**: add your item to `#mnera:hub_chunk_loader_upgrades` (`data/mnera/tags/item/hub_chunk_loader_upgrades.json` on NeoForge 1.21+, `data/mnera/tags/items/hub_chunk_loader_upgrades.json` on Forge 1.19.2 / 1.20.1).
- **Machinera Cable Connectivity**: Monetera ships `#mhera:cable_connectable` (`mnera:mint_machine`, `mnera:atm_machine`) with zero Mixins.

---

## 2. Java SPI: `MoneteraExtensionProvider`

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
    public int terminalActionCostEu(String actionId) {
        return 100; // Deducted from handheld Comm Terminal automatically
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
