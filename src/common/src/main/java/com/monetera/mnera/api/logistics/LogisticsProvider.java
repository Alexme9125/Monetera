package com.monetera.mnera.api.logistics;

import com.monetera.mnera.village.BlockPos3i;

import java.util.List;
import java.util.Set;

/**
 * Pure-Java SPI allowing freight and transport mods (such as Transitera {@code trera}, Create
 * trains, or custom courier networks) to integrate stations, freight quotes, cargo dispatch, and
 * village logistics pad blueprints into Monetera without coupling {@code :common} to any platform
 * or third-party mod class.
 */
public interface LogisticsProvider {

    /**
     * Unique provider identifier (e.g. {@code "trera:maritime_and_drone"} or {@code "create:rail"}).
     *
     * @return non-blank provider ID
     */
    String providerId();

    /**
     * Deterministic evaluation priority (lower values execute earlier). Defaults to {@code 100}.
     *
     * @return priority integer
     */
    default int priority() {
        return 100;
    }

    /**
     * Set of transport modes supported by this provider.
     *
     * @return non-null set of supported modes
     */
    Set<TransportMode> supportedModes();

    /**
     * Discovers logistics stations operated by this provider near {@code center} within
     * {@code radiusBlocks} in {@code dimensionId}.
     *
     * @param dimensionId dimension registry key
     * @param center search center block coordinate
     * @param radiusBlocks horizontal search radius in blocks
     * @return list of discovered stations (empty if none)
     */
    List<LogisticsStationInfo> findStations(String dimensionId, BlockPos3i center, int radiusBlocks);

    /**
     * Quotes freight cost, energy, and transit duration for {@code request}.
     *
     * @param request proposed shipment
     * @return {@link FreightQuote} (never {@code null}; return {@link FreightQuote#undeliverable} if unsupported)
     */
    FreightQuote quoteFreight(ShipmentRequest request);

    /**
     * Dispatches an approved freight shipment.
     *
     * @param request shipment request
     * @return {@link ShipmentResult} (never {@code null})
     */
    ShipmentResult dispatchShipment(ShipmentRequest request);

    /**
     * Optional village expansion logistics pad blueprints contributed by this provider.
     *
     * @return list of pad blueprints (empty by default)
     */
    default List<LogisticsPadBlueprint> padBlueprints() {
        return List.of();
    }
}
