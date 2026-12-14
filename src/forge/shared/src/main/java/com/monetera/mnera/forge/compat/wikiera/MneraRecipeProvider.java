package com.monetera.mnera.forge.compat.wikiera;

import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.compat.JeiSoftBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import com.wikiera.core.api.EraRecipeProvider;
import com.wikiera.core.model.WikiBlock;
import com.wikiera.core.model.WikiItemStack;
import com.wikiera.core.model.WikiMachineRecipe;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraftforge.fml.ModList;

/**
 * Optional Wikiera ({@code wikiera}) {@link EraRecipeProvider} Java SPI supplying live
 * Primitive Minting and Industrial Minting recipes to Wikiera's in-game recipe and "Uses" viewer.
 *
 * <p>Registered via {@code META-INF/services/com.wikiera.core.api.EraRecipeProvider} and isolated
 * strictly inside {@code compat/wikiera/}.
 */
public final class MneraRecipeProvider implements EraRecipeProvider {

    private static final String PROVIDER_ID = "mnera:minting";
    private static final String INDUSTRIAL_MINT_ID = "mnera:mint_machine";
    private static final String PRIMITIVE_MINT_ID = "mnera:primitive_mint_machine";

    @Override
    public String id() {
        return PROVIDER_ID;
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForOutput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        Predicate<String> modLoaded = mod -> ModList.get() != null && ModList.get().isLoaded(mod);
        List<WikiMachineRecipe> out = new ArrayList<>();

        for (MintRecipe recipe : JeiSoftBridge.getActiveMintingRecipes()) {
            if (producesItem(recipe, norm, modLoaded)) {
                out.add(toWikiRecipe(recipe, false, modLoaded));
            }
        }
        for (MintRecipe recipe : JeiSoftBridge.getPrimitiveMintingRecipes()) {
            if (producesItem(recipe, norm, modLoaded)) {
                out.add(toWikiRecipe(recipe, true, modLoaded));
            }
        }
        return out;
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForInput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        Predicate<String> modLoaded = mod -> ModList.get() != null && ModList.get().isLoaded(mod);
        List<WikiMachineRecipe> out = new ArrayList<>();

        for (MintRecipe recipe : JeiSoftBridge.getActiveMintingRecipes()) {
            if (consumesItem(recipe, norm)) {
                out.add(toWikiRecipe(recipe, false, modLoaded));
            }
        }
        for (MintRecipe recipe : JeiSoftBridge.getPrimitiveMintingRecipes()) {
            if (consumesItem(recipe, norm)) {
                out.add(toWikiRecipe(recipe, true, modLoaded));
            }
        }
        return out;
    }

    private static boolean producesItem(MintRecipe recipe, String normItemId, Predicate<String> modLoaded) {
        LegalTenderSpec tender = resolveTender(recipe);
        if (tender.matchesItemId(normItemId)) {
            return true;
        }
        return tender.canonicalItemId(modLoaded).equalsIgnoreCase(normItemId);
    }

    private static boolean consumesItem(MintRecipe recipe, String normItemId) {
        for (MintIngredient ing : recipe.ingredients()) {
            if (ing.matches(normItemId, ing.count(), MneraIds.ITEM_TAG_MATCHER)) {
                return true;
            }
        }
        return false;
    }

    private static WikiMachineRecipe toWikiRecipe(
            MintRecipe recipe, boolean primitive, Predicate<String> modLoaded
    ) {
        List<WikiItemStack> inputs = new ArrayList<>(recipe.ingredients().size());
        for (MintIngredient ing : recipe.ingredients()) {
            String rep = resolveRepresentativeInputId(ing);
            inputs.add(WikiItemStack.of(rep, ing.count()));
        }
        LegalTenderSpec tender = resolveTender(recipe);
        String outId = tender.canonicalItemId(modLoaded);
        if (!MneraIds.itemExists(outId)) {
            outId = tender.primaryItemId();
        }
        List<WikiItemStack> outputs = List.of(WikiItemStack.of(outId, recipe.outputCount()));

        int ticks = primitive
                ? TriModePowerMath.primitiveMintDurationTicks(recipe.durationTicks())
                : recipe.durationTicks();
        int fePerTick = primitive || recipe.energyFe() % recipe.durationTicks() != 0
                ? 0 : recipe.energyFe() / recipe.durationTicks();

        return new WikiMachineRecipe(
                primitive ? PRIMITIVE_MINT_ID : INDUSTRIAL_MINT_ID,
                primitive ? "Primitive Minting Machine" : "Industrial Minting Machine",
                inputs,
                outputs,
                fePerTick,
                ticks,
                "",
                "",
                primitive ? WikiBlock.ProgressStyle.SMELT : WikiBlock.ProgressStyle.ARROW,
                "FE",
                primitive ? 0L : recipe.energyFe()
        );
    }

    private static LegalTenderSpec resolveTender(MintRecipe recipe) {
        return MneraRuntimeData.clientLegalTenders()
                .getById(recipe.outputTender().tenderId())
                .orElse(recipe.outputTender());
    }

    private static String resolveRepresentativeInputId(MintIngredient ing) {
        if (!ing.isTag()) {
            return ing.spec();
        }
        for (String tagId : ing.expandedTagIds()) {
            Optional<String> found = MneraIds.findFirstItemIdForTag(tagId);
            if (found.isPresent() && !found.get().isBlank()) {
                return found.get();
            }
        }
        return ing.representativeItemId();
    }
}
