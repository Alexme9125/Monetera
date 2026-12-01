package com.monetera.mnera.network;

import com.monetera.mnera.menu.AtmMachineMenu;
import com.monetera.mnera.menu.CommTerminalMenu;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.menu.MayorNegotiationMenu;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraWorldManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Registers and routes Mnera C2S action packets and S2C GUI synchronization packets.
 */
public final class MneraNetwork {

    private static final String PROTOCOL_VERSION = "1";

    private MneraNetwork() {
    }

    /** Registers payloads on the mod event bus across NeoForge 1.21.1 and 26.x. */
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
                MneraNetwork::handleClientSync
        );
    }

    private static void handleServerAction(MneraActionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        MneraWorldManager.handleActionPayload(player, level, payload);
    }

    private static void handleClientSync(MneraSyncPayload payload, IPayloadContext context) {
        Player player = context.player();
        if (player == null) {
            return;
        }
        switch (payload.screenType()) {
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
}
