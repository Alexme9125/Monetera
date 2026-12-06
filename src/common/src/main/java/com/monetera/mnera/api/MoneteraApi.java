package com.monetera.mnera.api;

import com.monetera.mnera.api.commerce.BiomeStyleRegistry;
import com.monetera.mnera.api.commerce.FuelRegistry;
import com.monetera.mnera.api.commerce.GoodsCategoryRegistry;
import com.monetera.mnera.api.commerce.HubUpgradeRegistry;
import com.monetera.mnera.api.commerce.MilestoneRegistry;
import com.monetera.mnera.api.commerce.NegotiationRequirementRegistry;
import com.monetera.mnera.api.commerce.OrderExtensionRegistry;
import com.monetera.mnera.api.commerce.ProjectTypeRegistry;
import com.monetera.mnera.api.commerce.TagGoodsRegistry;
import com.monetera.mnera.api.commerce.WorkplaceArchetypeRegistry;
import com.monetera.mnera.api.currency.CurrencyExchangeRegistry;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.MintArbitrageRegistry;
import com.monetera.mnera.api.currency.PrimitiveMintPolicyRegistry;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.logistics.LogisticsProviderRegistry;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.PricingPipeline;
import com.monetera.mnera.api.service.CommercialServiceRegistry;
import com.monetera.mnera.village.VillageLevelTable;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * Unified pure-Java entry point facade for Monetera ({@code mnera}) 3.0.0's five-layer commercial
 * operating system.
 *
 * <p>Provides single-stop access to every Layer 1–5 registry, SPI extension discovery, datapack
 * {@code /reload} lifecycle cleanup (preserving persistent SPI/API registrations), and complete
 * test-isolation resets.
 */
public final class MoneteraApi {

    /** Canonical Mod ID. */
    public static final String MOD_ID = "mnera";

    /** Commercial Operating System API contract version. */
    public static final String API_VERSION = "3.0.0";

    private MoneteraApi() {
    }

    // ---- SPI Discovery & Lifecycle ----

    /**
     * Triggers idempotent {@link java.util.ServiceLoader} discovery of all
     * {@link MoneteraExtensionProvider}s on the classpath.
     *
     * @return number of newly registered providers
     */
    public static int discoverExtensions() {
        return MoneteraExtensions.discoverOnce();
    }

    /**
     * Triggers idempotent SPI discovery with an explicit error handler.
     *
     * @param errorHandler callback receiving {@code (extensionId, throwable)} on provider failure
     * @return number of newly registered providers
     */
    public static int discoverExtensions(BiConsumer<String, Throwable> errorHandler) {
        return MoneteraExtensions.discoverOnce(errorHandler);
    }

    /**
     * Returns the ordered list of loaded SPI extension IDs.
     *
     * @return unmodifiable list of extension IDs
     */
    public static List<String> loadedExtensionIds() {
        return MoneteraExtensions.loadedExtensionIds();
    }

    /**
     * Returns the shared {@link MoneteraExtensionContext} delegating to all global registries.
     *
     * @return global extension context
     */
    public static MoneteraExtensionContext extensionContext() {
        return MoneteraExtensionContext.GLOBAL;
    }

    // ---- Layer 1: Currency Issuance & Legal Tender ----

    /** @return global {@link LegalTenderRegistry} */
    public static LegalTenderRegistry legalTenders() {
        return LegalTenderRegistry.global();
    }

    /** @return global {@link CurrencyExchangeRegistry} */
    public static CurrencyExchangeRegistry currencyExchanges() {
        return CurrencyExchangeRegistry.global();
    }

    /** @return global {@link MintArbitrageRegistry} */
    public static MintArbitrageRegistry mintArbitrage() {
        return MintArbitrageRegistry.global();
    }

    /** @return global {@link PrimitiveMintPolicyRegistry} */
    public static PrimitiveMintPolicyRegistry primitiveMintPolicies() {
        return PrimitiveMintPolicyRegistry.global();
    }

    // ---- Layer 2: Strong Conservation Ledger & Two-Phase Event Bus ----

    /** @return global {@link AccountScopeRegistry} */
    public static AccountScopeRegistry accountScopes() {
        return AccountScopeRegistry.global();
    }

    /** @return global {@link EconomyEventBus} */
    public static EconomyEventBus eventBus() {
        return EconomyEventBus.global();
    }

    /** @return active global {@link CompanyPermissionPolicy} */
    public static CompanyPermissionPolicy companyPermissionPolicy() {
        return CompanyPermissionPolicy.Holder.get();
    }

    /**
     * Installs a custom global {@link CompanyPermissionPolicy}.
     *
     * @param policy new policy (null resets to default)
     */
    public static void setCompanyPermissionPolicy(CompanyPermissionPolicy policy) {
        CompanyPermissionPolicy.Holder.set(policy);
    }

    // ---- Layer 3: Composable Pricing Pipeline & Macro Market Events ----

    /** @return global {@link PricingPipeline} */
    public static PricingPipeline pricingPipeline() {
        return PricingPipeline.global();
    }

    /** @return global {@link MacroEventRegistry} */
    public static MacroEventRegistry macroEvents() {
        return MacroEventRegistry.global();
    }

    // ---- Layer 4: Open Commerce, Tags, Milestones & Village Registries ----

    /** @return global {@link GoodsCategoryRegistry} */
    public static GoodsCategoryRegistry categories() {
        return GoodsCategoryRegistry.global();
    }

    /** @return global {@link TagGoodsRegistry} */
    public static TagGoodsRegistry tagGoods() {
        return TagGoodsRegistry.global();
    }

    /** @return global {@link MilestoneRegistry} */
    public static MilestoneRegistry milestones() {
        return MilestoneRegistry.global();
    }

    /** @return global {@link OrderExtensionRegistry} */
    public static OrderExtensionRegistry orderExtensions() {
        return OrderExtensionRegistry.global();
    }

    /** @return global {@link ProjectTypeRegistry} */
    public static ProjectTypeRegistry projectTypes() {
        return ProjectTypeRegistry.global();
    }

    /** @return global {@link BiomeStyleRegistry} */
    public static BiomeStyleRegistry biomeStyles() {
        return BiomeStyleRegistry.global();
    }

    /** @return global {@link WorkplaceArchetypeRegistry} */
    public static WorkplaceArchetypeRegistry workplaceArchetypes() {
        return WorkplaceArchetypeRegistry.global();
    }

    /** @return global {@link NegotiationRequirementRegistry} */
    public static NegotiationRequirementRegistry negotiationRequirements() {
        return NegotiationRequirementRegistry.global();
    }

    /** @return global {@link HubUpgradeRegistry} */
    public static HubUpgradeRegistry hubUpgrades() {
        return HubUpgradeRegistry.global();
    }

    /** @return global {@link FuelRegistry} */
    public static FuelRegistry fuels() {
        return FuelRegistry.global();
    }

    /** @return active {@link VillageLevelTable} */
    public static VillageLevelTable villageLevelTable() {
        return VillageLevelTable.active();
    }

    /**
     * Sets the active {@link VillageLevelTable} consumed by village progression, demand generation,
     * expansion planning, and municipal upkeep.
     *
     * @param table active level table (null resets to {@link VillageLevelTable#DEFAULT})
     */
    public static void setVillageLevelTable(VillageLevelTable table) {
        VillageLevelTable.setActive(table);
    }

    // ---- Layer 5: Declarative Services & Logistics ----

    /** @return global {@link CommercialServiceRegistry} */
    public static CommercialServiceRegistry services() {
        return CommercialServiceRegistry.global();
    }

    /** @return global {@link LogisticsProviderRegistry} */
    public static LogisticsProviderRegistry logistics() {
        return LogisticsProviderRegistry.global();
    }

    // ---- Reload & Test Reset ----

    /**
     * Clears reloadable datapack and config layers across all 4-layer registries prior to a
     * server {@code /reload}, while preserving built-in defaults and persistent SPI/API
     * registrations contributed by {@link MoneteraExtensionProvider}s and {@link MneraRegistryApi}.
     */
    public static void clearReloadableDatapackLayers() {
        LegalTenderRegistry.global().clearReloadableLayers();
        MintArbitrageRegistry.global().clearReloadableLayers();
        MacroEventRegistry.global().clearReloadableLayers();
        GoodsCategoryRegistry.global().clearReloadableLayers();
        TagGoodsRegistry.global().clearReloadableLayers();
        MilestoneRegistry.global().clearReloadableLayers();
        NegotiationRequirementRegistry.global().clearReloadableLayers();
        HubUpgradeRegistry.global().clearReloadableLayers();
        FuelRegistry.global().clearReloadableLayers();
        VillageLevelTable.resetActive();
    }

    /**
     * Completely resets all global registries, event listeners, SPI discovery state, and active
     * policies back to clean built-in defaults. Intended exclusively for unit test isolation.
     */
    public static void resetAllForTest() {
        MoneteraExtensions.resetForTest();
        MneraRegistryApi.reset();
        LegalTenderRegistry.global().resetToBuiltIn();
        CurrencyExchangeRegistry.global().clear();
        MintArbitrageRegistry.global().resetToBuiltIn();
        PrimitiveMintPolicyRegistry.global().clear();
        AccountScopeRegistry.global().resetToBuiltIn();
        EconomyEventBus.global().clear();
        CompanyPermissionPolicy.Holder.reset();
        PricingPipeline.global().resetToBuiltIn();
        MacroEventRegistry.global().resetToBuiltIn();
        GoodsCategoryRegistry.global().resetToBuiltIn();
        TagGoodsRegistry.global().resetToBuiltIn();
        MilestoneRegistry.global().resetToBuiltIn();
        OrderExtensionRegistry.global().clear();
        ProjectTypeRegistry.global().resetToBuiltIn();
        BiomeStyleRegistry.global().resetToBuiltIn();
        WorkplaceArchetypeRegistry.global().resetToBuiltIn();
        NegotiationRequirementRegistry.global().resetToBuiltIn();
        HubUpgradeRegistry.global().resetToBuiltIn();
        FuelRegistry.global().resetToBuiltIn();
        VillageLevelTable.resetActive();
        CommercialServiceRegistry.global().clear();
        LogisticsProviderRegistry.global().clear();
    }
}
