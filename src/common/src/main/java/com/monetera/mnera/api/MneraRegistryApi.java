package com.monetera.mnera.api;

import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.village.WorkplaceSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Public stable Java extension API for Monetera ({@code mnera}).
 *
 * <p>Allows third-party mods and integration bridges to programmatically register:
 * <ul>
 *   <li>Custom {@link TradeGood} catalog entries (including modded crops and fine foods)</li>
 *   <li>Custom {@link MintRecipe} metal/alloy minting recipes</li>
 *   <li>Custom {@link WorkplaceSpec} aided villager workplaces</li>
 *   <li>Priority-ordered {@link SeasonProvider} callbacks (e.g. Serene Seasons, Ecliptic Seasons, or custom calendars)</li>
 *   <li>Priority-ordered {@link IndustrialTierProvider} callbacks for modded technology progression detection</li>
 * </ul>
 *
 * <p>All methods are thread-safe and depend solely on pure Java 17 types. Registrations made here
 * reside in the persistent SPI/API layer ({@code built-in < SPI/API < datapack < config}) so they
 * survive datapack {@code /reload} cycles while remaining overridable by server administrators.
 */
public final class MneraRegistryApi {

    /**
     * Callback resolving the current agricultural {@link Season} for a Minecraft dimension ID
     * (such as {@code "minecraft:overworld"}).
     */
    @FunctionalInterface
    public interface SeasonProvider {
        /**
         * Returns the active season for {@code dimensionId}, or {@link Season#NONE} if inactive/unhandled.
         *
         * @param dimensionId dimension registry key
         * @return current {@link Season} (never {@code null}; {@code null} is treated as {@link Season#NONE})
         */
        Season currentSeason(String dimensionId);
    }

    /**
     * Callback detecting what {@link IndustrialTier} is unlocked by owning, crafting,
     * or placing a specific item or block registry ID.
     */
    @FunctionalInterface
    public interface IndustrialTierProvider {
        /**
         * Returns the unlocked {@link IndustrialTier} for {@code itemId}, or {@link IndustrialTier#TIER_0}
         * if this provider does not recognize the item as a progression milestone.
         *
         * @param itemId lowercase item or block registry ID
         * @param mheraLoaded whether Machinera ({@code mhera}) is loaded
         * @return detected tier (never {@code null}; {@code null} is treated as {@link IndustrialTier#TIER_0})
         */
        IndustrialTier detectTier(String itemId, boolean mheraLoaded);
    }

    private record OrderedProvider<T>(String id, int priority, long sequence, T provider) {
    }

    private static final Comparator<OrderedProvider<?>> ORDERED_COMPARATOR = Comparator
            .<OrderedProvider<?>>comparingInt(OrderedProvider::priority)
            .thenComparingLong(OrderedProvider::sequence)
            .thenComparing(OrderedProvider::id);

    private static final AtomicLong SEQUENCE = new AtomicLong(0L);
    private record RegisteredGood(TradeGood good, String origin) {}

    private static final Map<String, RegisteredGood> CUSTOM_GOODS = new ConcurrentHashMap<>();
    private static final Map<String, MintRecipe> CUSTOM_MINT_RECIPES = new ConcurrentHashMap<>();
    private static final Map<String, WorkplaceSpec> CUSTOM_WORKPLACES = new ConcurrentHashMap<>();

    private static final Object SEASON_LOCK = new Object();
    private static final Map<String, OrderedProvider<SeasonProvider>> SEASON_PROVIDER_MAP = new LinkedHashMap<>();
    private static volatile List<OrderedProvider<SeasonProvider>> SEASON_PROVIDERS_SORTED = List.of();

    private static final Object TIER_LOCK = new Object();
    private static final Map<String, OrderedProvider<IndustrialTierProvider>> TIER_PROVIDER_MAP = new LinkedHashMap<>();
    private static volatile List<OrderedProvider<IndustrialTierProvider>> TIER_PROVIDERS_SORTED = List.of();

    private MneraRegistryApi() {
    }

    /**
     * Registers or replaces a custom {@link TradeGood} that will automatically be merged
     * into {@link com.monetera.mnera.core.GoodsCatalog} ({@code getById}, {@code findByItemId},
     * {@code allGoods}, and {@code getAvailableGoods}).
     *
     * @param good trade good definition
     */
    public static void registerTradeGood(TradeGood good) {
        Objects.requireNonNull(good, "good must not be null");
        customGoods().put(good.id(), new RegisteredGood(good, MoneteraExtensions.registrationSource()));
    }

    /** Returns the live API entry without copying the entire catalog for each inventory slot. */
    public static TradeGood registeredTradeGood(String id) {
        RegisteredGood entry = id == null ? null : customGoods().get(id);
        return entry == null ? null : entry.good();
    }

    /** Provider ID of the current API entry, or an empty string when no such registration exists. */
    public static String tradeGoodSource(String id) {
        RegisteredGood entry = id == null ? null : customGoods().get(id);
        return entry == null ? "" : entry.origin();
    }

    /**
     * Unregisters a previously registered custom {@link TradeGood} by ID.
     *
     * @param goodId trade good ID
     * @return {@code true} if removed
     */
    public static boolean unregisterTradeGood(String goodId) {
        return goodId != null && customGoods().remove(goodId) != null;
    }

    /**
     * Returns a snapshot of all custom trade goods registered via this API.
     *
     * @return unmodifiable list of custom trade goods
     */
    public static List<TradeGood> getRegisteredTradeGoods() {
        return customGoods().values().stream().map(RegisteredGood::good).toList();
    }

    /**
     * Registers or replaces a custom {@link MintRecipe} that will automatically be visible
     * to {@link com.monetera.mnera.core.MintRecipeRegistry}.
     *
     * @param recipe minting recipe definition
     */
    public static void registerMintRecipe(MintRecipe recipe) {
        Objects.requireNonNull(recipe, "recipe must not be null");
        customMintRecipes().put(recipe.id(), recipe);
    }

    /**
     * Unregisters a previously registered custom {@link MintRecipe} by ID.
     *
     * @param recipeId minting recipe ID
     * @return {@code true} if removed
     */
    public static boolean unregisterMintRecipe(String recipeId) {
        return recipeId != null && customMintRecipes().remove(recipeId) != null;
    }

    /**
     * Returns a snapshot of all custom mint recipes registered via this API.
     *
     * @return unmodifiable list of custom mint recipes
     */
    public static List<MintRecipe> getRegisteredMintRecipes() {
        return Collections.unmodifiableList(new ArrayList<>(customMintRecipes().values()));
    }

    /**
     * Registers a named {@link SeasonProvider} callback at default priority {@code 0}.
     *
     * @param providerId unique provider identifier (e.g. {@code "sereneseasons"})
     * @param provider season provider callback
     */
    public static void registerSeasonProvider(String providerId, SeasonProvider provider) {
        registerSeasonProvider(providerId, 0, provider);
    }

    /**
     * Registers a named {@link SeasonProvider} callback with an explicit deterministic priority
     * (lower values are consulted earlier; ties break deterministically by registration order).
     *
     * @param providerId unique provider identifier
     * @param priority evaluation priority (lower runs first)
     * @param provider season provider callback
     */
    public static void registerSeasonProvider(String providerId, int priority, SeasonProvider provider) {
        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("providerId must not be blank");
        }
        Objects.requireNonNull(provider, "provider must not be null");
        String norm = providerId.trim();
        synchronized (SEASON_LOCK) {
            seasonProviderMap().put(
                    norm, new OrderedProvider<>(norm, priority, SEQUENCE.incrementAndGet(), provider));
            RegistrationBatch.publish(MneraRegistryApi::rebuildSeasonSnapshot);
        }
    }

    /**
     * Unregisters a {@link SeasonProvider} by identifier.
     *
     * @param providerId provider identifier
     * @return {@code true} if removed
     */
    public static boolean unregisterSeasonProvider(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return false;
        }
        synchronized (SEASON_LOCK) {
            boolean removed = seasonProviderMap().remove(providerId.trim()) != null;
            if (removed) {
                RegistrationBatch.publish(MneraRegistryApi::rebuildSeasonSnapshot);
            }
            return removed;
        }
    }

    /**
     * Returns registered {@link SeasonProvider} IDs in deterministic evaluation priority order.
     *
     * @return unmodifiable ordered list of provider IDs
     */
    public static List<String> getRegisteredSeasonProviderIds() {
        List<OrderedProvider<SeasonProvider>> snap = SEASON_PROVIDERS_SORTED;
        List<String> ids = new ArrayList<>(snap.size());
        for (OrderedProvider<SeasonProvider> entry : snap) {
            ids.add(entry.id());
        }
        return Collections.unmodifiableList(ids);
    }

    /**
     * Resolves the current {@link Season} for {@code dimensionId} by consulting all registered
     * {@link SeasonProvider}s in deterministic ascending priority order and returning the first
     * active (non-{@link Season#NONE}) season.
     *
     * @param dimensionId dimension registry key (e.g. {@code "minecraft:overworld"})
     * @return active season, or {@link Season#NONE} if no provider reports one
     */
    public static Season resolveSeason(String dimensionId) {
        for (OrderedProvider<SeasonProvider> entry : SEASON_PROVIDERS_SORTED) {
            Season season = entry.provider().currentSeason(dimensionId);
            if (season != null && season.isActive()) {
                return season;
            }
        }
        return Season.NONE;
    }

    /**
     * Registers a named {@link IndustrialTierProvider} callback at default priority {@code 0}.
     *
     * @param providerId unique provider identifier (e.g. {@code "mekanism"})
     * @param provider tier provider callback
     */
    public static void registerIndustrialTierProvider(String providerId, IndustrialTierProvider provider) {
        registerIndustrialTierProvider(providerId, 0, provider);
    }

    /**
     * Registers a named {@link IndustrialTierProvider} callback with an explicit deterministic
     * priority (lower values execute earlier).
     *
     * @param providerId unique provider identifier
     * @param priority evaluation priority (lower runs first)
     * @param provider tier provider callback
     */
    public static void registerIndustrialTierProvider(
            String providerId, int priority, IndustrialTierProvider provider) {
        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("providerId must not be blank");
        }
        Objects.requireNonNull(provider, "provider must not be null");
        String norm = providerId.trim();
        synchronized (TIER_LOCK) {
            tierProviderMap().put(
                    norm, new OrderedProvider<>(norm, priority, SEQUENCE.incrementAndGet(), provider));
            RegistrationBatch.publish(MneraRegistryApi::rebuildTierSnapshot);
        }
    }

    /**
     * Unregisters an {@link IndustrialTierProvider} by identifier.
     *
     * @param providerId provider identifier
     * @return {@code true} if removed
     */
    public static boolean unregisterIndustrialTierProvider(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return false;
        }
        synchronized (TIER_LOCK) {
            boolean removed = tierProviderMap().remove(providerId.trim()) != null;
            if (removed) {
                RegistrationBatch.publish(MneraRegistryApi::rebuildTierSnapshot);
            }
            return removed;
        }
    }

    /**
     * Returns registered {@link IndustrialTierProvider} IDs in deterministic evaluation priority order.
     *
     * @return unmodifiable ordered list of provider IDs
     */
    public static List<String> getRegisteredIndustrialTierProviderIds() {
        List<OrderedProvider<IndustrialTierProvider>> snap = TIER_PROVIDERS_SORTED;
        List<String> ids = new ArrayList<>(snap.size());
        for (OrderedProvider<IndustrialTierProvider> entry : snap) {
            ids.add(entry.id());
        }
        return Collections.unmodifiableList(ids);
    }

    /**
     * Resolves the highest {@link IndustrialTier} reported across all registered
     * {@link IndustrialTierProvider}s in deterministic priority order for the given item/block ID.
     *
     * @param itemId item or block registry ID
     * @param mheraLoaded whether Machinera ({@code mhera}) is installed
     * @return highest tier reported, or {@link IndustrialTier#TIER_0}
     */
    public static IndustrialTier resolveIndustrialTier(String itemId, boolean mheraLoaded) {
        IndustrialTier best = IndustrialTier.TIER_0;
        for (OrderedProvider<IndustrialTierProvider> entry : TIER_PROVIDERS_SORTED) {
            IndustrialTier detected = entry.provider().detectTier(itemId, mheraLoaded);
            if (detected != null && detected.level() > best.level()) {
                best = detected;
            }
        }
        return best;
    }

    /**
     * Registers or replaces a custom aided {@link WorkplaceSpec} that will automatically be merged
     * into {@link com.monetera.mnera.village.WorkplaceCatalog}.
     *
     * @param spec workplace definition
     */
    public static void registerWorkplace(WorkplaceSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        customWorkplaces().put(spec.professionId(), spec);
    }

    /**
     * Unregisters a previously registered custom {@link WorkplaceSpec} by profession ID.
     *
     * @param professionId villager profession ID
     * @return {@code true} if removed
     */
    public static boolean unregisterWorkplace(String professionId) {
        if (professionId == null || professionId.isBlank()) {
            return false;
        }
        return customWorkplaces().remove(professionId.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Returns a snapshot of all custom workplaces registered via this API.
     *
     * @return unmodifiable list of custom workplace specs
     */
    public static List<WorkplaceSpec> getRegisteredWorkplaces() {
        return Collections.unmodifiableList(new ArrayList<>(customWorkplaces().values()));
    }

    /**
     * Clears all API-registered entries. Intended for test isolation and full lifecycle resets.
     */
    public static void reset() {
        customGoods().clear();
        customMintRecipes().clear();
        customWorkplaces().clear();
        synchronized (SEASON_LOCK) {
            seasonProviderMap().clear();
            SEASON_PROVIDERS_SORTED = List.of();
        }
        synchronized (TIER_LOCK) {
            tierProviderMap().clear();
            TIER_PROVIDERS_SORTED = List.of();
        }
    }

    private static void rebuildSeasonSnapshot() {
        List<OrderedProvider<SeasonProvider>> sorted = new ArrayList<>(seasonProviderMap().values());
        sorted.sort(ORDERED_COMPARATOR);
        SEASON_PROVIDERS_SORTED = Collections.unmodifiableList(sorted);
    }

    private static void rebuildTierSnapshot() {
        List<OrderedProvider<IndustrialTierProvider>> sorted = new ArrayList<>(tierProviderMap().values());
        sorted.sort(ORDERED_COMPARATOR);
        TIER_PROVIDERS_SORTED = Collections.unmodifiableList(sorted);
    }

    private static Map<String, RegisteredGood> customGoods() {
        return RegistrationBatch.view(MneraRegistryApi.class, CUSTOM_GOODS);
    }

    private static Map<String, MintRecipe> customMintRecipes() {
        return RegistrationBatch.view(MneraRegistryApi.class, CUSTOM_MINT_RECIPES);
    }

    private static Map<String, WorkplaceSpec> customWorkplaces() {
        return RegistrationBatch.view(MneraRegistryApi.class, CUSTOM_WORKPLACES);
    }

    private static Map<String, OrderedProvider<SeasonProvider>> seasonProviderMap() {
        return RegistrationBatch.view(SEASON_LOCK, SEASON_PROVIDER_MAP);
    }

    private static Map<String, OrderedProvider<IndustrialTierProvider>> tierProviderMap() {
        return RegistrationBatch.view(TIER_LOCK, TIER_PROVIDER_MAP);
    }
}
