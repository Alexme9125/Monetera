package com.monetera.mnera.forge;

import com.monetera.mnera.forge.client.MneraForgeClient;
import com.monetera.mnera.forge.command.MneraForgeCommand;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.compat.SeasonSoftBridge;
import com.monetera.mnera.forge.compat.TopSoftBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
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
 * Forge 1.19.2 entrypoint for Monetera ({@code mnera}).
 * Boots cleanly in pure Vanilla Minecraft while unlocking optional IC2, LC2,
 * Serene/Ecliptic Seasons, Farmer's Delight, Kaleidoscope Cookery, TOP, Jade, and JEI bridges.
 */
@Mod(MneraIds.MOD_ID)
public final class MoneteraForgeMod {

    public static final Logger LOGGER = LoggerFactory.getLogger(MneraIds.MOD_ID);

    public MoneteraForgeMod(FMLJavaModLoadingContext context) {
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
                "Monetera (Forge 1.19.2) initialized [mhera={}, ecera={}, trera={}, seasons={}].",
                MheraBridge.isLoaded(),
                ModList.get().isLoaded("ecera"),
                TreraSoftBridge.isLoaded(),
                SeasonSoftBridge.isAnySeasonModLoaded()
        );
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            MneraForgeNetwork.register();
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
