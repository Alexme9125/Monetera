package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.network.S2CAtmSyncPacket;
import com.monetera.mnera.forge.network.S2CCatalogSyncPacket;
import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.network.S2CMayorSyncPacket;
import com.monetera.mnera.forge.network.S2CServiceSyncPacket;
import com.monetera.mnera.forge.network.S2CTerminalSyncPacket;
import net.minecraft.client.Minecraft;

/**
 * Physical client-only S2C packet dispatchers isolated from dedicated server classloading.
 */
public final class MneraClientHandlers {

    private MneraClientHandlers() {
    }

    public static void handleAtmSync(S2CAtmSyncPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AtmMachineScreen screen) {
            screen.onSync(pkt);
        }
    }

    public static void handleHubSync(S2CHubSyncPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof CooperationHubScreen screen) {
            screen.onSync(pkt);
        }
    }

    public static void handleTerminalSync(S2CTerminalSyncPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof CommTerminalScreen screen) {
            screen.onSync(pkt);
        }
    }

    public static void handleMayorSync(S2CMayorSyncPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof MayorNegotiationScreen screen) {
            screen.onSync(pkt);
        }
    }

    public static void handleServiceSync(S2CServiceSyncPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AtmMachineScreen screen) {
            screen.onServiceSync(pkt);
        } else if (mc.screen instanceof CommTerminalScreen screen) {
            screen.onServiceSync(pkt);
        }
    }

    public static void handleCatalogSync(S2CCatalogSyncPacket pkt) {
        MneraRuntimeData.applyClientCatalogSync(pkt.catalogJson);
    }
}
