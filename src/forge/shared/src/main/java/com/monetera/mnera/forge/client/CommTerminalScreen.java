package com.monetera.mnera.forge.client;

import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.forge.client.MneraUiWidgets.ButtonTheme;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.gui.CommTerminalMenu;
import com.monetera.mnera.forge.network.C2SServiceActionPacket;
import com.monetera.mnera.forge.network.C2STerminalActionPacket;
import com.monetera.mnera.forge.network.C2STerminalActionPacket.Action;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.network.S2CServiceSyncPacket;
import com.monetera.mnera.forge.network.S2CTerminalSyncPacket;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.MarketBoard;
import com.monetera.mnera.village.TerminalLayout.Box;
import com.monetera.mnera.village.TerminalPanel;
import com.monetera.mnera.village.TerminalServices;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

/** Forge host for the shared, responsive handheld terminal. */
public final class CommTerminalScreen extends ForgeContainerScreen<CommTerminalMenu> implements TerminalPanel.Host {
    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/comm_terminal.png");
    private final TerminalPanel panel = new TerminalPanel(this, 1);
    private final ForgeIndustryWidgets industry = new ForgeIndustryWidgets(true);
    private final List<EditBox> inputs = new ArrayList<>();
    private S2CTerminalSyncPacket sync;
    private String feedback = "";
    private int feedbackTicks, elapsed;

    public CommTerminalScreen(CommTerminalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
    }

    @Override
    protected void init() {
        panel.resize(width, height);
        imageWidth = panel.layout().width();
        imageHeight = panel.layout().height();
        super.init();
        sync = menu.getLatestSync();
        synchronize(true);
        MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(Action.REQUEST_SYNC));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (feedbackTicks > 0 && --feedbackTicks == 0) feedback = "";
        if (++elapsed % 40 == 0) {
            MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(Action.REQUEST_SYNC));
        }
    }

    /** Called on the client thread when a new handheld snapshot arrives. */
    public void onSync(S2CTerminalSyncPacket pkt) {
        sync = pkt;
        panel.cartResult(ForgeBasketDisplay.cartResult(pkt.feedbackComponent));
        menu.setLatestSync(pkt);
        if (!pkt.feedback.isBlank()) {
            feedback = pkt.feedback;
            feedbackTicks = 100;
        }
        synchronize(false);
    }

    private void synchronize(boolean initializing) {
        elapsed = 0;
        var player = Minecraft.getInstance().player;
        boolean refresh = panel.sync(ForgeTerminalSnapshot.view(sync), player != null && player.isCreative());
        if (initializing || refresh) rebuild();
        else if (panel.industryActive()) industry.refresh(sync.selectedVillage, true);
    }

    /** Commercial modules use a separate update channel on Forge. */
    public void onServiceSync(S2CServiceSyncPacket pkt) {
        if (pkt.target != ServiceTarget.COMM_TERMINAL) return;
        String note = pkt.feedbackComponent.getString();
        if (!note.isEmpty()) {
            feedback = note;
            feedbackTicks = 100;
        }
        var services = pkt.services.stream().map(s ->
                new TerminalServices.Service(s.serviceId(), s.displayNameKey(), s.iconItemId())).toList();
        if (panel.services(new TerminalServices.Snapshot(services, pkt.selectedServiceId, pkt.panelView))) rebuild();
    }

    @Override
    public void rebuild() {
        clearWidgets();
        inputs.clear();
        panel.controls();
    }

    @Override public String tr(String key, Object... args) { return Component.translatable(key, args).getString(); }
    @Override public String station(String id) { return TreraSoftBridge.formatStationLabel(id); }
    @Override public String countdown(long remaining) { return MneraUiWidgets.formatRefreshCountdown(remaining); }
    @Override public String profession(String id, String archetype, String fallback) {
        return MneraUiWidgets.localizedProfessionName(id, archetype, fallback);
    }

    @Override
    public void addButton(Box b, String label, TerminalPanel.Style style, boolean enabled, boolean selected, Runnable action) {
        ButtonTheme theme = switch (style) {
            case TAB -> ButtonTheme.PDA_TAB;
            case SUBTAB -> ButtonTheme.PDA_SUBTAB;
            case PRIMARY -> ButtonTheme.PDA_PRIMARY;
            case DANGER -> ButtonTheme.PDA_DANGER;
            default -> ButtonTheme.PDA_ACTION;
        };
        var button = new MneraUiWidgets.CompactButton(leftPos + b.x(), topPos + b.y(), b.w(), b.h(),
                Component.literal(label), ignored -> action.run(), theme);
        if (style == TerminalPanel.Style.BUY) button.setAccentColor(0xFF76501E);
        if (style == TerminalPanel.Style.PRIMARY) button.setAccentColor(0xFF205679);
        button.active = enabled;
        button.setHighlighted(selected);
        addRenderableWidget(button);
    }

    @Override
    public void addInput(Box b, String label, String initial, boolean numeric, Consumer<String> change) {
        EditBox box = new EditBox(font, leftPos + b.x(), topPos + b.y(), b.w(), b.h(), Component.literal(label));
        box.setMaxLength(64);
        if (numeric) box.setFilter(s -> s.matches("-?[0-9]*"));
        box.setValue(initial);
        box.setResponder(change);
        inputs.add(box);
        addRenderableWidget(box);
    }

    @Override public void resetIndustry() { industry.reset(); }
    @Override public void installIndustry(Box b) {
        industry.layout(b.x(), b.y(), b.w(), b.h());
        industry.init(leftPos, topPos, font, widget -> addRenderableWidget(widget), request ->
                MneraForgeNetwork.sendToServer(new C2STerminalActionPacket(Action.SET_INDUSTRY, 0, request)));
        industry.refresh(sync.selectedVillage, true);
    }

    @Override
    protected void renderBgUi(ForgeUiGraphics g, float partialTick, int mouseX, int mouseY) {
        int mx = mouseX - leftPos, my = mouseY - topPos;
        var display = new ForgeBasketDisplay(g, font, leftPos, topPos);
        panel.draw(display, (x, y, u, v, w, h) -> g.blit(TEXTURE, leftPos + x, topPos + y, u, v, w, h),
                title.getString(), feedback, elapsed, mx, my);
        if (panel.marketActive()) {
            Box b = panel.layout().content();
            MarketBoard.draw(display, sync.selectedVillage.marketBoard, b.x(), b.y(), b.w(), b.h(), true, mx, my);
        } else if (panel.industryActive()) industry.background(g);
    }

    @Override protected void renderLabelsUi(ForgeUiGraphics g, int mouseX, int mouseY) {
        if (panel.industryActive()) industry.labels(g, font);
    }

    @Override
    protected void renderOverlayUi(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (panel.industryActive()) {
            var item = industry.overlay(g, mouseX, mouseY);
            if (!item.isEmpty()) {
                g.renderItemTooltip(font, item, mouseX, mouseY);
                return;
            }
        }
        var lines = panel.tooltip(mouseX - leftPos, mouseY - topPos);
        if (!lines.isEmpty()) g.renderComponentTooltip(font, lines.stream().<Component>map(Component::literal).toList(),
                mouseX, mouseY);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && panel.click(x - leftPos, y - topPos, hasShiftDown())) return true;
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double vertical) {
        return panel.scroll(x - leftPos, y - topPos, vertical) || super.mouseScrolled(x, y, vertical);
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (panel.industryActive() && industry.keyPressed(keyCode, scanCode, modifiers)) return true;
        for (EditBox box : inputs) {
            if (box.visible && box.isFocused()) {
                box.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public void send(TerminalPanel.Command command, String value, int amount) {
        Action action = switch (command) {
            case BUY_ORDER -> Action.BUY_FROM_VILLAGE;
            case SELL_ORDER -> Action.SELL_TO_VILLAGE;
            case TOGGLE_PAUSE_EXPANSION -> Action.TOGGLE_EXPANSION_PAUSE;
            default -> Action.valueOf(command.name());
        };
        MneraForgeNetwork.sendToServer(new C2STerminalActionPacket(action, amount, value));
        if (panel.servicesActive() && (command == TerminalPanel.Command.SELECT_VILLAGE ||
                command == TerminalPanel.Command.UNBIND_VILLAGE)) selectService("");
    }

    @Override public void selectService(String id) {
        MneraForgeNetwork.sendToServer(C2SServiceActionPacket.syncServices(ServiceTarget.COMM_TERMINAL, BlockPos.ZERO, id));
    }

    @Override public void invokeService(String id, String action, Map<String, String> values) {
        MneraForgeNetwork.sendToServer(C2SServiceActionPacket.invokeService(
                ServiceTarget.COMM_TERMINAL, BlockPos.ZERO, id, action, values));
    }
}
