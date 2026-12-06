package com.monetera.mnera.api.market;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mutable price-accumulation state threaded through each {@link PricingFactor} in a
 * {@link PricingPipeline}.
 */
public final class PricingState {

    private double multiplier = 1.0;
    private long flatAdjustmentUc = 0L;
    private long floorPriceUc = 1L;
    private long ceilingPriceUc = Long.MAX_VALUE;

    private double cpiIndex = 1.0;
    private double villageFactor = 1.0;
    private double supplyFactor = 1.0;
    private double seasonFactor = 1.0;
    private double biomeFactor = 1.0;
    private double macroEventFactor = 1.0;
    private long mintArbitrageFloor = 1L;

    private final Map<String, Double> factorContributions = new LinkedHashMap<>();

    /** Creates an initialized pricing state with neutral multipliers ({@code 1.0}). */
    public PricingState() {
    }

    /**
     * Multiplies the running combined price multiplier by {@code factor} and records the
     * contribution under {@code factorId} for diagnostic inspection.
     *
     * @param factorId pricing factor identifier
     * @param factor positive finite multiplier (non-finite or {@code <= 0} values are ignored)
     */
    public void multiply(String factorId, double factor) {
        if (!Double.isFinite(factor) || factor <= 0.0) {
            return;
        }
        this.multiplier *= factor;
        if (factorId != null && !factorId.isBlank()) {
            this.factorContributions.put(factorId, factor);
        }
    }

    /**
     * Adds a signed flat UC surcharge or discount (e.g. fixed freight handling fee) applied after
     * percentage multipliers and before hard floors/ceilings.
     *
     * @param deltaUc signed flat UC adjustment
     */
    public void addFlatAdjustmentUc(long deltaUc) {
        this.flatAdjustmentUc += deltaUc;
    }

    /**
     * Raises the hard minimum unit price floor to {@code max(currentFloor, minPriceUc)}.
     *
     * @param minPriceUc minimum unit price in UC ({@code >= 1})
     */
    public void raiseFloor(long minPriceUc) {
        if (minPriceUc > this.floorPriceUc) {
            this.floorPriceUc = minPriceUc;
        }
    }

    /**
     * Lowers the hard maximum unit price ceiling to {@code min(currentCeiling, maxPriceUc)}.
     *
     * @param maxPriceUc maximum unit price in UC ({@code >= 1})
     */
    public void lowerCeiling(long maxPriceUc) {
        if (maxPriceUc >= 1L && maxPriceUc < this.ceilingPriceUc) {
            this.ceilingPriceUc = maxPriceUc;
        }
    }

    /** @return running unclamped combined multiplier */
    public double multiplier() {
        return multiplier;
    }

    /** @return cumulative flat UC adjustment */
    public long flatAdjustmentUc() {
        return flatAdjustmentUc;
    }

    /** @return hard minimum unit price floor in UC ({@code >= 1}) */
    public long floorPriceUc() {
        return floorPriceUc;
    }

    /** @return hard maximum unit price ceiling in UC */
    public long ceilingPriceUc() {
        return ceilingPriceUc;
    }

    /** @return recorded CPI factor */
    public double cpiIndex() {
        return cpiIndex;
    }

    public void setCpiIndex(double cpiIndex) {
        this.cpiIndex = cpiIndex;
    }

    /** @return recorded village liquidity factor */
    public double villageFactor() {
        return villageFactor;
    }

    public void setVillageFactor(double villageFactor) {
        this.villageFactor = villageFactor;
    }

    /** @return recorded per-item supply elasticity factor */
    public double supplyFactor() {
        return supplyFactor;
    }

    public void setSupplyFactor(double supplyFactor) {
        this.supplyFactor = supplyFactor;
    }

    /** @return recorded seasonal arbitrage factor */
    public double seasonFactor() {
        return seasonFactor;
    }

    public void setSeasonFactor(double seasonFactor) {
        this.seasonFactor = seasonFactor;
    }

    /** @return recorded biome affinity factor */
    public double biomeFactor() {
        return biomeFactor;
    }

    public void setBiomeFactor(double biomeFactor) {
        this.biomeFactor = biomeFactor;
    }

    /** @return recorded macro market event multiplier */
    public double macroEventFactor() {
        return macroEventFactor;
    }

    public void setMacroEventFactor(double macroEventFactor) {
        this.macroEventFactor = macroEventFactor;
    }

    /** @return computed minting arbitrage floor (for village sell orders) */
    public long mintArbitrageFloor() {
        return mintArbitrageFloor;
    }

    public void setMintArbitrageFloor(long mintArbitrageFloor) {
        this.mintArbitrageFloor = Math.max(1L, mintArbitrageFloor);
    }

    /** @return unmodifiable map of {@code factorId -> multiplier} recorded during evaluation */
    public Map<String, Double> factorContributions() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(factorContributions));
    }
}
