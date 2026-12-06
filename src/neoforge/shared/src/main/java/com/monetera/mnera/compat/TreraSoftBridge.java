package com.monetera.mnera.compat;

import com.monetera.mnera.api.MoneteraApi;
import com.monetera.mnera.api.logistics.FreightQuote;
import com.monetera.mnera.api.logistics.LogisticsProvider;
import com.monetera.mnera.api.logistics.LogisticsStationInfo;
import com.monetera.mnera.api.logistics.ShipmentRequest;
import com.monetera.mnera.api.logistics.ShipmentResult;
import com.monetera.mnera.api.logistics.TransportMode;
import com.monetera.mnera.platform.MneraChunkTickets;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.BlockPos3i;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModList;

/**
 * Zero-hard-dependency soft bridge to Transitera ({@code trera}), registered into
 * {@link com.monetera.mnera.api.logistics.LogisticsProviderRegistry} as the default
 * maritime &amp; aerial freight provider while remaining 100% safe when Transitera is absent.
 *
 * <p>Station discovery delegates through {@link MoneteraApi#logistics()} so external freight
 * providers (Create trains, custom couriers, etc.) automatically appear alongside Transitera
 * Smart Ports and Cargo Stations in both Hub Settings and the handheld Communication Terminal.
 */
public final class TreraSoftBridge {

    public static final String PROVIDER_ID = "trera:maritime_and_drone";
    public static final String SMART_PORT_BLOCK_ID = "trera:smart_port";
    public static final String CARGO_STATION_BLOCK_ID = "trera:cargo_station";

    private static Boolean cachedLoaded;
    private static volatile MinecraftServer activeServer;

    private TreraSoftBridge() {
    }

    /** Registers the built-in Transitera {@link LogisticsProvider} into {@link MoneteraApi#logistics()}. */
    public static void install() {
        MoneteraApi.logistics().register(new TreraLogisticsProvider());
    }

    /** Updates the active server reference used by {@link LogisticsProvider#findStations}. */
    public static void setActiveServer(MinecraftServer server) {
        activeServer = server;
    }

    /** Returns {@code true} if {@code trera} is installed at runtime. */
    public static boolean isTreraLoaded() {
        if (cachedLoaded == null) {
            try {
                cachedLoaded = ModList.get() != null && ModList.get().isLoaded("trera");
            } catch (Throwable ignored) {
                cachedLoaded = false;
            }
        }
        return cachedLoaded;
    }

    /**
     * Queries all registered {@link LogisticsProvider}s (including Transitera when loaded) for
     * stations within {@code radius} blocks of {@code center}, sorting by 3D distance and returning
     * up to 8 locale-independent {@code blockIdOrName|x,y,z} descriptors.
     */
    public static List<String> findNearbyLogisticsStations(ServerLevel level, BlockPos center, int radius) {
        if (level == null || center == null || radius <= 0) {
            return List.of();
        }
        if (activeServer == null && level.getServer() != null) {
            activeServer = level.getServer();
        }
        String dimId = MneraNative.dimensionId(level);
        BlockPos3i origin = new BlockPos3i(center.getX(), center.getY(), center.getZ());
        List<LogisticsStationInfo> stations = MoneteraApi.logistics().findAllStations(dimId, origin, radius);
        if (stations.isEmpty()) {
            return List.of();
        }

        long maxDistSq = (long) radius * (long) radius;
        record StationMatch(String encoded, double distSq) {
        }
        List<StationMatch> matches = new ArrayList<>(stations.size());
        for (LogisticsStationInfo info : stations) {
            BlockPos3i bp = info.position();
            double dx = (double) bp.x() - center.getX();
            double dy = (double) bp.y() - center.getY();
            double dz = (double) bp.z() - center.getZ();
            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq > maxDistSq) {
                continue;
            }
            Object blockMeta = info.metadata().get("blockId");
            String label = (blockMeta instanceof String s && !s.isBlank()) ? s : info.displayName();
            matches.add(new StationMatch(
                    label + "|" + bp.x() + "," + bp.y() + "," + bp.z(),
                    dSq
            ));
        }

        matches.sort(Comparator.comparingDouble(StationMatch::distSq));
        int limit = Math.min(8, matches.size());
        List<String> out = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            out.add(matches.get(i).encoded());
        }
        return out;
    }

    /**
     * Formats a {@code blockIdOrName|x,y,z} station descriptor produced by
     * {@link #findNearbyLogisticsStations(ServerLevel, BlockPos, int)} using the client's
     * localized item/block name when the prefix is a registry ID, or literal label otherwise.
     */
    public static String formatStationLabel(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return "";
        }
        int sep = encoded.indexOf('|');
        if (sep <= 0 || sep >= encoded.length() - 1) {
            return encoded;
        }
        String labelOrId = encoded.substring(0, sep);
        String coords = encoded.substring(sep + 1);
        String display = labelOrId.indexOf(':') > 0
                ? MneraNative.localizedItemName(labelOrId)
                : labelOrId;
        return display + " (" + coords + ")";
    }

    private static boolean isTreraLogisticsBlock(String blockId) {
        return SMART_PORT_BLOCK_ID.equals(blockId) || CARGO_STATION_BLOCK_ID.equals(blockId);
    }

    private static ServerLevel resolveLevel(String dimensionId) {
        MinecraftServer server = activeServer;
        if (server == null || dimensionId == null || dimensionId.isBlank()) {
            return null;
        }
        for (ServerLevel lvl : server.getAllLevels()) {
            if (dimensionId.equals(MneraNative.dimensionId(lvl))) {
                return lvl;
            }
        }
        return null;
    }

    private static List<LogisticsStationInfo> scanTreraStations(
            ServerLevel level, String dimensionId, BlockPos3i center, int radiusBlocks) {
        int minCx = (center.x() - radiusBlocks) >> 4;
        int maxCx = (center.x() + radiusBlocks) >> 4;
        int minCz = (center.z() - radiusBlocks) >> 4;
        int maxCz = (center.z() + radiusBlocks) >> 4;
        long maxDistSq = (long) radiusBlocks * (long) radiusBlocks;

        record Hit(LogisticsStationInfo info, double distSq) {
        }
        List<Hit> hits = new ArrayList<>();

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                LevelChunk chunk = level.getChunk(cx, cz);
                boolean chunkForced = MneraChunkTickets.isChunkForceLoaded(level, cx, cz);
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos bp = entry.getKey();
                    double dx = (double) bp.getX() - center.x();
                    double dy = (double) bp.getY() - center.y();
                    double dz = (double) bp.getZ() - center.z();
                    double dSq = dx * dx + dy * dy + dz * dz;
                    if (dSq > maxDistSq) {
                        continue;
                    }
                    String blockId = MneraNative.blockId(entry.getValue().getBlockState());
                    if (!isTreraLogisticsBlock(blockId)) {
                        continue;
                    }
                    TransportMode mode = SMART_PORT_BLOCK_ID.equals(blockId)
                            ? TransportMode.MARITIME
                            : TransportMode.AIR;
                    int cap = SMART_PORT_BLOCK_ID.equals(blockId) ? 54 : 27;
                    String stationId = blockId + "@" + bp.getX() + "," + bp.getY() + "," + bp.getZ();
                    LogisticsStationInfo info = new LogisticsStationInfo(
                            stationId,
                            PROVIDER_ID,
                            blockId,
                            dimensionId,
                            new BlockPos3i(bp.getX(), bp.getY(), bp.getZ()),
                            mode,
                            cap,
                            cap,
                            chunkForced,
                            Map.of("blockId", blockId)
                    );
                    hits.add(new Hit(info, dSq));
                }
            }
        }
        hits.sort(Comparator.comparingDouble(Hit::distSq));
        List<LogisticsStationInfo> out = new ArrayList<>(hits.size());
        for (Hit h : hits) {
            out.add(h.info());
        }
        return out;
    }

    /** Default Transitera {@link LogisticsProvider} discovered via block registry IDs with zero class coupling. */
    private static final class TreraLogisticsProvider implements LogisticsProvider {

        private static final Set<TransportMode> MODES = EnumSet.of(TransportMode.MARITIME, TransportMode.AIR);
        private static final int STATION_SEARCH_RADIUS = 64;

        @Override
        public String providerId() {
            return PROVIDER_ID;
        }

        @Override
        public int priority() {
            return 50;
        }

        @Override
        public Set<TransportMode> supportedModes() {
            return MODES;
        }

        @Override
        public List<LogisticsStationInfo> findStations(String dimensionId, BlockPos3i center, int radiusBlocks) {
            if (!isTreraLoaded() || center == null || radiusBlocks <= 0) {
                return List.of();
            }
            ServerLevel level = resolveLevel(dimensionId);
            if (level == null) {
                return List.of();
            }
            return scanTreraStations(level, dimensionId, center, radiusBlocks);
        }

        @Override
        public FreightQuote quoteFreight(ShipmentRequest request) {
            if (!isTreraLoaded()) {
                return FreightQuote.undeliverable(PROVIDER_ID, "status.mnera.logistics.trera_absent");
            }
            List<LogisticsStationInfo> origins = findStations(request.dimensionId(), request.originPos(), STATION_SEARCH_RADIUS);
            List<LogisticsStationInfo> dests = findStations(request.dimensionId(), request.destinationPos(), STATION_SEARCH_RADIUS);
            if (origins.isEmpty() || dests.isEmpty()) {
                return FreightQuote.undeliverable(PROVIDER_ID, "status.mnera.logistics.no_station");
            }
            TransportMode chosen = origins.get(0).mode();
            double dist = Math.max(16.0, request.horizontalDistance());
            long stacks = Math.max(1L, (request.totalItemCount() + 63L) / 64L);
            long costUc = Math.max(1L, Math.round((dist / 128.0) * (chosen == TransportMode.MARITIME ? 4.0 : 7.0) * stacks));
            long energyEu = Math.max(100L, Math.round(dist * (chosen == TransportMode.MARITIME ? 2.5 : 6.0) * stacks));
            long transitTicks = Math.max(40L, Math.round(dist * (chosen == TransportMode.MARITIME ? 1.5 : 0.7)));
            return FreightQuote.deliverable(PROVIDER_ID, chosen, costUc, energyEu, transitTicks);
        }

        @Override
        public ShipmentResult dispatchShipment(ShipmentRequest request) {
            FreightQuote quote = quoteFreight(request);
            if (!quote.deliverable()) {
                return ShipmentResult.rejected(quote.reasonKey());
            }
            if (quote.freightCostUc() > request.maxFreightBudgetUc()) {
                return ShipmentResult.rejected("status.mnera.logistics.over_budget");
            }
            return ShipmentResult.accepted(
                    "trera-" + request.shipmentId(),
                    quote.freightCostUc(),
                    quote.estimatedTransitTicks()
            );
        }
    }
}
