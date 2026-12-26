package com.monetera.mnera.client;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.world.MneraDataLoader;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * NeoForge 26.x client setup registering all seven Monetera menu screens and catalog sync cleanup.
 */
public final class MneraClientSetup {

    private MneraClientSetup() {
    }

    /** Installs client-only mod and game event bus listeners on 26.x. */
    public static void install(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent.class, LandRenderer::draw);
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
    }
}
