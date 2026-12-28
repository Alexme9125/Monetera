package com.monetera.mnera;

import com.monetera.mnera.api.MoneteraApi;
import com.monetera.mnera.client.MneraClientSetup;
import com.monetera.mnera.command.MneraCommands;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.compat.TopSoftBridge;
import com.monetera.mnera.compat.TreraSoftBridge;
import com.monetera.mnera.network.MneraNetwork;
import com.monetera.mnera.platform.MneraChunkTickets;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Primary NeoForge entrypoint for Monetera ({@code mnera}),
 * supporting NeoForge 1.21.1, 26.1.2, and 26.2 with zero hard dependencies on optional mods.
 */
@Mod(MneraConstants.MOD_ID)
public final class MoneteraMod {

    private static final Logger LOGGER = LoggerFactory.getLogger(MoneteraMod.class);

    public MoneteraMod(IEventBus modBus, Dist side) {
        int discoveredExtensions = MoneteraApi.discoverExtensions((extId, err) ->
                LOGGER.warn("Monetera SPI extension '{}' failed during registration: {}", extId, err.getMessage(), err)
        );

        MneraRegistries.install(modBus);
        MneraChunkTickets.install(modBus);
        MneraNative.registerCapabilities(modBus);
        MneraNetwork.install(modBus, side);
        MheraSoftBridge.install(modBus);
        TreraSoftBridge.install();
        TopSoftBridge.install(modBus);

        IEventBus gameBus = NeoForge.EVENT_BUS;
        MneraDataLoader.install(gameBus);
        MneraWorldManager.install(gameBus);
        MneraCommands.install(gameBus);

        if (side == Dist.CLIENT) {
            MneraClientSetup.install(modBus);
        }

        LOGGER.info(
                "Monetera {} initialized (SPI extensions={}, optional compat: mhera={}, ecera={}, trera={}, avera={})",
                ModList.get().getModContainerById(MneraConstants.MOD_ID)
                        .map(mod -> mod.getModInfo().getVersion().toString()).orElse("development"),
                discoveredExtensions,
                MheraSoftBridge.isMheraLoaded(),
                ModList.get() != null && ModList.get().isLoaded(MneraConstants.MOD_ECERA),
                TreraSoftBridge.isTreraLoaded(),
                ModList.get() != null && ModList.get().isLoaded("avera")
        );
    }
}
