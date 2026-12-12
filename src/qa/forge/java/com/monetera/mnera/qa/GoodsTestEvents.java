package com.monetera.mnera.qa;

import com.mojang.logging.LogUtils;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Test fixture compiled only by the isolated Forge goods run. */
@Mod.EventBusSubscriber(modid = "mnera")
public final class GoodsTestEvents {
    private GoodsTestEvents() {}

    /** Only exercise the marked disposable world. */
    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        if (!java.nio.file.Files.exists(java.nio.file.Path.of("mnera-goods-test"))) return;
        ForgeGoodsCheck.run(event.getServer());
        LogUtils.getLogger().info("MNERA_GOODS_DELIVERIES_OK");
    }
}
