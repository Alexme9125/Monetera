package com.monetera.mnera.progress;

import com.monetera.mnera.village.BasketSettlement;
import net.minecraft.server.level.ServerPlayer;

/** Player milestones shared by both loaders. Call only after settlement succeeds. */
public final class CommerceProgress {
    private CommerceProgress() {}

    /** Cash has been credited to a bank account. */
    public static void deposit(ServerPlayer player) {
        ProgressPlatform.award(player, "deposit", "deposited");
    }

    /** A new company has been created. */
    public static void company(ServerPlayer player) {
        ProgressPlatform.award(player, "company", "created");
    }

    /** A new partnership has been signed. */
    public static void partnership(ServerPlayer player) {
        ProgressPlatform.award(player, "partnership", "signed");
    }

    /** The player bought goods from a village. */
    public static void purchase(ServerPlayer player, boolean remote) {
        ProgressPlatform.award(player, "trade", "bought");
        if (remote) ProgressPlatform.award(player, "remote", "settled");
    }

    /** The player delivered goods to a village. */
    public static void delivery(ServerPlayer player, boolean remote) {
        ProgressPlatform.award(player, "trade", "sold");
        if (remote) ProgressPlatform.award(player, "remote", "settled");
    }

    /** Single-sided carts count only toward the action actually performed. */
    public static void cart(ServerPlayer player, boolean remote, BasketSettlement.Result result) {
        if (!result.success()) return;
        if (result.purchased() && result.delivered()) basket(player, remote);
        else if (result.purchased()) purchase(player, remote);
        else delivery(player, remote);
    }

    /** The net settlement milestone requires both a purchase and a delivery. */
    public static void basket(ServerPlayer player, boolean remote) {
        purchase(player, remote);
        delivery(player, false);
        ProgressPlatform.award(player, "basket", "settled");
    }

    /** A partnered village has advanced a level. */
    public static void upgrade(ServerPlayer player) {
        ProgressPlatform.award(player, "upgrade", "upgraded");
    }
}
