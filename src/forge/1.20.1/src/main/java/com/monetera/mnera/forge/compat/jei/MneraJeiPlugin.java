package com.monetera.mnera.forge.compat.jei;

import com.monetera.mnera.api.commerce.CategorySpec;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.compat.JeiSoftBridge;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

/**
 * Optional Forge 1.20.1 JEI ({@code jei}) plugin exposing Monetera's dynamic Primitive Minting,
 * Industrial Minting ({@code 1..N} ingredients, open {@link LegalTenderSpec} outputs), and
 * Village Trade Market catalog (including Pass-3 tag-expanded goods and open categories).
 *
 * <p>Loaded exclusively by JEI's {@link JeiPlugin} scanner when JEI is installed.
 */
@JeiPlugin
public final class MneraJeiPlugin implements IModPlugin {

    private static final ResourceLocation UID = MneraIds.id("jei_plugin");
    private static final int TEXT_COLOR = 0xFF3F3F3F;

    private static final RecipeType<MintEntry> PRIMITIVE_MINT_TYPE =
            RecipeType.create(MneraIds.MOD_ID, "primitive_minting", MintEntry.class);
    private static final RecipeType<MintEntry> INDUSTRIAL_MINT_TYPE =
            RecipeType.create(MneraIds.MOD_ID, "minting", MintEntry.class);
    private static final RecipeType<TradeEntry> VILLAGE_TRADE_TYPE =
            RecipeType.create(MneraIds.MOD_ID, "village_trade", TradeEntry.class);

    private record MintEntry(MintRecipe recipe, List<List<ItemStack>> inputs, ItemStack output, boolean primitive) {
    }

    private record TradeEntry(TradeGood good, List<ItemStack> inputs, ItemStack output, boolean villageBuys) {
    }

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper gui = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new MintCategory(
                        gui,
                        PRIMITIVE_MINT_TYPE,
                        Component.translatable("jei.mnera.primitive_minting"),
                        new ItemStack(MneraForgeRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get()),
                        true
                ),
                new MintCategory(
                        gui,
                        INDUSTRIAL_MINT_TYPE,
                        Component.translatable("jei.mnera.minting"),
                        new ItemStack(MneraForgeRegistries.MINT_MACHINE_ITEM.get()),
                        false
                ),
                new VillageTradeCategory(gui)
        );
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        List<MintEntry> primEntries = new ArrayList<>();
        for (MintRecipe recipe : JeiSoftBridge.getPrimitiveMintingRecipes()) {
            MintEntry entry = buildMintEntry(recipe, true);
            if (entry != null) {
                primEntries.add(entry);
            }
        }
        registration.addRecipes(PRIMITIVE_MINT_TYPE, primEntries);

        List<MintEntry> indEntries = new ArrayList<>();
        for (MintRecipe recipe : JeiSoftBridge.getActiveMintingRecipes()) {
            MintEntry entry = buildMintEntry(recipe, false);
            if (entry != null) {
                indEntries.add(entry);
            }
        }
        registration.addRecipes(INDUSTRIAL_MINT_TYPE, indEntries);

        List<TradeEntry> tradeEntries = new ArrayList<>();
        for (TradeGood good : JeiSoftBridge.getActiveTradeGoods()) {
            ItemStack goodStack = MneraIds.createStack(good.itemId(), 1, "", good.optionalEnchantmentSpec());
            if (goodStack.isEmpty()) {
                continue;
            }
            ItemStack coinStack = representativeCoinStack(good.basePrice());
            if (coinStack.isEmpty()) {
                continue;
            }
            if (good.isSellableByVillage()) {
                tradeEntries.add(new TradeEntry(good, List.of(coinStack), goodStack, false));
            }
            if (good.isBuyableByVillage()) {
                List<ItemStack> buyInputs = resolveBuyGoodStacks(good, goodStack);
                tradeEntries.add(new TradeEntry(good, buyInputs, coinStack, true));
            }
        }
        registration.addRecipes(VILLAGE_TRADE_TYPE, tradeEntries);
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(
                new ItemStack(MneraForgeRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get()),
                PRIMITIVE_MINT_TYPE
        );
        registration.addRecipeCatalyst(
                new ItemStack(MneraForgeRegistries.MINT_MACHINE_ITEM.get()),
                INDUSTRIAL_MINT_TYPE
        );
        registration.addRecipeCatalyst(
                new ItemStack(MneraForgeRegistries.COOPERATION_HUB_ITEM.get()),
                VILLAGE_TRADE_TYPE
        );
        registration.addRecipeCatalyst(
                new ItemStack(MneraForgeRegistries.COMM_TERMINAL.get()),
                VILLAGE_TRADE_TYPE
        );
    }

    private static MintEntry buildMintEntry(MintRecipe recipe, boolean primitive) {
        List<List<ItemStack>> resolvedInputs = new ArrayList<>(recipe.ingredients().size());
        for (MintIngredient ing : recipe.ingredients()) {
            List<ItemStack> stacks = resolveMintIngredientStacks(ing);
            if (stacks.isEmpty()) {
                return null;
            }
            resolvedInputs.add(stacks);
        }
        ItemStack output = resolveMintOutput(recipe);
        if (output.isEmpty()) {
            return null;
        }
        return new MintEntry(recipe, resolvedInputs, output, primitive);
    }

    private static List<ItemStack> resolveMintIngredientStacks(MintIngredient ing) {
        if (!ing.isTag()) {
            ItemStack st = MneraIds.createStack(ing.spec(), ing.count(), "", null);
            return st.isEmpty() ? List.of() : List.of(st);
        }
        Set<String> seenIds = new LinkedHashSet<>();
        for (String tagId : ing.expandedTagIds()) {
            seenIds.addAll(MneraIds.findAllItemIdsForTag(tagId));
        }
        List<ItemStack> out = new ArrayList<>(seenIds.size());
        for (String itemId : seenIds) {
            ItemStack st = MneraIds.createStack(itemId, ing.count(), "", null);
            if (!st.isEmpty()) {
                out.add(st);
            }
        }
        if (out.isEmpty()) {
            ItemStack fallback = MneraIds.createStack(ing.representativeItemId(), ing.count(), "", null);
            if (!fallback.isEmpty()) {
                out.add(fallback);
            }
        }
        return out;
    }

    private static List<ItemStack> resolveBuyGoodStacks(TradeGood good, ItemStack fallback) {
        String optTag = good.optionalTag();
        if (optTag == null || optTag.isBlank()) {
            return List.of(fallback);
        }
        Set<String> seenIds = new LinkedHashSet<>();
        for (String tagId : CommonTagAliases.expandTagCandidates(optTag)) {
            seenIds.addAll(MneraIds.findAllItemIdsForTag(tagId));
        }
        List<ItemStack> out = new ArrayList<>(seenIds.size());
        for (String itemId : seenIds) {
            ItemStack st = MneraIds.createStack(itemId, 1, "", null);
            if (!st.isEmpty()) {
                out.add(st);
            }
        }
        return out.isEmpty() ? List.of(fallback) : out;
    }

    private static ItemStack resolveMintOutput(MintRecipe recipe) {
        Predicate<String> modLoaded = mod -> ModList.get() != null && ModList.get().isLoaded(mod);
        LegalTenderSpec tender = MneraRuntimeData.clientLegalTenders()
                .getById(recipe.outputTender().tenderId())
                .orElse(recipe.outputTender());
        ItemStack out = MneraIds.createStack(tender.canonicalItemId(modLoaded), recipe.outputCount(), "", null);
        if (out.isEmpty()) {
            out = MneraIds.createStack(tender.primaryItemId(), recipe.outputCount(), "", null);
        }
        if (out.isEmpty()) {
            out = MneraIds.createStack(recipe.outputItemId(MheraBridge.isLoaded()), recipe.outputCount(), "", null);
        }
        return out;
    }

    private static ItemStack representativeCoinStack(long basePrice) {
        Predicate<String> modLoaded = mod -> ModList.get() != null && ModList.get().isLoaded(mod);
        LegalTenderSpec best = null;
        for (LegalTenderSpec spec : MneraRuntimeData.clientLegalTenders().allTenders()) {
            if (!spec.dispensable()) {
                continue;
            }
            if (spec.faceValueUc() <= basePrice && (best == null || spec.faceValueUc() > best.faceValueUc())) {
                best = spec;
            }
        }
        if (best != null) {
            ItemStack st = MneraIds.createStack(best.canonicalItemId(modLoaded), 1, "", null);
            if (!st.isEmpty()) {
                return st;
            }
        }
        return new ItemStack(MneraForgeRegistries.COIN_1.get());
    }

    private static String formatSeconds(int ticks) {
        return String.format(Locale.ROOT, "%.1f", ticks / 20.0);
    }

    private static final class MintCategory implements IRecipeCategory<MintEntry> {

        private static final int WIDTH = 160;
        private static final int HEIGHT = 48;

        private final RecipeType<MintEntry> type;
        private final Component title;
        private final IDrawable icon;
        private final IDrawableStatic slotBg;
        private final boolean primitive;

        MintCategory(IGuiHelper gui, RecipeType<MintEntry> type, Component title, ItemStack iconStack, boolean primitive) {
            this.type = type;
            this.title = title;
            this.icon = gui.createDrawableItemStack(iconStack);
            this.slotBg = gui.getSlotDrawable();
            this.primitive = primitive;
        }

        @Override
        public RecipeType<MintEntry> getRecipeType() {
            return type;
        }

        @Override
        public Component getTitle() {
            return title;
        }

        @Override
        public int getWidth() {
            return WIDTH;
        }

        @Override
        public int getHeight() {
            return HEIGHT;
        }

        @Override
        public IDrawable getIcon() {
            return icon;
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, MintEntry entry, IFocusGroup focuses) {
            int inX = 6;
            for (List<ItemStack> stacks : entry.inputs()) {
                builder.addSlot(RecipeIngredientRole.INPUT, inX, 6)
                        .setBackground(slotBg, -1, -1)
                        .addItemStacks(stacks);
                inX += 20;
            }
            int outX = Math.max(78, inX + 26);
            builder.addSlot(RecipeIngredientRole.OUTPUT, outX, 6)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.output());
        }

        @Override
        public void draw(
                MintEntry entry, IRecipeSlotsView slotsView, GuiGraphics guiGraphics, double mouseX, double mouseY
        ) {
            var font = Minecraft.getInstance().font;
            int arrowX = Math.max(50, 6 + entry.inputs().size() * 20 + 6);
            guiGraphics.drawString(font, "->", arrowX, 10, TEXT_COLOR, false);

            MintRecipe recipe = entry.recipe();
            int ticks = primitive
                    ? TriModePowerMath.primitiveMintDurationTicks(recipe.durationTicks())
                    : recipe.durationTicks();
            Component powerLine = primitive
                    ? Component.translatable("jei.mnera.primitive_minting.fuel_only")
                    : Component.translatable("jei.mnera.minting.eu", recipe.energyEu());
            guiGraphics.drawString(font, powerLine, 6, 27, TEXT_COLOR, false);
            guiGraphics.drawString(
                    font,
                    Component.translatable("jei.mnera.minting.ticks", ticks, formatSeconds(ticks)),
                    6, 37, TEXT_COLOR, false
            );
        }
    }

    private static final class VillageTradeCategory implements IRecipeCategory<TradeEntry> {

        private static final int WIDTH = 160;
        private static final int HEIGHT = 48;

        private final IDrawable icon;
        private final IDrawableStatic slotBg;

        VillageTradeCategory(IGuiHelper gui) {
            this.icon = gui.createDrawableItemStack(new ItemStack(MneraForgeRegistries.COOPERATION_HUB_ITEM.get()));
            this.slotBg = gui.getSlotDrawable();
        }

        @Override
        public RecipeType<TradeEntry> getRecipeType() {
            return VILLAGE_TRADE_TYPE;
        }

        @Override
        public Component getTitle() {
            return Component.translatable("emi.category.mnera.village_trade");
        }

        @Override
        public int getWidth() {
            return WIDTH;
        }

        @Override
        public int getHeight() {
            return HEIGHT;
        }

        @Override
        public IDrawable getIcon() {
            return icon;
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, TradeEntry entry, IFocusGroup focuses) {
            builder.addSlot(RecipeIngredientRole.INPUT, 6, 6)
                    .setBackground(slotBg, -1, -1)
                    .addItemStacks(entry.inputs());
            builder.addSlot(RecipeIngredientRole.OUTPUT, 58, 6)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.output());
        }

        @Override
        public void draw(
                TradeEntry entry, IRecipeSlotsView slotsView, GuiGraphics guiGraphics, double mouseX, double mouseY
        ) {
            var font = Minecraft.getInstance().font;
            guiGraphics.drawString(font, "->", 34, 10, TEXT_COLOR, false);
            guiGraphics.drawString(
                    font,
                    Component.translatable(entry.villageBuys()
                            ? "emi.mnera.trade.village_buys"
                            : "emi.mnera.trade.village_sells"),
                    82, 10, TEXT_COLOR, false
            );
            TradeGood good = entry.good();
            guiGraphics.drawString(
                    font,
                    Component.translatable("emi.mnera.trade.price_level", good.basePrice(), good.minLevel(), good.maxLevel()),
                    6, 27, TEXT_COLOR, false
            );
            CategorySpec cat = MneraRuntimeData.clientCategories().resolveOrCreateFallback(good.categoryId());
            Component catName = Component.translatable(cat.displayNameKey());
            guiGraphics.drawString(
                    font,
                    Component.translatable("emi.mnera.trade.tier_category", catName, good.industrialTierRequired().level()),
                    6, 37, TEXT_COLOR, false
            );
        }
    }
}
