package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class VillageFinanceTest {
    private static final BlockPos3i SITE = new BlockPos3i(4, 64, 4);
    private final UUID owner = UUID.randomUUID();
    private final MneraConfig config = MneraConfig.defaults();

    private VillageRecord createVillage() {
        VillageRecord village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Bay",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        village.establishPartnership(owner, null, 100);
        village.setHubDeployed(true);
        return village;
    }

    private AidConstructionProject project(String id, long cost, boolean cash) {
        return AidConstructionProject.create(id, CivicProject.LIGHTING.offer(), WorkplaceSize.SMALL,
                BiomeStyle.PLAINS, cost, 20, Aabb3i.singleBlock(SITE), owner, null, cash);
    }

    private ConstructionJob job(String id) {
        return new ConstructionJob(id, ProjectType.AID_WORKPLACE_SMALL, BiomeStyle.PLAINS,
                Facing2D.NORTH, SITE, Aabb3i.singleBlock(SITE),
                List.of(new WorldBlockPlacement(SITE, "minecraft:lantern")), List.of());
    }

    @Test
    void firstPlacementReturnsOnlyTheTreasuryShareEvenAfterSaveAndReload() {
        for (boolean cash : List.of(true, false)) {
            VillageRecord v = createVillage();
            MacroEconomyEngine economy = new MacroEconomyEngine(config);
            economy.syncAccountTotals(cash ? 0 : 1000, 100, 1);
            if (cash) {
                economy.recordMinting(1000);
                economy.recordMoneySink(919);
            } else {
                economy.recordExternalSink(919, 919, 0, "aid");
            }
            var job = job("lighting");
            var order = project("first", 919, cash).withBuilding(job.getJobId());
            v.addAidProject(order);
            v.enqueueConstruction(job);
            assertTrue(v.canCancelAid(order));
            assertEquals(0, v.creditAidOnStart(job, economy));
            assertEquals(100, v.getVillageBalance());
            job.step();
            assertEquals(275, v.creditAidOnStart(job, economy));
            assertFalse(v.canCancelAid(order));
            assertEquals(0, v.creditAidOnStart(job, economy));
            assertEquals(375, v.getVillageBalance());
            assertEquals(375, economy.villageBankTotal());
            assertEquals(644, economy.cumulativeSinks());
            assertEquals(cash ? 0 : 644, economy.cumulativeExternalSinks());
            assertEquals(456, economy.totalMoneySupply());
            assertEquals(0, v.getCumulativeTradeVolume());
            String saved = v.settledAidJson();
            VillageRecord loaded = createVillage();
            loaded.setVillageBalance(v.getVillageBalance());
            loaded.setAidProjects(v.getAidProjects());
            loaded.restoreSettledAid(saved);
            assertFalse(loaded.canCancelAid(order));
            assertEquals(0, loaded.creditAidOnStart(job, economy));
            assertEquals(375, loaded.getVillageBalance());
        }
        assertEquals(0, VillageRecord.aidTreasuryShare(0));
        assertEquals(1, VillageRecord.aidTreasuryShare(4));
        assertEquals(3, VillageRecord.aidTreasuryShare(10));
        assertEquals(2_767_011_611_056_432_742L, VillageRecord.aidTreasuryShare(Long.MAX_VALUE));
    }

    @Test
    void refundCancelsUnstartedJobAndOldOversizedQueuesAreKept() {
        VillageRecord v = createVillage();
        var order = project("one", 100, false).withBuilding("waiting");
        v.addAidProject(order);
        v.enqueueConstruction(job("waiting"));
        assertTrue(v.canCancelAid(order));
        v.discardUnstartedAidJob(order);
        v.removeAidProject(order.projectId());
        assertTrue(v.getConstructionQueue().isEmpty());
        MacroEconomyEngine economy = new MacroEconomyEngine(config);
        economy.syncAccountTotals(100, 100, 1);
        economy.recordExternalSink(100, 100, 0, "aid");
        economy.refundAid(100, false, false);
        assertEquals(0, economy.cumulativeExternalSinks());
        assertEquals(200, economy.totalMoneySupply());
        assertEquals(100, v.getVillageBalance());
        assertTrue(v.addAidProject(order, 99));
        assertTrue(v.addAidProject(project("two", 100, false), 99));
        assertTrue(v.addAidProject(project("three", 100, false), 99));
        assertFalse(v.addAidProject(project("four", 100, false), 99));
        var old = List.of(order, project("two", 100, false), project("three", 100, false),
                project("four", 100, false));
        v.setAidProjects(old);
        assertEquals(old, v.getAidProjects());
        assertFalse(v.addAidProject(project("new", 10, true), 16));
        v.incrementCompletedAidCount("mnera:lighting");
        assertEquals(0, v.getTotalAidCountForProfession("mnera:lighting"));
        assertTrue(v.canStartAidForProfession("mnera:lighting"));
    }

    @Test
    void managerMustConfirmAndAChangedVillageDiscardsTheDraft() {
        IndustryPanel ui = new IndustryPanel();
        VillageRecord v = createVillage();
        v.setEmploymentStats(new VillageEmploymentStats(3, 1, 2, true, Map.of(), 0));
        ui.sync(VillageLabor.snapshot(v, false, config, null, 0));
        assertFalse(ui.enabled(IndustryPanel.Action.PLUS));
        ui.sync(VillageLabor.snapshot(v, true, config, null, 0));
        assertFalse(ui.enabled(IndustryPanel.Action.SWITCH));
        assertNull(ui.click(IndustryPanel.Action.PLUS));
        assertNull(ui.click(IndustryPanel.Action.APPLY));
        v.setLevel(7);
        ui.sync(VillageLabor.snapshot(v, true, config, null, 0));
        assertFalse(ui.enabled(IndustryPanel.Action.APPLY));
        assertNull(ui.click(IndustryPanel.Action.SWITCH));
        assertNull(ui.click(IndustryPanel.Action.PLUS));
        assertNull(ui.click(IndustryPanel.Action.APPLY));
        assertEquals(v.industry().revision() + "/1/1/10", ui.click(IndustryPanel.Action.APPLY));
        ui.sync(VillageLabor.snapshot(createVillage(), true, config, null, 0));
        assertFalse(ui.enabled(IndustryPanel.Action.APPLY));
    }
}
