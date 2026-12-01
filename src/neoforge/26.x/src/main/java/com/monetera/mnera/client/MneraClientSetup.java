package com.monetera.mnera.client;

import com.monetera.mnera.MneraRegistries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * NeoForge 26.x client setup registering all 5 Mnera menu screens.
 */
public final class MneraClientSetup {

    private MneraClientSetup() {
    }

    /** Installs client-only mod event bus listeners on 26.x. */
    public static void install(IEventBus modBus) {
        modBus.addListener(RegisterMenuScreensEvent.class, event -> {
            event.register(MneraRegistries.PRIMITIVE_MINT_MACHINE_MENU.get(), PrimitiveMintMachineScreen::new);
            event.register(MneraRegistries.MINT_MACHINE_MENU.get(), MintMachineScreen::new);
            event.register(MneraRegistries.ATM_MACHINE_MENU.get(), AtmMachineScreen::new);
            event.register(MneraRegistries.COOPERATION_HUB_MENU.get(), CooperationHubScreen::new);
            event.register(MneraRegistries.COMM_TERMINAL_MENU.get(), CommTerminalScreen::new);
            event.register(MneraRegistries.MAYOR_NEGOTIATION_MENU.get(), MayorNegotiationScreen::new);
        });
    }
}
