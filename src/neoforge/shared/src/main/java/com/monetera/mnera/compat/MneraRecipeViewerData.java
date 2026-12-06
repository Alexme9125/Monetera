package com.monetera.mnera.compat;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.commerce.CategorySpec;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraDataLoader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Shared dynamic recipe-viewer data provider consumed by JEI, EMI, and Wikiera compat adapters.
 *
 * <p>Reads from {@link MneraDataLoader}'s client-synced mirrors (which automatically reflect
 * dedicated-server datapacks, SPI extensions, custom {@link LegalTenderSpec}s, and open
 * {@link CategorySpec}s) with zero references to any optional recipe-viewer mod classes.
 */
public final class MneraRecipeViewerData {

    private MneraRecipeViewerData() {
    }

    /** Resolved Minting Machine entry (Primitive or Industrial) for recipe viewers. */
    public record MintEntry(
            String id,
            MintRecipe recipe,
            List<List<ItemStack>> inputSlots,
            ItemStack output,
            boolean primitive,
            int effectiveTicks
    ) {
    }

    /** Resolved Village Trade entry (buy or sell) for recipe viewers. */
    public record TradeEntry(
            String id,
            TradeGood good,
            List<ItemStack> inputs,
            ItemStack output,
            boolean villageBuys,
            Component categoryLabel
    ) {
    }

    /** Returns all active Primitive Minting Machine recipes resolved to live {@link ItemStack}s. */
    public static List<MintEntry> primitiveMintEntries() {
        return buildMintEntries(JeiSoftBridge.activePrimitiveMintRecipes(), true);
    }

    /** Returns all active Industrial Minting Machine recipes resolved to live {@link ItemStack}s. */
    public static List<MintEntry> industrialMintEntries() {
        return buildMintEntries(JeiSoftBridge.activeMintRecipes(), false);
    }

    /** Returns all currently live village trade goods for installed mods and tags. */
    public static List<TradeGood> liveTradeGoods() {
        return MneraDataLoader.clientGoodsCatalog().getAvailableGoods(
                MneraNative::itemExists,
                MneraNative::isModLoaded,
                MneraNative::findFirstItemIdForTag
        );
    }

    /** Returns all resolved Village Trade entries (both village-sell and village-buy). */
    public static List<TradeEntry> tradeEntries() {
        List<TradeGood> liveGoods = liveTradeGoods();
        List<TradeEntry> entries = new ArrayList<>(liveGoods.size() * 2);
        for (TradeGood good : liveGoods) {
            ItemStack goodStack = MneraNative.stack(good.itemId(), 1);
            if (goodStack.isEmpty()) {
                continue;
            }
            ItemStack coinStack = representativeCoinStack(good.basePrice());
            if (coinStack.isEmpty()) {
                continue;
            }
            Component catLabel = resolveCategoryLabel(good);
            if (good.isSellableByVillage()) {
                entries.add(new TradeEntry(
                        "trade/sell/" + sanitize(good.id()),
                        good,
                        List.of(coinStack.copy()),
                        goodStack.copy(),
                        false,
                        catLabel
                ));
            }
            if (good.isBuyableByVillage()) {
                List<ItemStack> buyInputs = resolveBuyGoodStacks(good, goodStack);
                entries.add(new TradeEntry(
                        "trade/buy/" + sanitize(good.id()),
                        good,
                        buyInputs,
                        coinStack.copy(),
                        true,
                        catLabel
                ));
            }
        }
        return entries;
    }

    /** Resolves a {@link MintIngredient} to all matching live {@link ItemStack}s. */
    public static List<ItemStack> resolveMintIngredientStacks(MintIngredient ing) {
        if (ing == null) {
            return List.of();
        }
        if (!ing.isTag()) {
            ItemStack st = MneraNative.stack(ing.spec(), ing.count());
            return st.isEmpty() ? List.of() : List.of(st);
        }
        Set<String> seenIds = new LinkedHashSet<>();
        List<ItemStack> stacks = new ArrayList<>();
        for (String tagId : ing.expandedTagIds()) {
            for (String itemId : MneraNative.findAllItemIdsForTag(tagId)) {
                if (seenIds.add(itemId)) {
                    ItemStack st = MneraNative.stack(itemId, ing.count());
                    if (!st.isEmpty()) {
                        stacks.add(st);
                    }
                }
            }
        }
        if (!stacks.isEmpty()) {
            return stacks;
        }
        ItemStack fallback = MneraNative.stack(ing.representativeItemId(), ing.count());
        return fallback.isEmpty() ? List.of() : List.of(fallback);
    }

    /** Resolves all buy-side input stacks for a {@link TradeGood} (expanding optional tags). */
    public static List<ItemStack> resolveBuyGoodStacks(TradeGood good, ItemStack fallback) {
        String optTag = good.optionalTag();
        if (optTag == null || optTag.isBlank()) {
            return List.of(fallback.copy());
        }
        Set<String> seenIds = new LinkedHashSet<>();
        List<ItemStack> stacks = new ArrayList<>();
        for (String tagId : CommonTagAliases.expandTagCandidates(optTag)) {
            for (String itemId : MneraNative.findAllItemIdsForTag(tagId)) {
                if (seenIds.add(itemId)) {
                    ItemStack st = MneraNative.stack(itemId, 1);
                    if (!st.isEmpty()) {
                        stacks.add(st);
                    }
                }
            }
        }
        return stacks.isEmpty() ? List.of(fallback.copy()) : stacks;
    }

    /** Resolves the minted output stack of {@code recipe}, respecting custom {@link LegalTenderSpec}s. */
    public static ItemStack resolveMintOutput(MintRecipe recipe) {
        String canonical = recipe.outputItemId(MneraNative::isModLoaded);
        ItemStack out = MneraNative.stack(canonical, recipe.outputCount());
        if (out.isEmpty()) {
            out = MneraNative.stack(recipe.outputTender().primaryItemId(), recipe.outputCount());
        }
        return out;
    }

    /**
     * Picks the highest-value active dispensable {@link LegalTenderSpec} whose face value does not
     * exceed {@code basePrice} (falling back to the smallest registered legal tender).
     */
    public static ItemStack representativeCoinStack(long basePrice) {
        List<LegalTenderSpec> tenders = MneraDataLoader.clientLegalTenders().allTenders();
        ItemStack smallestValid = ItemStack.EMPTY;
        for (LegalTenderSpec spec : tenders) {
            if (!spec.dispensable()) {
                continue;
            }
            ItemStack st = MneraNative.stack(spec.canonicalItemId(MneraNative::isModLoaded), 1);
            if (st.isEmpty()) {
                st = MneraNative.stack(spec.primaryItemId(), 1);
            }
            if (st.isEmpty()) {
                continue;
            }
            smallestValid = st;
            if (spec.faceValueUc() <= basePrice) {
                return st;
            }
        }
        if (!smallestValid.isEmpty()) {
            return smallestValid;
        }
        return new ItemStack(MneraRegistries.COIN_1.get());
    }

    /** Returns live {@link ItemStack}s for every registered {@link LegalTenderSpec}. */
    public static List<ItemStack> allLegalTenderStacks() {
        List<ItemStack> stacks = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (LegalTenderSpec spec : MneraDataLoader.clientLegalTenders().allTenders()) {
            String itemId = spec.canonicalItemId(MneraNative::isModLoaded);
            if (seen.add(itemId)) {
                ItemStack st = MneraNative.stack(itemId, 1);
                if (!st.isEmpty()) {
                    stacks.add(st);
                }
            }
            if (!spec.primaryItemId().equals(itemId) && seen.add(spec.primaryItemId())) {
                ItemStack st = MneraNative.stack(spec.primaryItemId(), 1);
                if (!st.isEmpty()) {
                    stacks.add(st);
                }
            }
        }
        return stacks;
    }

    /** Returns a fully charged Commercial Communication Terminal stack for viewer info pages. */
    public static ItemStack chargedTerminalStack() {
        ItemStack stack = new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get());
        CommTerminalItem.setEnergyEu(stack, TriModePowerMath.TERMINAL_MAX_CAPACITY_EU);
        return stack;
    }

    /** Resolves the localized display label for a {@link TradeGood}'s open category ID. */
    public static Component resolveCategoryLabel(TradeGood good) {
        CategorySpec spec = MneraDataLoader.clientCategories().resolveOrCreateFallback(good.categoryId());
        return Component.translatable(spec.displayNameKey());
    }

    /** Returns {@code true} if the good is gated on Ecolera ({@code ecera}). */
    public static boolean isEcoleraGood(TradeGood good) {
        return MneraConstants.MOD_ECERA.equals(good.requiredModId());
    }

    /** Sanitizes a recipe or good identifier into a valid path segment. */
    public static String sanitize(String raw) {
        return raw == null ? "unknown" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_");
    }

    /** Formats tick duration as seconds with one decimal place. */
    public static String formatSeconds(int ticks) {
        return String.format(Locale.ROOT, "%.1f", ticks / 20.0);
    }

    private static List<MintEntry> buildMintEntries(List<MintRecipe> recipes, boolean primitive) {
        List<MintEntry> entries = new ArrayList<>(recipes.size());
        for (MintRecipe recipe : recipes) {
            List<List<ItemStack>> resolvedInputs = new ArrayList<>(recipe.ingredients().size());
            boolean valid = true;
            for (MintIngredient ing : recipe.ingredients()) {
                List<ItemStack> slotStacks = resolveMintIngredientStacks(ing);
                if (slotStacks.isEmpty()) {
                    valid = false;
                    break;
                }
                resolvedInputs.add(slotStacks);
            }
            if (!valid) {
                continue;
            }
            ItemStack output = resolveMintOutput(recipe);
            if (output.isEmpty()) {
                continue;
            }
            int effectiveTicks = primitive
                    ? TriModePowerMath.primitiveMintDurationTicks(recipe.durationTicks())
                    : recipe.durationTicks();
            entries.add(new MintEntry(
                    (primitive ? "primitive_minting/" : "minting/") + sanitize(recipe.id()),
                    recipe,
                    resolvedInputs,
                    output,
                    primitive,
                    effectiveTicks
            ));
        }
        return entries;
    }
}
