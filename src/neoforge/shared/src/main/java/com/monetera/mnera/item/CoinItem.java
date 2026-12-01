package com.monetera.mnera.item;

import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.platform.MneraTooltipItem;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Physical Industrial Credit coin item for one of the 9 {@link CurrencyDenomination}s.
 */
public final class CoinItem extends MneraTooltipItem {

    private final CurrencyDenomination denomination;

    public CoinItem(Properties properties, CurrencyDenomination denomination) {
        super(properties, List.of());
        this.denomination = denomination;
    }

    /** Returns the currency denomination represented by this coin item. */
    public CurrencyDenomination denomination() {
        return denomination;
    }

    @Override
    protected void addDynamicTooltips(ItemStack stack, Consumer<Component> adder) {
        adder.accept(Component.translatable(
                "tooltip.mnera.coin.value",
                denomination.value()
        ).withStyle(ChatFormatting.GOLD));
        if (denomination == CurrencyDenomination.X1 && MheraSoftBridge.isMheraLoaded()) {
            adder.accept(Component.translatable("tooltip.mnera.coin.mhera_compat")
                    .withStyle(ChatFormatting.GRAY));
        }
    }
}
