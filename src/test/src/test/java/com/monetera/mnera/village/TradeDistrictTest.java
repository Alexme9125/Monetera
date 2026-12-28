package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.village.TradeDistrict.Kind;
import com.monetera.mnera.village.TradeDistrict.Shop;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class TradeDistrictTest {
    private static class Plain implements TerrainProbe {
        public int getSurfaceY(int x,int z) { return 63; }
        public boolean isNaturalReplaceable(int x,int y,int z) { return y > 63; }
        public boolean isSolidFoundation(int x,int y,int z) { return y <= 63; }
        public boolean isProtectedOrOccupied(int x,int y,int z) { return false; }
        public boolean isWaterSurface(int x,int z) { return false; }
        public String blockId(int x,int y,int z) { return y <= 63 ? "minecraft:dirt" : "minecraft:air"; }
    }

    private final UUID seller = UUID.randomUUID();
    private final MacroEconomyEngine market = new MacroEconomyEngine(MneraConfig.defaults());
    private BankAccountManager bank = new BankAccountManager();

    private VillageRecord town(boolean partner) {
        var v = new VillageRecord(UUID.randomUUID(),"minecraft:overworld","Harbor",new BlockPos3i(0,64,0),BiomeStyle.PLAINS);
        if (partner) {
            v.establishPartnership(seller,null,5000);
            v.setHubDeployed(true);
            v.setLevel(8);
            v.setPopulation(16);
        }
        bank.getOrCreatePersonal(seller,"owner");
        market.syncAccountTotals(0,v.getVillageBalance(),partner ? 1 : 0);
        return v;
    }

    private LedgerService ledger(VillageRecord v) {
        return new LedgerService(bank,market,VillageAccountAdapter.fromMap(Map.of(v.getVillageId(),v)));
    }

    private long cash() {
        return bank.getBalance(AccountId.personal(seller));
    }

    private void reload(VillageRecord v) {
        v.saveDistrict();
        v.loadExtensionsFromJson(v.extensionsToJson());
        bank = BankAccountManager.fromJson(bank.toJson());
    }

    private Shop build(VillageRecord v, Kind kind, WorkplaceSize size, BiomeStyle style) {
        var district = v.district();
        String variant = kind+" "+style+" "+size;
        assertTrue(district.build(v,kind,size,style,new Plain(),0,() -> true), variant);
        var job = v.getActiveConstructionJob().orElseThrow();
        var s = district.shops().stream().filter(shop -> shop.key.equals(job.getJobId())).findFirst().orElseThrow();
        assertTrue(district.counter(s.pos).isEmpty());
        assertTrue(job.getPlacements().stream().anyMatch(p -> p.pos().equals(s.pos)
                && p.blockStateSpec().startsWith(kind.station)),variant);
        for (int i=0; i<50000 && !job.isCompleted(); ++i) job.tick();
        assertEquals(1,v.pruneCompletedConstructionJobs());
        assertEquals(s,district.counter(s.pos).orElseThrow());
        assertEquals(0,v.pruneCompletedConstructionJobs());
        return s;
    }

    @Test
    void firstCasePaysTheSigningFeeExactlyOnceAndReplacementInvalidatesOriginal() {
        var town = town(false);
        var order = MintOrders.issue(bank,seller,town,MintOrders.Kind.FIRST,false,() -> fail("free first blank"));
        assertNotNull(order);
        var second = MintOrders.issue(bank,seller,town,MintOrders.Kind.FIRST,true,() -> fail("double charge"));
        assertNotNull(second);
        assertNotEquals(order.serial(),second.serial());
        assertFalse(MintOrders.redeem(bank,ledger(town),seller,town,order.stamp(),0,() -> fail("old case")));
        assertFalse(MintOrders.redeem(bank,ledger(town),UUID.randomUUID(),town,second.stamp(),0,() -> fail("not owner")));
        assertTrue(MintOrders.press(second.stamp(),1,true).isPresent());
        assertFalse(MintOrders.press("unsealed",0,false).isPresent());
        reload(town);
        assertTrue(MintOrders.redeem(bank,ledger(town),seller,town,second.stamp(),0,() -> true));
        assertFalse(MintOrders.redeem(bank,ledger(town),seller,town,second.stamp(),1,() -> fail("repeat")));
        assertEquals(0,cash());
        reload(town);
        assertEquals(0,MintOrders.cost(bank,seller,100));
        MintOrders.signed(bank,seller);
        assertEquals(100,MintOrders.cost(bank,seller,100));
        assertNull(MintOrders.issue(bank,seller,town,MintOrders.Kind.FIRST,false,() -> true));
    }

    @Test
    void commissionsShareAllowanceReserveUnfinishedWorkAndPayOnlyOnAcceptance() {
        var v = town(true);
        market.setMarketCapacity(100000);
        MintOrders.close(bank,market);
        long limit = MintOrders.allowance(bank);
        long before = v.getVillageBalance();
        assertTrue(limit >= 250);
        assertNull(MintOrders.issue(bank,seller,v,MintOrders.Kind.ROUTINE,false,() -> false));
        assertEquals(limit,MintOrders.allowance(bank));
        var routine = MintOrders.issue(bank,seller,v,MintOrders.Kind.ROUTINE,false,() -> true);
        assertNotNull(routine);
        assertEquals(limit-50,MintOrders.allowance(bank));
        MintOrders.close(bank,market);
        assertEquals(limit-50,MintOrders.allowance(bank));
        assertTrue(MintOrders.press(routine.stamp(),0,true).isPresent());
        assertEquals(0,cash());
        assertFalse(MintOrders.redeem(bank,ledger(v),seller,v,routine.stamp(),1,() -> false));
        assertEquals(0,cash());
        assertTrue(MintOrders.redeem(bank,ledger(v),seller,v,routine.stamp(),2,() -> true));
        assertEquals(39,cash());
        assertEquals(before+11,v.getVillageBalance());
        assertNull(MintOrders.issue(bank,seller,v,MintOrders.Kind.DEVELOPMENT,false,() -> true));
        v.district().milestone("office");
        v.district().milestone("office");
        var bulk = MintOrders.issue(bank,seller,v,MintOrders.Kind.DEVELOPMENT,false,() -> true);
        assertNotNull(bulk);
        assertEquals(0,v.district().projects);
        assertTrue(MintOrders.press(bulk.stamp(),0,true).isEmpty());
        assertTrue(MintOrders.press(bulk.stamp(),0,false).isPresent());
        assertEquals(limit-250,MintOrders.allowance(bank));
        reload(v);
        assertTrue(MintOrders.redeem(bank,ledger(v),seller,v,bulk.stamp(),3,() -> true));
        assertEquals(203,cash());
        assertEquals(before+47,v.getVillageBalance());
        assertEquals(1,MintOrders.recipes(true).size());
        assertEquals(2,MintOrders.recipes(false).size());
        for (var recipe : MintOrders.recipes(false)) {
            assertEquals(MintOrders.BLANK,recipe.ingredients().get(0).spec());
            assertEquals(MintOrders.CASE,recipe.outputItemId(mod -> true));
        }
    }

    @Test
    void allBlueprintSizesAndStylesBuildTheActualCounter() {
        for (var kind : TradeDistrict.BLUEPRINTS) {
            for (var size : WorkplaceSize.values()) {
                for (var style : BiomeStyle.values()) {
                    var v = town(true);
                    build(v,kind,size,style);
                    assertEquals(1,v.district().projects);
                    assertTrue(WorkplaceCatalog.requiredMaterials(TradeDistrict.spec(kind),size,style)
                            .values().stream().allMatch(n -> n > 0));
                }
            }
        }
    }

    @Test
    void ordersShareVillageDemandAndCarryOnlyTheirShortfallAcrossWeeksAndReloads() {
        var v = town(true);
        var a = build(v,Kind.ELECTRONICS,WorkplaceSize.SMALL,BiomeStyle.PLAINS);
        var b = build(v,Kind.ELECTRONICS,WorkplaceSize.LARGE,BiomeStyle.TAIGA);
        var d = v.district();
        String phone = TradeDistrict.GOODS.get(0);
        long balance = v.getVillageBalance();
        long supply = market.totalMoneySupply();
        assertEquals(4,d.openVolume(v,phone));
        assertTrue(d.contract(v,a,phone,seller,false,ledger(v),1));
        assertFalse(d.contract(v,b,phone,seller,false,ledger(v),1));
        assertEquals(balance-288,v.getVillageBalance());
        assertEquals(288,bank.getBalance(TradeDistrict.escrow(v)));
        assertEquals(supply,market.totalMoneySupply());
        var order = d.orders().get(0);
        assertEquals(0,d.sell(v,a,order,phone,seller,4,4,0,2,ledger(v),market,null,n -> false));
        assertEquals(1,d.sell(v,a,order,phone,seller,1,4,0,3,ledger(v),market,null,n -> n == 1));
        assertEquals(72,cash());
        assertEquals(3,d.sell(v,a,d.orders().get(0),phone,seller,9,4,45,4,ledger(v),market,null,n -> n == 3));
        assertFalse(d.cancel(v,d.orders().get(0),ledger(v),5));
        assertEquals(72,cash());
        reload(v);
        d=v.district();
        d.nextWeek(v,ledger(v),6);
        assertEquals(4,d.orders().get(0).count());
        assertEquals(288,bank.getBalance(TradeDistrict.escrow(v)));
        assertFalse(d.arrivals(v,ledger(v),market,48));
        assertTrue(d.arrivals(v,ledger(v),market,49));
        assertFalse(d.arrivals(v,ledger(v),market,50));
        assertEquals(288,cash());
        assertEquals(1,d.orders().get(0).count());
        assertTrue(d.cancel(v,d.orders().get(0),ledger(v),51));
        assertEquals(0,bank.getBalance(TradeDistrict.escrow(v)));
        assertEquals(balance-288,v.getVillageBalance());
        assertEquals(supply,market.totalMoneySupply());
    }

    @Test
    void actualBottleGradesFetchDifferentPricesAndSpotSalesNeverSpendReserves() {
        var v = town(true);
        var t = build(v,Kind.TAVERN,WorkplaceSize.SMALL,BiomeStyle.PLAINS);
        var d = v.district();
        String bottle = "cvera:bottle/wine/grape/";
        assertEquals(0,TradeDistrict.bottlePrice("cvera:barrel/wine/grape/aged"));
        assertEquals(0,TradeDistrict.bottlePrice("minecraft:reserve"));
        assertEquals(4,TradeDistrict.bottlePrice("minecraft:honey_bottle"));
        assertEquals(12,TradeDistrict.bottlePrice(bottle+"young"));
        assertEquals(20,TradeDistrict.bottlePrice(bottle+"aged"));
        assertEquals(32,TradeDistrict.bottlePrice(bottle+"reserve"));
        long before = v.getVillageBalance();
        assertEquals(4,d.sell(v,t,null,bottle+"reserve",seller,8,16,40,1,ledger(v),market,null,n -> n==4));
        assertEquals(0,cash());
        assertEquals(before-128,v.getVillageBalance());
        assertEquals(1,d.sell(v,t,null,bottle+"young",seller,1,1,0,2,ledger(v),market,null,n -> true));
        assertEquals(12,cash());
        assertEquals(128,bank.getBalance(TradeDistrict.escrow(v)));
        reload(v);
        assertTrue(v.district().arrivals(v,ledger(v),market,41));
        assertEquals(140,cash());
        assertEquals(before-140,v.getVillageBalance());
    }

    @Test
    void restaurantsUseTheBuyListAndToolsTakeOnlyTheirOwnOrders() {
        var v = town(true);
        var food = com.monetera.mnera.core.GoodsCatalog.createDefault();
        var diner = build(v,Kind.RESTAURANT,WorkplaceSize.SMALL,BiomeStyle.PLAINS);
        var tools = build(v,Kind.TOOLS,WorkplaceSize.LARGE,BiomeStyle.PLAINS);
        var d = v.district();
        assertEquals(0,TradeDistrict.spotPrice(Kind.RESTAURANT,"minecraft:egg",food));
        assertEquals(0,TradeDistrict.spotPrice(Kind.RESTAURANT,"cvera:bottle/wine/wheat_beer/young",food));
        assertEquals(0,TradeDistrict.spotPrice(Kind.RESTAURANT,"minecraft:iron_ingot",food));
        assertEquals(0,TradeDistrict.spotPrice(Kind.TAVERN,"minecraft:bread",food));
        assertEquals(3,TradeDistrict.spotPrice(Kind.RESTAURANT,"minecraft:bread",food));
        assertEquals(1,d.sell(v,diner,null,"minecraft:bread",seller,1,1,0,1,ledger(v),market,food,n -> true));
        assertEquals(3,cash());
        assertFalse(d.contract(v,tools,TradeDistrict.GOODS.get(0),seller,false,ledger(v),2));
        assertTrue(d.contract(v,tools,TradeDistrict.IMPLEMENTS.get(1),seller,false,ledger(v),3));
        d.nextWeek(v,ledger(v),4);
        assertTrue(d.contract(v,tools,TradeDistrict.IMPLEMENTS.get(1),seller,true,ledger(v),5));
        reload(v);
        assertEquals(2,v.district().orders().size());
        assertEquals(0,v.district().openVolume(v,TradeDistrict.IMPLEMENTS.get(1)));
    }

    @Test
    void terminatingAContractRefundsUnsentGoodsAndPreservesPaymentInFlight() {
        var v = town(true);
        var shop = build(v,Kind.ELECTRONICS,WorkplaceSize.SMALL,BiomeStyle.PLAINS);
        var phone = TradeDistrict.GOODS.get(0);
        var d = v.district();
        long funds = v.getVillageBalance();
        assertTrue(d.contract(v,shop,phone,seller,false,ledger(v),1));
        assertEquals(1,d.sell(v,shop,d.orders().get(0),phone,seller,1,1,10,2,ledger(v),market,null,n -> true));
        v.terminatePartnership(3);
        d.endPartnership(v,ledger(v),3);
        assertEquals(funds-72,v.getVillageBalance());
        assertEquals(72,bank.getBalance(TradeDistrict.escrow(v)));
        assertEquals(0,cash());
        assertTrue(d.arrivals(v,ledger(v),market,12));
        assertEquals(72,cash());
        assertEquals(0,bank.getBalance(TradeDistrict.escrow(v)));
        assertTrue(shop.goods.isEmpty());
    }

    @Test
    void stopImmediatelyAndKeepUnpaidServiceWithOriginalSupplierUntilSettled() {
        var v = town(true);
        var other = UUID.randomUUID();
        bank.getOrCreatePersonal(other,"other");
        var meter = v.district().supply;
        v.setVillageBalance(2);
        assertTrue(meter.select(MunicipalSupply.Plan.METERED,seller,v,ledger(v),0));
        for (int i=1;i<=5000;i++) meter.offer(v,i,512,20);
        assertTrue(meter.select(MunicipalSupply.Plan.OFF,other,v,ledger(v),5001));
        assertEquals(2,cash());
        assertEquals(5,meter.due());
        assertEquals(MunicipalSupply.Plan.OFF,meter.plan());
        assertArrayEquals(new long[2],meter.offer(v,5002,512,20));
        assertEquals(0,meter.requestedFe());
        assertEquals(0,meter.usedWater());
        reload(v);
        meter = v.district().supply;
        assertFalse(meter.select(MunicipalSupply.Plan.STABLE,other,v,ledger(v),5003));
        assertEquals(MunicipalSupply.Plan.OFF,meter.plan());
        assertEquals(5,meter.due());
        v.setVillageBalance(7);
        assertTrue(meter.select(MunicipalSupply.Plan.STABLE,other,v,ledger(v),5004));
        assertEquals(7,cash());
        assertEquals(0,bank.getBalance(AccountId.personal(other)));
        assertEquals(0,meter.due());
        assertEquals(2,v.getVillageBalance());
        for (int i=5005;i<6255;i++) meter.offer(v,i,512,20);
        meter.close(v,ledger(v),6255);
        assertEquals(1,bank.getBalance(AccountId.personal(other)));
        assertEquals(7,cash());
    }

    @Test
    void privateBarrelRequiresAnOrderForTheActualOperatorEvenAfterReload() {
        var v = town(true);
        var depot = build(v,Kind.DEPOT,WorkplaceSize.SMALL,BiomeStyle.PLAINS);
        var shop = build(v,Kind.TOOLS,WorkplaceSize.SMALL,BiomeStyle.PLAINS);
        var companyOwner = UUID.randomUUID();
        bank.getOrCreatePersonal(companyOwner,"other");
        var id = TradeDistrict.IMPLEMENTS.get(0);
        assertTrue(v.district().contract(v,shop,id,companyOwner,false,ledger(v),1));
        var order = v.district().orders().get(0);
        depot.seal = "bound";
        depot.side = "EAST";
        depot.operator = seller;
        assertFalse(depot.authorizes(order));
        reload(v);
        var restored = v.district().shops().get(0);
        assertFalse(restored.authorizes(order));
        restored.operator = companyOwner;
        assertTrue(restored.authorizes(order));
        restored.unbind();
        assertFalse(restored.authorizes(order));
        // A registered seller may still deliver manually from their own inventory.
        assertEquals(1,v.district().sell(v,v.district().shops().get(1),order,id,companyOwner,
                1,1,0,2,ledger(v),market,null,n -> true));
        assertEquals(4,bank.getBalance(AccountId.personal(companyOwner)));
        assertEquals(0,cash());
    }

    @Test
    void missingProductSkipsTopUpsButTheOldOrderCanBeCancelled() {
        var v = town(true);
        var store = build(v,Kind.ELECTRONICS,WorkplaceSize.SMALL,BiomeStyle.PLAINS);
        String phone = TradeDistrict.GOODS.get(0);
        long before = v.getVillageBalance();
        assertTrue(v.district().contract(v,store,phone,seller,false,ledger(v),0));
        var order = v.district().orders().get(0);
        assertEquals(2,v.district().sell(v,store,order,phone,seller,2,2,0,1,ledger(v),market,null,n -> true));
        reload(v);
        var d = v.district();
        d.nextWeek(v,ledger(v),2,item -> !item.startsWith("chera:"));
        assertEquals(2,d.orders().get(0).count());
        assertEquals(144,bank.getBalance(TradeDistrict.escrow(v)));
        assertEquals(before-288,v.getVillageBalance());
        assertTrue(d.cancel(v,d.orders().get(0),ledger(v),3));
        d.nextWeek(v,ledger(v),4,item -> false);
        assertEquals(before-144,v.getVillageBalance());
        assertTrue(d.orders().isEmpty());
    }

    @Test
    void oldSignersCannotClaimAnotherFirstFeeAndNewAccountsKeepLegitimateCredit() {
        var signed = town(true);
        var available = town(false);
        var newPlayer = UUID.randomUUID();
        var missingAccount = UUID.randomUUID();
        var oldTown = town(true);
        oldTown.setOwnerPlayerUuid(missingAccount);
        var order = MintOrders.issue(bank,newPlayer,available,MintOrders.Kind.FIRST,false,() -> true);
        assertTrue(MintOrders.redeem(bank,ledger(available),newPlayer,available,order.stamp(),1,() -> true));
        var villages = List.of(signed,oldTown,available);
        assertTrue(MintOrders.restoreSigners(bank,villages));
        bank = BankAccountManager.fromJson(bank.toJson());
        assertFalse(MintOrders.restoreSigners(bank,villages));
        for (var player : List.of(seller,missingAccount)) {
            assertFalse(MintOrders.beginner(bank.getPersonal(player).orElseThrow()));
            assertNull(MintOrders.issue(bank,player,available,MintOrders.Kind.FIRST,false,() -> true));
            assertEquals(100,MintOrders.cost(bank,player,100));
        }
        assertEquals(0,MintOrders.cost(bank,newPlayer,100));
        assertNotNull(MintOrders.issue(bank,UUID.randomUUID(),available,MintOrders.Kind.FIRST,false,() -> true));
    }

    @Test
    void checkedRoadRejectsGapsAndUnloadedSections() {
        var road = new Plain() {
            boolean unloaded, gap;
            public String blockId(int x,int y,int z) {
                return z == 0 && (!gap || x!=15) ? "minecraft:stone_bricks" : super.blockId(x,y,z);
            }
            public boolean isLoaded(int x,int y,int z) { return x!=12 || !unloaded; }
        };
        var a = new BlockPos3i(0,64,0);
        var b = new BlockPos3i(30,64,0);
        var path = TradeDistrict.route(road,a,b).orElseThrow();
        assertTrue(path.capacity(true,true)>path.capacity(false,false));
        assertTrue(path.ticks(true)<path.ticks(false));
        road.unloaded=true;
        assertTrue(TradeDistrict.route(road,a,b).isEmpty());
        road.unloaded=false;
        road.gap=true;
        assertTrue(TradeDistrict.route(road,a,b).isEmpty());
    }

    @Test
    void removingAStationLeavesLoadedDemandInTheDenominatorAndNoStabilityPremium() {
        var v = town(true);
        var meter = v.district().supply;
        assertTrue(meter.change(MunicipalSupply.Plan.STABLE,seller));
        // Hubs tick even with no adjacent station. Reconnect halfway through and deliver at full rate.
        for (int i=0;i<10000;i++) {
            meter.offer(v,i,0,0);
            if (i >= 5000) meter.offer(v,i,512,20);
        }
        reload(v);
        meter = v.district().supply;
        meter.close(v,ledger(v),10001);
        assertEquals(7,cash());
        assertEquals(7,meter.paid());
    }

    @Test
    void utilityDemandIsSharedAcrossAdjacentStationsAndSkippedNightsDoNotCountAsOutages() {
        var v = town(true);
        var supply = v.district().supply;
        assertTrue(supply.change(MunicipalSupply.Plan.STABLE,seller));
        for (int i=0;i<5000;i++) {
            long now = i < 2000 ? i : 1000000+i;
            assertArrayEquals(new long[]{128,8},supply.offer(v,now,512,20));
            assertArrayEquals(new long[2],supply.offer(v,now,512,20));
        }
        reload(v);
        supply = v.district().supply;
        supply.close(v,ledger(v),2000000);
        assertEquals(8,cash());
        supply.close(v,ledger(v),2000001);
        assertEquals(8,cash());
        assertTrue(supply.change(MunicipalSupply.Plan.WORKS,seller));
        supply.offer(v,2000002,512,20);
        assertEquals(512,supply.energy());
        assertEquals(20,supply.water());
        assertEquals(0,supply.bonus(8,true));
    }
}
