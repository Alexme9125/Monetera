package com.monetera.mnera.compat;

import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraDataLoader;
import java.util.List;

/**
 * Zero-hard-dependency helper exposing active Industrial and Primitive Minting recipes for JEI,
 * EMI, Wikiera, and addon recipe viewers without importing optional viewer classes in core bytecode.
 */
public final class JeiSoftBridge {

    private JeiSoftBridge() {
    }

    /** Returns {@code true} if JEI is loaded at runtime. */
    public static boolean isJeiLoaded() {
        return MneraNative.isModLoaded("jei");
    }

    /** Returns all currently active Industrial Minting Machine recipes (server-synced when connected). */
    public static List<MintRecipe> activeMintRecipes() {
        return MneraDataLoader.clientMintRecipes().activeRecipes(MneraNative::isModLoaded);
    }

    /** Returns all currently active Primitive Minting Machine recipes ({@code primitiveAllowed == true}). */
    public static List<MintRecipe> activePrimitiveMintRecipes() {
        return MneraDataLoader.clientMintRecipes().getPrimitiveRecipes(MneraNative::isModLoaded);
    }
}
