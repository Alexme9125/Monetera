package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.gui.MayorNegotiationMenu;
import com.monetera.mnera.forge.network.C2SMayorNegotiatePacket;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.network.S2CMayorSyncPacket;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;

/**
 * Shared Forge Village Partnership Negotiation screen matching {@code gui/mayor_negotiation.png} (220x192).
 */
public class MayorNegotiationScreen extends ForgeContainerScreen<MayorNegotiationMenu> {

    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/mayor_negotiation.png");

    @Nullable
    private S2CMayorSyncPacket sync;
    private MneraUiWidgets.CompactButton signBtn;

    public MayorNegotiationScreen(MayorNegotiationMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 220;
        this.imageHeight = 192;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Override
    protected void init() {
        super.init();

        // Action bar (8, 118, 204x26)
        signBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 36, topPos + 123, 114, 16,
                Component.translatable("gui.mnera.mayor.sign"),
                btn -> MneraForgeNetwork.sendToServer(new C2SMayorNegotiatePacket(menu.getVillageId(), true)),
                MneraUiWidgets.ButtonTheme.ATM_PRIMARY
        ));

        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 156, topPos + 123, 50, 16,
                Component.translatable("gui.mnera.cancel"),
                btn -> onClose(), MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));

        if (menu.getLatestSync() != null) {
            onSync(menu.getLatestSync());
        }
        MneraForgeNetwork.sendToServer(new C2SMayorNegotiatePacket(menu.getVillageId(), false));
    }

    public void onSync(S2CMayorSyncPacket pkt) {
        this.sync = pkt;
        this.menu.setLatestSync(pkt);
        if (signBtn != null) {
            signBtn.active = !pkt.partnered && pkt.allMet();
        }
        if (pkt.partnered) {
            onClose();
        }
    }

    @Override
    protected void renderBgUi(ForgeUiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);

        // Wax seal sprite (64,196,20x20) inside Action Bar
        g.blit(TEXTURE, leftPos + 12, topPos + 121, 64, 196, 20, 20);

        if (sync != null) {
            // Right column of contract box (divider at x=92..93): check/cross at x=95
            drawCheckOrCross(g, leftPos + 95, topPos + 54, sync.currencyMet());
            drawCheckOrCross(g, leftPos + 95, topPos + 68, sync.logsMet());
            drawCheckOrCross(g, leftPos + 95, topPos + 82, sync.ironMet());
            drawCheckOrCross(g, leftPos + 95, topPos + 96, sync.foodMet());
        }
    }

    private void drawCheckOrCross(ForgeUiGraphics g, int x, int y, boolean ok) {
        // Check (8,196,14x14), Cross (26,196,14x14)
        g.blit(TEXTURE, x, y, ok ? 8 : 26, 196, 14, 14);
    }

    @Override
    protected void renderLabelsUi(ForgeUiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleLabelX, titleLabelY, 0x303840, false);

        if (sync != null) {
            // Mayor banner (8,14,204x34); crown + gold vertical divider at x=35 -> text starts at x=39 (169px wide)
            String mayorTitle = Component.translatable("mayor.mnera.name_format", sync.villageName).getString();
            g.drawString(font, font.plainSubstrByWidth(mayorTitle, 169), 39, 17, 0xFFE066, false);

            g.pushPose();
            g.translate(39.0F, 28.0F, 0.0F);
            g.scale(0.80F, 0.80F, 1.0F);
            List<FormattedCharSequence> greetLines = font.split(Component.translatable("gui.mnera.mayor.greeting"), 210);
            for (int i = 0; i < Math.min(2, greetLines.size()); i++) {
                g.drawString(font, greetLines.get(i), 0, i * 10, 0xD0DCEB, false);
            }
            g.popPose();

            // Left half of Contract Box (12..89, 77px wide): Village Profile
            g.drawString(font, font.plainSubstrByWidth(
                    Component.translatable("gui.mnera.mayor.village_info").getString(), 77
            ), 12, 56, 0x27374A, false);
            g.drawString(font, font.plainSubstrByWidth(sync.villageName, 77), 12, 67, 0x202020, false);
            g.drawString(font, font.plainSubstrByWidth(
                    Component.translatable("biome.mnera." + sync.biomeStyleId).getString(), 77
            ), 12, 78, 0x444444, false);
            g.drawString(font, font.plainSubstrByWidth(
                    Component.translatable("gui.mnera.hub.population", sync.population).getString(), 77
            ), 12, 89, 0x1F6E35, false);

            if (!sync.originalTrait.isBlank()) {
                MneraUiWidgets.drawFittedString(g, font, Component.translatable("gui.mnera.industry.trait",
                        Component.translatable("gui.mnera.industry." + sync.originalTrait)).getString(),
                        12, 100, 77, 0.68F, 0x614619);
            }

            // Right half of Contract Box (95..208): 4 Requirements on the steel panel
            long totalIc = sync.cashIc + sync.bankIc;
            drawReqLine(g, 57, sync.currencyMet(),
                    Component.translatable("gui.mnera.mayor.req_currency", MneraUiWidgets.compactIc(totalIc) + "/" + sync.reqIc).getString());
            drawReqLine(g, 71, sync.logsMet(),
                    Component.translatable("gui.mnera.mayor.req_logs", sync.haveLogs + "/" + sync.reqLogs).getString());
            drawReqLine(g, 85, sync.ironMet(),
                    Component.translatable("gui.mnera.mayor.req_iron", sync.haveIron + "/" + sync.reqIron).getString());
            drawReqLine(g, 99, sync.foodMet(),
                    Component.translatable("gui.mnera.mayor.req_food", sync.haveFood + "/" + sync.reqFood).getString());

            // Benefits LCD (8,148,204x36) — 0.65F fit-scale so all 3 localized lines fit with zero clipping
            MneraUiWidgets.drawFittedString(g, font,
                    Component.translatable("gui.mnera.mayor.benefits.line1").getString(), 12, 152, 196, 0.58F, 0x8BE8B0);
            MneraUiWidgets.drawFittedString(g, font,
                    Component.translatable("gui.mnera.mayor.benefits.line2").getString(), 12, 162, 196, 0.58F, 0x8BE8B0);
            MneraUiWidgets.drawFittedString(g, font,
                    Component.translatable("gui.mnera.mayor.benefits.line3").getString(), 12, 172, 196, 0.58F, 0x8BE8B0);
        }
    }

    private void drawReqLine(ForgeUiGraphics g, int y, boolean ok, String localizedLabel) {
        MneraUiWidgets.drawFittedString(g, font, localizedLabel, 110, y, 98, 0.58F, ok ? 0x1F6E35 : 0xA62626);
    }
}
