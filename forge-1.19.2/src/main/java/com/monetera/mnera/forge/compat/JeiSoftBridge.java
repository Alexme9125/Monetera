package com.monetera.mnera.forge.compat;

import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModList;

/**
 * Zero-hard-dependency JEI ({@code jei}) soft integration helper exposing client-synchronized
 * {@code mnera:primitive_minting}, {@code mnera:minting}, and {@code mnera:village_trade} catalogs
 * (including Pass-3 tag-expanded goods) for JEI, EMI, and Wikiera.
 */
public final class JeiSoftBridge {

    public static final String MOD_ID = "jei";
    public static final ResourceLocation CATEGORY_PRIMITIVE_MINTING = MneraIds.id("primitive_minting");
    public static final ResourceLocation CATEGORY_INDUSTRIAL_MINTING = MneraIds.id("minting");
    public static final ResourceLocation CATEGORY_VILLAGE_TRADE = MneraIds.id("village_trade");

    private JeiSoftBridge() {
    }

    /** Returns {@code true} when JEI is loaded at runtime. */
    public static boolean isLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(MOD_ID);
    }

    /** Returns all active {@link MintRecipe} entries eligible for {@code mnera:primitive_mint_machine}. */
    public static List<MintRecipe> getPrimitiveMintingRecipes() {
        Predicate<String> modLoaded = mod -> ModList.get() != null && ModList.get().isLoaded(mod);
        return MneraRuntimeData.clientMintRecipes().getPrimitiveRecipes(modLoaded);
    }

    /** Returns all active {@link MintRecipe} entries for {@code mnera:mint_machine} filtered by loaded mods. */
    public static List<MintRecipe> getActiveMintingRecipes() {
        Predicate<String> modLoaded = mod -> ModList.get() != null && ModList.get().isLoaded(mod);
        return MneraRuntimeData.clientMintRecipes().activeRecipes(modLoaded);
    }

    /** Returns all live client-synchronized village trade goods including Pass-3 tag-batch rules. */
    public static List<TradeGood> getActiveTradeGoods() {
        Predicate<String> modLoaded = mod -> ModList.get() != null && ModList.get().isLoaded(mod);
        return MneraRuntimeData.clientGoodsCatalog().getAvailableGoods(
                MneraIds::itemExists,
                modLoaded,
                MneraIds::findFirstItemIdForTag,
                MneraIds::findAllItemIdsForTag
        );
    }
}
