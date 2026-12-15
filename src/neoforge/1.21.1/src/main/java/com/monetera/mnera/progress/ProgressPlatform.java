package com.monetera.mnera.progress;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Server-side criteria for player actions that have no vanilla trigger. */
final class ProgressPlatform {
    private ProgressPlatform() {}

    /** Look up the current data pack entry so a reload or a disabled advancement is safe. */
    static void award(ServerPlayer player, String name, String criterion) {
        var server = player.getServer();
        if (server == null) return;
        var entry = server.getAdvancements().get(
                ResourceLocation.fromNamespaceAndPath("mnera", "commerce/" + name));
        if (entry != null && entry.value().criteria().containsKey(criterion)) {
            player.getAdvancements().award(entry, criterion);
        }
    }
}
