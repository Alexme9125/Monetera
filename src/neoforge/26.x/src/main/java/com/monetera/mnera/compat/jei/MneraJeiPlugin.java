package com.monetera.mnera.compat.jei;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.client.MintMachineScreen;
import com.monetera.mnera.client.PrimitiveMintMachineScreen;
import com.monetera.mnera.compat.MneraRecipeViewerData;
import com.monetera.mnera.core.TradeGood;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableAnimated;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * NeoForge 26.x (26.1.2 &amp; 26.2) JEI ({@code @JeiPlugin}) exposing Monetera's dynamic Primitive
 * Minting, Industrial Minting, and Village Trade Market recipes. Strictly isolated in {@code compat/}.
 */
@JeiPlugin
public final class MneraJeiPlugin implements IModPlugin {

    private static final int TEXT_COLOR = 0xFF3F3F3F;
    private static final Identifier PLUGIN_UID = id("jei_plugin");
    private static final Identifier TEX_PRIMITIVE = id("textures/gui/primitive_mint_machine.png");
    private static final Identifier TEX_MINT = id("textures/gui/mint_machine.png");

    public static final IRecipeType<MneraRecipeViewerData.MintEntry> PRIMITIVE_MINT_TYPE =
            IRecipeType.create(MneraConstants.MOD_ID, "primitive_minting", MneraRecipeViewerData.MintEntry.class);

    public static final IRecipeType<MneraRecipeViewerData.MintEntry> MINT_TYPE =
            IRecipeType.create(MneraConstants.MOD_ID, "minting", MneraRecipeViewerData.MintEntry.class);

    public static final IRecipeType<MneraRecipeViewerData.TradeEntry> TRADE_TYPE =
            IRecipeType.create(MneraConstants.MOD_ID, "village_trade", MneraRecipeViewerData.TradeEntry.class);

    @Override
    public Identifier getPluginUid() {
        return PLUGIN_UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper gui = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new MintCategory(
                        gui,
                        PRIMITIVE_MINT_TYPE,
                        Component.translatable("emi.category.mnera.primitive_minting"),
                        new ItemStack(MneraRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get()),
                        TEX_PRIMITIVE
                ),
                new MintCategory(
                        gui,
                        MINT_TYPE,
                        Component.translatable("emi.category.mnera.minting"),
                        new ItemStack(MneraRegistries.MINT_MACHINE_ITEM.get()),
                        TEX_MINT
                ),
                new TradeCategory(gui)
        );
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(PRIMITIVE_MINT_TYPE, MneraRecipeViewerData.primitiveMintEntries());
        registration.addRecipes(MINT_TYPE, MneraRecipeViewerData.industrialMintEntries());
        registration.addRecipes(TRADE_TYPE, MneraRecipeViewerData.tradeEntries());
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addCraftingStation(
                PRIMITIVE_MINT_TYPE, new ItemStack(MneraRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get()));
        registration.addCraftingStation(
                MINT_TYPE, new ItemStack(MneraRegistries.MINT_MACHINE_ITEM.get()));
        registration.addCraftingStation(
                TRADE_TYPE, new ItemStack(MneraRegistries.COOPERATION_HUB_ITEM.get()));
        registration.addCraftingStation(
                TRADE_TYPE, new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get()));
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addRecipeClickArea(PrimitiveMintMachineScreen.class, 82, 23, 24, 16, PRIMITIVE_MINT_TYPE);
        registration.addRecipeClickArea(MintMachineScreen.class, 80, 27, 24, 16, MINT_TYPE);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MneraConstants.MOD_ID, path);
    }

    private static final class MintCategory implements IRecipeCategory<MneraRecipeViewerData.MintEntry> {

        private static final int WIDTH = 166;
        private static final int HEIGHT = 48;

        private final IRecipeType<MneraRecipeViewerData.MintEntry> type;
        private final Component title;
        private final IDrawable icon;
        private final IDrawableStatic arrowEmpty;
        private final IDrawableAnimated arrowFill;

        MintCategory(
                IGuiHelper gui,
                IRecipeType<MneraRecipeViewerData.MintEntry> type,
                Component title,
                ItemStack iconStack,
                Identifier arrowTex
        ) {
            this.type = type;
            this.title = title;
            this.icon = gui.createDrawableItemStack(iconStack);
            this.arrowEmpty = gui.getRecipeArrow();
            this.arrowFill = gui.drawableBuilder(arrowTex, 176, 14, 24, 16)
                    .setTextureSize(256, 256)
                    .buildAnimated(80, IDrawableAnimated.StartDirection.LEFT, false);
        }

        @Override
        public IRecipeType<MneraRecipeViewerData.MintEntry> getRecipeType() {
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
        public void setRecipe(
                IRecipeLayoutBuilder builder,
                MneraRecipeViewerData.MintEntry recipe,
                IFocusGroup focuses
        ) {
            List<List<ItemStack>> inputs = recipe.inputSlots();
            int shown = Math.min(3, inputs.size());
            for (int i = 0; i < shown; i++) {
                builder.addSlot(RecipeIngredientRole.INPUT, 6 + i * 20, 6)
                        .setStandardSlotBackground()
                        .addItemStacks(inputs.get(i));
            }
            int outX = shown > 2 ? 102 : 82;
            builder.addSlot(RecipeIngredientRole.OUTPUT, outX, 6)
                    .setStandardSlotBackground()
                    .add(recipe.output());
        }

        @Override
        public void draw(
                MneraRecipeViewerData.MintEntry recipe,
                IRecipeSlotsView slotsView,
                GuiGraphicsExtractor graphics,
                double mouseX,
                double mouseY
        ) {
            int arrowX = recipe.inputSlots().size() > 2 ? 70 : 50;
            arrowEmpty.draw(graphics, arrowX, 6);
            arrowFill.draw(graphics, arrowX, 6);
            Font font = Minecraft.getInstance().font;
            Component powerLine = recipe.primitive()
                    ? Component.translatable("jei.mnera.primitive_minting.fuel_only")
                    : Component.translatable("jei.mnera.minting.eu", recipe.recipe().energyEu());
            Component timeLine = Component.translatable(
                    "jei.mnera.minting.ticks",
                    recipe.effectiveTicks(),
                    MneraRecipeViewerData.formatSeconds(recipe.effectiveTicks())
            );
            graphics.text(font, powerLine, 4, 27, TEXT_COLOR, false);
            graphics.text(font, timeLine, 4, 38, TEXT_COLOR, false);
        }
    }

    private static final class TradeCategory implements IRecipeCategory<MneraRecipeViewerData.TradeEntry> {

        private static final int WIDTH = 166;
        private static final int HEIGHT = 48;

        private final IDrawable icon;
        private final IDrawableStatic arrowEmpty;

        TradeCategory(IGuiHelper gui) {
            this.icon = gui.createDrawableItemStack(new ItemStack(MneraRegistries.COOPERATION_HUB_ITEM.get()));
            this.arrowEmpty = gui.getRecipeArrow();
        }

        @Override
        public IRecipeType<MneraRecipeViewerData.TradeEntry> getRecipeType() {
            return TRADE_TYPE;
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
        public void setRecipe(
                IRecipeLayoutBuilder builder,
                MneraRecipeViewerData.TradeEntry recipe,
                IFocusGroup focuses
        ) {
            builder.addSlot(RecipeIngredientRole.INPUT, 6, 6)
                    .setStandardSlotBackground()
                    .addItemStacks(recipe.inputs());
            builder.addSlot(RecipeIngredientRole.OUTPUT, 60, 6)
                    .setStandardSlotBackground()
                    .add(recipe.output());
        }

        @Override
        public void draw(
                MneraRecipeViewerData.TradeEntry recipe,
                IRecipeSlotsView slotsView,
                GuiGraphicsExtractor graphics,
                double mouseX,
                double mouseY
        ) {
            arrowEmpty.draw(graphics, 30, 6);
            Font font = Minecraft.getInstance().font;
            TradeGood good = recipe.good();
            graphics.text(
                    font,
                    Component.translatable(
                            recipe.villageBuys() ? "emi.mnera.trade.village_buys" : "emi.mnera.trade.village_sells"
                    ),
                    84,
                    10,
                    TEXT_COLOR,
                    false
            );
            graphics.text(
                    font,
                    Component.translatable("emi.mnera.trade.price_level", good.basePrice(), good.minLevel(), good.maxLevel()),
                    4,
                    27,
                    TEXT_COLOR,
                    false
            );
            graphics.text(
                    font,
                    Component.translatable(
                            "emi.mnera.trade.tier_category",
                            recipe.categoryLabel(),
                            good.industrialTierRequired().level()
                    ),
                    4,
                    38,
                    TEXT_COLOR,
                    false
            );
        }
    }
}
