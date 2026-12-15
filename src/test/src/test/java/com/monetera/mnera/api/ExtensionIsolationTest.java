package com.monetera.mnera.api;

import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.api.event.EconomyEvent;
import com.monetera.mnera.api.market.MacroMarketEvent;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.village.WorkplaceSpec;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ExtensionIsolationTest {
    @AfterEach
    void reset() {
        MoneteraApi.resetAllForTest();
    }

    @Test
    void exactPayoutFiltersUnknownItemsAndRejectsShortfalls() {
        var tenders = LegalTenderRegistry.createDefault();
        tenders.mergeFromJson("""
                {"tenderId":"mnera:coin_1","disabled":true}
                """, false);
        assertTrue(tenders.decompose(7).isEmpty());
        assertTrue(tenders.decomposeToItemIds(7, id -> true).isEmpty());
        tenders.register(LegalTenderSpec.of("test:missing", "absent:bond", 125, true, true));
        assertEquals(Map.of("mnera:coin_100", 1, "mnera:coin_20", 1, "mnera:coin_5", 1),
                tenders.decomposeToItemIds(125, id -> false));
        var actual = tenders.decomposeToItemIds(125, id -> true, id -> !id.equals("absent:bond"));
        assertFalse(actual.containsKey("absent:bond"));
        assertEquals(125, tenders.totalValueByItemIds(actual, true));
        long maximum = CurrencyDenomination.MAX_SINGLE_WITHDRAWAL_UC;
        var large = tenders.decomposeToItemIds(maximum, id -> false);
        assertEquals(maximum, tenders.totalValueByItemIds(large, true));

        var unusual = new LegalTenderRegistry();
        unusual.register(LegalTenderSpec.of("test:four", "test:four", 4, true, true));
        unusual.register(LegalTenderSpec.of("test:six", "test:six", 6, true, true));
        assertEquals(Map.of("test:four", 2), unusual.decomposeToItemIds(8, id -> true));
        for (int amount = 1; amount < 250; amount++) {
            var result = unusual.decomposeToItemIds(amount, id -> true);
            if (amount < 4 || amount % 2 != 0) assertTrue(result.isEmpty());
            else assertEquals(amount, unusual.totalValueByItemIds(result, true));
        }
    }

    @Test
    void depositEligibilityAndOverflowAreIndependentOfValuation() {
        var tenders = LegalTenderRegistry.createDefault();
        tenders.register(LegalTenderSpec.of("test:gift", "test:cookie", 111, true, false));
        assertEquals(111, tenders.valueOf("test:cookie"));
        assertFalse(tenders.isDepositable("test:cookie"));
        assertEquals(0, tenders.depositValue("test:cookie", 2));
        assertEquals(12, tenders.depositValue("mhera:coin", 12));
        tenders.register(LegalTenderSpec.of("test:huge", "test:token", Long.MAX_VALUE, false, true));
        assertThrows(ArithmeticException.class, () -> tenders.depositValue("test:token", 2));
    }

    @Test
    void templatesReloadWhileRunningEventsStayWithTheirWorld() {
        var first = new MacroEconomyEngine().macroEventRegistry();
        var template = MacroMarketEvent.builder("orchard:scarcity").cpiMultiplier(1.2).durationTicks(5000).build();
        MoneteraApi.macroEvents().registerTemplate(template);
        first.triggerFromPool(template.eventId(), 0).orElseThrow();
        var saved = new ArrayList<Object>(first.toActiveEventsDataList());
        MoneteraApi.clearReloadableDatapackLayers();
        var second = new MacroEconomyEngine().macroEventRegistry();
        assertTrue(second.activeEventsAt(1).isEmpty());
        assertEquals(1.0, second.cpiMultiplierAt(1));
        assertTrue(second.getTemplate(template.eventId()).isPresent());
        assertEquals(1.2, first.cpiMultiplierAt(1));
        var reopened = new MacroEconomyEngine().macroEventRegistry();
        reopened.loadActiveEventsFromDataList(saved);
        assertEquals(List.of(template.eventId()), reopened.activeEventIdsAt(1));
        first.clearActiveEvents();
        assertEquals(1.2, reopened.cpiMultiplierAt(1));
        MoneteraApi.macroEvents().unregisterTemplate(template.eventId());
        assertTrue(second.getTemplate(template.eventId()).isEmpty());
    }

    public static final class FaultyPriority implements MoneteraExtensionProvider {
        static boolean fail;
        public String extensionId() { return "test:retry"; }
        public int priority() {
            if (fail) throw new IllegalStateException("failed priority");
            return 0;
        }
        public void register(MoneteraExtensionContext context) {}
    }

    public static final class Healthy implements MoneteraExtensionProvider {
        static int runs;
        public String extensionId() { return "test:healthy"; }
        public void register(MoneteraExtensionContext context) {
            runs++;
            assertEquals(0, MoneteraExtensions.discoverOnce());
        }
    }

    @Test
    void discoverySkipsBadMetadataAndRetriesOnlyFailures(@TempDir Path temp) throws Exception {
        var service = temp.resolve("META-INF/services/" + MoneteraExtensionProvider.class.getName());
        Files.createDirectories(service.getParent());
        Files.write(service, List.of(FaultyPriority.class.getName(), Healthy.class.getName()));
        FaultyPriority.fail = true;
        Healthy.runs = 0;
        var errors = new ArrayList<String>();
        var thread = Thread.currentThread();
        var old = thread.getContextClassLoader();
        try (var loader = new URLClassLoader(new URL[] {temp.toUri().toURL()}, old)) {
            thread.setContextClassLoader(loader);
            MoneteraExtensions.discoverOnce((id, error) -> errors.add(id));
            assertEquals(List.of("test:retry"), errors);
            assertTrue(MoneteraExtensions.loadedExtensionIds().contains("test:healthy"));
            assertFalse(MoneteraExtensions.isDiscovered());
            FaultyPriority.fail = false;
            assertEquals(1, MoneteraExtensions.discoverOnce());
            assertTrue(MoneteraExtensions.isDiscovered());
            assertTrue(MoneteraExtensions.loadedExtensionIds().contains("test:retry"));
            assertEquals(1, Healthy.runs);
        } finally {
            thread.setContextClassLoader(old);
        }
    }

    @Test
    void failedProviderLeavesNoTenderWorkplaceOrListener() {
        var spec = WorkplaceSpec.fromDataMap(Map.of("professionId", "test:planter",
                "workstationBlockId", "minecraft:composter"));
        var provider = new MoneteraExtensionProvider() {
            boolean fail = true;
            public String extensionId() { return "test:partial"; }
            public void register(MoneteraExtensionContext context) {
                context.legalTenders().register(LegalTenderSpec.of("test:gift", "test:token", 111, true, false));
                context.registerWorkplace(spec);
                context.eventBus().subscribe(EconomyEvent.class, event -> {});
                assertEquals(111, context.legalTenders().valueOf("test:token"));
                if (fail) throw new IllegalStateException("partial extension");
            }
        };
        assertFalse(MoneteraExtensions.registerProvider(provider, null));
        assertFalse(MoneteraApi.legalTenders().isLegalTender("test:token"));
        assertFalse(MneraRegistryApi.getRegisteredWorkplaces().contains(spec));
        assertFalse(MoneteraApi.eventBus().hasListeners(EconomyEvent.class));
        provider.fail = false;
        assertTrue(MoneteraExtensions.registerProvider(provider, null));
        assertTrue(MoneteraApi.legalTenders().isLegalTender("test:token"));
        assertTrue(MneraRegistryApi.getRegisteredWorkplaces().contains(spec));
        assertTrue(MoneteraApi.eventBus().hasListeners(EconomyEvent.class));
    }
}
