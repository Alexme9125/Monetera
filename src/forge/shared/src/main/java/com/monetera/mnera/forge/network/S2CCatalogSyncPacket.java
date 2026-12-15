package com.monetera.mnera.forge.network;

import com.monetera.mnera.forge.client.MneraClientHandlers;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-to-client catalog synchronization packet pushed on player login, datapack {@code /reload},
 * {@code /mnera reload}, and macro market event updates so multiplayer clients keep JEI, EMI,
 * Wikiera, and handheld terminal screens synchronized with server-side goods, mint recipes,
 * categories, legal tenders, and active macro market events.
 *
 * <p>Uses GZIP compression over a bounded byte array so even large modpack catalogs stay well
 * under Minecraft's custom payload size limit.
 */
public final class S2CCatalogSyncPacket {

    private static final Logger LOGGER = LoggerFactory.getLogger("mnera");
    private static final int MAX_COMPRESSED_BYTES = 524_288;

    public final String catalogJson;

    public S2CCatalogSyncPacket(String catalogJson) {
        this.catalogJson = catalogJson == null ? "{}" : catalogJson;
    }

    /** Builds a catalog snapshot packet using the server overworld's current {@code dayTime}. */
    public static S2CCatalogSyncPacket buildForServer(MinecraftServer server) {
        long dayTime = (server != null && server.overworld() != null)
                ? server.overworld().getGameTime()
                : 0L;
        return new S2CCatalogSyncPacket(MneraRuntimeData.buildCatalogSyncJson(dayTime,
                server == null || server.overworld() == null ? java.util.List.of()
                        : MoneteraForgeSavedData.get(server).economy().macroEventRegistry().activeEventsAt(dayTime)));
    }

    /** Sends the latest server catalog snapshot to a single player. */
    public static void sendToPlayer(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        MneraForgeNetwork.sendToPlayer(player, buildForServer(player.getServer()));
    }

    /** Broadcasts the latest server catalog snapshot to all currently connected players. */
    public static void broadcastToAll(MinecraftServer server) {
        if (server == null || server.getPlayerList() == null) {
            return;
        }
        if (server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        S2CCatalogSyncPacket pkt = buildForServer(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            MneraForgeNetwork.sendToPlayer(player, pkt);
        }
    }

    public static void encode(S2CCatalogSyncPacket pkt, FriendlyByteBuf buf) {
        byte[] compressed = gzipCompress(pkt.catalogJson);
        if (compressed.length > MAX_COMPRESSED_BYTES) {
            LOGGER.warn("Monetera S2C catalog sync payload exceeded {} bytes ({}); sending empty fallback",
                    MAX_COMPRESSED_BYTES, compressed.length);
            buf.writeByteArray(gzipCompress("{}"));
            return;
        }
        buf.writeByteArray(compressed);
    }

    public static S2CCatalogSyncPacket decode(FriendlyByteBuf buf) {
        byte[] compressed = buf.readByteArray(MAX_COMPRESSED_BYTES);
        String json = gzipDecompress(compressed);
        return new S2CCatalogSyncPacket(json);
    }

    public static void handle(S2CCatalogSyncPacket pkt, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MneraClientHandlers.handleCatalogSync(pkt));
        ctx.setPacketHandled(true);
    }

    private static byte[] gzipCompress(String text) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(256, raw.length / 4));
             GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
            gzip.write(raw);
            gzip.finish();
            return baos.toByteArray();
        } catch (IOException ex) {
            return new byte[0];
        }
    }

    private static String gzipDecompress(byte[] compressed) {
        if (compressed == null || compressed.length == 0) {
            return "{}";
        }
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed));
             ByteArrayOutputStream out = new ByteArrayOutputStream(compressed.length * 4)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = gzip.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            LOGGER.warn("Failed to decompress S2C Monetera catalog sync: {}", ex.getMessage());
            return "{}";
        }
    }
}
