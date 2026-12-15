package com.monetera.mnera.core;

import com.monetera.mnera.api.currency.MintArbitrageRegistry;
import com.monetera.mnera.api.event.CurrencyMintEvent;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.event.MacroCycleEvent;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.PricingContext;
import com.monetera.mnera.api.market.PricingPipeline;
import com.monetera.mnera.village.VillageLevelTable;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Macro-economic simulation engine modeling global money supply ({@code M}), rolling goods
 * circulation ({@code Q} EMA), inflation/deflation Consumer Price Index (CPI), composable
 * {@link PricingPipeline} pricing, {@link MacroEventRegistry} market events, dynamic
 * {@link MintArbitrageRegistry} sell floors backed by live {@link GoodsCatalog}, and a 48-entry
 * CPI history ring buffer with event markers.
 */
public final class MacroEconomyEngine {

    /** Maximum number of CPI trend snapshots retained in the ring buffer. */
    public static final int MAX_HISTORY_SNAPSHOTS = 48;

    /** Reference batch size used to normalize per-item trade volumes into supply flow units. */
    private static final double ITEM_FLOW_BATCH_SIZE = 32.0;

    /** Minimum per-item supply elasticity factor. */
    public static final double MIN_SUPPLY_FACTOR = 0.55;

    /** Maximum per-item supply elasticity factor. */
    public static final double MAX_SUPPLY_FACTOR = 1.85;

    /** Safety margin applied to gross minting face value when computing village sell arbitrage floors (+10%). */
    public static final double MINT_ARBITRAGE_FLOOR_MARGIN = 1.10;

    private static final MintRecipeRegistry DEFAULT_MINT_REGISTRY = MintRecipeRegistry.createDefault();
    private static volatile MintRecipeRegistry activeMintRecipeRegistry;
    private static volatile MintIngredient.TagMatcher activeMintTagMatcher;
    private static volatile GoodsCatalog activeGoodsCatalog;
    private static volatile MintArbitrageRegistry activeMintArbitrageRegistry;

    private MintRecipeRegistry instanceMintRecipeRegistry;
    private MintIngredient.TagMatcher instanceMintTagMatcher;
    private GoodsCatalog instanceGoodsCatalog;
    private MintArbitrageRegistry instanceMintArbitrageRegistry;
    private PricingPipeline instancePricingPipeline;
    private final MacroEventRegistry worldEvents = MacroEventRegistry.forWorld();
    private MacroEventRegistry instanceMacroEventRegistry;
    private EconomyEventBus instanceEventBus;
    private VillageLevelTable instanceLevelTable;

    /**
     * Qualitative macro-economic regime for GUI indicators and localization.
     */
    public enum InflationState {
        DEFLATION,
        STABLE,
        INFLATION,
        HYPERINFLATION
    }

    /**
     * Historical point recorded once per demand cycle for rendering the CPI trend chart,
     * optionally carrying active {@link com.monetera.mnera.api.market.MacroMarketEvent} markers.
     *
     * @param timestamp world tick or epoch millis
     * @param cpiIndex computed global CPI index
     * @param moneySupply total active money supply M
     * @param goodsCirculation rolling goods circulation Q
     * @param eventMarkers active macro market event IDs at this snapshot (empty if none)
     */
    public record PriceSnapshot(
            long timestamp,
            double cpiIndex,
            long moneySupply,
            double goodsCirculation,
            List<String> eventMarkers
    ) {
        /** Normalizes {@code eventMarkers} to an immutable list. */
        public PriceSnapshot {
            eventMarkers = (eventMarkers == null || eventMarkers.isEmpty())
                    ? List.of()
                    : Collections.unmodifiableList(new ArrayList<>(eventMarkers));
        }

        /**
         * Backwards-compatible 4-argument constructor defaulting {@code eventMarkers} to empty.
         */
        public PriceSnapshot(long timestamp, double cpiIndex, long moneySupply, double goodsCirculation) {
            this(timestamp, cpiIndex, moneySupply, goodsCirculation, List.of());
        }

        /**
         * Exports this snapshot into a JSON-compatible map.
         *
         * @return map representation
         */
        public Map<String, Object> toDataMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("timestamp", timestamp);
            map.put("cpiIndex", cpiIndex);
            map.put("moneySupply", moneySupply);
            map.put("goodsCirculation", goodsCirculation);
            if (!eventMarkers.isEmpty()) {
                map.put("eventMarkers", new ArrayList<>(eventMarkers));
            }
            return map;
        }

        /**
         * Parses a snapshot from a JSON-compatible map.
         *
         * @param map source map
         * @return parsed snapshot
         */
        public static PriceSnapshot fromDataMap(Map<String, Object> map) {
            double cpi = JsonLite.getDouble(map, "cpiIndex", 1.0);
            double goods = JsonLite.getDouble(map, "goodsCirculation", 0.0);
            List<String> markers = JsonLite.getStringList(map, "eventMarkers");
            return new PriceSnapshot(
                    JsonLite.getLong(map, "timestamp", 0L),
                    Double.isFinite(cpi) && cpi > 0.0 ? cpi : 1.0,
                    Math.max(0L, JsonLite.getLong(map, "moneySupply", 0L)),
                    Double.isFinite(goods) && goods >= 0.0 ? goods : 0.0,
                    markers
            );
        }
    }

    /**
     * Detailed breakdown of a quoted unit price including every core economic factor.
     *
     * @param finalUnitPrice final clamped unit price in UC (>= 1)
     * @param baseUnitPrice catalog base unit price in UC
     * @param combinedMultiplier final clamped combined multiplier
     * @param cpiIndex global CPI factor
     * @param villageFactor village liquidity factor
     * @param supplyFactor per-item supply-demand elasticity factor
     * @param seasonFactor seasonal arbitrage factor
     * @param biomeFactor biome specialty discount factor
     */
    public record PriceQuote(
            long finalUnitPrice,
            long baseUnitPrice,
            double combinedMultiplier,
            double cpiIndex,
            double villageFactor,
            double supplyFactor,
            double seasonFactor,
            double biomeFactor
    ) {
    }

    private MneraConfig config;
    private long totalMintedNet;
    private long playerAndGuildBankTotal;
    private long villageBankTotal;
    private long cumulativeMinted;
    private long cumulativeSinks;
    // A non-spendable earmark within confirmed sinks. Reserved/refundable payments never enter it.
    private long exportExternal;
    private long exportCash;
    private long quotaAnchor = -1L;
    private long exportAllowance;
    private long cumulativeExternalIssuance;
    private long cumulativeExternalSinks;
    private double rollingGoodsCirculation;
    private final WeeklyPrices weekly = new WeeklyPrices();
    private boolean migratingBalances;
    private double marketCapacity;
    private int partneredVillageCount = 1;
    private long lastDemandCycleTick = Long.MIN_VALUE;
    private final Map<String, Double> netSupplyFlow = new LinkedHashMap<>();
    private final Deque<PriceSnapshot> history = new ArrayDeque<>(MAX_HISTORY_SNAPSHOTS);

    /**
     * Creates a macro-economy engine using default {@link MneraConfig}.
     */
    public MacroEconomyEngine() {
        this(MneraConfig.defaults());
    }

    /**
     * Creates a macro-economy engine with the supplied configuration.
     *
     * @param config active configuration
     */
    public MacroEconomyEngine(MneraConfig config) {
        this.config = config == null ? MneraConfig.defaults() : config;
    }

    /**
     * Updates the configuration reference used for guardrails and decay factors.
     *
     * @param config active configuration
     */
    public void setConfig(MneraConfig config) {
        this.config = Objects.requireNonNull(config, "config must not be null");
    }

    /** @return active configuration */
    public MneraConfig config() {
        return config;
    }

    /**
     * Overrides the {@link PricingPipeline} for this engine instance
     * (null delegates to {@link PricingPipeline#global()}).
     */
    public MacroEconomyEngine setPricingPipeline(PricingPipeline pipeline) {
        this.instancePricingPipeline = pipeline;
        return this;
    }

    /** @return active pricing pipeline for this engine */
    public PricingPipeline pricingPipeline() {
        return instancePricingPipeline != null ? instancePricingPipeline : PricingPipeline.global();
    }

    /**
     * Overrides the {@link MacroEventRegistry} for this engine instance
     * (null restores this engine’s own active events).
     */
    public MacroEconomyEngine setMacroEventRegistry(MacroEventRegistry registry) {
        this.instanceMacroEventRegistry = registry;
        return this;
    }

    /** @return active macro market event registry for this engine */
    public MacroEventRegistry macroEventRegistry() {
        return instanceMacroEventRegistry != null ? instanceMacroEventRegistry : worldEvents;
    }

    /**
     * Overrides the {@link EconomyEventBus} for this engine instance
     * (null delegates to {@link EconomyEventBus#global()}).
     */
    public MacroEconomyEngine setEventBus(EconomyEventBus eventBus) {
        this.instanceEventBus = eventBus;
        return this;
    }

    /** @return active event bus for this engine */
    public EconomyEventBus eventBus() {
        return instanceEventBus != null ? instanceEventBus : EconomyEventBus.global();
    }

    /**
     * Overrides the {@link VillageLevelTable} for this engine instance
     * (null delegates to {@link VillageLevelTable#active()}).
     */
    public MacroEconomyEngine setLevelTable(VillageLevelTable table) {
        this.instanceLevelTable = table;
        return this;
    }

    private VillageLevelTable effectiveLevelTable() {
        return instanceLevelTable != null ? instanceLevelTable : VillageLevelTable.active();
    }

    /**
     * Records newly minted coins entering circulation from a Minting Machine, dispatching
     * two-phase {@link CurrencyMintEvent} hooks.
     *
     * @param faceValueTotal total face value minted in UC (ignored if {@code <= 0})
     */
    public void recordMinting(long faceValueTotal) {
        recordMinting(null, "", 0, faceValueTotal, false, null, 0L);
    }

    /**
     * Records newly minted coins entering circulation with full recipe/actor context, dispatching
     * {@link CurrencyMintEvent.Pre} (cancellable/adjustable) and {@link CurrencyMintEvent.Post}.
     *
     * @param recipe optional mint recipe
     * @param mintedItemId minted output item ID
     * @param outputCount minted item count
     * @param faceValueTotal gross face value minted in UC
     * @param primitiveMachine {@code true} if minted on a Primitive Minting Machine
     * @param actorUuid optional player UUID
     * @param timestamp world tick
     * @return final UC face value recorded into {@code M} ({@code 0} if ignored or cancelled)
     */
    public synchronized long recordMinting(
            MintRecipe recipe,
            String mintedItemId,
            int outputCount,
            long faceValueTotal,
            boolean primitiveMachine,
            UUID actorUuid,
            long timestamp) {
        if (faceValueTotal <= 0L) {
            return 0L;
        }
        long effectiveValue = faceValueTotal;
        EconomyEventBus bus = eventBus();
        if (bus.hasListeners(CurrencyMintEvent.Pre.class)) {
            CurrencyMintEvent.Pre pre = bus.post(new CurrencyMintEvent.Pre(
                    recipe, mintedItemId, outputCount, faceValueTotal, primitiveMachine, actorUuid, timestamp));
            if (pre.isCancelled() || pre.faceValueTotal() <= 0L) {
                return 0L;
            }
            effectiveValue = pre.faceValueTotal();
        }
        totalMintedNet = saturatedAdd(totalMintedNet, effectiveValue);
        cumulativeMinted = saturatedAdd(cumulativeMinted, effectiveValue);
        if (bus.hasListeners(CurrencyMintEvent.Post.class)) {
            bus.post(new CurrencyMintEvent.Post(
                    recipe, mintedItemId, outputCount, effectiveValue, primitiveMachine, actorUuid, timestamp));
        }
        return effectiveValue;
    }

    /**
     * Records external monetary issuance (new UC entering circulation outside standard minting,
     * such as loan disbursement, municipal stipend, or external currency exchange-in),
     * increasing unbanked circulation and global {@code M} by {@code amount}.
     *
     * @param amount positive UC issued (ignored if {@code <= 0})
     * @param reason audit reason
     */
    public synchronized void recordExternalIssuance(long amount, String reason) {
        recordExternalIssuance(amount, 0L, 0L, reason);
    }

    /**
     * Records external monetary issuance targeted at specific balance pools (bank/custom accounts,
     * village treasuries, and/or unbanked cash), keeping {@code M} strictly synchronized even
     * across subsequent {@link #syncAccountTotals(long, long, int)} calls.
     *
     * @param amount total positive UC issued
     * @param bankCredit portion credited directly into bank/custom accounts ({@code >= 0})
     * @param villageCredit portion credited directly into village treasuries ({@code >= 0})
     * @param reason audit reason
     */
    public synchronized void recordExternalIssuance(
            long amount, long bankCredit, long villageCredit, String reason) {
        if (amount <= 0L) {
            return;
        }
        cumulativeExternalIssuance = saturatedAdd(cumulativeExternalIssuance, amount);
        long safeBank = Math.max(0L, bankCredit);
        long safeVillage = Math.max(0L, villageCredit);
        long allocated = saturatedAdd(safeBank, safeVillage);
        long cashRemainder = amount > allocated ? (amount - allocated) : 0L;
        if (safeBank > 0L) {
            playerAndGuildBankTotal = saturatedAdd(playerAndGuildBankTotal, safeBank);
        }
        if (safeVillage > 0L) {
            villageBankTotal = saturatedAdd(villageBankTotal, safeVillage);
        }
        if (cashRemainder > 0L) {
            totalMintedNet = saturatedAdd(totalMintedNet, cashRemainder);
        }
    }

    /**
     * Records an external deflationary monetary sink (e.g. loan repayment principal burn,
     * external currency redemption, or custom commercial tax sink), reducing global {@code M}.
     *
     * @param amount positive UC burned (ignored if {@code <= 0})
     * @param reason audit reason
     */
    public synchronized void recordExternalSink(long amount, String reason) {
        if (amount <= 0L) {
            return;
        }
        cumulativeExternalSinks = saturatedAdd(cumulativeExternalSinks, amount);
        cumulativeSinks = saturatedAdd(cumulativeSinks, amount);
        long remaining = amount;
        if (totalMintedNet > 0L) {
            long fromCash = Math.min(totalMintedNet, remaining);
            totalMintedNet -= fromCash;
            remaining -= fromCash;
        }
        if (remaining > 0L && playerAndGuildBankTotal > 0L) {
            long fromBank = Math.min(playerAndGuildBankTotal, remaining);
            playerAndGuildBankTotal -= fromBank;
            remaining -= fromBank;
        }
        if (remaining > 0L && villageBankTotal > 0L) {
            long fromVillage = Math.min(villageBankTotal, remaining);
            villageBankTotal -= fromVillage;
        }
    }

    /**
     * Records an external monetary sink debited from explicit balance pools (bank/custom accounts,
     * village treasuries, and/or unbanked cash), keeping {@code M} exact across subsequent
     * {@link #syncAccountTotals(long, long, int)} calls.
     *
     * @param amount total positive UC burned
     * @param bankDebit portion debited from bank/custom accounts ({@code >= 0})
     * @param villageDebit portion debited from village treasuries ({@code >= 0})
     * @param reason audit reason
     */
    public synchronized void recordExternalSink(
            long amount, long bankDebit, long villageDebit, String reason) {
        if (amount <= 0L) {
            return;
        }
        cumulativeExternalSinks = saturatedAdd(cumulativeExternalSinks, amount);
        cumulativeSinks = saturatedAdd(cumulativeSinks, amount);
        long safeBank = Math.max(0L, bankDebit);
        long safeVillage = Math.max(0L, villageDebit);
        long allocated = saturatedAdd(safeBank, safeVillage);
        long cashRemainder = amount > allocated ? (amount - allocated) : 0L;
        if (safeBank > 0L) {
            playerAndGuildBankTotal = Math.max(0L, playerAndGuildBankTotal - safeBank);
        }
        if (safeVillage > 0L) {
            villageBankTotal = Math.max(0L, villageBankTotal - safeVillage);
        }
        if (cashRemainder > 0L) {
            totalMintedNet = Math.max(0L, totalMintedNet - cashRemainder);
        }
    }

    /**
     * Rebalances tracked bank and village totals for a zero-sum internal transfer executed by
     * {@link com.monetera.mnera.api.ledger.LedgerService} ({@code bankDelta + villageDelta == 0}),
     * keeping {@code M} strictly invariant.
     *
     * @param bankDelta signed change in bank/custom accounts
     * @param villageDelta signed change in village treasuries
     */
    public synchronized void recordInternalTransferRebalance(long bankDelta, long villageDelta) {
        if (Math.addExact(bankDelta, villageDelta) != 0L) {
            throw new IllegalArgumentException(
                    "Internal transfer rebalance must be zero-sum: bankDelta=" + bankDelta + ", villageDelta=" + villageDelta);
        }
        if (bankDelta >= 0L) {
            playerAndGuildBankTotal = saturatedAdd(playerAndGuildBankTotal, bankDelta);
        } else {
            playerAndGuildBankTotal = Math.max(0L, playerAndGuildBankTotal + bankDelta);
        }
        if (villageDelta >= 0L) {
            villageBankTotal = saturatedAdd(villageBankTotal, villageDelta);
        } else {
            villageBankTotal = Math.max(0L, villageBankTotal + villageDelta);
        }
    }

    /**
     * Shifts physical cash deposited into an ATM from unbanked circulation into bank balances
     * without changing total active money supply {@code M}.
     *
     * @param amount positive UC amount deposited
     */
    public synchronized void recordCashDepositedToBank(long amount) {
        if (amount <= 0L) {
            return;
        }
        totalMintedNet = Math.max(0L, totalMintedNet - amount);
        playerAndGuildBankTotal = saturatedAdd(playerAndGuildBankTotal, amount);
    }

    /**
     * Shifts bank balance withdrawn as cash at an ATM back into unbanked circulation
     * without changing total active money supply {@code M}.
     *
     * @param amount positive UC amount withdrawn
     */
    public synchronized void recordCashWithdrawnFromBank(long amount) {
        if (amount <= 0L) {
            return;
        }
        playerAndGuildBankTotal = Math.max(0L, playerAndGuildBankTotal - amount);
        totalMintedNet = saturatedAdd(totalMintedNet, amount);
    }

    /**
     * Shifts physical cash paid by a player into a village treasury from {@code totalMintedNet}
     * into {@code villageBankTotal} without distorting total active money supply {@code M}.
     *
     * @param amount positive UC amount paid in cash to a village
     */
    public synchronized void recordCashPaidToVillage(long amount) {
        if (amount <= 0L) {
            return;
        }
        totalMintedNet = Math.max(0L, totalMintedNet - amount);
        villageBankTotal = saturatedAdd(villageBankTotal, amount);
    }

    /**
     * Shifts currency paid in physical cash by a village to a player from {@code villageBankTotal}
     * back into {@code totalMintedNet} without distorting {@code M}.
     *
     * @param amount positive UC amount paid in cash by a village
     */
    public synchronized void recordVillagePaidCash(long amount) {
        if (amount <= 0L) {
            return;
        }
        villageBankTotal = Math.max(0L, villageBankTotal - amount);
        totalMintedNet = saturatedAdd(totalMintedNet, amount);
    }

    /**
     * Synchronizes tracked bank (personal + company + custom accounts) and village account totals
     * from live SavedData state.
     *
     * @param playerAndGuildTotal combined balances of all personal, company, and custom-scope accounts
     * @param villageTotal combined balances of all partnered villages
     * @param partneredVillages count of currently partnered villages
     */
    public synchronized void syncAccountTotals(long playerAndGuildTotal, long villageTotal, int partneredVillages) {
        this.playerAndGuildBankTotal = Math.max(0L, playerAndGuildTotal);
        this.villageBankTotal = Math.max(0L, villageTotal);
        this.partneredVillageCount = Math.max(1, partneredVillages);
    }

    /**
     * Sets the count of partnered villages used to scale baseline reference money supply {@code M_base}.
     *
     * @param partneredVillages partnered village count (clamped >= 1)
     */
    public synchronized void setPartneredVillageCount(int partneredVillages) {
        this.partneredVillageCount = Math.max(1, partneredVillages);
    }

    /**
     * Records a deflationary money sink burning currency from circulation.
     *
     * @param amount positive UC burned
     */
    public synchronized void recordMoneySink(long amount) {
        if (amount <= 0L) {
            return;
        }
        cumulativeSinks = saturatedAdd(cumulativeSinks, amount);
        long remaining = amount;
        if (totalMintedNet > 0L) {
            long fromCash = Math.min(totalMintedNet, remaining);
            totalMintedNet -= fromCash;
            remaining -= fromCash;
        }
        if (remaining > 0L && villageBankTotal > 0L) {
            long fromVillage = Math.min(villageBankTotal, remaining);
            villageBankTotal -= fromVillage;
        }
    }

    /**
     * Records a deflationary burn explicitly paid out of a village's balance.
     *
     * @param amount positive UC burned from village treasury
     */
    public synchronized void recordVillageMoneySink(long amount) {
        if (amount <= 0L) {
            return;
        }
        cumulativeSinks = saturatedAdd(cumulativeSinks, amount);
        villageBankTotal = Math.max(0L, villageBankTotal - amount);
    }

    /**
     * Records a deflationary burn explicitly paid out of a player or guild bank account.
     *
     * @param amount positive UC burned from player/company bank balance
     */
    public synchronized void recordBankMoneySink(long amount) {
        if (amount <= 0L) {
            return;
        }
        cumulativeSinks = saturatedAdd(cumulativeSinks, amount);
        playerAndGuildBankTotal = Math.max(0L, playerAndGuildBankTotal - amount);
    }

    /** Earmarks an already burned share of a non-refundable payment, without changing M. */
    public synchronized void reserveForExports(long amount, boolean cash) {
        if (amount <= 0) return;
        long unused = Math.max(0, cumulativeSinks - exportPool());
        if (cash) exportCash += Math.min(amount, unused);
        else exportExternal += Math.min(Math.min(amount, unused), Math.max(0, cumulativeExternalSinks - exportExternal));
    }

    /** Remaining worldwide purchasing power reserved out of completed sinks. */
    public synchronized long exportPool() {
        return saturatedAdd(exportExternal, exportCash);
    }

    /** Freeze equal maximum shares for a week, so the first village cannot empty the pool. */
    public synchronized long exportQuota(long now, int period) {
        if (quotaAnchor < 0 || now < quotaAnchor || now - quotaAnchor >= Math.max(1, period)) {
            quotaAnchor = Math.max(0, now);
            exportAllowance = exportPool() / Math.max(1, partneredVillageCount);
        }
        return exportAllowance;
    }

    /** Releases exactly the cost of an external purchase back into village circulation. */
    public synchronized boolean payExport(long amount) {
        if (amount <= 0 || amount > exportPool() || amount > cumulativeSinks
                || amount > Long.MAX_VALUE - villageBankTotal) return false;
        long external = Math.min(amount, exportExternal);
        if (external > cumulativeExternalSinks) return false;
        exportExternal -= external;
        exportCash -= amount - external;
        cumulativeSinks -= amount;
        cumulativeExternalSinks -= external;
        villageBankTotal += amount;
        return true;
    }

    /**
     * Returns part of a previously charged aid order to its village. Bank-funded orders went
     * through the external ledger. Both funding paths reverse the burn without issuing money.
     */
    public synchronized void releaseAidToVillage(long amount, boolean paidWithCash) {
        if (amount <= 0L) return;
        cumulativeSinks = Math.max(0L, cumulativeSinks - amount);
        if (!paidWithCash) cumulativeExternalSinks = Math.max(0L, cumulativeExternalSinks - amount);
        villageBankTotal = saturatedAdd(villageBankTotal, amount);
    }

    /** Cancels a reserved aid order before work starts, including the original ledger statistic. */
    public synchronized void refundAid(long amount, boolean paidWithCash, boolean refundToCash) {
        if (amount <= 0L) return;
        if (!paidWithCash) cumulativeExternalSinks = Math.max(0L, cumulativeExternalSinks - amount);
        refundMoneySink(amount, refundToCash);
    }

    /**
     * Reverses a previously recorded deflationary cash money sink.
     *
     * @param amount positive UC amount refunded (ignored if {@code <= 0})
     */
    public synchronized void refundMoneySink(long amount) {
        if (amount <= 0L) {
            return;
        }
        long reversed = Math.min(cumulativeSinks, amount);
        cumulativeSinks = Math.max(0L, cumulativeSinks - reversed);
        totalMintedNet = saturatedAdd(totalMintedNet, reversed);
    }

    /**
     * Reverses a previously recorded bank-funded deflationary money sink.
     *
     * @param amount positive UC amount refunded to a bank account (ignored if {@code <= 0})
     */
    public synchronized void refundBankMoneySink(long amount) {
        if (amount <= 0L) {
            return;
        }
        long reversed = Math.min(cumulativeSinks, amount);
        cumulativeSinks = Math.max(0L, cumulativeSinks - reversed);
        playerAndGuildBankTotal = saturatedAdd(playerAndGuildBankTotal, reversed);
    }

    /**
     * Reverses a previously recorded aid money sink into either unbanked cash or tracked bank balances.
     *
     * @param amount positive UC amount refunded
     * @param refundedToCash {@code true} for cash coin refund, {@code false} for bank deposit refund
     */
    public void refundMoneySink(long amount, boolean refundedToCash) {
        if (refundedToCash) {
            refundMoneySink(amount);
        } else {
            refundBankMoneySink(amount);
        }
    }

    /**
     * Records a completed trade transaction, increasing rolling goods circulation {@code Q}
     * and shifting per-item {@code netSupplyFlow}.
     *
     * @param itemId traded item ID
     * @param quantity item count traded (>= 1)
     * @param baseUnitPrice catalog base unit price in UC (>= 1)
     * @param playerSoldToVillage {@code true} if player sold into village; {@code false} if player bought from village
     */
    public synchronized void recordTrade(String itemId, int quantity, long baseUnitPrice, boolean playerSoldToVillage) {
        long estimated = quantity <= 0 || baseUnitPrice <= 0 ? 0
                : baseUnitPrice > Long.MAX_VALUE / quantity ? Long.MAX_VALUE : baseUnitPrice * quantity;
        recordTrade(itemId, quantity, baseUnitPrice, playerSoldToVillage, estimated);
    }

    /** Records actual cash for the trade balance, keeping physical demand independent of live prices. */
    public synchronized void recordTrade(String itemId, int quantity, long baseUnitPrice, boolean playerSoldToVillage,
            long settledUc) {
        if (quantity <= 0 || baseUnitPrice <= 0L) {
            return;
        }
        double tradeBaseValue = (double) quantity * baseUnitPrice;
        if (Double.isFinite(tradeBaseValue) && tradeBaseValue > 0.0) {
            double nextQ = rollingGoodsCirculation + tradeBaseValue;
            rollingGoodsCirculation = Double.isFinite(nextQ) ? Math.min(nextQ, 1.0e15) : 1.0e15;
        }

        if (itemId != null && !itemId.isBlank()) {
            weekly.trade(baseUnitPrice, quantity, playerSoldToVillage, Math.max(0L, settledUc));
            String key = itemId.trim().toLowerCase(Locale.ROOT);
            double normalizedDelta = quantity / ITEM_FLOW_BATCH_SIZE;
            double signedDelta = playerSoldToVillage ? normalizedDelta : -normalizedDelta;
            netSupplyFlow.merge(key, signedDelta, (a, b) -> {
                double sum = a + b;
                return Double.isFinite(sum) ? clamp(sum, -250.0, 250.0) : 0.0;
            });
        }
    }

    /**
     * Executes end-of-cycle economic decay only when at least {@code minIntervalTicks} have elapsed
     * since the last global demand cycle.
     *
     * @param timestamp current world game tick
     * @param minIntervalTicks minimum tick interval between global decays
     * @return recorded snapshot if decay ran, otherwise empty
     */
    public synchronized Optional<PriceSnapshot> advanceDemandCycleIfDue(long timestamp, long minIntervalTicks) {
        return advanceDemandCycleIfDue(timestamp, minIntervalTicks, timestamp);
    }

    /** Whether a world needs to refresh live account totals before its next market close. */
    public synchronized boolean demandCycleDue(long timestamp, long minIntervalTicks) {
        return lastDemandCycleTick == Long.MIN_VALUE || (timestamp >= lastDemandCycleTick
                && timestamp - lastDemandCycleTick >= Math.max(1L, minIntervalTicks));
    }

    /** The village calendar advances through nights. Event duration uses elapsed game time. */
    public synchronized Optional<PriceSnapshot> advanceDemandCycleIfDue(long timestamp, long minIntervalTicks,
            long eventTick) {
        if (!demandCycleDue(timestamp, minIntervalTicks)) {
            if (timestamp < lastDemandCycleTick) lastDemandCycleTick = timestamp;
            return Optional.empty();
        }
        return Optional.of(advanceDemandCycle(timestamp, eventTick));
    }

    /**
     * Executes end-of-cycle economic decay (EMA decay on {@code Q}, mean reversion on per-item
     * {@code netSupplyFlow}), prunes expired {@link com.monetera.mnera.api.market.MacroMarketEvent}s,
     * dispatches two-phase {@link MacroCycleEvent} hooks, and appends a new {@link PriceSnapshot}
     * with active event markers to the 48-entry ring buffer.
     *
     * @param timestamp world tick or epoch millis
     * @return newly recorded snapshot
     */
    public synchronized PriceSnapshot advanceDemandCycle(long timestamp) {
        return advanceDemandCycle(timestamp, timestamp);
    }

    private PriceSnapshot advanceDemandCycle(long timestamp, long eventTick) {
        double qDecay = config.goodsCirculationDecay();
        double flowDecay = config.itemSupplyFlowDecay();
        EconomyEventBus bus = eventBus();
        if (bus.hasListeners(MacroCycleEvent.Pre.class)) {
            MacroCycleEvent.Pre pre = bus.post(new MacroCycleEvent.Pre(
                    timestamp, rollingGoodsCirculation, qDecay, flowDecay));
            if (pre.isCancelled()) {
                return history.isEmpty() ? recordSnapshot(timestamp) : history.peekLast();
            }
            qDecay = pre.goodsCirculationDecay();
            flowDecay = pre.itemSupplyFlowDecay();
        }

        lastDemandCycleTick = timestamp;
        migratingBalances = false;
        macroEventRegistry().pruneExpired(eventTick);
        refreshMarketEvents(eventTick);
        double previous = history.isEmpty() ? 1 : history.peekLast().cpiIndex();
        weekly.close(totalMoneySupply(), marketCapacity(), config.cpiExponent() / 0.55, previous);

        if (!Double.isFinite(rollingGoodsCirculation) || rollingGoodsCirculation < 0.0) {
            rollingGoodsCirculation = 0.0;
        }
        rollingGoodsCirculation *= (1.0 - qDecay);
        if (!Double.isFinite(rollingGoodsCirculation) || rollingGoodsCirculation < 1e-4) {
            rollingGoodsCirculation = 0.0;
        }

        double retain = 1.0 - flowDecay;
        Iterator<Map.Entry<String, Double>> it = netSupplyFlow.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Double> entry = it.next();
            Double rawVal = entry.getValue();
            double decayed = (rawVal == null || !Double.isFinite(rawVal)) ? 0.0 : rawVal * retain;
            if (!Double.isFinite(decayed) || Math.abs(decayed) < 1e-4) {
                it.remove();
            } else {
                entry.setValue(decayed);
            }
        }
        PriceSnapshot snap = recordSnapshot(timestamp, eventTick);
        if (bus.hasListeners(MacroCycleEvent.Post.class)) {
            bus.post(new MacroCycleEvent.Post(
                    timestamp, snap, getInflationState(), snap.eventMarkers()));
        }
        return snap;
    }

    /**
     * Appends the current macro-economic state (including active market event markers) into the
     * 48-entry history ring buffer.
     *
     * @param timestamp world tick or epoch millis
     * @return recorded snapshot
     */
    public synchronized PriceSnapshot recordSnapshot(long timestamp) {
        return recordSnapshot(timestamp, timestamp);
    }

    private PriceSnapshot recordSnapshot(long timestamp, long eventTick) {
        List<String> eventMarkers = macroEventRegistry().activeEventIdsAt(eventTick);
        PriceSnapshot snap = new PriceSnapshot(
                timestamp,
                computeCpi(),
                totalMoneySupply(),
                rollingGoodsCirculation,
                eventMarkers
        );
        while (history.size() >= MAX_HISTORY_SNAPSHOTS) {
            history.removeFirst();
        }
        history.addLast(snap);
        return snap;
    }

    /**
     * Returns total active money supply {@code M = totalMintedNet + playerAndGuildBankTotal + villageBankTotal}.
     *
     * @return total active money supply in UC
     */
    public synchronized long totalMoneySupply() {
        long sum = Math.max(0L, totalMintedNet);
        sum = saturatedAdd(sum, Math.max(0L, playerAndGuildBankTotal));
        sum = saturatedAdd(sum, Math.max(0L, villageBankTotal));
        return sum;
    }

    /**
     * Returns baseline reference money supply {@code M_base = baselineMoneyPerVillage * max(1, partneredVillageCount)}.
     *
     * @return reference money supply
     */
    public synchronized double baselineMoneySupply() {
        return config.baselineMoneyPerVillage() * Math.max(1, partneredVillageCount);
    }

    /** Reported issuance, player net receipts and relative change refer to the last completed week. */
    public record MarketWeek(long netIssuance, long tradeBalance, double change, double target,
            double issuancePressure, double ordinary, double eventMultiplier) {}

    /**
     * Completes a pre-weekly save migration once the separately stored bank and village records
     * have loaded. A save with an open accounting week always keeps its original opening balance.
     */
    public synchronized void finishLoadingAccounts() {
        if (migratingBalances) {
            weekly.anchor(totalMoneySupply(), weekly.report().ordinary());
            migratingBalances = false;
        }
    }

    /** Updates the level-weighted economic capacity without moving prices midweek. */
    public synchronized void setMarketCapacity(double capacity) {
        marketCapacity = Double.isFinite(capacity) && capacity > 0 ? capacity : 0;
    }

    /** Returns the current market capacity, including the standalone API fallback. */
    public synchronized double marketCapacity() {
        return Math.max(1_000, marketCapacity > 0 ? marketCapacity : baselineMoneySupply() * 0.5);
    }

    /** Reconciles short-lived world events without advancing time or leaking the shock into the next period. */
    public synchronized void refreshMarketEvents(long eventTick) {
        weekly.event(macroEventRegistry().cpiMultiplierAt(eventTick));
    }

    /** Returns completed receipts, trend target and the active multiplier for clients and add-ons. */
    public synchronized MarketWeek marketWeek() {
        return weekly.report();
    }

    /** Global price level locked until the next weekly update except for explicit global events. */
    public synchronized double computeCpi() {
        return weekly.index();
    }

    /**
     * Classifies the current CPI into a macro-economic regime for GUI display.
     *
     * @return current {@link InflationState}
     */
    public InflationState getInflationState() {
        double cpi = computeCpi();
        if (cpi < 0.92) {
            return InflationState.DEFLATION;
        }
        if (cpi <= 1.08) {
            return InflationState.STABLE;
        }
        if (cpi <= 1.80) {
            return InflationState.INFLATION;
        }
        return InflationState.HYPERINFLATION;
    }

    /**
     * Computes target municipal reserve by delegating to the single-source-of-truth formula in
     * {@link VillageLevelTable#targetReserve(int)}.
     *
     * @param villageLevel village level
     * @return target reserve in UC
     */
    public static double targetVillageReserve(int villageLevel) {
        return VillageLevelTable.targetReserve(villageLevel);
    }

    /**
     * Computes the village liquidity pricing factor {@code F_village(v)}.
     *
     * @param villageLevel village level
     * @param villageBalance current village balance in UC
     * @param isVillageBuying {@code true} for Village Buy Orders, {@code false} for Village Sell Orders
     * @return liquidity multiplier
     */
    public double computeVillageLiquidityFactor(int villageLevel, long villageBalance, boolean isVillageBuying) {
        double ratio = Math.max(0L, villageBalance) / effectiveLevelTable().targetReserveFor(villageLevel);
        if (isVillageBuying) {
            return clamp(0.75 + 0.25 * ratio, 0.75, 1.25);
        }
        return clamp(0.80 + 0.20 * ratio, 0.80, 1.20);
    }

    /**
     * Computes per-item supply-demand elasticity factor {@code F_supply(i) = clamp(exp(-0.08 * netFlow), 0.55, 1.85)}.
     *
     * @param itemId item identifier
     * @return elasticity multiplier
     */
    public synchronized double computeSupplyElasticityFactor(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return 1.0;
        }
        double flow = netSupplyFlow.getOrDefault(itemId.trim().toLowerCase(Locale.ROOT), 0.0);
        return clamp(Math.exp(-0.08 * flow), MIN_SUPPLY_FACTOR, MAX_SUPPLY_FACTOR);
    }

    /**
     * Computes seasonal arbitrage and seasonal demand pricing factor {@code F_season(i, s)}.
     *
     * @param good trade good
     * @param currentSeason active season
     * @param isVillageBuying {@code true} for Village Buy Order, {@code false} for Village Sell Order
     * @return seasonal multiplier
     */
    public double computeSeasonFactor(TradeGood good, Season currentSeason, boolean isVillageBuying) {
        if (good == null || !config.enableSeasonalArbitrage() || currentSeason == null || !currentSeason.isActive()) {
            return 1.0;
        }
        if (!good.isSeasonalCrop()) {
            if (isVillageBuying && good.hasDemandSeason(currentSeason)) {
                return 1.20;
            }
            return 1.0;
        }
        if (good.isInSeason(currentSeason)) {
            return isVillageBuying ? 0.90 : 0.75;
        }
        if (isVillageBuying) {
            if (currentSeason == Season.WINTER) {
                return 1.65;
            }
            if (good.harvestSeasons().size() == 1) {
                return 1.55;
            }
            return 1.40;
        }
        return 1.40;
    }

    /**
     * Computes biome specialty pricing factor {@code F_biome(i, v)}.
     *
     * @param good trade good
     * @param biomeId village biome ID or style key
     * @param isVillageBuying {@code true} for Village Buy Order, {@code false} for Village Sell Order
     * @return biome factor
     */
    public double computeBiomeFactor(TradeGood good, String biomeId, boolean isVillageBuying) {
        if (good == null) {
            return 1.0;
        }
        if (isVillageBuying) {
            return good.hasDemandBiome(biomeId) ? 1.15 : 1.0;
        }
        return good.hasBiomeAffinity(biomeId) ? 0.88 : 1.0;
    }

    /**
     * Quotes the complete dynamic unit price for {@code good} via the composable
     * {@link PricingPipeline}. With zero external factors and zero active market events,
     * produces identical output to the built-in 6-factor formula.
     *
     * @param good trade good
     * @param villageLevel village level
     * @param villageBalance village balance in UC
     * @param biomeId village biome ID or style key
     * @param currentSeason current season
     * @param isVillageBuying {@code true} for Village Buy Order, {@code false} for Village Sell Order
     * @return complete {@link PriceQuote}
     */
    public PriceQuote quotePrice(
            TradeGood good,
            int villageLevel,
            long villageBalance,
            String biomeId,
            Season currentSeason,
            boolean isVillageBuying
    ) {
        return quotePriceDetailed(new PricingContext(
                good, villageLevel, villageBalance, biomeId, currentSeason, isVillageBuying, this
        )).quote();
    }

    /**
     * Evaluates the full {@link PricingPipeline} for an explicit {@link PricingContext}, returning
     * per-factor contributions, active macro market event multiplier, and arbitrage floor details.
     *
     * @param context full pricing context
     * @return detailed {@link PricingPipeline.PricingResult}
     */
    public PricingPipeline.PricingResult quotePriceDetailed(PricingContext context) {
        Objects.requireNonNull(context, "context must not be null");
        return pricingPipeline().evaluate(context);
    }

    /**
     * Computes periodic municipal upkeep (deflationary burn) on excess village reserves above {@code R_target}.
     *
     * @param villageLevel village level
     * @param villageBalance current village balance in UC
     * @return upkeep amount to burn in UC (>= 0)
     */
    public long computeMunicipalUpkeep(int villageLevel, long villageBalance) {
        long target = Math.round(effectiveLevelTable().targetReserveFor(villageLevel));
        if (villageBalance <= target || config.municipalUpkeepRate() <= 0.0) {
            return 0L;
        }
        return Math.max(1L, Math.round((villageBalance - target) * config.municipalUpkeepRate()));
    }

    /** @return net unbanked minted cash in circulation */
    public synchronized long totalMintedNet() {
        return totalMintedNet;
    }

    /** @return tracked combined personal, company, and custom-scope bank balances */
    public synchronized long playerAndGuildBankTotal() {
        return playerAndGuildBankTotal;
    }

    /** @return tracked combined village balances */
    public synchronized long villageBankTotal() {
        return villageBankTotal;
    }

    /** @return cumulative coins ever minted */
    public synchronized long cumulativeMinted() {
        return cumulativeMinted;
    }

    /** @return cumulative currency burned in deflationary sinks */
    public synchronized long cumulativeSinks() {
        return cumulativeSinks;
    }

    /** @return cumulative external UC issued via {@link #recordExternalIssuance} */
    public synchronized long cumulativeExternalIssuance() {
        return cumulativeExternalIssuance;
    }

    /** @return cumulative external UC burned via {@link #recordExternalSink} */
    public synchronized long cumulativeExternalSinks() {
        return cumulativeExternalSinks;
    }

    /** @return rolling goods circulation EMA Q */
    public synchronized double rollingGoodsCirculation() {
        return rollingGoodsCirculation;
    }

    /** @return tracked partnered village count (>= 1) */
    public synchronized int partneredVillageCount() {
        return partneredVillageCount;
    }

    /**
     * Returns current net supply flow for an item ID.
     *
     * @param itemId item ID
     * @return net supply flow (0.0 if unseen)
     */
    public synchronized double getNetSupplyFlow(String itemId) {
        if (itemId == null) {
            return 0.0;
        }
        return netSupplyFlow.getOrDefault(itemId.trim().toLowerCase(Locale.ROOT), 0.0);
    }

    /** @return unmodifiable view of per-item supply flows */
    public synchronized Map<String, Double> allNetSupplyFlows() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(netSupplyFlow));
    }

    /** @return unmodifiable chronological list of up to 48 historical CPI snapshots */
    public synchronized List<PriceSnapshot> history() {
        return Collections.unmodifiableList(new ArrayList<>(history));
    }

    /**
     * Exports macro-economy state into a structured pure-Java map for SavedData/JSON persistence.
     *
     * @return structured data map
     */
    public synchronized Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("totalMintedNet", totalMintedNet);
        map.put("playerAndGuildBankTotal", playerAndGuildBankTotal);
        map.put("villageBankTotal", villageBankTotal);
        map.put("cumulativeMinted", cumulativeMinted);
        map.put("cumulativeSinks", cumulativeSinks);
        map.put("exportExternal", exportExternal);
        map.put("exportCash", exportCash);
        map.put("exportQuotaTick", quotaAnchor);
        map.put("exportAllowance", exportAllowance);
        if (cumulativeExternalIssuance > 0L) {
            map.put("cumulativeExternalIssuance", cumulativeExternalIssuance);
        }
        if (cumulativeExternalSinks > 0L) {
            map.put("cumulativeExternalSinks", cumulativeExternalSinks);
        }
        map.put("rollingGoodsCirculation", Double.isFinite(rollingGoodsCirculation) ? rollingGoodsCirculation : 0.0);
        map.put("partneredVillageCount", partneredVillageCount);
        map.put("weeklyPrices", weekly.save());
        map.put("marketCapacity", marketCapacity);
        if (lastDemandCycleTick != Long.MIN_VALUE) {
            map.put("lastDemandCycleTick", lastDemandCycleTick);
        }
        map.put("netSupplyFlow", new LinkedHashMap<>(netSupplyFlow));

        List<Map<String, Object>> snaps = new ArrayList<>(history.size());
        for (PriceSnapshot snap : history) {
            snaps.add(snap.toDataMap());
        }
        map.put("history", snaps);
        return map;
    }

    /**
     * Serializes macro-economy state into compact JSON.
     *
     * @return JSON string
     */
    public String toJson() {
        return JsonLite.toJson(toDataMap());
    }

    /**
     * Restores a {@link MacroEconomyEngine} from a persisted map.
     *
     * @param map persisted data map
     * @param config active configuration
     * @return restored engine
     */
    public static MacroEconomyEngine fromDataMap(Map<String, Object> map, MneraConfig config) {
        MacroEconomyEngine engine = new MacroEconomyEngine(config);
        if (map == null) {
            return engine;
        }
        engine.totalMintedNet = Math.max(0L, JsonLite.getLong(map, "totalMintedNet", 0L));
        engine.playerAndGuildBankTotal = Math.max(0L, JsonLite.getLong(map, "playerAndGuildBankTotal", 0L));
        engine.villageBankTotal = Math.max(0L, JsonLite.getLong(map, "villageBankTotal", 0L));
        engine.cumulativeMinted = Math.max(0L, JsonLite.getLong(map, "cumulativeMinted", 0L));
        engine.cumulativeSinks = Math.max(0L, JsonLite.getLong(map, "cumulativeSinks", 0L));
        engine.cumulativeExternalIssuance = Math.max(0L, JsonLite.getLong(map, "cumulativeExternalIssuance", 0L));
        engine.cumulativeExternalSinks = Math.max(0L, JsonLite.getLong(map, "cumulativeExternalSinks", 0L));
        engine.exportExternal = Math.min(Math.min(engine.cumulativeSinks, engine.cumulativeExternalSinks),
                Math.max(0L, JsonLite.getLong(map, "exportExternal", 0L)));
        engine.exportCash = Math.min(engine.cumulativeSinks - engine.exportExternal,
                Math.max(0L, JsonLite.getLong(map, "exportCash", 0L)));
        engine.quotaAnchor = JsonLite.getLong(map, "exportQuotaTick", -1L);
        engine.exportAllowance = Math.max(0L, JsonLite.getLong(map, "exportAllowance", 0L));
        double loadedQ = JsonLite.getDouble(map, "rollingGoodsCirculation", 0.0);
        engine.rollingGoodsCirculation = (Double.isFinite(loadedQ) && loadedQ >= 0.0) ? loadedQ : 0.0;
        engine.partneredVillageCount = Math.max(1, JsonLite.getInt(map, "partneredVillageCount", 1));
        if (map.containsKey("lastDemandCycleTick")) {
            engine.lastDemandCycleTick = JsonLite.getLong(map, "lastDemandCycleTick", Long.MIN_VALUE);
        }

        Map<String, Object> flows = JsonLite.asObject(map.get("netSupplyFlow"));
        if (flows != null) {
            for (Map.Entry<String, Object> entry : flows.entrySet()) {
                if (entry.getValue() instanceof Number) {
                    double v = ((Number) entry.getValue()).doubleValue();
                    if (Double.isFinite(v)) {
                        engine.netSupplyFlow.put(entry.getKey(), clamp(v, -250.0, 250.0));
                    }
                }
            }
        }

        List<Object> snaps = JsonLite.asArray(map.get("history"));
        if (snaps != null) {
            for (Object sObj : snaps) {
                Map<String, Object> sMap = JsonLite.asObject(sObj);
                if (sMap != null) {
                    while (engine.history.size() >= MAX_HISTORY_SNAPSHOTS) {
                        engine.history.removeFirst();
                    }
                    engine.history.addLast(PriceSnapshot.fromDataMap(sMap));
                }
            }
        }
        engine.setMarketCapacity(JsonLite.getDouble(map, "marketCapacity", 0));
        var saved = JsonLite.asObject(map.get("weeklyPrices"));
        if (saved != null) {
            engine.weekly.restore(saved);
        } else {
            // Old saves have no net trade counters. Start from the observed price, without an issuance spike.
            double initial = engine.history.isEmpty() ? 1 : engine.history.peekLast().cpiIndex();
            engine.weekly.anchor(engine.totalMoneySupply(), initial);
            engine.migratingBalances = true;
        }
        return engine;
    }

    /**
     * Restores a {@link MacroEconomyEngine} from JSON text.
     *
     * @param json JSON object text
     * @param config active configuration
     * @return restored engine
     */
    public static MacroEconomyEngine fromJson(String json, MneraConfig config) {
        return fromDataMap(JsonLite.parseObject(json), config);
    }

    private static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return Math.max(min, Math.min(max, 1.0));
        }
        return Math.max(min, Math.min(max, value));
    }

    private static long saturatedAdd(long a, long b) {
        if (b <= 0L) {
            return Math.max(0L, a + b);
        }
        if (a <= 0L) {
            return b;
        }
        return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
    }

    /**
     * Binds the active runtime {@link MintRecipeRegistry} and optional platform {@link MintIngredient.TagMatcher}.
     *
     * @param registry active mint recipe registry (null resets to built-in default fallback)
     * @param tagMatcher optional platform tag matcher (nullable)
     */
    public static void setActiveMintRecipeRegistry(
            MintRecipeRegistry registry,
            MintIngredient.TagMatcher tagMatcher) {
        activeMintRecipeRegistry = registry;
        activeMintTagMatcher = tagMatcher;
    }

    /**
     * Binds the active runtime {@link GoodsCatalog} used dynamically when estimating intrinsic
     * ingredient reference values in {@link #computeMintingArbitrageFloor(String)}.
     *
     * @param catalog active goods catalog (null falls back to live default + API goods)
     */
    public static void setActiveGoodsCatalog(GoodsCatalog catalog) {
        activeGoodsCatalog = catalog;
    }

    /**
     * Binds the active runtime {@link MintArbitrageRegistry} for precursor & valuation lookups.
     *
     * @param registry active arbitrage registry (null delegates to {@link MintArbitrageRegistry#global()})
     */
    public static void setActiveMintArbitrageRegistry(MintArbitrageRegistry registry) {
        activeMintArbitrageRegistry = registry;
    }

    /**
     * Overrides the {@link MintRecipeRegistry} and optional {@link MintIngredient.TagMatcher} for this
     * engine instance.
     */
    public MacroEconomyEngine setMintRecipeRegistry(
            MintRecipeRegistry registry,
            MintIngredient.TagMatcher tagMatcher) {
        this.instanceMintRecipeRegistry = registry;
        this.instanceMintTagMatcher = tagMatcher;
        return this;
    }

    /**
     * Overrides the live {@link GoodsCatalog} for this engine instance.
     */
    public MacroEconomyEngine setGoodsCatalog(GoodsCatalog catalog) {
        this.instanceGoodsCatalog = catalog;
        return this;
    }

    /**
     * Overrides the {@link MintArbitrageRegistry} for this engine instance.
     */
    public MacroEconomyEngine setMintArbitrageRegistry(MintArbitrageRegistry registry) {
        this.instanceMintArbitrageRegistry = registry;
        return this;
    }

    private GoodsCatalog resolveLiveGoodsCatalog() {
        if (instanceGoodsCatalog != null) {
            return instanceGoodsCatalog;
        }
        GoodsCatalog active = activeGoodsCatalog;
        return active != null ? active : GoodsCatalog.createDefault();
    }

    private MintArbitrageRegistry resolveArbitrageRegistry() {
        if (instanceMintArbitrageRegistry != null) {
            return instanceMintArbitrageRegistry;
        }
        MintArbitrageRegistry active = activeMintArbitrageRegistry;
        return active != null ? active : MintArbitrageRegistry.global();
    }

    /**
     * Computes a dynamic hard minimum village sell price for any mintable metal, alloy, or precursor
     * from the live {@link MintRecipeRegistry}, live {@link GoodsCatalog}, and open
     * {@link MintArbitrageRegistry} using exact integer ceiling arithmetic:
     * {@code ceil((grossValue * 11) / (denom * 10))} (+10% safety margin, zero IEEE-754 distortion).
     *
     * <p>Generalizes across {@code 1..N} ingredient mint recipes and eliminates static catalog snapshots.
     *
     * @param itemId candidate village-sold item ID
     * @return minimum safe unit sell price in UC ({@code >= 1})
     */
    public long computeMintingArbitrageFloor(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return 1L;
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        MintRecipeRegistry registry = this.instanceMintRecipeRegistry != null
                ? this.instanceMintRecipeRegistry
                : (activeMintRecipeRegistry != null ? activeMintRecipeRegistry : DEFAULT_MINT_REGISTRY);
        MintIngredient.TagMatcher matcher = this.instanceMintTagMatcher != null
                ? this.instanceMintTagMatcher
                : activeMintTagMatcher;
        GoodsCatalog liveCatalog = resolveLiveGoodsCatalog();
        MintArbitrageRegistry arbReg = resolveArbitrageRegistry();

        long floor = computeDynamicGrossFloor(registry, liveCatalog, arbReg, norm, 1, matcher);
        Optional<MintArbitrageRegistry.PrecursorSpec> precursor = arbReg.findPrecursor(norm);
        if (precursor.isPresent()) {
            long precursorFloor = computeDynamicGrossFloor(
                    registry, liveCatalog, arbReg,
                    precursor.get().targetItemId(), precursor.get().ratio(), matcher
            );
            if (precursorFloor > floor) {
                floor = precursorFloor;
            }
        }
        if (matcher != null) {
            for (MintArbitrageRegistry.TagPrecursorSpec tp : arbReg.allTagPrecursors()) {
                if (CommonTagAliases.matchesTagSpec(norm, tp.tagSpec(), matcher)) {
                    long tagFloor = computeDynamicGrossFloor(
                            registry, liveCatalog, arbReg, tp.targetItemId(), tp.ratio(), matcher
                    );
                    if (tagFloor > floor) {
                        floor = tagFloor;
                    }
                }
            }
        }
        return Math.max(1L, floor);
    }

    private static long computeDynamicGrossFloor(
            MintRecipeRegistry registry,
            GoodsCatalog liveCatalog,
            MintArbitrageRegistry arbReg,
            String itemId,
            int precursorRatio,
            MintIngredient.TagMatcher matcher) {
        long best = 1L;
        long safeRatio = Math.max(1L, precursorRatio);
        List<MintRecipe> allRecipes = registry.allRecipes();
        Map<String, Double> soloUnitValues = buildSoloMintUnitValues(allRecipes);

        for (MintRecipe recipe : allRecipes) {
            long grossValue = recipe.totalFaceValue();
            if (grossValue <= 0L) {
                continue;
            }
            List<MintIngredient> ings = recipe.ingredients();
            if (ings.size() == 1) {
                MintIngredient only = ings.get(0);
                if (only.matchesItem(itemId, matcher)) {
                    long candidate = ceilGrossWithTenPercentMargin(grossValue, (long) only.count() * safeRatio);
                    if (candidate > best) {
                        best = candidate;
                    }
                }
            } else {
                List<MintIngredient> matched = new ArrayList<>();
                List<MintIngredient> others = new ArrayList<>();
                long matchedCountSum = 0L;
                for (MintIngredient ing : ings) {
                    if (ing.matchesItem(itemId, matcher)) {
                        matched.add(ing);
                        matchedCountSum += ing.count();
                    } else {
                        others.add(ing);
                    }
                }
                if (matched.isEmpty()) {
                    continue;
                }
                if (others.isEmpty()) {
                    long candidate = ceilGrossWithTenPercentMargin(grossValue, matchedCountSum * safeRatio);
                    if (candidate > best) {
                        best = candidate;
                    }
                } else {
                    if (shouldApplyMultiIngredientGrossFloor(
                            matched.get(0), matchedCountSum, others, grossValue,
                            soloUnitValues, allRecipes, liveCatalog, arbReg, matcher)) {
                        long candidate = ceilGrossWithTenPercentMargin(grossValue, matchedCountSum * safeRatio);
                        if (candidate > best) {
                            best = candidate;
                        }
                    }
                }
            }
        }
        return best;
    }

    private static Map<String, Double> buildSoloMintUnitValues(List<MintRecipe> allRecipes) {
        Map<String, Double> solo = new LinkedHashMap<>();
        for (MintRecipe recipe : allRecipes) {
            if (recipe.ingredients().size() != 1 || recipe.totalFaceValue() <= 0L) {
                continue;
            }
            MintIngredient ing = recipe.ingredients().get(0);
            double unitVal = recipe.totalFaceValue() / (double) ing.count();
            solo.merge(ing.spec(), unitVal, Math::max);
            solo.merge(ing.representativeItemId(), unitVal, Math::max);
        }
        return solo;
    }

    private static double estimateIngredientIntrinsicUnitValue(
            MintIngredient ing,
            Map<String, Double> soloUnitValues,
            List<MintRecipe> allRecipes,
            GoodsCatalog liveCatalog,
            MintArbitrageRegistry arbReg,
            MintIngredient.TagMatcher matcher) {
        // 1. Explicit SPI/datapack/config intrinsic valuation override takes top priority
        Optional<Double> overrideSpec = arbReg.findOverrideIntrinsicValue(ing.spec());
        if (overrideSpec.isPresent()) {
            return overrideSpec.get();
        }
        String rep = ing.representativeItemId();
        Optional<Double> overrideRep = arbReg.findOverrideIntrinsicValue(rep);
        if (overrideRep.isPresent()) {
            return overrideRep.get();
        }

        // 2. Solo mint recipe value in active MintRecipeRegistry
        Double fromSpec = soloUnitValues.get(ing.spec());
        if (fromSpec != null && fromSpec > 0.0) {
            return fromSpec;
        }
        Double fromRep = soloUnitValues.get(rep);
        if (fromRep != null && fromRep > 0.0) {
            return fromRep;
        }
        if (matcher != null) {
            double matchedSolo = -1.0;
            for (MintRecipe r : allRecipes) {
                if (r.ingredients().size() == 1 && r.totalFaceValue() > 0L) {
                    MintIngredient rIng = r.ingredients().get(0);
                    if (rIng.matchesItem(rep, matcher)) {
                        double u = r.totalFaceValue() / (double) rIng.count();
                        if (u > matchedSolo) {
                            matchedSolo = u;
                        }
                    }
                }
            }
            if (matchedSolo > 0.0) {
                return matchedSolo;
            }
        }

        // 3. Live GoodsCatalog base price (dynamic — honors API/SPI/datapack/config catalog changes!)
        if (liveCatalog != null) {
            Optional<TradeGood> bySpec = liveCatalog.findByItemId(ing.spec());
            if (bySpec.isPresent()) {
                return (double) bySpec.get().basePrice();
            }
            Optional<TradeGood> byRep = liveCatalog.findByItemId(rep);
            if (byRep.isPresent()) {
                return (double) byRep.get().basePrice();
            }
        }

        // 4. Built-in MintArbitrageRegistry fallback intrinsic values
        Optional<Double> builtInSpec = arbReg.findIntrinsicValue(ing.spec());
        if (builtInSpec.isPresent()) {
            return builtInSpec.get();
        }
        Optional<Double> builtInRep = arbReg.findIntrinsicValue(rep);
        if (builtInRep.isPresent()) {
            return builtInRep.get();
        }
        return -1.0;
    }

    private static boolean shouldApplyMultiIngredientGrossFloor(
            MintIngredient matchedSample,
            long matchedCountSum,
            List<MintIngredient> others,
            long grossValue,
            Map<String, Double> soloUnitValues,
            List<MintRecipe> allRecipes,
            GoodsCatalog liveCatalog,
            MintArbitrageRegistry arbReg,
            MintIngredient.TagMatcher matcher) {
        double vMatched = estimateIngredientIntrinsicUnitValue(
                matchedSample, soloUnitValues, allRecipes, liveCatalog, arbReg, matcher);
        double maxOther = -1.0;
        boolean anyOtherKnown = false;
        for (MintIngredient other : others) {
            double v = estimateIngredientIntrinsicUnitValue(
                    other, soloUnitValues, allRecipes, liveCatalog, arbReg, matcher);
            if (v > 0.0) {
                anyOtherKnown = true;
                if (v > maxOther) {
                    maxOther = v;
                }
            }
        }
        if (vMatched <= 0.0 && !anyOtherKnown) {
            return true;
        }
        if (vMatched <= 0.0) {
            vMatched = grossValue / (double) Math.max(1L, matchedCountSum);
        }
        if (!anyOtherKnown) {
            long minOtherCount = Long.MAX_VALUE;
            for (MintIngredient o : others) {
                if (o.count() < minOtherCount) {
                    minOtherCount = o.count();
                }
            }
            maxOther = grossValue / (double) Math.max(1L, minOtherCount);
        }
        return vMatched > 0.0 && maxOther < vMatched * 2.0;
    }

    private static long ceilGrossWithTenPercentMargin(long grossValue, long denom) {
        if (grossValue <= 0L || denom <= 0L) {
            return 1L;
        }
        if (grossValue > Long.MAX_VALUE / 11L || denom > Long.MAX_VALUE / 10L) {
            BigInteger num = BigInteger.valueOf(grossValue).multiply(BigInteger.valueOf(11L));
            BigInteger den = BigInteger.valueOf(denom).multiply(BigInteger.valueOf(10L));
            BigInteger[] qr = num.divideAndRemainder(den);
            BigInteger res = qr[1].signum() > 0 ? qr[0].add(BigInteger.ONE) : qr[0];
            return res.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0
                    ? Long.MAX_VALUE
                    : Math.max(1L, res.longValue());
        }
        long num = grossValue * 11L;
        long den = denom * 10L;
        long q = num / den;
        long r = num % den;
        return Math.max(1L, r > 0L ? q + 1L : q);
    }
}
