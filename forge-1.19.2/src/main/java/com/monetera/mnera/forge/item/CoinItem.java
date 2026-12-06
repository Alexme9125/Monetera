package com.monetera.mnera.forge.item;

import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/**
 * Universal Currency legal-tender coin item representing one of the 9 denominations
 * ({@code 1x..1000x}).
 */
public class CoinItem extends Item {

    private final CurrencyDenomination denomination;

    public CoinItem(CurrencyDenomination denomination, Properties properties) {
        super(properties);
        this.denomination = denomination;
    }

    /** Returns the currency denomination represented by this coin item. */
    public CurrencyDenomination denomination() {
        return denomination;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        long syncedVal = MneraRuntimeData.clientLegalTenders().valueOf(MneraIds.itemId(stack));
        long faceVal = syncedVal > 0L ? syncedVal : denomination.value();
        tooltip.add(Component.translatable("tooltip.mnera.coin.value", faceVal)
                .withStyle(ChatFormatting.GOLD));
        if (denomination == CurrencyDenomination.X1 && MheraBridge.isLoaded()) {
            tooltip.add(Component.translatable("tooltip.mnera.coin.mhera_compat")
                    .withStyle(ChatFormatting.GRAY));
        }
    }
}
