package com.monetera.mnera.client;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.BeaconMenu;
import com.monetera.mnera.village.PlanningPanel;
import com.monetera.mnera.village.TerminalLayout;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.Map;

/** Shared console for both physical beacon types. */
public final class BeaconScreen extends MneraScreenBase<BeaconMenu> {
    private final PlanningPanel panel = new PlanningPanel();

    public BeaconScreen(BeaconMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 304, 208);
    }

    @Override
    protected boolean drawDefaultLabels() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        request("open");
    }

    private void request(String cmd) {
        MneraNative.sendToServer(
                new MneraActionPayload(
                        "BEACON", menu.pos, "PLAN", JsonLite.toJson(Map.of("request", cmd))));
    }

    @Override
    protected void paintPanel(ScreenCanvas canvas, int mx, int my) {
        new TerminalLayout(304, 208, false, true)
                .drawFrame((x, y, u, v, w, h) -> canvas.blit(MneraTheme.PDA_TEX, x, y, u, v, w, h));
        var d = new IndustryDisplay(canvas, true);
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
    protected void paintOverlayTooltips(ScreenCanvas canvas, int mx, int my) {}

    @Override
    protected boolean handlePanelClick(double x, double y, int button, boolean shift) {
        return button == 0 && panel.click(x, y, this::request);
    }

    /** Absolute coordinates of an enabled control for the in-game UI exercise. */
    public int[] basketActionPoint(String action, int row) {
        int[] p = panel.point(action);
        return p == null ? null : new int[] {leftPos + p[0], topPos + p[1]};
    }
}
