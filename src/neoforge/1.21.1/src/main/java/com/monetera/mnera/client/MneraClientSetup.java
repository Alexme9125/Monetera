package com.monetera.mnera.client;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.world.MneraDataLoader;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * NeoForge 1.21.1 client setup registering all seven Monetera menu screens,
 * {@code mnera:comm_terminal} item model predicates ({@code mnera:empty} &amp; {@code mnera:charged}),
 * and client catalog sync cleanup on server disconnect.
 */
public final class MneraClientSetup {

    private MneraClientSetup() {
    }

    /** Installs client-only mod and game event bus listeners on 1.21.1. */
    public static void install(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderLevelStageEvent.class, LandRenderer::draw);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class,
                event -> com.monetera.mnera.village.Projection.clear());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class,
                event -> MneraDataLoader.clearClientCatalogSync());

        modBus.addListener(RegisterMenuScreensEvent.class, event -> {
            event.register(MneraRegistries.PRIMITIVE_MINT_MACHINE_MENU.get(), PrimitiveMintMachineScreen::new);
            event.register(MneraRegistries.MINT_MACHINE_MENU.get(), MintMachineScreen::new);
            event.register(MneraRegistries.ATM_MACHINE_MENU.get(), AtmMachineScreen::new);
            event.register(MneraRegistries.COOPERATION_HUB_MENU.get(), CooperationHubScreen::new);
            event.register(MneraRegistries.BEACON_MENU.get(), BeaconScreen::new);
            event.register(MneraRegistries.COMM_TERMINAL_MENU.get(), CommTerminalScreen::new);
            event.register(MneraRegistries.MAYOR_NEGOTIATION_MENU.get(), MayorNegotiationScreen::new);
        });

        modBus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(() -> {
            ItemProperties.register(
                    MneraRegistries.COMM_TERMINAL_ITEM.get(),
                    ResourceLocation.fromNamespaceAndPath(MneraConstants.MOD_ID, "empty"),
                    (stack, level, entity, seed) -> CommTerminalItem.getEnergyFe(stack) <= 0 ? 1.0F : 0.0F
            );
            ItemProperties.register(
                    MneraRegistries.COMM_TERMINAL_ITEM.get(),
                    ResourceLocation.fromNamespaceAndPath(MneraConstants.MOD_ID, "charged"),
                    (stack, level, entity, seed) -> CommTerminalItem.getEnergyFe(stack) > 0 ? 1.0F : 0.0F
            );
        }));
    }
}
