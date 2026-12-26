package com.monetera.mnera.network;

import com.monetera.mnera.menu.AtmMachineMenu;
import com.monetera.mnera.menu.CommTerminalMenu;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.menu.MayorNegotiationMenu;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraDataLoader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Registers and routes Monetera C2S action packets, S2C GUI synchronization packets,
 * and S2C multiplayer catalog synchronization packets.
 */
public final class MneraNetwork {

    private static final String PROTOCOL_VERSION = "9";

    private MneraNetwork() {
    }

    /** Registers all payloads on the mod event bus across NeoForge 1.21.1, 26.1.2, and 26.2. */
    public static void install(IEventBus modBus, Dist side) {
        MneraNative.registerPayloads(
                modBus,
                side,
                PROTOCOL_VERSION,
                MneraActionPayload.TYPE,
                MneraActionPayload.STREAM_CODEC,
                MneraNetwork::handleServerAction,
                MneraSyncPayload.TYPE,
                MneraSyncPayload.STREAM_CODEC,
                MneraNetwork::handleClientSync,
                MneraCatalogSyncPayload.TYPE,
                MneraCatalogSyncPayload.STREAM_CODEC,
                MneraNetwork::handleClientCatalogSync
        );
    }

    private static void handleServerAction(MneraActionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        MneraActionRegistry.dispatch(player, level, payload);
    }

    private static void handleClientSync(MneraSyncPayload payload, IPayloadContext context) {
        Player player = context.player();
        if (player == null) {
            return;
        }
        switch (payload.screenType()) {
            case "OUTLINE" -> com.monetera.mnera.village.Projection.accept(payload.payloadJson());
            case "BEACON" -> {
                if (player.containerMenu instanceof com.monetera.mnera.village.BeaconMenu menu)
                    menu.sync(payload.blockPos(),payload.payloadJson());
            }
            case "ATM" -> {
                if (player.containerMenu instanceof AtmMachineMenu menu) {
                    menu.applyClientSync(payload.payloadJson());
                }
            }
            case "HUB" -> {
                if (player.containerMenu instanceof CooperationHubMenu menu) {
                    menu.applyClientSync(payload.payloadJson());
                }
            }
            case "TERMINAL" -> {
                if (player.containerMenu instanceof CommTerminalMenu menu) {
                    menu.applyClientSync(payload.payloadJson());
                }
            }
            case "MAYOR" -> {
                if (player.containerMenu instanceof MayorNegotiationMenu menu) {
                    menu.applyClientSync(payload.payloadJson());
                }
            }
            default -> {
            }
        }
    }

    private static void handleClientCatalogSync(MneraCatalogSyncPayload payload, IPayloadContext context) {
        if (payload != null) {
            MneraDataLoader.applyClientCatalogSync(payload.catalogJson());
        }
    }
}
