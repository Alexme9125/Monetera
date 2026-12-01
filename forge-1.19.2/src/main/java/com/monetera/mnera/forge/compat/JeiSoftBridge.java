package com.monetera.mnera.forge.compat;

import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModList;

/**
 * Zero-hard-dependency JEI ({@code jei}) soft integration helper exposing both
 * {@code mnera:primitive_minting} (burnable-fuel Vanilla 1x-100x recipes) and
 * {@code mnera:minting} (full pure-electric Industrial Minting Machine recipes)
 * when JEI is present at runtime.
 */
public final class JeiSoftBridge {

    public static final String MOD_ID = "jei";
    public static final ResourceLocation CATEGORY_PRIMITIVE_MINTING = MneraIds.id("primitive_minting");
    public static final ResourceLocation CATEGORY_INDUSTRIAL_MINTING = MneraIds.id("minting");

    private JeiSoftBridge() {
    }

    /** Returns {@code true} when JEI is loaded at runtime. */
    public static boolean isLoaded() {
        return ModList.get().isLoaded(MOD_ID);
    }

    /** Returns all active {@link MintRecipe} entries eligible for {@code mnera:primitive_mint_machine}. */
    public static List<MintRecipe> getPrimitiveMintingRecipes() {
        return MneraRuntimeData.mintRecipes().getPrimitiveRecipes(ModList.get()::isLoaded);
    }

    /** Returns all active {@link MintRecipe} entries for {@code mnera:mint_machine} filtered by loaded mods. */
    public static List<MintRecipe> getActiveMintingRecipes() {
        return MneraRuntimeData.mintRecipes().activeRecipes(ModList.get()::isLoaded);
    }
}
