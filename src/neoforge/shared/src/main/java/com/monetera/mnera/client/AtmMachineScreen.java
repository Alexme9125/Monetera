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
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Spacious Machinera-styled GUI screen for the Industrial ATM ({@code gui/atm_machine.png},
 * 328x234 in a 512x256 atlas). Fully localized across zh_cn and en_us with brushed-steel hardware
 * buttons wide enough to eliminate text scrolling in both languages.
 */
public final class AtmMachineScreen extends MneraScreenBase<AtmMachineMenu> {

    private static final String GUI_TEX = MneraTheme.ATM_TEX;
    private static final int TEX_W = MneraTheme.ATM_TEX_W;
    private static final int TEX_H = MneraTheme.ATM_TEX_H;
    private static final int LOG_ROWS_PER_PAGE = 5;
    private static final CurrencyDenomination[] DENOMS = CurrencyDenomination.values();

    private int rightTab = 0; // 0=Log, 1=Company, 2=Transfer, 3=Services
    private int selectedDenomIdx = 5; // default X100
    private int logScroll = 0;
    private String lastAmountText = "100";
    private String lastSecondaryText = "";

    private EditBox amountInput;
    private EditBox secondaryInput; // company name / invite code / transfer recipient
    private StyledButton denomWithdrawBtn;
    private final ServicePanelRenderer servicePanel = new ServicePanelRenderer();

    public AtmMachineScreen(AtmMachineMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 328, 234);
        this.titleLabelX = 12;
        this.titleLabelY = 6;
        this.inventoryLabelX = 83;
        this.inventoryLabelY = 144;
    }

    @Override
    protected void init() {
        super.init();
        this.titleLabelX = Math.max(8, (imageWidth - font.width(headerTitle())) / 2);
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
        if (amountInput != null) {
            lastAmountText = amountInput.getValue();
        }
        if (secondaryInput != null) {
            lastSecondaryText = secondaryInput.getValue();
        }
        clearWidgets();
        clearEditBoxes();
        servicePanel.clearWidgets();

        // Button 0: Top LCD quick switch Personal/Company button (246, 24, 66x16)
        addStyledButton(
                leftPos + 246,
                topPos + 24,
                66,
                16,
                Component.translatable("gui.mnera.atm.btn.switch_acct"),
                MneraTheme.ButtonStyle.ATM_STEEL,
                b -> cycleActiveAccount()
        );

        // Left Controls Bay (32, 50, 94x86):
        // Row 1: Amount input (35, 54, 88x14)
        amountInput = addTrackedEditBox(new EditBox(
                font, leftPos + 35, topPos + 54, 88, 14,
                Component.translatable("gui.mnera.atm.amount_placeholder")
        ));
        amountInput.setMaxLength(10);
        amountInput.setValue(lastAmountText);
        addRenderableWidget(amountInput);

        // Row 2: Deposit (35, 71, 48x15) & Deposit All (85, 71, 38x15) -> Buttons 1..2
        addStyledButton(
                leftPos + 35,
                topPos + 71,
                48,
                15,
                Component.translatable("gui.mnera.atm.deposit"),
                MneraTheme.ButtonStyle.ATM_PRIMARY,
                b -> sendAction("DEPOSIT_SLOT", Map.of())
        );
        addStyledButton(
                leftPos + 85,
                topPos + 71,
                38,
                15,
                Component.translatable("gui.mnera.atm.btn.deposit_all_short"),
                MneraTheme.ButtonStyle.ATM_STEEL,
                b -> sendAction("DEPOSIT_ALL", Map.of())
        );

        // Row 3: Withdraw Amount (35, 89, 88x15) -> Button 3
        addStyledButton(
                leftPos + 35,
                topPos + 89,
                88,
                15,
                Component.translatable("gui.mnera.atm.withdraw"),
                MneraTheme.ButtonStyle.ATM_PRIMARY,
                b -> {
                    long amt = parsePositiveLong(amountInput.getValue(), 0L);
                    if (amt > 0L) {
                        sendAction("WITHDRAW_AMOUNT", Map.of("amount", amt));
                    }
                }
        );

        // Row 4: Cycle Denom (<) + Withdraw Denom ("100x") + (>) -> Buttons 4..6
        addStyledButton(
                leftPos + 35,
                topPos + 107,
                16,
                15,
                Component.translatable("gui.mnera.prev"),
                MneraTheme.ButtonStyle.ATM_STEEL,
                b -> {
                    selectedDenomIdx = (selectedDenomIdx - 1 + DENOMS.length) % DENOMS.length;
                    updateDenomButtonLabel();
                }
        );
        denomWithdrawBtn = addStyledButton(
                leftPos + 53,
                topPos + 107,
                52,
                15,
                Component.literal(DENOMS[selectedDenomIdx].value() + "x"),
                MneraTheme.ButtonStyle.ATM_STEEL,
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
        );
        addStyledButton(
                leftPos + 107,
                topPos + 107,
                16,
                15,
                Component.translatable("gui.mnera.next"),
                MneraTheme.ButtonStyle.ATM_STEEL,
                b -> {
                    selectedDenomIdx = (selectedDenomIdx + 1) % DENOMS.length;
                    updateDenomButtonLabel();
                }
        );

        // Right LCD tabs (130, 50, 162x86) -> Buttons 7..10 preserve QA button indices
        addStyledButton(
                leftPos + 131,
                topPos + 51,
                33,
                15,
                Component.translatable("gui.mnera.atm.btn.log"),
                MneraTheme.ButtonStyle.ATM_TAB,
                b -> {
                    rightTab = 0;
                    rebuildControls();
                }
        ).setSelected(rightTab == 0);

        addStyledButton(
                leftPos + 165,
                topPos + 51,
                37,
                15,
                Component.translatable("gui.mnera.atm.btn.company"),
                MneraTheme.ButtonStyle.ATM_TAB,
                b -> {
                    rightTab = 1;
                    rebuildControls();
                }
        ).setSelected(rightTab == 1);

        addStyledButton(
                leftPos + 203,
                topPos + 51,
                36,
                15,
                Component.translatable("gui.mnera.atm.btn.send"),
                MneraTheme.ButtonStyle.ATM_TAB,
                b -> {
                    rightTab = 2;
                    rebuildControls();
                }
        ).setSelected(rightTab == 2);

        addStyledButton(
                leftPos + 240,
                topPos + 51,
                50,
                15,
                Component.translatable("gui.mnera.atm.btn.services"),
                MneraTheme.ButtonStyle.ATM_TAB,
                b -> {
                    rightTab = 3;
                    rebuildControls();
                    sendAction("REQUEST_SYNC", Map.of());
                }
        ).setSelected(rightTab == 3);

        secondaryInput = null;
        if (rightTab == 0) {
            addStyledButton(
                    leftPos + 135,
                    topPos + 120,
                    22,
                    13,
                    Component.translatable("gui.mnera.atm.btn.up"),
                    MneraTheme.ButtonStyle.ATM_STEEL,
                    b -> logScroll = Math.max(0, logScroll - LOG_ROWS_PER_PAGE)
            );
            addStyledButton(
                    leftPos + 160,
                    topPos + 120,
                    22,
                    13,
                    Component.translatable("gui.mnera.atm.btn.down"),
                    MneraTheme.ButtonStyle.ATM_STEEL,
                    b -> logScroll += LOG_ROWS_PER_PAGE
            );
        } else if (rightTab == 1) {
            secondaryInput = addTrackedEditBox(new EditBox(
                    font, leftPos + 134, topPos + 71, 152, 14,
                    Component.translatable("gui.mnera.atm.company_name_placeholder")
            ));
            secondaryInput.setMaxLength(24);
            secondaryInput.setValue(lastSecondaryText);
            addRenderableWidget(secondaryInput);

            addStyledButton(
                    leftPos + 134,
                    topPos + 88,
                    74,
                    15,
                    Component.translatable("gui.mnera.atm.btn.new_company"),
                    MneraTheme.ButtonStyle.ATM_PRIMARY,
                    b -> {
                        String txt = secondaryInput.getValue().trim();
                        if (!txt.isEmpty()) {
                            sendAction("CREATE_COMPANY", Map.of("name", txt));
                        }
                    }
            );
            addStyledButton(
                    leftPos + 212,
                    topPos + 88,
                    74,
                    15,
                    Component.translatable("gui.mnera.atm.btn.join_company"),
                    MneraTheme.ButtonStyle.ATM_STEEL,
                    b -> {
                        String txt = secondaryInput.getValue().trim();
                        if (!txt.isEmpty()) {
                            sendAction("JOIN_COMPANY", Map.of("code", txt));
                        }
                    }
            );
            addStyledButton(
                    leftPos + 134,
                    topPos + 106,
                    152,
                    15,
                    Component.translatable("gui.mnera.atm.btn.leave_company"),
                    MneraTheme.ButtonStyle.ATM_DANGER,
                    b -> sendAction("LEAVE_COMPANY", Map.of())
            );
        } else if (rightTab == 2) {
            secondaryInput = addTrackedEditBox(new EditBox(
                    font, leftPos + 134, topPos + 81, 152, 14,
                    Component.translatable("gui.mnera.atm.recipient_placeholder")
            ));
            secondaryInput.setMaxLength(32);
            secondaryInput.setValue(lastSecondaryText);
            addRenderableWidget(secondaryInput);

            addStyledButton(
                    leftPos + 134,
                    topPos + 99,
                    152,
                    16,
                    Component.translatable("gui.mnera.atm.transfer"),
                    MneraTheme.ButtonStyle.ATM_PRIMARY,
                    b -> {
                        String rec = secondaryInput.getValue().trim();
                        long amt = parsePositiveLong(amountInput.getValue(), 0L);
                        if (!rec.isEmpty() && amt > 0L) {
                            sendAction("TRANSFER", Map.of("recipient", rec, "amount", amt));
                        }
                    }
            );
        } else if (rightTab == 3) {
            servicePanel.buildInputWidgets(
                    menu.snapshot(), font, leftPos, topPos, 132, 67, 158, 68, true,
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
        canvas.blit(GUI_TEX, 0, 0, 0, 0, imageWidth, imageHeight, TEX_W, TEX_H);

        Map<String, Object> snap = menu.snapshot();
        String scope = JsonLite.getString(snap, "activeScope", "PERSONAL");
        boolean isCompany = "COMPANY".equals(scope);
        String label = JsonLite.getString(snap, "activeLabel", "");
        if (label.isBlank()) {
            label = Component.translatable("gui.mnera.account.personal").getString();
        }
        long balance = JsonLite.getLong(snap, "activeBalance", 0L);

        // Top LCD badge: Personal (332,32) or Company (332,52)
        canvas.blit(GUI_TEX, 15, 24, 332, isCompany ? 52 : 32, 16, 16, TEX_W, TEX_H);

        drawFitString(canvas, label, 36, 21, 142, 0xFF8DE6EE);
        drawFitString(
                canvas,
                Component.translatable("gui.mnera.atm.balance", balance).getString(),
                36, 33, 200, 0xFFFFE066
        );

        // Show company invite code in top LCD right of account label if active
        if (isCompany) {
            String activeCo = JsonLite.getString(snap, "activeCompanyId", "");
            List<Object> cos = JsonLite.asArray(snap.get("companies"));
            if (cos != null) {
                for (Object obj : cos) {
                    Map<String, Object> cm = JsonLite.asObject(obj);
                    if (cm != null && activeCo.equals(JsonLite.getString(cm, "id", ""))) {
                        String code = JsonLite.getString(cm, "inviteCode", "");
                        drawFitString(canvas, code, 182, 21, 58, 0xFF9AF5B0);
                        break;
                    }
                }
            }
        }

        // Right Power Column: Machinera lit bolt (348,0,10x14) + segmented EU fill (332,0,12x26)
        int eu = menu.storedEu();
        int maxEu = menu.maxEu();
        if (eu > 0 && maxEu > 0) {
            canvas.blit(GUI_TEX, 304, 50, 348, 0, 10, 14, TEX_W, TEX_H);
            int filledH = Math.max(1, Math.min(26, (int) Math.round(26.0 * eu / (double) maxEu)));
            int off = 26 - filledH;
            canvas.blit(GUI_TEX, 303, 67 + off, 332, off, 12, filledH, TEX_W, TEX_H);
        }

        // Right LCD content (132, 67, 158x68)
        if (rightTab == 0) {
            List<Object> logs = JsonLite.asArray(snap.get("logs"));
            if (logs == null || logs.isEmpty()) {
                drawFitString(
                        canvas,
                        Component.translatable("gui.mnera.atm.no_history").getString(),
                        136, 74, 150, 0xFF8AA4BF
                );
            } else {
                int maxScroll = Math.max(0, logs.size() - LOG_ROWS_PER_PAGE);
                int clamped = Math.min(logScroll, maxScroll);
                logScroll = clamped;
                int y = 70;
                for (int i = clamped; i < Math.min(logs.size(), clamped + LOG_ROWS_PER_PAGE); i++) {
                    Map<String, Object> lm = JsonLite.asObject(logs.get(i));
                    if (lm == null) {
                        continue;
                    }
                    long delta = JsonLite.getLong(lm, "delta", 0L);
                    String type = JsonLite.getString(lm, "type", "");
                    String typeLbl = localizedTxType(type);
                    String line = typeLbl + " " + (delta >= 0 ? "+" : "") + delta + " UC";
                    if ("VILLAGE_WAGES".equals(type)) line += " " + JsonLite.getString(lm, "memo", "");
                    drawFitString(canvas, line, 136, y, 150, delta >= 0 ? 0xFF5CE88A : 0xFFFF7A70);
                    y += 10;
                }
                int curPage = (clamped / LOG_ROWS_PER_PAGE) + 1;
                int totalPages = Math.max(1, (logs.size() + LOG_ROWS_PER_PAGE - 1) / LOG_ROWS_PER_PAGE);
                drawFitString(canvas, curPage + " / " + totalPages, 188, 123, 96, 0xFF92A8B8);
            }
        } else if (rightTab == 1) {
            List<Object> cos = JsonLite.asArray(snap.get("companies"));
            int count = cos == null ? 0 : cos.size();
            String coLine = Component.translatable("gui.mnera.account.company").getString() + ": " + count;
            drawFitString(canvas, coLine, 136, 124, 150, 0xFFB0C4DE);
        } else if (rightTab == 2) {
            String recHint = Component.translatable("gui.mnera.atm.recipient_placeholder").getString();
            drawFitString(canvas, recHint, 136, 70, 150, 0xFF92A8B8);
            long amt = parsePositiveLong(amountInput == null ? "" : amountInput.getValue(), 0L);
            String amtText = amt > 0L
                    ? Component.translatable("gui.mnera.atm.amount_placeholder").getString() + ": " + amt
                    : Component.translatable("gui.mnera.atm.amount_placeholder").getString();
            drawFitString(canvas, amtText, 136, 120, 150, amt > 0L ? 0xFFFFE066 : 0xFF8AA4BF);
        } else if (rightTab == 3) {
            servicePanel.paint(
                    canvas, snap, 132, 67, 158, 68,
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
        if (px >= 302 && px < 316 && py >= 50 && py < 94) {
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
            case "VILLAGE_WAGES" -> "gui.mnera.atm.tx.village_wages";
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
