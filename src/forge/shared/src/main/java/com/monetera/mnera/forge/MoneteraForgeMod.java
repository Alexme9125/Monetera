package com.monetera.mnera.forge;

import com.monetera.mnera.api.MoneteraApi;
import com.monetera.mnera.forge.client.MneraForgeClient;
import com.monetera.mnera.forge.command.MneraForgeCommand;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.compat.SeasonSoftBridge;
import com.monetera.mnera.forge.compat.TopSoftBridge;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.network.S2CCatalogSyncPacket;
import com.monetera.mnera.forge.util.ForgeCompat;
import com.monetera.mnera.forge.util.MneraChunkTickets;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Forge 1.19.2 entrypoint for Monetera ({@code mnera}) 4.0.0.
 * Boots cleanly in pure Vanilla Minecraft while unlocking optional Machinera, Ecolera, Transitera,
 * Serene/Ecliptic Seasons, Farmer's Delight, Kaleidoscope Cookery, TOP, Jade, WTHIT, JEI, EMI,
 * and Wikiera bridges without a single Mixin.
 */
@Mod(MneraIds.MOD_ID)
public final class MoneteraForgeMod {

    public static final Logger LOGGER = LoggerFactory.getLogger(MneraIds.MOD_ID);

    public MoneteraForgeMod(FMLJavaModLoadingContext context) {
        int extensionsLoaded = MoneteraApi.discoverExtensions((extId, err) ->
                LOGGER.warn("Monetera SPI extension '{}' failed during discovery: {}", extId, err.getMessage()));
        MneraRuntimeData.bootstrapExternalConfig();

        IEventBus modBus = context.getModEventBus();
        MneraForgeRegistries.register(modBus);
        modBus.addListener(this::onCommonSetup);
        modBus.addListener(this::onInterModEnqueue);

        MinecraftForge.EVENT_BUS.register(MoneteraForgeWorldManager.class);
        MinecraftForge.EVENT_BUS.addListener(this::onAddReloadListeners);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            MneraForgeClient.install(modBus);
        }

        LOGGER.info(
                "Monetera {} (Forge {}) initialized [spiExtensions={}, mhera={}, ecera={}, trera={}, seasons={}].",
                ModList.get().getModContainerById(MneraIds.MOD_ID)
                        .map(mod -> mod.getModInfo().getVersion().toString()).orElse("development"),
                ForgeCompat.mcVersionLabel(),
                extensionsLoaded,
                MheraBridge.isLoaded(),
                ModList.get().isLoaded("ecera"),
                TreraSoftBridge.isLoaded(),
                SeasonSoftBridge.isAnySeasonModLoaded()
        );
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            MneraForgeNetwork.register();
            MneraRuntimeData.setCatalogSyncBroadcaster(S2CCatalogSyncPacket::broadcastToAll);
            MheraBridge.initCommonSetup();
            TreraSoftBridge.registerProvider();
            MneraChunkTickets.registerValidationCallback();
            MneraRuntimeData.refreshModdedProfessions();
        });
    }

    private void onInterModEnqueue(InterModEnqueueEvent event) {
        TopSoftBridge.enqueueImc();
    }

    private void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(MneraRuntimeData.createReloadListener());
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        MneraForgeCommand.register(event.getDispatcher());
    }
}
