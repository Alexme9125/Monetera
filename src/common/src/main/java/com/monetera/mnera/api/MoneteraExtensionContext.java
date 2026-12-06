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
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.village.WorkplaceSpec;

/**
 * Registration context handed to every {@link MoneteraExtensionProvider} during SPI discovery,
 * exposing all five layers of Monetera's commercial operating system.
 *
 * <p>All entries registered through this context are installed into the persistent SPI/API layer
 * ({@code built-in < SPI/API < datapack < config}) so they survive datapack {@code /reload}
 * lifecycles while still permitting server administrators to customize or override them via
 * datapacks or config files.
 */
public final class MoneteraExtensionContext {

    static final MoneteraExtensionContext GLOBAL = new MoneteraExtensionContext();

    /**
     * Creates a context delegating to Monetera's global Layer 1–5 registries.
     */
    public MoneteraExtensionContext() {
    }

    // ---- Layer 1: Currency Issuance & Legal Tender ----

    /** @return global legal tender registry (UC denominations, notes, bonds, aliases) */
    public LegalTenderRegistry legalTenders() {
        return LegalTenderRegistry.global();
    }

    /** @return global third-party currency exchange provider registry */
    public CurrencyExchangeRegistry currencyExchanges() {
        return CurrencyExchangeRegistry.global();
    }

    /** @return global mint arbitrage precursor and intrinsic value registry */
    public MintArbitrageRegistry mintArbitrage() {
        return MintArbitrageRegistry.global();
    }

    /** @return global primitive minting admission policy registry */
    public PrimitiveMintPolicyRegistry primitiveMintPolicies() {
        return PrimitiveMintPolicyRegistry.global();
    }

    /**
     * Registers a custom {@link MintRecipe} into the persistent SPI/API layer.
     *
     * @param recipe mint recipe
     */
    public void registerMintRecipe(MintRecipe recipe) {
        MneraRegistryApi.registerMintRecipe(recipe);
    }

    // ---- Layer 2: Strong Conservation Ledger & Two-Phase Event Bus ----

    /** @return global account scope registry (personal, company, village, escrow, insurance, etc.) */
    public AccountScopeRegistry accountScopes() {
        return AccountScopeRegistry.global();
    }

    /** @return global two-phase economy event bus */
    public EconomyEventBus eventBus() {
        return EconomyEventBus.global();
    }

    /**
     * Installs a custom {@link CompanyPermissionPolicy} for guild/company RBAC enforcement.
     *
     * @param policy permission policy
     */
    public void setCompanyPermissionPolicy(CompanyPermissionPolicy policy) {
        CompanyPermissionPolicy.Holder.set(policy);
    }

    // ---- Layer 3: Composable Pricing Pipeline & Macro Market Events ----

    /** @return global composable pricing factor pipeline */
    public PricingPipeline pricingPipeline() {
        return PricingPipeline.global();
    }

    /** @return global macro market event pool and active event registry */
    public MacroEventRegistry macroEvents() {
        return MacroEventRegistry.global();
    }

    // ---- Layer 4: Open Commerce, Tags, Milestones & Village Registries ----

    /** @return global open goods category registry */
    public GoodsCategoryRegistry categories() {
        return GoodsCategoryRegistry.global();
    }

    /** @return global item-tag batch trade goods rule registry */
    public TagGoodsRegistry tagGoods() {
        return TagGoodsRegistry.global();
    }

    /** @return global technology milestone & progression gate registry */
    public MilestoneRegistry milestones() {
        return MilestoneRegistry.global();
    }

    /** @return global multi-source order & weight modifier registry */
    public OrderExtensionRegistry orderExtensions() {
        return OrderExtensionRegistry.global();
    }

    /** @return global village expansion project type registry */
    public ProjectTypeRegistry projectTypes() {
        return ProjectTypeRegistry.global();
    }

    /** @return global village biome architectural style registry */
    public BiomeStyleRegistry biomeStyles() {
        return BiomeStyleRegistry.global();
    }

    /** @return global aided workplace archetype registry */
    public WorkplaceArchetypeRegistry workplaceArchetypes() {
        return WorkplaceArchetypeRegistry.global();
    }

    /** @return global village partnership negotiation requirement registry */
    public NegotiationRequirementRegistry negotiationRequirements() {
        return NegotiationRequirementRegistry.global();
    }

    /** @return global Mint and Hub upgrade module registry */
    public HubUpgradeRegistry hubUpgrades() {
        return HubUpgradeRegistry.global();
    }

    /** @return global primitive machine fuel burn-time registry */
    public FuelRegistry fuels() {
        return FuelRegistry.global();
    }

    /**
     * Registers a custom {@link TradeGood} into the persistent SPI/API layer.
     *
     * @param good trade good
     */
    public void registerTradeGood(TradeGood good) {
        MneraRegistryApi.registerTradeGood(good);
    }

    /**
     * Registers a custom aided {@link WorkplaceSpec} into the persistent SPI/API layer.
     *
     * @param spec workplace spec
     */
    public void registerWorkplace(WorkplaceSpec spec) {
        MneraRegistryApi.registerWorkplace(spec);
    }

    /**
     * Registers a priority-ordered {@link MneraRegistryApi.SeasonProvider}.
     *
     * @param providerId unique provider ID
     * @param priority evaluation priority (lower runs first)
     * @param provider season callback
     */
    public void registerSeasonProvider(
            String providerId, int priority, MneraRegistryApi.SeasonProvider provider) {
        MneraRegistryApi.registerSeasonProvider(providerId, priority, provider);
    }

    /**
     * Registers a priority-ordered {@link MneraRegistryApi.IndustrialTierProvider}.
     *
     * @param providerId unique provider ID
     * @param priority evaluation priority (lower runs first)
     * @param provider tier callback
     */
    public void registerIndustrialTierProvider(
            String providerId, int priority, MneraRegistryApi.IndustrialTierProvider provider) {
        MneraRegistryApi.registerIndustrialTierProvider(providerId, priority, provider);
    }

    // ---- Layer 5: Declarative Services & Logistics ----

    /** @return global declarative commercial service module registry */
    public CommercialServiceRegistry services() {
        return CommercialServiceRegistry.global();
    }

    /** @return global logistics provider registry */
    public LogisticsProviderRegistry logistics() {
        return LogisticsProviderRegistry.global();
    }
}
