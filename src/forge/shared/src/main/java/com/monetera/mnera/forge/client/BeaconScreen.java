package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.network.C2SHubActionPacket;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.network.S2CBeaconPacket;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.BeaconMenu;
import com.monetera.mnera.village.PlanningPanel;
import com.monetera.mnera.village.TerminalLayout;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** Shared console for both physical beacon types. */
public final class BeaconScreen extends ForgeContainerScreen<BeaconMenu> {
    private final PlanningPanel panel = new PlanningPanel();

    public BeaconScreen(BeaconMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 304;
        imageHeight = 208;
    }

    /** Apply only to the currently open survey post. */
    public static void receive(S2CBeaconPacket pkt) {
        if (pkt.pos() == null) com.monetera.mnera.village.Projection.accept(pkt.json());
        else if (Minecraft.getInstance().screen instanceof BeaconScreen screen)
            screen.menu.sync(pkt.pos(), pkt.json());
    }

    @Override
    protected void init() {
        super.init();
        request("open");
    }

    private void request(String cmd) {
        MneraForgeNetwork.sendToServer(
                new C2SHubActionPacket(menu.pos, C2SHubActionPacket.Action.PLAN, 0, 0, false, cmd));
    }

    @Override
    protected void renderBgUi(ForgeUiGraphics g, float time, int mx, int my) {
        var atlas = MneraIds.id("textures/gui/comm_terminal.png");
        new TerminalLayout(304, 208, false, true)
                .drawFrame(
                        (x, y, u, v, w, h) -> g.blit(atlas, leftPos + x, topPos + y, u, v, w, h));
        var d = new ForgeBasketDisplay(g, font, leftPos, topPos);
        d.text(title.getString(), 25, 8, 188, 1F, 0xFF92F2FF);
        panel.draw(
                d,
                new TerminalLayout.Box(11, 26, 282, 167),
                menu.snapshot(),
                true,
                mx - leftPos,
                my - topPos);
    }

    @Override
    protected void renderLabelsUi(ForgeUiGraphics g, int x, int y) {}

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && panel.click(x - leftPos, y - topPos, this::request)) return true;
        return super.mouseClicked(x, y, button);
    }
}
