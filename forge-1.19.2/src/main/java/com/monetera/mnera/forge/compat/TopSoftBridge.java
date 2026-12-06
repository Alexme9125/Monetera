package com.monetera.mnera.forge.compat;

import com.monetera.mnera.forge.compat.top.MneraTopPlugin;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Isolated optional The One Probe ({@code theoneprobe}) IMC entrypoint.
 * Defers loading {@link MneraTopPlugin} until {@code theoneprobe} is confirmed present at runtime
 * so standalone launches never touch {@code mcjty.theoneprobe.*} classes.
 */
public final class TopSoftBridge {

    public static final String MOD_ID = "theoneprobe";
    private static final Logger LOGGER = LoggerFactory.getLogger("mnera");

    private TopSoftBridge() {
    }

    /** Enqueues The One Probe IMC provider registration when {@code theoneprobe} is loaded. */
    public static void enqueueImc() {
        if (!ModList.get().isLoaded(MOD_ID)) {
            return;
        }
        try {
            MneraTopPlugin.enqueueImc();
        } catch (Throwable t) {
            LOGGER.debug("Skipping optional TOP registration: {}", t.getMessage());
        }
    }
}
