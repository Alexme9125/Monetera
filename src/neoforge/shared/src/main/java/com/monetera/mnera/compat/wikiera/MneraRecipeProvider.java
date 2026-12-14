package com.monetera.mnera.compat.wikiera;

import com.monetera.mnera.compat.JeiSoftBridge;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.platform.MneraNative;
import com.wikiera.core.api.EraRecipeProvider;
import com.wikiera.core.model.WikiBlock;
import com.wikiera.core.model.WikiItemStack;
import com.wikiera.core.model.WikiMachineRecipe;
import java.util.ArrayList;
import java.util.List;

/**
 * Optional Wikiera {@link EraRecipeProvider} Java SPI exposing Monetera's dynamic Primitive
 * Minting and Industrial Minting recipes (including custom legal tender outputs and datapack/SPI
 * recipe extensions). Strictly isolated in {@code compat/wikiera/}.
 */
public final class MneraRecipeProvider implements EraRecipeProvider {

    private static final String PRIMITIVE_MINT_ID = "mnera:primitive_mint_machine";
    private static final String INDUSTRIAL_MINT_ID = "mnera:mint_machine";

    @Override
    public String id() {
        return "mnera:minting";
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForOutput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim();
        List<WikiMachineRecipe> results = new ArrayList<>();
        for (MintRecipe recipe : JeiSoftBridge.activePrimitiveMintRecipes()) {
            if (matchesOutput(recipe, norm)) {
                results.add(toWikiRecipe(recipe, true));
            }
        }
        for (MintRecipe recipe : JeiSoftBridge.activeMintRecipes()) {
            if (matchesOutput(recipe, norm)) {
                results.add(toWikiRecipe(recipe, false));
            }
        }
        return results;
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForInput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim();
        List<WikiMachineRecipe> results = new ArrayList<>();
        for (MintRecipe recipe : JeiSoftBridge.activePrimitiveMintRecipes()) {
            if (matchesAnyInput(recipe, norm)) {
                results.add(toWikiRecipe(recipe, true));
            }
        }
        for (MintRecipe recipe : JeiSoftBridge.activeMintRecipes()) {
            if (matchesAnyInput(recipe, norm)) {
                results.add(toWikiRecipe(recipe, false));
            }
        }
        return results;
    }

    private static boolean matchesOutput(MintRecipe recipe, String itemId) {
        String canonical = recipe.outputItemId(MneraNative::isModLoaded);
        if (canonical.equalsIgnoreCase(itemId)) {
            return true;
        }
        return recipe.outputTender().matchesItemId(itemId);
    }

    private static boolean matchesAnyInput(MintRecipe recipe, String itemId) {
        for (MintIngredient ing : recipe.ingredients()) {
            if (!ing.isTag()) {
                if (ing.spec().equalsIgnoreCase(itemId)) {
                    return true;
                }
            } else {
                if (ing.representativeItemId().equalsIgnoreCase(itemId)) {
                    return true;
                }
                for (String tagId : ing.expandedTagIds()) {
                    if (MneraNative.itemIdHasTag(itemId, tagId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static WikiMachineRecipe toWikiRecipe(MintRecipe recipe, boolean primitive) {
        List<WikiItemStack> inputs = new ArrayList<>(recipe.ingredients().size());
        for (MintIngredient ing : recipe.ingredients()) {
            String resolvedItem = resolveIngredientRepresentative(ing);
            inputs.add(WikiItemStack.of(resolvedItem, ing.count()));
        }
        String outItem = recipe.outputItemId(MneraNative::isModLoaded);
        int duration = primitive
                ? TriModePowerMath.primitiveMintDurationTicks(recipe.durationTicks())
                : recipe.durationTicks();
        int fePerTick = primitive || recipe.energyFe() % recipe.durationTicks() != 0
                ? 0 : recipe.energyFe() / recipe.durationTicks();
        return new WikiMachineRecipe(
                primitive ? PRIMITIVE_MINT_ID : INDUSTRIAL_MINT_ID,
                primitive ? "Primitive Minting Machine" : "Industrial Minting Machine",
                inputs,
                List.of(WikiItemStack.of(outItem, recipe.outputCount())),
                fePerTick,
                duration,
                "",
                "",
                WikiBlock.ProgressStyle.COMPRESS,
                "FE",
                primitive ? 0L : recipe.energyFe()
        );
    }

    private static String resolveIngredientRepresentative(MintIngredient ing) {
        if (!ing.isTag()) {
            return ing.spec();
        }
        for (String tagId : ing.expandedTagIds()) {
            String first = MneraNative.findFirstItemIdForTag(tagId).orElse("");
            if (!first.isBlank()) {
                return first;
            }
        }
        return ing.representativeItemId();
    }
}
