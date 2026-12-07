package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.gui.PrimitiveMintMachineMenu;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/**
 * Shared Forge screen for {@code mnera:primitive_mint_machine} matching
 * {@code gui/primitive_mint_machine.png} (176x166): burnable fuel flame gauge,
 * progress arrow, and right status LCD with Amber Warning Badge when industrial-only
 * inputs (200x-1000x or modded alloys) are inserted.
 */
public class PrimitiveMintMachineScreen extends ForgeContainerScreen<PrimitiveMintMachineMenu> {

    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/primitive_mint_machine.png");

    public PrimitiveMintMachineScreen(PrimitiveMintMachineMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 176;
        this.imageHeight = 166;
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 8;
        this.inventoryLabelY = 74;
    }

    @Override
    protected void renderBgUi(ForgeUiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);

        // Lit Flame (49, 41, 14x14) from right-margin sprite (176, 0, 14x14) bottom-up
        int burnRem = menu.getBurnRemaining();
        if (burnRem > 0) {
            int flameH = Math.min(14, Math.max(1, (burnRem * 14) / menu.getBurnTotal()));
            g.blit(TEXTURE, leftPos + 49, topPos + 41 + (14 - flameH), 176, 14 - flameH, 14, flameH);
        }

        // Lit Press Arrow (82, 23, 24x16) from right-margin sprite (176, 14, 24x16) left-to-right
        int prog = menu.getProgress();
        if (prog > 0) {
            int arrowW = Math.min(24, Math.max(1, (prog * 24) / menu.getMaxProgress()));
            g.blit(TEXTURE, leftPos + 82, topPos + 23, 176, 14, arrowW, 16);
        }

        // Amber Warning Badge (176, 32, 14x14) inside Status LCD (76, 48, 92x25) when blocked
        if (menu.isBlockedByIndustrialTier()) {
            g.blit(TEXTURE, leftPos + 78, topPos + 53, 176, 32, 14, 14);
        }
    }

    @Override
    protected void renderLabelsUi(ForgeUiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleLabelX, titleLabelY, 0x404040, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0x404040, false);

        // Status / Upgrade-Required Banner LCD (76, 48, 92x25) -> inner (78..166, 50..71)
        if (menu.isBlockedByIndustrialTier()) {
            String warnTitle = Component.translatable("gui.mnera.primitive_mint.requires_industrial").getString();
            String warnShort = Component.translatable("gui.mnera.primitive_mint.requires_industrial_short").getString();
            MneraUiWidgets.drawFittedString(g, font, warnTitle, 94, 51, 70, 0.50F, 0xFFCC44);
            MneraUiWidgets.drawFittedString(g, font, warnShort, 94, 62, 70, 0.50F, 0xFFAA66);
        } else {
            String line1;
            int color1;
            if (menu.getProgress() > 0) {
                int pct = Math.min(100, (menu.getProgress() * 100) / menu.getMaxProgress());
                line1 = Component.translatable("gui.mnera.primitive_mint.minting", pct).getString();
                color1 = 0x66FF88;
            } else if (menu.getBurnRemaining() <= 0 && menu.hasAnyInput()) {
                line1 = Component.translatable("gui.mnera.primitive_mint.no_fuel").getString();
                color1 = 0xFF8866;
            } else {
                line1 = Component.translatable("gui.mnera.primitive_mint.idle").getString();
                color1 = 0xDDE6EE;
            }
            String scope = Component.translatable("gui.mnera.primitive_mint.scope_hint").getString();
            MneraUiWidgets.drawFittedString(g, font, line1, 80, 52, 85, 0.60F, color1);
            MneraUiWidgets.drawFittedString(g, font, scope, 80, 63, 85, 0.60F, 0xAACCDD);
        }
    }

    @Override
    protected void renderOverlayUi(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderSlotTooltip(g, mouseX, mouseY);

        int relX = mouseX - leftPos;
        int relY = mouseY - topPos;
        if (relX >= 49 && relX <= 63 && relY >= 41 && relY <= 55) {
            int sec = Math.max(0, menu.getBurnRemaining() / 20);
            g.renderTooltip(font, Component.translatable("hud.mnera.primitive_mint.fuel", sec), mouseX, mouseY);
        } else if (relX >= 82 && relX <= 106 && relY >= 23 && relY <= 39) {
            Component msg;
            if (menu.isBlockedByIndustrialTier()) {
                msg = Component.translatable("gui.mnera.primitive_mint.requires_industrial");
            } else if (menu.getProgress() > 0) {
                int pct = Math.min(100, (menu.getProgress() * 100) / menu.getMaxProgress());
                msg = Component.translatable("gui.mnera.primitive_mint.minting", pct);
            } else if (menu.getBurnRemaining() <= 0) {
                msg = Component.translatable("gui.mnera.primitive_mint.no_fuel");
            } else {
                msg = Component.translatable("gui.mnera.primitive_mint.idle");
            }
            g.renderTooltip(font, msg, mouseX, mouseY);
        } else if (relX >= 76 && relX <= 168 && relY >= 48 && relY <= 73 && menu.isBlockedByIndustrialTier()) {
            List<Component> tip = new ArrayList<>();
            tip.add(Component.translatable("gui.mnera.primitive_mint.requires_industrial"));
            tip.add(Component.translatable("gui.mnera.primitive_mint.requires_industrial_detail"));
            g.renderComponentTooltip(font, tip, mouseX, mouseY);
        }
    }
}
