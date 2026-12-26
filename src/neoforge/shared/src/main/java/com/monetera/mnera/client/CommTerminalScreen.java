package com.monetera.mnera.client;

import com.monetera.mnera.compat.TreraSoftBridge;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.menu.CommTerminalMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.IndustryPanel;
import com.monetera.mnera.village.MarketBoard;
import com.monetera.mnera.village.TerminalLayout.Box;
import com.monetera.mnera.village.TerminalPanel;
import com.monetera.mnera.village.TerminalServices;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** Remote management console. The handheld menu has no slots to transform on resize. */
public final class CommTerminalScreen extends MneraScreenBase<CommTerminalMenu> implements TerminalPanel.Host {
    private final TerminalPanel panel = new TerminalPanel(this);
    private final IndustryPanel industry = new IndustryPanel();
    private final Map<IndustryPanel.Action, StyledButton> industryButtons = new EnumMap<>(IndustryPanel.Action.class);
    private EditBox reserveInput;
    private int revision = -1;
    private int elapsed;

    public CommTerminalScreen(CommTerminalMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 620, 376);
    }

    @Override protected boolean drawDefaultLabels() { return false; }

    @Override
    protected void init() {
        super.init();
        panel.resize(width, height);
        leftPos = (width - panel.layout().width()) / 2;
        topPos = (height - panel.layout().height()) / 2;
        synchronize(true);
        sendAction("REQUEST_SYNC", Map.of());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (revision != menu.syncRevision()) synchronize(false);
        else if (++elapsed % 40 == 0) sendAction("REQUEST_SYNC", Map.of());
    }

    private void synchronize(boolean initializing) {
        if (revision != menu.syncRevision()) {
            panel.cartResult(JsonLite.getString(menu.snapshot(), "cartResult", ""));
            revision = menu.syncRevision();
        }
        elapsed = 0;
        var player = Minecraft.getInstance().player;
        var data = menu.snapshot();
        boolean rebuild = panel.sync(data, player != null && player.isCreative());
        rebuild |= panel.services(TerminalServices.Snapshot.read(data));
        var village = JsonLite.asObject(data.get("selectedVillage"));
        industry.sync(village == null ? null : JsonLite.asObject(village.get("projects")));
        if (initializing || rebuild) rebuild();
    }

    @Override
    public void rebuild() {
        clearWidgets();
        clearEditBoxes();
        industryButtons.clear();
        reserveInput = null;
        panel.controls();
    }

    @Override public String tr(String key, Object... args) { return Component.translatable(key, args).getString(); }
    @Override public String station(String id) { return TreraSoftBridge.formatStationLabel(id); }
    @Override public String countdown(long remaining) { return MneraTheme.formatRestockCountdown(remaining); }
    @Override public String profession(String id, String archetype, String fallback) {
        return CooperationHubScreen.localizedProfessionName(archetype, id, fallback);
    }

    @Override
    public void addButton(Box b, String label, TerminalPanel.Style style, boolean enabled, boolean selected, Runnable action) {
        MneraTheme.ButtonStyle theme = switch (style) {
            case TAB -> MneraTheme.ButtonStyle.PDA_TAB;
            case SUBTAB -> MneraTheme.ButtonStyle.PDA_SUBTAB;
            case PRIMARY -> MneraTheme.ButtonStyle.PDA_PRIMARY;
            case BUY -> MneraTheme.ButtonStyle.PDA_BUY;
            case DANGER -> MneraTheme.ButtonStyle.PDA_DANGER;
            default -> MneraTheme.ButtonStyle.PDA_ACTION;
        };
        var button = addStyledButton(leftPos + b.x(), topPos + b.y(), b.w(), b.h(),
                Component.literal(label), theme, ignored -> action.run());
        button.active = enabled;
        button.setSelected(selected);
    }

    @Override
    public void addInput(Box b, String label, String initial, boolean numeric, Consumer<String> change) {
        EditBox box = new EditBox(font, leftPos + b.x(), topPos + b.y(), b.w(), b.h(), Component.literal(label));
        box.setMaxLength(64);
        box.setValue(initial);
        box.setResponder(value -> {
            if (numeric && !value.matches("-?[0-9]*")) {
                String digits = value.replaceAll("[^0-9]", "");
                box.setValue(value.startsWith("-") ? "-" + digits : digits);
                return;
            }
            change.accept(value);
        });
        addRenderableWidget(addTrackedEditBox(box));
    }

    @Override public void resetIndustry() { industry.reset(); }

    @Override
    public void installIndustry(Box area) {
        industry.layout(true, area.x(), area.y(), area.w(), area.h());
        for (IndustryPanel.Action action : IndustryPanel.Action.values()) {
            IndustryPanel.Bounds b = industry.bounds(action);
            StyledButton button = addStyledButton(leftPos + b.x(), topPos + b.y(), b.w(), b.h(),
                    Component.translatable(industry.buttonKey(action)),
                    action == IndustryPanel.Action.APPLY ? MneraTheme.ButtonStyle.PDA_PRIMARY
                            : MneraTheme.ButtonStyle.PDA_ACTION, ignored -> {
                        String request = industry.click(action);
                        if (request != null) sendAction("SET_INDUSTRY", Map.of("request", request));
                        updateIndustry();
                    });
            industryButtons.put(action, button);
        }
        reserveInput = addTrackedEditBox(IndustryDisplay.reserveInput(industry, font, leftPos, topPos, true));
        addRenderableWidget(reserveInput);
        updateIndustry();
    }

    private void updateIndustry() {
        IndustryDisplay.syncReserve(industry, reserveInput);
        industryButtons.forEach((action, button) -> {
            button.visible = industry.visible(action);
            button.active = industry.enabled(action);
            button.setMessage(Component.translatable(industry.buttonKey(action)));
        });
    }

    @Override
    protected void paintPanel(ScreenCanvas canvas, int mouseX, int mouseY) {
        int mx = mouseX - leftPos, my = mouseY - topPos;
        var display = new IndustryDisplay(canvas, true);
        panel.draw(display, (x, y, u, v, w, h) -> canvas.blit(MneraTheme.PDA_TEX, x, y, u, v, w, h),
                title.getString(), "", elapsed, mx, my);
        if (panel.marketActive()) {
            Box b = panel.layout().content();
            var village = JsonLite.asObject(menu.snapshot().get("selectedVillage"));
            if (village != null) MarketBoard.draw(new IndustryDisplay(canvas, true), JsonLite.asObject(village.get("marketBoard")),
                    b.x(), b.y(), b.w(), b.h(), true, mx, my);
        } else if (panel.industryActive()) {
            updateIndustry();
            industry.draw(true, new IndustryDisplay(canvas));
        }
    }

    @Override
    protected boolean handlePanelClick(double x, double y, int button, boolean shift) {
        if (revision != menu.syncRevision()) synchronize(false);
        return button == 0 && panel.click(x, y, shift);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return panel.scroll(x - leftPos, y - topPos, vertical) || super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    protected void paintOverlayTooltips(ScreenCanvas canvas, int mouseX, int mouseY) {
        var lines = panel.tooltip(mouseX - leftPos, mouseY - topPos);
        if (!lines.isEmpty()) canvas.drawTooltip(lines.stream().<Component>map(Component::literal).toList(), mouseX, mouseY);
    }

    private int[] absolute(int[] point) {
        return point == null ? null : new int[]{leftPos + point[0], topPos + point[1]};
    }

    /** Screen coordinates for an on-screen order's primary action, or null if not present. */
    public int[] projectActionPoint(int row) { return absolute(panel.projectActionPoint(row)); }

    /** Screen coordinates for an active settlement control, or null if not present. */
    public int[] basketActionPoint(String action, int row) { return absolute(panel.basketActionPoint(action, row)); }

    @Override
    public void send(TerminalPanel.Command command, String value, int amount) {
        Map<String, Object> args = switch (command) {
            case SELECT_VILLAGE, UNBIND_VILLAGE -> Map.of("villageId", value);
            case BUY_ORDER, SELL_ORDER -> Map.of("orderId", value, "qty", amount);
            case TOGGLE_ORDER_AUTO -> Map.of("orderId", value);
            case SELECT_PROJECT, SETTLE_BASKET, PLAN -> Map.of("request", value);
            case START_AID -> Map.of("professionId", value, "size", amount == 1 ? "large" : "small");
            case CANCEL_AID -> Map.of("projectId", value);
            default -> Map.of();
        };
        sendAction(command.name(), args);
    }

    @Override public void selectService(String id) {
        if (id.isBlank()) sendAction("REQUEST_SYNC", Map.of());
        else sendAction("SELECT_SERVICE", Map.of("serviceId", id));
    }
    @Override public void invokeService(String id, String action, Map<String, String> values) {
        sendAction("SERVICE_ACTION", Map.of("serviceId", id, "actionId", action, "inputs", values));
    }

    private void sendAction(String action, Map<String, Object> args) {
        MneraNative.sendToServer(new MneraActionPayload("TERMINAL", BlockPos.ZERO, action, JsonLite.toJson(args)));
    }
}
