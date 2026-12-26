package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.util.MneraIds;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Physical client bootstrap registering all seven Monetera container screens and item model predicates
 * ({@code mnera:empty} and {@code mnera:charged}) for {@code mnera:comm_terminal}.
 */
public final class MneraForgeClient {

    private MneraForgeClient() {
    }

    public static void install(IEventBus modBus) {
        modBus.addListener(MneraForgeClient::onClientSetup);
        MinecraftForge.EVENT_BUS.addListener(MneraForgeClient::onClientLogout);
        MinecraftForge.EVENT_BUS.addListener(LandRenderer::draw);
    }

    private static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        com.monetera.mnera.village.Projection.clear();
        MneraRuntimeData.clearClientCatalogSync();
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MenuScreens.register(MneraForgeRegistries.PRIMITIVE_MINT_MACHINE_MENU.get(), PrimitiveMintMachineScreen::new);
            MenuScreens.register(MneraForgeRegistries.MINT_MACHINE_MENU.get(), MintMachineScreen::new);
            MenuScreens.register(MneraForgeRegistries.ATM_MACHINE_MENU.get(), AtmMachineScreen::new);
            MenuScreens.register(MneraForgeRegistries.COOPERATION_HUB_MENU.get(), CooperationHubScreen::new);
            MenuScreens.register(MneraForgeRegistries.BEACON_MENU.get(), BeaconScreen::new);
            MenuScreens.register(MneraForgeRegistries.COMM_TERMINAL_MENU.get(), CommTerminalScreen::new);
            MenuScreens.register(MneraForgeRegistries.MAYOR_NEGOTIATION_MENU.get(), MayorNegotiationScreen::new);

            // Register BOTH mnera:empty (used by datagen model) and mnera:charged for full compatibility
            ItemProperties.register(
                    MneraForgeRegistries.COMM_TERMINAL.get(),
                    MneraIds.id("empty"),
                    (stack, level, entity, seed) -> CommTerminalItem.getStoredFe(stack) <= 0 ? 1.0F : 0.0F
            );
            ItemProperties.register(
                    MneraForgeRegistries.COMM_TERMINAL.get(),
                    MneraIds.id("charged"),
                    (stack, level, entity, seed) -> CommTerminalItem.getStoredFe(stack) > 0 ? 1.0F : 0.0F
            );
        });
    }
}
