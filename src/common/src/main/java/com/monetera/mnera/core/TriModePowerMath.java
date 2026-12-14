package com.monetera.mnera.core;

import com.monetera.mnera.api.commerce.FuelRegistry;
import com.monetera.mnera.api.commerce.HubUpgradeRegistry;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java energy and fuel math for the Primitive Minting Machine (burnable fuel only),
 * the pure-electric Industrial Minting Machine (FE + battery discharge only),
 * the Industrial ATM (FE + solid fuel fallback), and the Communication Terminal.
 */
public final class TriModePowerMath {

    /** Primitive Minting Machine duration multiplier relative to Industrial Mint base ticks (1.5x slower). */
    public static final double PRIMITIVE_MINT_TIME_MULTIPLIER = 1.5;

    /**
     * The electric Industrial Minting Machine ({@code mnera:mint_machine}) is pure electric
     * (Forge/NeoForge FE, and electric battery discharge only) and does NOT burn solid coal/fuel.
     */
    public static final boolean MINT_ACCEPTS_SOLID_FUEL = false;

    /** Base Industrial Minting Machine energy buffer in FE (64,000 FE). */
    public static final int MINT_BASE_CAPACITY_FE = 64_000;

    /** Base Industrial Minting Machine input limit in FE/t (128 FE/t). */
    public static final int MINT_BASE_MAX_INPUT_FE_PER_TICK = 128;

    /** Vanilla solid fuel burn rate in FE/t for the Industrial ATM standalone fuel fallback. */
    public static final int FUEL_BURN_RATE_FE_PER_TICK = 64;

    /** Capacity bonus per Energy Storage Upgrade in FE. */
    public static final int ENERGY_STORAGE_UPGRADE_BONUS_FE = 40_000;

    /** Duration multiplier per Overclocker Upgrade (0.70x per upgrade). */
    public static final double OVERCLOCKER_TIME_MULTIPLIER = 0.70;

    /** Energy-per-tick multiplier per Overclocker Upgrade (1.60x per upgrade). */
    public static final double OVERCLOCKER_POWER_MULTIPLIER = 1.60;

    /** Maximum number of effective I/O upgrades. */
    public static final int MAX_TRANSFORMER_UPGRADES = 4;

    /** Maximum effective overclocker upgrades applied in duration/energy scaling (prevents exponential int overflow). */
    public static final int MAX_OVERCLOCKER_UPGRADES = 16;

    /** Maximum effective energy storage upgrades applied in capacity calculation (prevents int overflow). */
    public static final int MAX_ENERGY_STORAGE_UPGRADES = 64;

    /** Base ATM energy buffer in FE (64,000 FE). */
    public static final int ATM_BASE_CAPACITY_FE = 64_000;

    /** Base ATM input limit in FE/t. */
    public static final int ATM_BASE_MAX_INPUT_FE_PER_TICK = 128;

    /** Communication Terminal maximum internal charge in FE (80,000 FE). */
    public static final int TERMINAL_MAX_CAPACITY_FE = 80_000;

    /** Communication Terminal maximum charge transfer rate in FE/t. */
    public static final int TERMINAL_CHARGE_RATE_FE_PER_TICK = 512;

    /** Energy cost to open the remote village terminal screen. */
    public static final int TERMINAL_COST_OPEN_FE = 80;

    /** Energy cost to execute a remote buy/sell trade. */
    public static final int TERMINAL_COST_TRADE_FE = 200;

    /** Energy cost to trigger a remote village upgrade or expansion. */
    public static final int TERMINAL_COST_UPGRADE_OR_EXPANSION_FE = 400;

    private TriModePowerMath() {
    }

    /**
     * Actions performed on a {@code mnera:comm_terminal} with fixed FE costs.
     */
    public enum TerminalAction {
        OPEN_REMOTE_UI(TERMINAL_COST_OPEN_FE),
        REMOTE_TRADE(TERMINAL_COST_TRADE_FE),
        REMOTE_UPGRADE_OR_EXPANSION(TERMINAL_COST_UPGRADE_OR_EXPANSION_FE);

        private final int costFe;

        TerminalAction(int costFe) {
            this.costFe = costFe;
        }

        /**
         * Returns the FE cost of executing this action.
         *
         * @return cost in FE
         */
        public int costFe() {
            return costFe;
        }

    }

    /**
     * Snapshot of computed Minting Machine upgrade capabilities.
     *
     * @param overclockerCount number of installed overclocker upgrades
     * @param transformerCount number of installed transformer upgrades
     * @param energyStorageCount number of installed energy storage upgrades
     * @param maxCapacityFe resulting energy buffer capacity in FE
     * @param maxInputFePerTick resulting max input rate in FE/t
     */
    public record MintUpgradeStats(
            int overclockerCount,
            int transformerCount,
            int energyStorageCount,
            int maxCapacityFe,
            int maxInputFePerTick
    ) {
    }

    /**
     * Computes Minting Machine capacity and input rate from installed upgrades.
     *
     * @param overclockers count of overclocker upgrades (clamped >= 0)
     * @param transformers count of transformer upgrades (clamped >= 0)
     * @param energyStorages count of energy storage upgrades (clamped >= 0)
     * @return computed upgrade statistics
     */
    public static MintUpgradeStats computeMintUpgradeStats(int overclockers, int transformers, int energyStorages) {
        int oc = Math.min(MAX_OVERCLOCKER_UPGRADES, Math.max(0, overclockers));
        int tf = Math.max(0, transformers);
        int es = Math.min(MAX_ENERGY_STORAGE_UPGRADES, Math.max(0, energyStorages));
        int capacity = MINT_BASE_CAPACITY_FE + es * ENERGY_STORAGE_UPGRADE_BONUS_FE;
        int ioCount = Math.min(tf, MAX_TRANSFORMER_UPGRADES);
        int maxInput = MINT_BASE_MAX_INPUT_FE_PER_TICK * (1 << (2 * ioCount));
        return new MintUpgradeStats(oc, ioCount, es, capacity, maxInput);
    }

    /**
     * Computes the effective minting duration in ticks after applying overclocker upgrades.
     *
     * @param baseTicks base recipe duration in ticks (must be >= 1)
     * @param overclockers number of installed overclocker upgrades
     * @return effective tick duration (at least 1)
     */
    public static int effectiveMintDurationTicks(int baseTicks, int overclockers) {
        int safeBase = Math.max(1, baseTicks);
        int oc = Math.min(MAX_OVERCLOCKER_UPGRADES, Math.max(0, overclockers));
        if (oc == 0) {
            return safeBase;
        }
        double scaled = safeBase * Math.pow(OVERCLOCKER_TIME_MULTIPLIER, oc);
        return Math.max(1, (int) Math.round(scaled));
    }

    /**
     * Computes the effective energy draw per tick (FE/t) for a mint recipe with overclockers.
     *
     * @param baseEnergyFe base total recipe energy in FE
     * @param baseTicks base recipe duration in ticks
     * @param overclockers number of installed overclocker upgrades
     * @return FE consumed per active tick (at least 1)
     */
    public static int effectiveMintFePerTick(int baseEnergyFe, int baseTicks, int overclockers) {
        int safeEnergy = Math.max(1, baseEnergyFe);
        int safeTicks = Math.max(1, baseTicks);
        int oc = Math.min(MAX_OVERCLOCKER_UPGRADES, Math.max(0, overclockers));
        double basePerTick = (double) safeEnergy / safeTicks;
        double scaled = basePerTick * Math.pow(OVERCLOCKER_POWER_MULTIPLIER, oc);
        if (!Double.isFinite(scaled) || scaled >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Mint draw exceeds the supported FE/t range");
        }
        return Math.max(1, (int) Math.ceil(scaled));
    }

    /** Spreads the configured total over the actual minting duration, including the final remainder. */
    public static int mintCharge(int baseEnergyFe, int baseTicks, int overclockers, int progress) {
        int duration = effectiveMintDurationTicks(baseTicks, overclockers);
        long total = effectiveMintTotalFe(baseEnergyFe, baseTicks, overclockers);
        long charge = total / duration + (progress < total % duration ? 1 : 0);
        return Math.toIntExact(charge);
    }

    /**
     * Computes the effective total FE cost of a mint recipe with overclockers.
     * Never drops below {@code baseEnergyFe}.
     *
     * @param baseEnergyFe base total recipe energy in FE
     * @param baseTicks base recipe duration in ticks
     * @param overclockers number of installed overclocker upgrades
     * @return effective total FE required
     */
    public static long effectiveMintTotalFe(int baseEnergyFe, int baseTicks, int overclockers) {
        int safeEnergy = Math.max(1, baseEnergyFe);
        int oc = Math.min(MAX_OVERCLOCKER_UPGRADES, Math.max(0, overclockers));
        if (oc == 0) {
            return safeEnergy;
        }
        int ticks = effectiveMintDurationTicks(baseTicks, oc);
        int perTick = effectiveMintFePerTick(safeEnergy, baseTicks, oc);
        long product = (long) ticks * (long) perTick;
        return Math.max(safeEnergy, product);
    }

    /**
     * Computes the minting duration in ticks for {@code mnera:primitive_mint_machine}
     * ({@code ceil(recipe.durationTicks() * 1.5)}).
     *
     * @param recipe primitive-allowed mint recipe
     * @return primitive minting duration in ticks (>= 1)
     */
    public static int primitiveMintDurationTicks(MintRecipe recipe) {
        Objects.requireNonNull(recipe, "recipe must not be null");
        return primitiveMintDurationTicks(recipe.durationTicks());
    }

    /**
     * Computes the primitive minting duration in ticks for a given base recipe duration
     * ({@code ceil(baseTicks * 1.5)}).
     *
     * @param baseTicks base Industrial Mint duration in ticks
     * @return primitive minting duration in ticks (>= 1)
     */
    public static int primitiveMintDurationTicks(int baseTicks) {
        return Math.max(1, (int) Math.ceil(Math.max(1, baseTicks) * PRIMITIVE_MINT_TIME_MULTIPLIER));
    }

    /**
     * Returns standard furnace burn duration in ticks for {@code mnera:primitive_mint_machine}
     * (Coal = 1600, Charcoal = 1600, Coal Block = 16000, Blaze Rod = 2400, Planks/Logs/Wood = 300,
     * Stick = 100), or {@code 0} if not a burnable primitive fuel.
     *
     * @param itemId item identifier
     * @return burn time in ticks, or {@code 0}
     */
    public static int primitiveBurnTicks(String itemId) {
        return primitiveBurnTicks(itemId, null);
    }

    /**
     * Returns furnace burn duration in ticks for {@code mnera:primitive_mint_machine} backed by
     * {@link FuelRegistry#global()}, supporting custom registered items and tags.
     *
     * @param itemId item identifier
     * @param tagMatcher optional platform tag matcher (nullable)
     * @return burn time in ticks, or {@code 0}
     */
    public static int primitiveBurnTicks(String itemId, MintIngredient.TagMatcher tagMatcher) {
        return FuelRegistry.global().getPrimitiveBurnTicks(itemId, tagMatcher);
    }

    /**
     * Checks whether the given item ID is a burnable fuel for {@code mnera:primitive_mint_machine}.
     *
     * @param itemId item identifier
     * @return {@code true} if burnable in the Primitive Minting Machine
     */
    public static boolean isPrimitiveFuelItem(String itemId) {
        return primitiveBurnTicks(itemId, null) > 0;
    }

    /**
     * Returns the Primitive Minting Machine exact-item fuel burn-tick lookup table from {@link FuelRegistry}.
     *
     * @return read-only fuel burn-tick map
     */
    public static Map<String, Integer> primitiveFuelTable() {
        return FuelRegistry.global().exactFuelTable(FuelRegistry.FuelTarget.PRIMITIVE_MINT_TICKS);
    }

    /**
     * Returns whether the electric Industrial Minting Machine ({@code mnera:mint_machine})
     * accepts solid burnable fuel in slot 3. Always {@code false}: slot 3 is battery-discharge only.
     *
     * @return {@code false}
     */
    public static boolean mintAcceptsSolidFuel() {
        return MINT_ACCEPTS_SOLID_FUEL;
    }

    /**
     * Computes how many FE can be discharged in a single tick from an electric battery
     * (battery or FE energy item) into the pure-electric Industrial Minting Machine buffer.
     *
     * @param batteryAvailableFe energy currently stored in battery in FE
     * @param machineStoredFe current FE stored in the Industrial Minting Machine
     * @param machineCapacityFe maximum FE capacity of the Industrial Minting Machine
     * @param maxDischargeRateFePerTick maximum discharge rate in FE/t
     * @return FE transferred from battery to machine this tick (>= 0)
     */
    public static long computeBatteryDischargeTransferFe(
            long batteryAvailableFe,
            long machineStoredFe,
            long machineCapacityFe,
            long maxDischargeRateFePerTick
    ) {
        return computeChargeTransferFe(batteryAvailableFe, machineStoredFe, machineCapacityFe, maxDischargeRateFePerTick);
    }

    /**
     * Returns the read-only standalone Vanilla fuel energy table (item ID -> FE yield)
     * used by the Industrial ATM ({@code mnera:atm_machine}) fallback fuel slot.
     *
     * @return fuel yield table in FE
     */
    public static Map<String, Integer> vanillaFuelTable() {
        return FuelRegistry.global().exactFuelTable(FuelRegistry.FuelTarget.ATM_AUXILIARY_FE);
    }

    /**
     * Returns the FE yield of a standalone ATM fuel item, or {@code 0} if not a supported fuel.
     *
     * @param itemId item identifier
     * @return FE yield, or {@code 0}
     */
    public static int getFuelEnergyFe(String itemId) {
        return getFuelEnergyFe(itemId, null);
    }

    /**
     * Returns the FE yield of a standalone ATM fuel item from {@link FuelRegistry#global()},
     * checking exact item IDs first and falling back to registered fuel tags.
     *
     * @param itemId item identifier
     * @param tagMatcher optional platform tag matcher (may be {@code null})
     * @return FE yield, or {@code 0}
     */
    public static int getFuelEnergyFe(String itemId, MintIngredient.TagMatcher tagMatcher) {
        return FuelRegistry.global().getAtmFuelEnergyFe(itemId, tagMatcher);
    }

    /**
     * Checks whether the given item ID is a supported standalone ATM fuel item.
     *
     * @param itemId item identifier
     * @return {@code true} if burnable in the Industrial ATM auxiliary fuel slot
     */
    public static boolean isFuelItem(String itemId) {
        return getFuelEnergyFe(itemId, null) > 0;
    }

    /**
     * Checks whether the given item ID is a supported standalone ATM fuel item using exact IDs
     * and standard common fuel tags.
     *
     * @param itemId item identifier
     * @param tagMatcher optional platform tag matcher (may be {@code null})
     * @return {@code true} if burnable in the Industrial ATM auxiliary fuel slot
     */
    public static boolean isFuelItem(String itemId, MintIngredient.TagMatcher tagMatcher) {
        return getFuelEnergyFe(itemId, tagMatcher) > 0;
    }

    /**
     * Checks whether an item ID is an accepted upgrade for {@code mnera:mint_machine}
     * via {@link HubUpgradeRegistry#global()}.
     *
     * @param itemId item identifier
     * @return {@code true} if valid Minting Machine upgrade
     */
    public static boolean isSupportedMintUpgrade(String itemId) {
        return isSupportedMintUpgrade(itemId, null);
    }

    /**
     * Tag-aware check for accepted {@code mnera:mint_machine} upgrades via {@link HubUpgradeRegistry#global()}.
     *
     * @param itemId item identifier
     * @param tagMatcher optional platform tag matcher (nullable)
     * @return {@code true} if valid Minting Machine upgrade
     */
    public static boolean isSupportedMintUpgrade(String itemId, MintIngredient.TagMatcher tagMatcher) {
        return HubUpgradeRegistry.global().isSupported(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, itemId, tagMatcher);
    }

    /**
     * Checks whether an item ID is an accepted upgrade for {@code mnera:cooperation_hub}
     * via {@link HubUpgradeRegistry#global()}.
     *
     * @param itemId item identifier
     * @return {@code true} if valid Cooperation Hub upgrade
     */
    public static boolean isSupportedHubUpgrade(String itemId) {
        return isSupportedHubUpgrade(itemId, null);
    }

    /**
     * Tag-aware check for accepted {@code mnera:cooperation_hub} upgrades via {@link HubUpgradeRegistry#global()}.
     *
     * @param itemId item identifier
     * @param tagMatcher optional platform tag matcher (nullable)
     * @return {@code true} if valid Cooperation Hub upgrade
     */
    public static boolean isSupportedHubUpgrade(String itemId, MintIngredient.TagMatcher tagMatcher) {
        return HubUpgradeRegistry.global().isSupported(HubUpgradeRegistry.MachineTarget.COOPERATION_HUB, itemId, tagMatcher);
    }

    /**
     * Checks whether {@code itemId} provides the chunk-loading role for {@code mnera:cooperation_hub}.
     *
     * @param itemId item identifier
     * @return {@code true} if chunk-loader upgrade
     */
    public static boolean isHubChunkLoaderUpgrade(String itemId) {
        return isHubChunkLoaderUpgrade(itemId, null);
    }

    /**
     * Checks whether {@code itemId} provides the chunk-loading role for {@code mnera:cooperation_hub}
     * (covering {@code trera:chunk_loading_upgrade}, {@code #mnera:hub_chunk_loader_upgrades},
     * and any SPI/datapack chunk-loader upgrade).
     *
     * @param itemId item identifier
     * @param tagMatcher optional platform tag matcher (nullable)
     * @return {@code true} if chunk-loader upgrade
     */
    public static boolean isHubChunkLoaderUpgrade(String itemId, MintIngredient.TagMatcher tagMatcher) {
        return HubUpgradeRegistry.global().hasRole(
                HubUpgradeRegistry.MachineTarget.COOPERATION_HUB,
                HubUpgradeRegistry.UpgradeRole.CHUNK_LOADER,
                itemId,
                tagMatcher);
    }

    /**
     * Computes how many FE can be transferred in a single tick from a machine/charger
     * to a rechargeable item (such as {@code mnera:comm_terminal}).
     *
     * @param sourceAvailableFe available FE in source buffer
     * @param targetStoredFe current FE stored in target device
     * @param targetCapacityFe max FE capacity of target device
     * @param maxRateFePerTick max charge rate in FE/t
     * @return FE amount to transfer this tick (>= 0)
     */
    public static long computeChargeTransferFe(
            long sourceAvailableFe,
            long targetStoredFe,
            long targetCapacityFe,
            long maxRateFePerTick
    ) {
        if (sourceAvailableFe <= 0L || maxRateFePerTick <= 0L || targetStoredFe >= targetCapacityFe) {
            return 0L;
        }
        long space = targetCapacityFe - targetStoredFe;
        return Math.min(sourceAvailableFe, Math.min(space, maxRateFePerTick));
    }

    /**
     * Checks whether a Communication Terminal with {@code storedFe} can execute {@code action}.
     *
     * @param storedFe current stored FE
     * @param action terminal action
     * @return {@code true} if stored charge covers the action cost
     */
    public static boolean canAffordTerminalAction(long storedFe, TerminalAction action) {
        return action != null && storedFe >= action.costFe();
    }

    /**
     * Deducts a Communication Terminal action's FE cost if sufficient energy exists.
     *
     * @param storedFe current stored FE
     * @param action terminal action
     * @return remaining FE after deduction, or {@code -1} if insufficient energy
     */
    public static long consumeTerminalAction(long storedFe, TerminalAction action) {
        if (!canAffordTerminalAction(storedFe, action)) {
            return -1L;
        }
        return storedFe - action.costFe();
    }

    /**
     * Computes the fraction of fuel FE to generate in one tick while burning a solid fuel buffer.
     *
     * @param remainingFuelFe remaining FE in active fuel burn buffer
     * @param machineStoredFe current FE stored in machine
     * @param machineCapacityFe max FE capacity of machine
     * @return FE generated this tick (>= 0)
     */
    public static int computeFuelTickGenerationFe(int remainingFuelFe, int machineStoredFe, int machineCapacityFe) {
        if (remainingFuelFe <= 0 || machineStoredFe >= machineCapacityFe) {
            return 0;
        }
        int space = machineCapacityFe - machineStoredFe;
        return Math.min(remainingFuelFe, Math.min(space, FUEL_BURN_RATE_FE_PER_TICK));
    }
}
