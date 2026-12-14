package com.monetera.mnera.forge.compat;

import com.monetera.mnera.api.logistics.FreightQuote;
import com.monetera.mnera.api.logistics.LogisticsProvider;
import com.monetera.mnera.api.logistics.LogisticsProviderRegistry;
import com.monetera.mnera.api.logistics.LogisticsStationInfo;
import com.monetera.mnera.api.logistics.ShipmentRequest;
import com.monetera.mnera.api.logistics.ShipmentResult;
import com.monetera.mnera.api.logistics.TransportMode;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import com.monetera.mnera.village.BlockPos3i;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Zero-hard-dependency Transitera ({@code trera}) integration bridge and {@link LogisticsProvider}
 * implementation for chunk-loading upgrades (backed by {@code #mnera:hub_chunk_loader_upgrades}
 * and {@link com.monetera.mnera.api.commerce.HubUpgradeRegistry}) and 64-block 3D distance-sorted
 * scanning of nearby {@code trera:smart_port} / {@code trera:cargo_station} terminals.
 */
public final class TreraSoftBridge {

    public static final String MOD_ID = "trera";
    public static final String PROVIDER_ID = "trera:maritime_and_drone";
    public static final String CHUNK_LOADING_UPGRADE_ID = "trera:chunk_loading_upgrade";
    public static final String SMART_PORT_ID = "trera:smart_port";
    public static final String CARGO_STATION_ID = "trera:cargo_station";
    public static final int DEFAULT_SCAN_RADIUS = 64;

    private static final LogisticsProvider PROVIDER = new TreraLogisticsProvider();

    private TreraSoftBridge() {
    }

    /** Returns {@code true} when Transitera ({@code trera}) is installed. */
    public static boolean isLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(MOD_ID);
    }

    /** Registers the built-in Transitera {@link LogisticsProvider} into {@link LogisticsProviderRegistry}. */
    public static void registerProvider() {
        if (isLoaded()) {
            LogisticsProviderRegistry.global().registerFallback(PROVIDER);
        }
    }

    /**
     * Returns {@code true} if {@code stack} provides the Cooperation Hub chunk-loader role
     * (via {@code #mnera:hub_chunk_loader_upgrades}, {@code trera:chunk_loading_upgrade}, or any
     * registered {@link com.monetera.mnera.api.commerce.HubUpgradeRegistry} chunk-loader upgrade).
     */
    public static boolean isChunkLoadingUpgrade(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return TriModePowerMath.isHubChunkLoaderUpgrade(MneraIds.itemId(stack), MneraIds.ITEM_TAG_MATCHER);
    }

    /**
     * Scans already-loaded chunks within {@code radius} blocks (3D Euclidean distance) of
     * {@code center} for nearby {@code trera:smart_port} and {@code trera:cargo_station} blocks,
     * sorted ascending by 3D distance (up to 8 entries).
     */
    public static List<String> scanNearbyStations(ServerLevel level, BlockPos center, int radius) {
        if (!isLoaded() || level == null || center == null || radius <= 0) {
            return List.of();
        }
        List<LogisticsStationInfo> infos = scanTreraStations(level, center, radius);
        List<String> out = new ArrayList<>(Math.min(8, infos.size()));
        for (int i = 0; i < Math.min(8, infos.size()); i++) {
            out.add(encodeStationInfo(infos.get(i)));
        }
        return out;
    }

    /**
     * Discovers logistics stations within {@code radius} blocks from ALL providers registered in
     * {@link LogisticsProviderRegistry} (including Transitera when loaded), sorted by 3D distance
     * from {@code center} and capped at 8 descriptors for Hub and Comm Terminal sync.
     */
    public static List<String> scanAllLogisticsStations(
            ServerLevel level, String dimensionId, BlockPos center, int radius
    ) {
        if (level == null || center == null || radius <= 0) {
            return List.of();
        }
        String dim = (dimensionId == null || dimensionId.isBlank())
                ? level.dimension().location().toString()
                : dimensionId;
        BlockPos3i coreCenter = MneraIds.toCore(center);
        List<LogisticsStationInfo> aggregated = new ArrayList<>(
                LogisticsProviderRegistry.global().findAllStations(dim, coreCenter, radius)
        );
        if (isLoaded() && LogisticsProviderRegistry.global().getById(PROVIDER_ID).isEmpty()) {
            aggregated.addAll(scanTreraStations(level, center, radius));
        }
        if (aggregated.isEmpty()) {
            return List.of();
        }
        aggregated.sort(Comparator.comparingDouble(s -> {
            double dx = s.position().x() - center.getX();
            double dy = s.position().y() - center.getY();
            double dz = s.position().z() - center.getZ();
            return dx * dx + dy * dy + dz * dz;
        }));
        Set<String> unique = new LinkedHashSet<>();
        for (LogisticsStationInfo info : aggregated) {
            if (unique.size() >= 8) {
                break;
            }
            unique.add(encodeStationInfo(info));
        }
        return new ArrayList<>(unique);
    }

    private static List<LogisticsStationInfo> scanTreraStations(ServerLevel level, BlockPos center, int radius) {
        if (!isLoaded() || level == null || center == null || radius <= 0) {
            return List.of();
        }
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        double maxDistSq = (double) radius * (double) radius;
        String dimId = level.dimension().location().toString();

        record Match(LogisticsStationInfo info, double distSq) {
        }
        List<Match> matches = new ArrayList<>();
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos bp = entry.getKey();
                    double dSq = bp.distSqr(center);
                    if (dSq > maxDistSq) {
                        continue;
                    }
                    String bid = MneraIds.blockId(entry.getValue().getBlockState().getBlock());
                    if (SMART_PORT_ID.equals(bid) || CARGO_STATION_ID.equals(bid)) {
                        TransportMode mode = SMART_PORT_ID.equals(bid) ? TransportMode.MARITIME : TransportMode.AIR;
                        String stationId = bid + "@" + bp.getX() + "," + bp.getY() + "," + bp.getZ();
                        matches.add(new Match(
                                new LogisticsStationInfo(
                                        stationId,
                                        PROVIDER_ID,
                                        bid,
                                        dimId,
                                        MneraIds.toCore(bp),
                                        mode,
                                        0,
                                        0,
                                        false,
                                        Map.of("blockId", bid)
                                ),
                                dSq
                        ));
                    }
                }
            }
        }
        matches.sort(Comparator.comparingDouble(Match::distSq));
        List<LogisticsStationInfo> out = new ArrayList<>(Math.min(8, matches.size()));
        for (int i = 0; i < Math.min(8, matches.size()); i++) {
            out.add(matches.get(i).info());
        }
        return out;
    }

    private static String encodeStationInfo(LogisticsStationInfo info) {
        Object blockIdObj = info.metadata().get("blockId");
        String label = (blockIdObj instanceof String s && !s.isBlank()) ? s : info.displayName();
        BlockPos3i p = info.position();
        return label + "|" + p.x() + "," + p.y() + "," + p.z();
    }

    /** Formats a station entry ({@code "<blockIdOrLabel>|<x>,<y>,<z>"}) for client GUI display. */
    public static String formatStationLabel(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        int sep = raw.indexOf('|');
        if (sep <= 0 || sep + 1 >= raw.length()) {
            return raw;
        }
        String labelOrBlockId = raw.substring(0, sep);
        String coords = raw.substring(sep + 1);
        String display = labelOrBlockId.contains(":")
                ? MneraIds.localizedItemName(labelOrBlockId, null)
                : labelOrBlockId;
        return display + " (" + coords + ")";
    }

    private static final class TreraLogisticsProvider implements LogisticsProvider {

        @Override
        public String providerId() {
            return PROVIDER_ID;
        }

        @Override
        public int priority() {
            return 100;
        }

        @Override
        public Set<TransportMode> supportedModes() {
            return Set.of(TransportMode.MARITIME, TransportMode.AIR);
        }

        @Override
        public List<LogisticsStationInfo> findStations(String dimensionId, BlockPos3i center, int radiusBlocks) {
            if (!isLoaded() || center == null || radiusBlocks <= 0) {
                return List.of();
            }
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return List.of();
            }
            ServerLevel level = MoneteraForgeWorldManager.resolveLevel(server, dimensionId);
            if (level == null) {
                return List.of();
            }
            return scanTreraStations(level, MneraIds.toMc(center), radiusBlocks);
        }

        @Override
        public FreightQuote quoteFreight(ShipmentRequest request) {
            return FreightQuote.undeliverable(PROVIDER_ID, "status.mnera.logistics.undeliverable");
        }

        @Override
        public ShipmentResult dispatchShipment(ShipmentRequest request) {
            return ShipmentResult.rejected("status.mnera.logistics.undeliverable");
        }
    }
}
