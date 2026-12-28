package com.monetera.mnera.village;

import com.monetera.mnera.core.MintRecipeRegistry;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;

/** Neither blank nor sealed output is cash. Only the issuing bank can clear the serial. */
public final class MintPress {
    private MintPress() {}
    public static String stamp(ItemStack stack) { return TradeItems.text(stack, "mnera_commission"); }
    public static boolean accepts(ItemStack input, boolean primitive) {
        return !input.isEmpty() && MintOrders.BLANK.equals(TradeItems.id(input))
                && MintOrders.press(stamp(input), 0, primitive).isPresent();
    }
    public static Optional<MintRecipeRegistry.MatchResult> match(ItemStack a, ItemStack b, boolean primitive) {
        if (accepts(a, primitive)) return MintOrders.press(stamp(a), 0, primitive);
        if (accepts(b, primitive)) return MintOrders.press(stamp(b), 1, primitive);
        return Optional.empty();
    }
    public static ItemStack output(ItemStack a, ItemStack b, MintRecipeRegistry.MatchResult match) {
        return TradeItems.seal(MintOrders.CASE, stamp(match.consumeSlot0() > 0 ? a : b));
    }
}
