package com.monetera.mnera.client;

import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.menu.AtmMachineMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Pixel-exact GUI screen for the Industrial ATM ({@code gui/atm_machine.png}, 220x214).
 * Fully localized across zh_cn and en_us with Personal &amp; Company banking, transfers,
 * denomination exchange, localized transaction logs, and Comm Terminal charging.
 */
public final class AtmMachineScreen extends MneraScreenBase<AtmMachineMenu> {

    private static final String GUI_TEX = "atm_machine";
    private static final CurrencyDenomination[] DENOMS = CurrencyDenomination.values();

    private int rightTab = 0; // 0=Log, 1=Company, 2=Transfer, 3=Services
    private int selectedDenomIdx = 5; // default X100
    private int logScroll = 0;

    private EditBox amountInput;
    private EditBox secondaryInput; // company name / invite code / transfer recipient
    private Button denomWithdrawBtn;
    private final ServicePanelRenderer servicePanel = new ServicePanelRenderer();

    public AtmMachineScreen(AtmMachineMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 220, 214);
        this.titleLabelX = 8;
        this.titleLabelY = 5;
        this.inventoryLabelX = 29;
        this.inventoryLabelY = 121;
    }

    @Override
    protected void init() {
        super.init();
        rebuildControls();
        sendAction("REQUEST_SYNC", Map.of());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (rightTab == 3 && servicePanel.needsWidgetRebuild(menu.snapshot())) {
            rebuildControls();
        }
    }

    private void rebuildControls() {
        clearWidgets();
        clearEditBoxes();
        servicePanel.clearWidgets();

        // Top LCD quick switch Personal/Company button (160, 21, 48x12)
        addRenderableWidget(Button.builder(
                Component.translatable("gui.mnera.atm.btn.switch_acct"),
                b -> cycleActiveAccount()
        ).bounds(leftPos + 160, topPos + 21, 48, 12).build());

        // Left Controls box (35, 56, 72x68):
        // Row 1: Amount input (37, 58, 68x12)
        amountInput = addTrackedEditBox(new EditBox(
                font, leftPos + 37, topPos + 58, 68, 12,
                Component.translatable("gui.mnera.atm.amount_placeholder")
        ));
        amountInput.setMaxLength(10);
        amountInput.setValue("100");
        addRenderableWidget(amountInput);

        // Row 2: Deposit (37, 72, 42x12) & Deposit All (81, 72, 24x12)
        addRenderableWidget(Button.builder(
                Component.translatable("gui.mnera.atm.deposit"),
                b -> sendAction("DEPOSIT_SLOT", Map.of())
        ).bounds(leftPos + 37, topPos + 72, 42, 12).build());

        addRenderableWidget(Button.builder(
                Component.translatable("gui.mnera.atm.btn.deposit_all_short"),
                b -> sendAction("DEPOSIT_ALL", Map.of())
        ).bounds(leftPos + 81, topPos + 72, 24, 12).build());

        // Row 3: Withdraw Amount (37, 86, 68x12)
        addRenderableWidget(Button.builder(
                Component.translatable("gui.mnera.atm.withdraw"),
                b -> {
                    long amt = parsePositiveLong(amountInput.getValue(), 0L);
                    if (amt > 0L) {
                        sendAction("WITHDRAW_AMOUNT", Map.of("amount", amt));
                    }
                }
        ).bounds(leftPos + 37, topPos + 86, 68, 12).build());

        // Row 4: Cycle Denom (<) + Withdraw Denom (e.g. "100x") + (>)
        addRenderableWidget(Button.builder(
                Component.translatable("gui.mnera.prev"),
                b -> {
                    selectedDenomIdx = (selectedDenomIdx - 1 + DENOMS.length) % DENOMS.length;
                    updateDenomButtonLabel();
                }
        ).bounds(leftPos + 37, topPos + 100, 12, 12).build());

        denomWithdrawBtn = addRenderableWidget(Button.builder(
                Component.literal(DENOMS[selectedDenomIdx].value() + "x"),
                b -> {
                    CurrencyDenomination denom = DENOMS[selectedDenomIdx];
                    long rawInput = parsePositiveLong(amountInput.getValue(), 1L);
                    long coins = (rawInput >= denom.value() && rawInput % denom.value() == 0L)
                            ? rawInput / denom.value()
                            : rawInput;
                    int cnt = (int) Math.max(1L, Math.min(64L, coins));
                    sendAction("WITHDRAW_DENOM", Map.of(
                            "denom", denom.name(),
                            "count", cnt
                    ));
                }
        ).bounds(leftPos + 50, topPos + 100, 42, 12).build());

        addRenderableWidget(Button.builder(
                Component.translatable("gui.mnera.next"),
                b -> {
                    selectedDenomIdx = (selectedDenomIdx + 1) % DENOMS.length;
                    updateDenomButtonLabel();
                }
        ).bounds(leftPos + 93, topPos + 100, 12, 12).build());

        // Right LCD tabs (111, 56, 75x68) -> Buttons 7..9 keep exact QA indices; Button 10 = Services
        addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.btn.log"), b -> {
            rightTab = 0;
            rebuildControls();
        }).bounds(leftPos + 112, topPos + 57, 18, 11).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.btn.company"), b -> {
            rightTab = 1;
            rebuildControls();
        }).bounds(leftPos + 131, topPos + 57, 19, 11).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.btn.send"), b -> {
            rightTab = 2;
            rebuildControls();
        }).bounds(leftPos + 151, topPos + 57, 17, 11).build());

        // Button 10: Declarative Commercial Services ("Services" / "商业服务") tab
        addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.btn.services"), b -> {
            rightTab = 3;
            rebuildControls();
            sendAction("REQUEST_SYNC", Map.of());
        }).bounds(leftPos + 169, topPos + 57, 17, 11).build());

        if (rightTab == 0) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.mnera.atm.btn.up"),
                    b -> logScroll = Math.max(0, logScroll - 4)
            ).bounds(leftPos + 114, topPos + 111, 16, 11).build());

            addRenderableWidget(Button.builder(
                    Component.translatable("gui.mnera.atm.btn.down"),
                    b -> logScroll += 4
            ).bounds(leftPos + 132, topPos + 111, 16, 11).build());
        } else if (rightTab == 1) {
            secondaryInput = addTrackedEditBox(new EditBox(
                    font, leftPos + 113, topPos + 70, 71, 12,
                    Component.translatable("gui.mnera.atm.company_name_placeholder")
            ));
            secondaryInput.setMaxLength(24);
            addRenderableWidget(secondaryInput);

            addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.btn.new_company"), b -> {
                String txt = secondaryInput.getValue().trim();
                if (!txt.isEmpty()) {
                    sendAction("CREATE_COMPANY", Map.of("name", txt));
                }
            }).bounds(leftPos + 113, topPos + 84, 35, 12).build());

            addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.btn.join_company"), b -> {
                String txt = secondaryInput.getValue().trim();
                if (!txt.isEmpty()) {
                    sendAction("JOIN_COMPANY", Map.of("code", txt));
                }
            }).bounds(leftPos + 150, topPos + 84, 34, 12).build());

            addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.btn.leave_company"), b -> {
                sendAction("LEAVE_COMPANY", Map.of());
            }).bounds(leftPos + 113, topPos + 98, 71, 12).build());
        } else if (rightTab == 2) {
            secondaryInput = addTrackedEditBox(new EditBox(
                    font, leftPos + 113, topPos + 72, 71, 12,
                    Component.translatable("gui.mnera.atm.recipient_placeholder")
            ));
            secondaryInput.setMaxLength(32);
            addRenderableWidget(secondaryInput);

            addRenderableWidget(Button.builder(Component.translatable("gui.mnera.atm.transfer"), b -> {
                String rec = secondaryInput.getValue().trim();
                long amt = parsePositiveLong(amountInput.getValue(), 0L);
                if (!rec.isEmpty() && amt > 0L) {
                    sendAction("TRANSFER", Map.of("recipient", rec, "amount", amt));
                }
            }).bounds(leftPos + 113, topPos + 88, 71, 14).build());
        } else if (rightTab == 3) {
            servicePanel.buildInputWidgets(
                    menu.snapshot(), font, leftPos, topPos, 112, 69, 74, 54, true,
                    box -> {
                        addTrackedEditBox(box);
                        addRenderableWidget(box);
                    }
            );
        }
    }

    private void updateDenomButtonLabel() {
        if (denomWithdrawBtn != null) {
            denomWithdrawBtn.setMessage(Component.literal(DENOMS[selectedDenomIdx].value() + "x"));
        }
    }

    private void cycleActiveAccount() {
        Map<String, Object> snap = menu.snapshot();
        String activeCo = JsonLite.getString(snap, "activeCompanyId", "");
        List<Object> cos = JsonLite.asArray(snap.get("companies"));
        if (cos == null || cos.isEmpty()) {
            sendAction("SWITCH_ACCOUNT", Map.of("companyId", ""));
            return;
        }
        if (activeCo.isEmpty()) {
            Map<String, Object> first = JsonLite.asObject(cos.get(0));
            if (first != null) {
                sendAction("SWITCH_ACCOUNT", Map.of("companyId", JsonLite.getString(first, "id", "")));
            }
            return;
        }
        for (int i = 0; i < cos.size(); i++) {
            Map<String, Object> cm = JsonLite.asObject(cos.get(i));
            if (cm != null && activeCo.equals(JsonLite.getString(cm, "id", ""))) {
                if (i + 1 < cos.size()) {
                    Map<String, Object> next = JsonLite.asObject(cos.get(i + 1));
                    sendAction("SWITCH_ACCOUNT", Map.of("companyId", JsonLite.getString(next, "id", "")));
                } else {
                    sendAction("SWITCH_ACCOUNT", Map.of("companyId", ""));
                }
                return;
            }
        }
        sendAction("SWITCH_ACCOUNT", Map.of("companyId", ""));
    }

    @Override
    protected void paintPanel(ScreenCanvas canvas, int mouseX, int mouseY) {
        canvas.blit(GUI_TEX, 0, 0, 0, 0, imageWidth, imageHeight);

        Map<String, Object> snap = menu.snapshot();
        String scope = JsonLite.getString(snap, "activeScope", "PERSONAL");
        boolean isCompany = "COMPANY".equals(scope);
        String label = JsonLite.getString(snap, "activeLabel", "");
        if (label.isBlank()) {
            label = Component.translatable("gui.mnera.account.personal").getString();
        }
        long balance = JsonLite.getLong(snap, "activeBalance", 0L);

        // Top LCD badge: Personal (224,32) or Company (224,52)
        canvas.blit(GUI_TEX, 12, 26, 224, isCompany ? 52 : 32, 16, 16);

        drawFitString(canvas, label, 32, 22, 124, 0xFF7BE8FF);
        drawFitString(
                canvas,
                Component.translatable("gui.mnera.atm.balance", balance).getString(),
                32, 34, 124, 0xFFFFE066
        );

        // Show company invite code in top LCD right corner if active
        if (isCompany) {
            String activeCo = JsonLite.getString(snap, "activeCompanyId", "");
            List<Object> cos = JsonLite.asArray(snap.get("companies"));
            if (cos != null) {
                for (Object obj : cos) {
                    Map<String, Object> cm = JsonLite.asObject(obj);
                    if (cm != null && activeCo.equals(JsonLite.getString(cm, "id", ""))) {
                        String code = JsonLite.getString(cm, "inviteCode", "");
                        canvas.drawClippedString(code, 160, 36, 48, 0xFF9AF5B0);
                        break;
                    }
                }
            }
        }

        // Mini EU bar (196, 56, 14x30) -> inner (197, 57, 12x28) from UV (224, 0, 12x28)
        int eu = menu.storedEu();
        int maxEu = menu.maxEu();
        if (eu > 0 && maxEu > 0) {
            int filledH = Math.max(1, Math.min(28, (int) Math.round(28.0 * eu / (double) maxEu)));
            int off = 28 - filledH;
            canvas.blit(GUI_TEX, 197, 57 + off, 224, off, 12, filledH);
        }

        // Right LCD content
        if (rightTab == 0) {
            List<Object> logs = JsonLite.asArray(snap.get("logs"));
            if (logs == null || logs.isEmpty()) {
                drawFitString(
                        canvas,
                        Component.translatable("gui.mnera.atm.no_history").getString(),
                        114, 72, 69, 0xFF7B8E9F
                );
            } else {
                int clamped = Math.min(logScroll, Math.max(0, logs.size() - 4));
                logScroll = clamped;
                int y = 70;
                for (int i = clamped; i < Math.min(logs.size(), clamped + 4); i++) {
                    Map<String, Object> lm = JsonLite.asObject(logs.get(i));
                    if (lm == null) {
                        continue;
                    }
                    long delta = JsonLite.getLong(lm, "delta", 0L);
                    String typeLbl = localizedTxType(JsonLite.getString(lm, "type", ""));
                    String line = typeLbl + " " + (delta >= 0 ? "+" : "") + delta;
                    drawFitString(canvas, line, 114, y, 70, delta >= 0 ? 0xFF5CE88A : 0xFFFF7A70);
                    y += 10;
                }
            }
        } else if (rightTab == 1) {
            List<Object> cos = JsonLite.asArray(snap.get("companies"));
            int count = cos == null ? 0 : cos.size();
            String coLine = Component.translatable("gui.mnera.account.company").getString() + ": " + count;
            drawFitString(canvas, coLine, 114, 112, 70, 0xFFB0C4DE);
        } else if (rightTab == 2) {
            String hint = Component.translatable("gui.mnera.atm.amount_placeholder").getString();
            drawFitString(canvas, hint, 114, 106, 70, 0xFF8AA4BF);
        } else if (rightTab == 3) {
            servicePanel.paint(
                    canvas, snap, 112, 69, 74, 54,
                    mouseX - leftPos, mouseY - topPos, true, this::sendAction
            );
        }
    }

    @Override
    protected boolean handlePanelClick(double pmx, double pmy, int button, boolean shift) {
        if (button == 0 && rightTab == 3) {
            return servicePanel.handleClick(pmx, pmy);
        }
        return false;
    }

    @Override
    protected void paintOverlayTooltips(ScreenCanvas canvas, int mouseX, int mouseY) {
        int px = mouseX - leftPos;
        int py = mouseY - topPos;
        if (rightTab == 3 && servicePanel.paintTooltips(canvas, px, py, mouseX, mouseY)) {
            return;
        }
        if (px >= 196 && px < 210 && py >= 56 && py < 86) {
            int eu = menu.storedEu();
            int maxEu = menu.maxEu();
            canvas.drawTooltip(
                    List.of(Component.translatable("gui.mnera.energy.eu_fe", eu, maxEu, TriModePowerMath.euToFe(eu))),
                    mouseX,
                    mouseY
            );
        }
    }

    private static String localizedTxType(String rawType) {
        String key = switch (rawType) {
            case "WITHDRAW" -> "gui.mnera.atm.tx.withdraw";
            case "TRANSFER_IN" -> "gui.mnera.atm.tx.transfer_in";
            case "TRANSFER_OUT" -> "gui.mnera.atm.tx.transfer_out";
            case "TRADE_BUY", "NEGOTIATION" -> "gui.mnera.atm.tx.trade_buy";
            case "TRADE_SELL" -> "gui.mnera.atm.tx.trade_sell";
            case "SYSTEM_ADJUST", "COMPANY_DISSOLVE" -> "gui.mnera.atm.tx.system_adjust";
            default -> "gui.mnera.atm.tx.deposit";
        };
        return Component.translatable(key).getString();
    }

    private static void drawFitString(ScreenCanvas canvas, String text, int x, int y, int maxWidth, int color) {
        int w = canvas.textWidth(text);
        if (w <= maxWidth) {
            canvas.drawClippedString(text, x, y, maxWidth, color);
        } else {
            float sc = Math.max(0.65F, maxWidth / (float) w);
            canvas.drawScaledString(text, x, y, maxWidth, sc, color);
        }
    }

    private void sendAction(String action, Map<String, Object> args) {
        String json = args.isEmpty() ? "{}" : JsonLite.toJson(new LinkedHashMap<>(args));
        MneraNative.sendToServer(new MneraActionPayload("ATM", menu.blockPos(), action, json));
    }

    private static long parsePositiveLong(String raw, long fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            long val = Long.parseLong(raw.trim());
            return val > 0L ? val : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
