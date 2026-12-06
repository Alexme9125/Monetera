package com.monetera.mnera.compat;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.TradeGood;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.BasicEmiRecipe;
import dev.emi.emi.api.recipe.EmiInfoRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.WidgetHolder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;

/**
 * NeoForge 1.21.1 EMI plugin exposing Monetera's dynamic Primitive Minting, Industrial Minting,
 * Village Trade Market catalog (including custom legal tenders, open categories, and optional
 * ecosystem/modpack goods synced from the server), and {@link EmiInfoRecipe} pages.
 */
@EmiEntrypoint
public final class MneraEmiPlugin implements EmiPlugin {

    private static final int TEXT_COLOR = 0xFF3F3F3F;

    @Override
    public void register(EmiRegistry registry) {
        EmiRecipeCategory primitiveCategory = new EmiRecipeCategory(
                id("primitive_minting"),
                EmiStack.of(MneraRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get())
        );
        EmiRecipeCategory industrialCategory = new EmiRecipeCategory(
                id("minting"),
                EmiStack.of(MneraRegistries.MINT_MACHINE_ITEM.get())
        );
        EmiRecipeCategory tradeCategory = new EmiRecipeCategory(
                id("village_trade"),
                EmiStack.of(MneraRegistries.COOPERATION_HUB_ITEM.get())
        );

        registry.addCategory(primitiveCategory);
        registry.addWorkstation(primitiveCategory, EmiStack.of(MneraRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get()));

        registry.addCategory(industrialCategory);
        registry.addWorkstation(industrialCategory, EmiStack.of(MneraRegistries.MINT_MACHINE_ITEM.get()));

        registry.addCategory(tradeCategory);
        registry.addWorkstation(tradeCategory, EmiStack.of(MneraRegistries.COOPERATION_HUB_ITEM.get()));
        registry.addWorkstation(tradeCategory, EmiStack.of(MneraRegistries.COMM_TERMINAL_ITEM.get()));

        for (MneraRecipeViewerData.MintEntry entry : MneraRecipeViewerData.primitiveMintEntries()) {
            addMintRecipe(registry, primitiveCategory, entry);
        }
        for (MneraRecipeViewerData.MintEntry entry : MneraRecipeViewerData.industrialMintEntries()) {
            addMintRecipe(registry, industrialCategory, entry);
        }

        List<EmiIngredient> eceraStacks = new ArrayList<>();
        for (MneraRecipeViewerData.TradeEntry entry : MneraRecipeViewerData.tradeEntries()) {
            TradeGood good = entry.good();
            if (!entry.villageBuys() && MneraRecipeViewerData.isEcoleraGood(good)) {
                eceraStacks.add(EmiStack.of(entry.output()));
            }
            EmiIngredient inputIng = entry.villageBuys()
                    ? resolveBuyGoodIngredient(good, entry.inputs())
                    : EmiStack.of(entry.inputs().get(0));
            EmiStack outputStack = EmiStack.of(entry.output());
            if (!inputIng.isEmpty() && !outputStack.isEmpty()) {
                registry.addRecipe(new TradeEmiRecipe(
                        tradeCategory,
                        id("/" + entry.id()),
                        entry,
                        inputIng,
                        outputStack
                ));
            }
        }

        registerInfoPages(registry, eceraStacks);
    }

    private static void addMintRecipe(
            EmiRegistry registry,
            EmiRecipeCategory category,
            MneraRecipeViewerData.MintEntry entry
    ) {
        MintRecipe recipe = entry.recipe();
        List<EmiIngredient> resolvedInputs = new ArrayList<>(recipe.ingredients().size());
        for (int i = 0; i < recipe.ingredients().size(); i++) {
            MintIngredient ing = recipe.ingredients().get(i);
            EmiIngredient resolved = resolveMintIngredient(ing, entry.inputSlots().get(i));
            if (resolved.isEmpty()) {
                return;
            }
            resolvedInputs.add(resolved);
        }
        EmiStack output = EmiStack.of(entry.output());
        if (output.isEmpty()) {
            return;
        }
        registry.addRecipe(new MintEmiRecipe(
                category,
                id("/" + entry.id()),
                entry,
                resolvedInputs,
                output
        ));
    }

    private static void registerInfoPages(EmiRegistry registry, List<EmiIngredient> eceraStacks) {
        registry.addRecipe(new EmiInfoRecipe(
                List.of(EmiStack.of(MneraRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get())),
                List.of(Component.translatable("emi.info.mnera.primitive_mint_machine")),
                id("/info/primitive_mint_machine")
        ));
        registry.addRecipe(new EmiInfoRecipe(
                List.of(EmiStack.of(MneraRegistries.MINT_MACHINE_ITEM.get())),
                List.of(Component.translatable("emi.info.mnera.mint_machine")),
                id("/info/mint_machine")
        ));
        registry.addRecipe(new EmiInfoRecipe(
                List.of(EmiStack.of(MneraRegistries.ATM_MACHINE_ITEM.get())),
                List.of(Component.translatable("emi.info.mnera.atm_machine")),
                id("/info/atm_machine")
        ));
        registry.addRecipe(new EmiInfoRecipe(
                List.of(EmiStack.of(MneraRegistries.COOPERATION_HUB_ITEM.get())),
                List.of(Component.translatable("emi.info.mnera.cooperation_hub")),
                id("/info/cooperation_hub")
        ));
        registry.addRecipe(new EmiInfoRecipe(
                List.of(
                        EmiStack.of(MneraRegistries.COMM_TERMINAL_ITEM.get()),
                        EmiStack.of(MneraRecipeViewerData.chargedTerminalStack())
                ),
                List.of(Component.translatable("emi.info.mnera.comm_terminal")),
                id("/info/comm_terminal")
        ));
        List<EmiIngredient> tenderStacks = new ArrayList<>();
        for (ItemStack st : MneraRecipeViewerData.allLegalTenderStacks()) {
            tenderStacks.add(EmiStack.of(st));
        }
        if (!tenderStacks.isEmpty()) {
            registry.addRecipe(new EmiInfoRecipe(
                    tenderStacks,
                    List.of(Component.translatable("emi.info.mnera.coins")),
                    id("/info/coins")
            ));
        }
        if (!eceraStacks.isEmpty()) {
            registry.addRecipe(new EmiInfoRecipe(
                    eceraStacks,
                    List.of(Component.translatable("emi.info.mnera.ecera_trade")),
                    id("/info/ecera_trade")
            ));
        }
    }

    private static EmiIngredient resolveBuyGoodIngredient(TradeGood good, List<ItemStack> fallbackStacks) {
        String optTag = good.optionalTag();
        if (optTag != null && !optTag.isBlank()) {
            List<EmiIngredient> tagMatches = new ArrayList<>(4);
            for (String tagId : CommonTagAliases.expandTagCandidates(optTag)) {
                ResourceLocation rl = ResourceLocation.tryParse(tagId);
                if (rl != null) {
                    EmiIngredient candidate = EmiIngredient.of(TagKey.create(Registries.ITEM, rl), 1);
                    if (!candidate.isEmpty()) {
                        tagMatches.add(candidate);
                    }
                }
            }
            if (tagMatches.size() == 1) {
                return tagMatches.get(0);
            }
            if (tagMatches.size() > 1) {
                return EmiIngredient.of(tagMatches, 1);
            }
        }
        return toEmiIngredient(fallbackStacks, 1);
    }

    private static EmiIngredient resolveMintIngredient(MintIngredient ing, List<ItemStack> fallbackStacks) {
        if (ing.isTag()) {
            List<EmiIngredient> tagMatches = new ArrayList<>(2);
            for (String tagId : ing.expandedTagIds()) {
                ResourceLocation rl = ResourceLocation.tryParse(tagId);
                if (rl != null) {
                    EmiIngredient candidate = EmiIngredient.of(TagKey.create(Registries.ITEM, rl), ing.count());
                    if (!candidate.isEmpty()) {
                        tagMatches.add(candidate);
                    }
                }
            }
            if (tagMatches.size() == 1) {
                return tagMatches.get(0);
            }
            if (tagMatches.size() > 1) {
                return EmiIngredient.of(tagMatches, ing.count());
            }
        }
        return toEmiIngredient(fallbackStacks, ing.count());
    }

    private static EmiIngredient toEmiIngredient(List<ItemStack> stacks, int amount) {
        if (stacks == null || stacks.isEmpty()) {
            return EmiStack.EMPTY;
        }
        if (stacks.size() == 1) {
            return EmiStack.of(stacks.get(0));
        }
        List<EmiIngredient> items = new ArrayList<>(stacks.size());
        for (ItemStack st : stacks) {
            if (!st.isEmpty()) {
                items.add(EmiStack.of(st));
            }
        }
        if (items.isEmpty()) {
            return EmiStack.EMPTY;
        }
        return items.size() == 1 ? items.get(0) : EmiIngredient.of(items, amount);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MneraConstants.MOD_ID, path);
    }

    private static final class MintEmiRecipe extends BasicEmiRecipe {

        private final MneraRecipeViewerData.MintEntry entry;

        MintEmiRecipe(
                EmiRecipeCategory category,
                ResourceLocation id,
                MneraRecipeViewerData.MintEntry entry,
                List<EmiIngredient> resolvedInputs,
                EmiStack output
        ) {
            super(category, id, resolvedInputs.size() > 2 ? 174 : 154, 44);
            this.entry = entry;
            this.inputs.addAll(resolvedInputs);
            this.outputs.add(output);
        }

        @Override
        public void addWidgets(WidgetHolder widgets) {
            int x = 4;
            int shown = Math.min(3, inputs.size());
            for (int i = 0; i < shown; i++) {
                widgets.addSlot(inputs.get(i), x, 4);
                x += 20;
            }
            int arrowX = shown > 2 ? 68 : 48;
            int outX = shown > 2 ? 98 : 78;
            int effectiveTicks = entry.effectiveTicks();
            widgets.addFillingArrow(arrowX, 5, Math.max(1000, effectiveTicks * 50));
            widgets.addSlot(outputs.get(0), outX, 4).recipeContext(this);

            Component powerLine = entry.primitive()
                    ? Component.translatable("jei.mnera.primitive_minting.fuel_only")
                    : Component.translatable("jei.mnera.minting.eu", entry.recipe().energyEu());
            widgets.addText(powerLine, 4, 25, TEXT_COLOR, false);
            widgets.addText(
                    Component.translatable(
                            "jei.mnera.minting.ticks",
                            effectiveTicks,
                            MneraRecipeViewerData.formatSeconds(effectiveTicks)
                    ),
                    4,
                    35,
                    TEXT_COLOR,
                    false
            );
        }
    }

    private static final class TradeEmiRecipe extends BasicEmiRecipe {

        private final MneraRecipeViewerData.TradeEntry entry;

        TradeEmiRecipe(
                EmiRecipeCategory category,
                ResourceLocation id,
                MneraRecipeViewerData.TradeEntry entry,
                EmiIngredient input,
                EmiStack output
        ) {
            super(category, id, 154, 44);
            this.entry = entry;
            this.inputs.add(input);
            this.outputs.add(output);
        }

        @Override
        public void addWidgets(WidgetHolder widgets) {
            TradeGood good = entry.good();
            widgets.addSlot(inputs.get(0), 4, 4);
            widgets.addFillingArrow(28, 5, 2500);
            widgets.addSlot(outputs.get(0), 58, 4).recipeContext(this);
            widgets.addText(
                    Component.translatable(
                            entry.villageBuys() ? "emi.mnera.trade.village_buys" : "emi.mnera.trade.village_sells"
                    ),
                    82,
                    9,
                    TEXT_COLOR,
                    false
            );
            widgets.addText(
                    Component.translatable("emi.mnera.trade.price_level", good.basePrice(), good.minLevel(), good.maxLevel()),
                    4,
                    25,
                    TEXT_COLOR,
                    false
            );
            widgets.addText(
                    Component.translatable(
                            "emi.mnera.trade.tier_category",
                            entry.categoryLabel(),
                            good.industrialTierRequired().level()
                    ),
                    4,
                    35,
                    TEXT_COLOR,
                    false
            );
        }
    }
}
