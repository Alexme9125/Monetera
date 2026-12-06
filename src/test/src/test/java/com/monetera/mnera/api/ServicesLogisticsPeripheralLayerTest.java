package com.monetera.mnera.api;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.api.logistics.CargoItem;
import com.monetera.mnera.api.logistics.FreightQuote;
import com.monetera.mnera.api.logistics.LogisticsPadBlueprint;
import com.monetera.mnera.api.logistics.LogisticsProvider;
import com.monetera.mnera.api.logistics.LogisticsProviderRegistry;
import com.monetera.mnera.api.logistics.LogisticsStationInfo;
import com.monetera.mnera.api.logistics.ShipmentRequest;
import com.monetera.mnera.api.logistics.ShipmentResult;
import com.monetera.mnera.api.logistics.TransportMode;
import com.monetera.mnera.api.peripheral.CommercialPeripheralApi;
import com.monetera.mnera.api.peripheral.DefaultCommercialPeripheralApi;
import com.monetera.mnera.api.service.CommercialServiceModule;
import com.monetera.mnera.api.service.CommercialServiceRegistry;
import com.monetera.mnera.api.service.ServiceActionRequest;
import com.monetera.mnera.api.service.ServiceActionResult;
import com.monetera.mnera.api.service.ServiceButton;
import com.monetera.mnera.api.service.ServiceInput;
import com.monetera.mnera.api.service.ServiceMetric;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceRow;
import com.monetera.mnera.api.service.ServiceSection;
import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.api.service.ServiceViewContext;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests Layer 5 declarative {@link CommercialServiceRegistry}, {@link LogisticsProviderRegistry},
 * and {@link CommercialPeripheralApi} (including RBAC enforcement and strict item + UC conservation).
 */
final class ServicesLogisticsPeripheralLayerTest {

    @AfterEach
    void cleanup() {
        MoneteraApi.resetAllForTest();
    }

    @Test
    void commercialServiceRegistryMountsDeclarativePanelsAndExecutesLedgerActions() {
        BankAccountManager bank = new BankAccountManager();
        MacroEconomyEngine economy = new MacroEconomyEngine();
        LedgerService ledger = new LedgerService(bank, economy, null);
        UUID player = UUID.randomUUID();
        bank.getOrCreatePersonal(player, "Alice");
        AccountId playerAcc = AccountId.personal(player);

        CommercialServiceRegistry services = MoneteraApi.services();
        services.register(new CommercialServiceModule() {
            @Override
            public String serviceId() {
                return "bankmod:micro_loans";
            }

            @Override
            public String displayNameKey() {
                return "service.bankmod.micro_loans";
            }

            @Override
            public int priority() {
                return 5;
            }

            @Override
            public Set<ServiceTarget> supportedTargets() {
                return Set.of(ServiceTarget.ATM, ServiceTarget.COMM_TERMINAL);
            }

            @Override
            public ServicePanelView renderView(ServiceViewContext context) {
                long bal = ledger.getBalance(context.activeAccountId());
                return new ServicePanelView(
                        serviceId(),
                        displayNameKey(),
                        "Instant Credit Facility",
                        List.of(new ServiceSection(
                                "overview",
                                "section.bankmod.overview",
                                List.of(new ServiceMetric("bal", "metric.balance", bal + " UC", "#44CC77", "")),
                                List.of(new ServiceRow("tier1", "row.loan_tier1", "5% APR", "500 UC", true, Map.of())),
                                List.of(new ServiceInput(
                                        "amount", "input.amount", ServiceInput.InputType.CURRENCY_UC,
                                        "500", "placeholder.uc", List.of(), true)),
                                List.of(new ServiceButton(
                                        "borrow", "button.borrow", ServiceButton.ButtonStyle.PRIMARY,
                                        true, "", Map.of())))),
                        "",
                        false);
            }

            @Override
            public ServiceActionResult handleAction(ServiceActionRequest request) {
                if (!"borrow".equals(request.actionId())) {
                    return ServiceActionResult.fail("status.bankmod.unknown_action");
                }
                long amt = request.inputLong("amount", 0L);
                if (amt <= 0L || request.activeAccountId() == null) {
                    return ServiceActionResult.fail("status.bankmod.invalid_amount");
                }
                LedgerReceipt r = ledger.execute(LedgerTransaction.issuance(
                        null, request.activeAccountId(), amt, TransactionKind.LOAN_DISBURSE,
                        request.currentTick(), "micro_loan"));
                return r.success()
                        ? ServiceActionResult.ok("status.bankmod.loan_granted", String.valueOf(amt))
                        : ServiceActionResult.fail(r.errorKey());
            }
        });

        assertEquals(1, services.servicesFor(ServiceTarget.ATM).size());
        assertEquals(1, services.servicesFor(ServiceTarget.COMM_TERMINAL).size());
        assertTrue(services.servicesFor(ServiceTarget.COOPERATION_HUB).isEmpty());

        ServiceViewContext atmCtx = new ServiceViewContext(
                ServiceTarget.ATM, player, playerAcc, null, 100L, Map.of());
        ServicePanelView view = services.renderView("bankmod:micro_loans", atmCtx).orElseThrow();
        assertEquals("0 UC", view.sections().get(0).metrics().get(0).valueText());

        // Unsupported surface blocked cleanly
        ServiceActionResult wrongTarget = services.dispatchAction(new ServiceActionRequest(
                "bankmod:micro_loans", "borrow", ServiceTarget.COOPERATION_HUB,
                player, playerAcc, null, 101L, Map.of("amount", "500")));
        assertFalse(wrongTarget.success());

        // ATM action executes conserved ISSUANCE
        ServiceActionResult ok = services.dispatchAction(new ServiceActionRequest(
                "bankmod:micro_loans", "borrow", ServiceTarget.ATM,
                player, playerAcc, null, 102L, Map.of("amount", "750")));
        assertTrue(ok.success());
        assertEquals(750L, ledger.getBalance(playerAcc));
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());

        ServicePanelView refreshed = services.renderView("bankmod:micro_loans", atmCtx).orElseThrow();
        assertEquals("750 UC", refreshed.sections().get(0).metrics().get(0).valueText());
    }

    @Test
    void logisticsProviderRegistryAggregatesStationsQuotesBestFreightAndDispatches() {
        LogisticsProviderRegistry logistics = MoneteraApi.logistics();

        logistics.register(new LogisticsProvider() {
            @Override
            public String providerId() {
                return "trera:maritime";
            }

            @Override
            public int priority() {
                return 20;
            }

            @Override
            public Set<TransportMode> supportedModes() {
                return Set.of(TransportMode.MARITIME);
            }

            @Override
            public List<LogisticsStationInfo> findStations(String dim, BlockPos3i center, int radius) {
                return List.of(new LogisticsStationInfo(
                        "port_alpha", providerId(), "Alpha Port", dim,
                        center.offset(20, 0, 0), TransportMode.MARITIME, 100, 80, true, Map.of()));
            }

            @Override
            public FreightQuote quoteFreight(ShipmentRequest req) {
                return FreightQuote.deliverable(providerId(), TransportMode.MARITIME, 120L, 4_000L, 2_400L);
            }

            @Override
            public ShipmentResult dispatchShipment(ShipmentRequest req) {
                return ShipmentResult.accepted("SHIP-" + req.shipmentId(), 120L, 2_400L);
            }

            @Override
            public List<LogisticsPadBlueprint> padBlueprints() {
                return List.of(new LogisticsPadBlueprint(
                        "trera:harbor_dock", providerId(), TransportMode.MARITIME,
                        4, 15, 11, 4, true, false, 3_500L, "waterfront_pier"));
            }
        });

        logistics.register(new LogisticsProvider() {
            @Override
            public String providerId() {
                return "trera:drone";
            }

            @Override
            public int priority() {
                return 10;
            }

            @Override
            public Set<TransportMode> supportedModes() {
                return Set.of(TransportMode.AIR);
            }

            @Override
            public List<LogisticsStationInfo> findStations(String dim, BlockPos3i center, int radius) {
                return List.of(new LogisticsStationInfo(
                        "pad_beta", providerId(), "Beta Drone Pad", dim,
                        center.offset(0, 10, 15), TransportMode.AIR, 27, 27, true, Map.of()));
            }

            @Override
            public FreightQuote quoteFreight(ShipmentRequest req) {
                return FreightQuote.deliverable(providerId(), TransportMode.AIR, 300L, 12_000L, 400L);
            }

            @Override
            public ShipmentResult dispatchShipment(ShipmentRequest req) {
                return ShipmentResult.accepted("DRONE-" + req.shipmentId(), 300L, 400L);
            }
        });

        assertEquals(2, logistics.findAllStations("minecraft:overworld", BlockPos3i.ZERO, 64).size());
        assertEquals(1, logistics.allPadBlueprints().size());

        ShipmentRequest autoReq = new ShipmentRequest(
                "req_1", null, "minecraft:overworld", BlockPos3i.ZERO, new BlockPos3i(500, 64, 0),
                null, null, null, List.of(new CargoItem("minecraft:iron_ingot", 64)), 500L, 10L);
        FreightQuote best = logistics.quoteBestFreight(autoReq).orElseThrow();
        assertEquals("trera:maritime", best.providerId(), "Lowest cost deliverable quote must be chosen");
        assertEquals(120L, best.freightCostUc());

        ShipmentResult dispatched = logistics.dispatchShipment(autoReq);
        assertTrue(dispatched.accepted());
        assertEquals("SHIP-req_1", dispatched.trackingId());

        // Tight budget rejects over-budget quotes cleanly
        ShipmentRequest tightReq = new ShipmentRequest(
                "req_2", null, "minecraft:overworld", BlockPos3i.ZERO, new BlockPos3i(500, 64, 0),
                null, null, null, List.of(new CargoItem("minecraft:iron_ingot", 64)), 50L, 11L);
        assertTrue(logistics.quoteBestFreight(tightReq).isEmpty());
        assertFalse(logistics.dispatchShipment(tightReq).accepted());
    }

    @Test
    void commercialPeripheralApiEnforcesRbacAndConservesBothItemsAndMoneySupply() {
        MacroEconomyEngine economy = new MacroEconomyEngine();
        GoodsCatalog catalog = GoodsCatalog.createDefault();
        BankAccountManager bank = new BankAccountManager();

        UUID owner = UUID.randomUUID();
        UUID clerk = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        bank.getOrCreatePersonal(owner, "Owner");
        bank.getOrCreatePersonal(clerk, "Clerk");
        bank.getOrCreatePersonal(stranger, "Stranger");
        BankAccountManager.CompanyAccount company = bank.createCompany(owner, "Owner", "QuantGuild");
        assertTrue(bank.addCompanyMember(owner, company.companyId(), clerk, "Clerk").success());

        UUID villageId = UUID.randomUUID();
        VillageRecord village = new VillageRecord(
                villageId, "minecraft:overworld", "Portside", BlockPos3i.ZERO, BiomeStyle.PLAINS);
        village.establishPartnership(owner, company.companyId(), 10_000L);
        assertEquals(0, village.getStorage().insertExternalAtSlot(0, "minecraft:wheat", 20, null, 64, false));
        village.addOrder(new VillageTradeOrder(
                "buy_wheat", OrderSide.VILLAGE_BUYS, "minecraft:wheat", "wheat", "",
                20, 0, 15L, 0L, 99999L, false, false));
        village.addOrder(new VillageTradeOrder(
                "sell_iron", OrderSide.VILLAGE_SELLS, "minecraft:iron_ingot", "iron_ingot", "",
                10, 0, 40L, 0L, 99999L, false, false));

        Map<UUID, VillageRecord> villages = new LinkedHashMap<>();
        villages.put(villageId, village);
        VillageAccountAdapter villageAdapter = VillageAccountAdapter.fromMap(villages);

        economy.syncAccountTotals(bank.getTotalCombinedBalance(), villageAdapter.totalVillageBalance(), 1);
        LedgerService ledger = new LedgerService(
                bank, economy, villageAdapter, AccountScopeRegistry.global(), MoneteraApi.eventBus());

        AccountId ownerAcc = AccountId.personal(owner);
        AccountId companyAcc = AccountId.company(company.companyId());
        ledger.execute(LedgerTransaction.issuance(
                "seed_comp", companyAcc, 5_000L, TransactionKind.DEPOSIT, 1L, "seed"));
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());

        // Custom RBAC: clerk cannot transfer > 200 UC
        CompanyPermissionPolicy rbac = (co, actor, action, amt) -> {
            if (co.ownerUuid().equals(actor)) {
                return CompanyPermissionPolicy.PermissionDecision.ALLOW;
            }
            if (!co.isMember(actor)) {
                return CompanyPermissionPolicy.PermissionDecision.deny("status.rbac.denied");
            }
            if (action == CompanyPermissionPolicy.CompanyAction.TRANSFER && amt > 200L) {
                return CompanyPermissionPolicy.PermissionDecision.deny("status.rbac.transfer_cap");
            }
            return CompanyPermissionPolicy.PermissionDecision.ALLOW;
        };

        CommercialPeripheralApi peripheral = new DefaultCommercialPeripheralApi(
                economy, catalog, bank, ledger, () -> villages, rbac);

        // Read-only macro & quote queries
        CommercialPeripheralApi.MacroSnapshot macro = peripheral.getMacroSnapshot(10L);
        assertEquals(15_000L, macro.totalMoneySupply());
        assertTrue(peripheral.quoteGood("mnera:wheat", villageId, Season.SPRING).isPresent());
        assertEquals(1, peripheral.listVillages(true).size());
        assertEquals(2, peripheral.getVillageOrders(villageId).size());

        // Unauthorized stranger cannot inspect owner's account or transfer funds
        assertTrue(peripheral.getAccountBalance(stranger, ownerAcc).isEmpty());
        assertFalse(peripheral.transferFunds(stranger, ownerAcc, companyAcc, 100L, "steal", 2L).success());

        // Clerk blocked by RBAC cap on company transfer
        LedgerReceipt capped = peripheral.transferFunds(clerk, companyAcc, ownerAcc, 500L, "big", 3L);
        assertFalse(capped.success());
        assertEquals("status.rbac.transfer_cap", capped.errorKey());

        // Clerk permitted within cap
        LedgerReceipt allowedTx = peripheral.transferFunds(clerk, companyAcc, ownerAcc, 100L, "ok", 4L);
        assertTrue(allowedTx.success());
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());

        // Conserved VILLAGE_BUYS trade via peripheral: consumes 10 wheat from Hub Inbound, transfers 150 UC
        CommercialPeripheralApi.PeripheralTradeResult sellRes =
                peripheral.executeVillageOrder(clerk, villageId, "buy_wheat", 10, 5L);
        assertTrue(sellRes.success());
        assertEquals(10, sellRes.executedQty());
        assertEquals(150L, sellRes.totalUc());
        assertEquals(10, village.getStorage().countInInbound("minecraft:wheat"));
        assertEquals(9_850L, village.getVillageBalance());
        assertEquals(5_050L, ledger.getBalance(companyAcc));
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());

        // Conserved VILLAGE_SELLS trade via peripheral: deposits 5 iron to Hub Outbound, debits 200 UC
        CommercialPeripheralApi.PeripheralTradeResult buyRes =
                peripheral.executeVillageOrder(owner, villageId, "sell_iron", 5, 6L);
        assertTrue(buyRes.success());
        assertEquals(5, buyRes.executedQty());
        assertEquals(200L, buyRes.totalUc());
        assertEquals(5, village.getStorage().countInOutbound("minecraft:iron_ingot"));
        assertEquals(10_050L, village.getVillageBalance());
        assertEquals(4_850L, ledger.getBalance(companyAcc));
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());

        // Unauthorized stranger cannot execute village trades
        CommercialPeripheralApi.PeripheralTradeResult deniedTrade =
                peripheral.executeVillageOrder(stranger, villageId, "sell_iron", 1, 7L);
        assertFalse(deniedTrade.success());
    }
}
