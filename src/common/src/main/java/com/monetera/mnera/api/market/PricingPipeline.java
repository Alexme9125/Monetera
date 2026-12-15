package com.monetera.mnera.api.market;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Thread-safe, deterministic priority-ordered composable pricing pipeline decomposing
 * {@link MacroEconomyEngine#quotePrice} into Monetera's 6 built-in pricing factors
 * (CPI, Village Liquidity, Supply Elasticity, Season, Biome, Mint Arbitrage Floor) plus
 * active {@link MacroMarketEvent} multipliers and arbitrary addon {@link PricingFactor}s.
 *
 * <p>With zero external factors and zero active market events, output is bit-for-bit identical
 * to the classic monolithic pricing formula.
 */
public final class PricingPipeline {

    public static final int PRIORITY_CPI = 100;
    public static final int PRIORITY_VILLAGE_LIQUIDITY = 200;
    public static final int PRIORITY_SUPPLY_ELASTICITY = 300;
    public static final int PRIORITY_SEASON = 400;
    public static final int PRIORITY_BIOME = 500;
    public static final int PRIORITY_MACRO_EVENT = 550;
    public static final int PRIORITY_MINT_ARBITRAGE_FLOOR = 1000;

    public static final String FACTOR_CPI = "mnera:cpi";
    public static final String FACTOR_VILLAGE_LIQUIDITY = "mnera:village_liquidity";
    public static final String FACTOR_SUPPLY_ELASTICITY = "mnera:supply_elasticity";
    public static final String FACTOR_SEASON = "mnera:season";
    public static final String FACTOR_BIOME = "mnera:biome";
    public static final String FACTOR_MACRO_EVENT = "mnera:macro_event";
    public static final String FACTOR_MINT_ARBITRAGE_FLOOR = "mnera:mint_arbitrage_floor";

    private static final Comparator<PricingFactor> FACTOR_ORDER = Comparator
            .comparingInt(PricingFactor::priority)
            .thenComparing(f -> f.factorId().toLowerCase(Locale.ROOT));

    private static final PricingPipeline GLOBAL = createDefault();

    /** @return shared global {@link PricingPipeline} instance */
    public static PricingPipeline global() {
        return GLOBAL;
    }

    /**
     * Full breakdown returned by {@link #evaluate(PricingContext)}.
     *
     * @param quote backwards-compatible {@link MacroEconomyEngine.PriceQuote}
     * @param macroEventFactor multiplier contributed by active {@link MacroMarketEvent}s
     * @param mintArbitrageFloor minimum sell floor enforced by mint arbitrage protection
     * @param factorBreakdown ordered map of every contributing {@code factorId -> multiplier}
     */
    public record PricingResult(
            MacroEconomyEngine.PriceQuote quote,
            double macroEventFactor,
            long mintArbitrageFloor,
            Map<String, Double> factorBreakdown) {
        public PricingResult {
            Objects.requireNonNull(quote, "quote");
            factorBreakdown = factorBreakdown == null
                    ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(factorBreakdown));
        }

        /** @return final unit price in UC ({@code >= 1}) */
        public long finalUnitPrice() {
            return quote.finalUnitPrice();
        }
    }

    private final List<PricingFactor> factors = new ArrayList<>();

    /** Creates an empty pipeline. Use {@link #createDefault()} for the standard 6-factor chain. */
    public PricingPipeline() {
    }

    /**
     * Creates a pipeline pre-populated with Monetera's 6 built-in pricing factors plus the
     * {@link MacroMarketEvent} multiplier stage.
     *
     * @return default pricing pipeline
     */
    public static PricingPipeline createDefault() {
        PricingPipeline pipeline = new PricingPipeline();
        pipeline.registerBuiltInDefaults();
        return pipeline;
    }

    /** Registers Monetera's built-in 6-factor pricing chain and macro market event stage. */
    public synchronized void registerBuiltInDefaults() {
        registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return FACTOR_CPI;
            }

            @Override
            public int priority() {
                return PRIORITY_CPI;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                double cpi = ctx.engine().computeCpi();
                state.setCpiIndex(cpi);
                state.multiply(FACTOR_CPI, cpi);
            }
        });

        registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return FACTOR_VILLAGE_LIQUIDITY;
            }

            @Override
            public int priority() {
                return PRIORITY_VILLAGE_LIQUIDITY;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                double fv = ctx.engine().computeVillageLiquidityFactor(
                        ctx.villageLevel(), ctx.villageBalance(), ctx.isVillageBuying());
                state.setVillageFactor(fv);
                state.multiply(FACTOR_VILLAGE_LIQUIDITY, fv);
            }
        });

        registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return FACTOR_SUPPLY_ELASTICITY;
            }

            @Override
            public int priority() {
                return PRIORITY_SUPPLY_ELASTICITY;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                double fs = ctx.engine().computeSupplyElasticityFactor(ctx.good().itemId());
                state.setSupplyFactor(fs);
                state.multiply(FACTOR_SUPPLY_ELASTICITY, fs);
            }
        });

        registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return FACTOR_SEASON;
            }

            @Override
            public int priority() {
                return PRIORITY_SEASON;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                double fse = ctx.engine().computeSeasonFactor(
                        ctx.good(), ctx.currentSeason(), ctx.isVillageBuying());
                state.setSeasonFactor(fse);
                state.multiply(FACTOR_SEASON, fse);
            }
        });

        registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return FACTOR_BIOME;
            }

            @Override
            public int priority() {
                return PRIORITY_BIOME;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                double fb = ctx.engine().computeBiomeFactor(
                        ctx.good(), ctx.biomeId(), ctx.isVillageBuying());
                state.setBiomeFactor(fb);
                state.multiply(FACTOR_BIOME, fb);
            }
        });

        registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return FACTOR_MACRO_EVENT;
            }

            @Override
            public int priority() {
                return PRIORITY_MACRO_EVENT;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                MacroEventRegistry events = ctx.engine().macroEventRegistry();
                double fm = events.effectivePriceMultiplier(
                        ctx.good(), ctx.biomeId(), ctx.isVillageBuying(), ctx.currentTick());
                state.setMacroEventFactor(fm);
                if (fm != 1.0) {
                    state.multiply(FACTOR_MACRO_EVENT, fm);
                }
            }
        });

        registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return FACTOR_MINT_ARBITRAGE_FLOOR;
            }

            @Override
            public int priority() {
                return PRIORITY_MINT_ARBITRAGE_FLOOR;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                if (!ctx.isVillageBuying()) {
                    long floor = ctx.engine().computeMintingArbitrageFloor(ctx.good().itemId());
                    state.setMintArbitrageFloor(floor);
                    state.raiseFloor(floor);
                }
            }
        });
    }

    /**
     * Registers or replaces a {@link PricingFactor} by its {@link PricingFactor#factorId()},
     * preserving deterministic priority ordering.
     *
     * @param factor pricing factor to register
     */
    public synchronized void registerFactor(PricingFactor factor) {
        Objects.requireNonNull(factor, "factor must not be null");
        if (factor.factorId() == null || factor.factorId().isBlank()) {
            throw new IllegalArgumentException("PricingFactor factorId must not be blank");
        }
        String normId = factor.factorId().trim().toLowerCase(Locale.ROOT);
        factors().removeIf(existing -> existing.factorId().trim().toLowerCase(Locale.ROOT).equals(normId));
        factors().add(factor);
        factors().sort(FACTOR_ORDER);
    }

    /**
     * Removes a pricing factor by ID.
     *
     * @param factorId factor ID
     * @return {@code true} if removed
     */
    public synchronized boolean unregisterFactor(String factorId) {
        if (factorId == null || factorId.isBlank()) {
            return false;
        }
        String normId = factorId.trim().toLowerCase(Locale.ROOT);
        return factors().removeIf(existing -> existing.factorId().trim().toLowerCase(Locale.ROOT).equals(normId));
    }

    /** @return unmodifiable list of all registered factors in execution order */
    public synchronized List<PricingFactor> allFactors() {
        return Collections.unmodifiableList(new ArrayList<>(factors()));
    }

    /** Resets this pipeline back to the built-in default factor chain (for test isolation). */
    public synchronized void resetToBuiltIn() {
        factors().clear();
        registerBuiltInDefaults();
    }

    /**
     * Executes all registered {@link PricingFactor}s in deterministic priority order, clamps the
     * combined multiplier to {@link MneraConfig#minPriceMultiplier()}..{@link MneraConfig#maxPriceMultiplier()},
     * applies flat adjustments, and enforces hard floors (including mint arbitrage floors) and ceilings.
     *
     * @param context quote context
     * @return complete pricing result
     */
    public PricingResult evaluate(PricingContext context) {
        return evaluate(context, 1.0);
    }

    /** Evaluates a generated order with a single market draw before clamping and hard price limits. */
    public PricingResult evaluate(PricingContext context, double orderFactor) {
        if (!Double.isFinite(orderFactor) || orderFactor <= 0) {
            throw new IllegalArgumentException("Invalid order price multiplier");
        }
        Objects.requireNonNull(context, "context must not be null");
        List<PricingFactor> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(factors());
        }

        PricingState state = new PricingState();
        for (PricingFactor factor : snapshot) {
            factor.apply(context, state);
        }

        MneraConfig cfg = context.engine().config();
        if (orderFactor != 1.0) {
            state.multiply("mnera:order_variation", orderFactor);
        }
        double rawCombined = state.multiplier();
        double clamped = clamp(rawCombined, cfg.minPriceMultiplier(), cfg.maxPriceMultiplier());
        long baseScaled = Math.round(context.good().basePrice() * clamped);
        long adjusted = Math.max(1L, baseScaled + state.flatAdjustmentUc());
        long finalPrice = Math.max(adjusted, state.floorPriceUc());
        if (state.ceilingPriceUc() < finalPrice) {
            finalPrice = Math.max(1L, state.ceilingPriceUc());
        }

        MacroEconomyEngine.PriceQuote quote = new MacroEconomyEngine.PriceQuote(
                finalPrice,
                context.good().basePrice(),
                clamped,
                state.cpiIndex(),
                state.villageFactor(),
                state.supplyFactor(),
                state.seasonFactor(),
                state.biomeFactor());
        return new PricingResult(
                quote,
                state.macroEventFactor(),
                state.mintArbitrageFloor(),
                state.factorContributions());
    }

    private static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return Math.max(min, Math.min(max, 1.0));
        }
        return Math.max(min, Math.min(max, value));
    }

    private List<PricingFactor> factors() {
        return this == GLOBAL ? RegistrationBatch.view(this, factors) : factors;
    }
}
