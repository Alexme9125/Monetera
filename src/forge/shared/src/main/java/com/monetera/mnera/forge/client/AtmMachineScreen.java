package com.monetera.mnera.forge.client;

import com.monetera.mnera.api.service.ServiceButton;
import com.monetera.mnera.api.service.ServiceInput;
import com.monetera.mnera.api.service.ServiceMetric;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceRow;
import com.monetera.mnera.api.service.ServiceSection;
import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.gui.AtmMachineMenu;
import com.monetera.mnera.forge.network.C2SAtmActionPacket;
import com.monetera.mnera.forge.network.C2SServiceActionPacket;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.network.S2CAtmSyncPacket;
import com.monetera.mnera.forge.network.S2CServiceSyncPacket;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

/**
 * Forge screen for {@code mnera:atm_machine} matching {@code gui/atm_machine.png} (328x234 in a
 * 512x256 Machinera-styled brushed-steel atlas). Unified layout with NeoForge: generous hardware
 * buttons that never scroll or clip in zh_cn or en_us.
 */
public class AtmMachineScreen extends ForgeContainerScreen<AtmMachineMenu> {

    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/atm_machine.png");
    private static final int TEX_W = MneraUiWidgets.ATM_TEX_W;
    private static final int TEX_H = MneraUiWidgets.ATM_TEX_H;
    private static final int TAB_LOG = 0;
    private static final int TAB_COMPANY = 1;
    private static final int TAB_TRANSFER = 2;
    private static final int TAB_SERVICES = 3;
    private static final int LOG_ROWS_PER_PAGE = 5;
    private static final int MAX_SVC_INPUTS = 2;
    private static final int MAX_SVC_BUTTONS = 2;

    @Nullable
    private S2CAtmSyncPacket sync;
    @Nullable
    private S2CServiceSyncPacket serviceSync;

    private EditBox amountBox;
    private EditBox targetBox;
    private MneraUiWidgets.CompactButton denomBtn;
    private MneraUiWidgets.CompactButton switchAcctBtn;

    // Right LCD 4-tab switcher (Log / Company / Transfer / Services)
    private MneraUiWidgets.CompactButton tabLogBtn;
    private MneraUiWidgets.CompactButton tabCompanyBtn;
    private MneraUiWidgets.CompactButton tabTransferBtn;
    private MneraUiWidgets.CompactButton tabServicesBtn;

    // Right LCD tab controls
    private MneraUiWidgets.CompactButton createCoBtn;
    private MneraUiWidgets.CompactButton joinCoBtn;
    private MneraUiWidgets.CompactButton leaveCoBtn;
    private MneraUiWidgets.CompactButton transferConfirmBtn;
    private MneraUiWidgets.CompactButton logPrevBtn;
    private MneraUiWidgets.CompactButton logNextBtn;

    // Declarative Services tab controls
    private MneraUiWidgets.CompactButton svcPrevBtn;
    private MneraUiWidgets.CompactButton svcNextBtn;
    private final EditBox[] svcInputs = new EditBox[MAX_SVC_INPUTS];
    private final String[] svcInputIds = new String[MAX_SVC_INPUTS];
    private final ServiceInput[] svcInputSpecs = new ServiceInput[MAX_SVC_INPUTS];
    private final MneraUiWidgets.CompactButton[] svcButtons = new MneraUiWidgets.CompactButton[MAX_SVC_BUTTONS];
    private final ServiceButton[] svcButtonSpecs = new ServiceButton[MAX_SVC_BUTTONS];
    private final Map<String, String> svcFieldValues = new LinkedHashMap<>();

    private int selectedDenomIndex = 5; // Default X100
    private int rightTab = TAB_LOG;
    private int logPage = 0;
    private String selectedServiceId = "";
    private String lastAppliedServiceId = "";

    public AtmMachineScreen(AtmMachineMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 328;
        this.imageHeight = 234;
        this.titleLabelX = 12;
        this.titleLabelY = 6;
        this.inventoryLabelX = 83;
        this.inventoryLabelY = 144;
    }

    @Override
    protected void init() {
        super.init();
        this.titleLabelX = Math.max(8, (imageWidth - font.width(title)) / 2);

        // Top LCD quick account switcher (246, 24, 66x16)
        switchAcctBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 246, topPos + 24, 66, 16,
                Component.translatable("gui.mnera.atm.btn.switch_acct"),
                btn -> toggleSettlementMode(),
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));

        // Left Controls Bay (32, 50, 94x86)
        amountBox = new EditBox(
                font, leftPos + 35, topPos + 54, 88, 14,
                Component.translatable("gui.mnera.atm.amount_placeholder")
        );
        amountBox.setMaxLength(12);
        amountBox.setValue("100");
        addRenderableWidget(amountBox);

        // Row 2: Deposit & Deposit All
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 35, topPos + 71, 48, 15,
                Component.translatable("gui.mnera.atm.deposit"),
                btn -> sendAction(C2SAtmActionPacket.Action.DEPOSIT_SLOT, 0L, ""),
                MneraUiWidgets.ButtonTheme.ATM_PRIMARY
        ));
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 85, topPos + 71, 38, 15,
                Component.translatable("gui.mnera.atm.btn.deposit_all_short"),
                btn -> sendAction(C2SAtmActionPacket.Action.DEPOSIT_ALL, 0L, ""),
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));

        // Row 3: Withdraw Amount
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 35, topPos + 89, 88, 15,
                Component.translatable("gui.mnera.atm.withdraw"),
                btn -> sendAction(C2SAtmActionPacket.Action.WITHDRAW_AMOUNT, parseAmount(100L), ""),
                MneraUiWidgets.ButtonTheme.ATM_PRIMARY
        ));

        // Row 4: Denomination picker & exact withdraw
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 35, topPos + 107, 16, 15,
                Component.translatable("gui.mnera.prev"),
                btn -> {
                    selectedDenomIndex = Math.floorMod(selectedDenomIndex - 1, CurrencyDenomination.values().length);
                    updateButtonLabels();
                },
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));
        denomBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 53, topPos + 107, 52, 15,
                Component.literal(CurrencyDenomination.values()[selectedDenomIndex].value() + "x"),
                btn -> {
                    CurrencyDenomination denom = CurrencyDenomination.values()[selectedDenomIndex];
                    long raw = parseAmount(1L);
                    long cnt = (raw >= denom.value() && raw % denom.value() == 0L)
                            ? (raw / denom.value())
                            : raw;
                    cnt = Math.max(1L, Math.min(64L, cnt));
                    MneraForgeNetwork.sendToServer(new C2SAtmActionPacket(
                            menu.getAtmPos(), C2SAtmActionPacket.Action.WITHDRAW_DENOM, cnt, selectedDenomIndex, "", ""
                    ));
                },
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 107, topPos + 107, 16, 15,
                Component.translatable("gui.mnera.next"),
                btn -> {
                    selectedDenomIndex = Math.floorMod(selectedDenomIndex + 1, CurrencyDenomination.values().length);
                    updateButtonLabels();
                },
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));

        // Right LCD (130, 50, 162x86) 4-tab strip: Log / Company / Transfer / Services
        tabLogBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 131, topPos + 51, 33, 15,
                Component.translatable("gui.mnera.atm.btn.log"),
                btn -> switchRightTab(TAB_LOG),
                MneraUiWidgets.ButtonTheme.ATM_TAB
        ));
        tabCompanyBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 165, topPos + 51, 37, 15,
                Component.translatable("gui.mnera.atm.btn.company"),
                btn -> switchRightTab(TAB_COMPANY),
                MneraUiWidgets.ButtonTheme.ATM_TAB
        ));
        tabTransferBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 203, topPos + 51, 36, 15,
                Component.translatable("gui.mnera.atm.btn.send"),
                btn -> switchRightTab(TAB_TRANSFER),
                MneraUiWidgets.ButtonTheme.ATM_TAB
        ));
        tabServicesBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 240, topPos + 51, 50, 15,
                Component.translatable("gui.mnera.atm.btn.services"),
                btn -> switchRightTab(TAB_SERVICES),
                MneraUiWidgets.ButtonTheme.ATM_TAB
        ));

        // Shared input box for Company (y=71) & Transfer (y=81) inside Right LCD
        targetBox = new EditBox(
                font, leftPos + 134, topPos + 71, 152, 14,
                Component.translatable("gui.mnera.atm.recipient_placeholder")
        );
        targetBox.setMaxLength(32);
        addRenderableWidget(targetBox);

        // Tab 0 (Log): pagination
        logPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 135, topPos + 120, 22, 13,
                Component.translatable("gui.mnera.atm.btn.up"),
                btn -> logPage = Math.max(0, logPage - 1),
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));
        logNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 160, topPos + 120, 22, 13,
                Component.translatable("gui.mnera.atm.btn.down"),
                btn -> logPage = Math.min(20, logPage + 1),
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));

        // Tab 1 (Company): create / join / leave
        createCoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 134, topPos + 88, 74, 15,
                Component.translatable("gui.mnera.atm.btn.new_company"),
                btn -> sendAction(C2SAtmActionPacket.Action.CREATE_COMPANY, 0L, targetBox.getValue()),
                MneraUiWidgets.ButtonTheme.ATM_PRIMARY
        ));
        joinCoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 212, topPos + 88, 74, 15,
                Component.translatable("gui.mnera.atm.btn.join_company"),
                btn -> sendAction(C2SAtmActionPacket.Action.JOIN_COMPANY, 0L, targetBox.getValue()),
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));
        leaveCoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 134, topPos + 106, 152, 15,
                Component.translatable("gui.mnera.atm.btn.leave_company"),
                btn -> sendAction(C2SAtmActionPacket.Action.LEAVE_COMPANY, 0L, sync == null ? "" : sync.activeCompanyId),
                MneraUiWidgets.ButtonTheme.ATM_DANGER
        ));

        // Tab 2 (Transfer): confirm transfer CTA
        transferConfirmBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 134, topPos + 99, 152, 16,
                Component.translatable("gui.mnera.atm.transfer"),
                btn -> sendAction(C2SAtmActionPacket.Action.TRANSFER, parseAmount(0L), targetBox.getValue()),
                MneraUiWidgets.ButtonTheme.ATM_PRIMARY
        ));

        // Tab 3 (Services): service switcher + pooled inputs & declarative action buttons
        svcPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 134, topPos + 69, 14, 12,
                Component.translatable("gui.mnera.prev"),
                btn -> stepService(-1),
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));
        svcNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 274, topPos + 69, 14, 12,
                Component.translatable("gui.mnera.next"),
                btn -> stepService(1),
                MneraUiWidgets.ButtonTheme.ATM_STEEL
        ));
        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            final int slot = i;
            EditBox box = new EditBox(font, leftPos + 134, topPos + 104, 152, 12, Component.empty());
            box.setMaxLength(48);
            box.setResponder(val -> {
                if (svcInputIds[slot] != null && !svcInputIds[slot].isEmpty()) {
                    svcFieldValues.put(svcInputIds[slot], val);
                }
            });
            box.visible = false;
            svcInputs[i] = addRenderableWidget(box);
        }
        for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
            final int idx = i;
            MneraUiWidgets.CompactButton b = new MneraUiWidgets.CompactButton(
                    leftPos + 134, topPos + 119, 152, 14, Component.empty(),
                    btn -> invokeServiceButton(idx),
                    MneraUiWidgets.ButtonTheme.ATM_STEEL
            );
            b.visible = false;
            svcButtons[i] = addRenderableWidget(b);
        }

        updateButtonLabels();
        if (menu.getLatestSync() != null) {
            onSync(menu.getLatestSync());
        }
        MneraForgeNetwork.sendToServer(C2SAtmActionPacket.simple(menu.getAtmPos(), C2SAtmActionPacket.Action.REQUEST_SYNC));
        requestServiceSync();
    }

    public void onSync(S2CAtmSyncPacket pkt) {
        this.sync = pkt;
        this.menu.setLatestSync(pkt);
        updateButtonLabels();
    }

    public void onServiceSync(S2CServiceSyncPacket pkt) {
        if (pkt.target != ServiceTarget.ATM) {
            return;
        }
        this.serviceSync = pkt;
        if (!pkt.selectedServiceId.isEmpty()) {
            this.selectedServiceId = pkt.selectedServiceId;
        }
        syncDeclarativeServiceWidgets();
        updateButtonLabels();
    }

    private void switchRightTab(int newTab) {
        this.rightTab = newTab;
        if (newTab == TAB_SERVICES) {
            requestServiceSync();
        }
        updateButtonLabels();
    }

    private void requestServiceSync() {
        MneraForgeNetwork.sendToServer(
                C2SServiceActionPacket.syncServices(ServiceTarget.ATM, menu.getAtmPos(), selectedServiceId)
        );
    }

    private void stepService(int delta) {
        if (serviceSync == null || serviceSync.services.size() <= 1) {
            return;
        }
        int n = serviceSync.services.size();
        int cur = 0;
        for (int i = 0; i < n; i++) {
            if (serviceSync.services.get(i).serviceId().equals(selectedServiceId)) {
                cur = i;
                break;
            }
        }
        int next = Math.floorMod(cur + delta, n);
        selectedServiceId = serviceSync.services.get(next).serviceId();
        requestServiceSync();
    }

    private void syncDeclarativeServiceWidgets() {
        ServicePanelView view = serviceSync == null ? null : serviceSync.panelView;
        boolean switchedService = view != null && !view.serviceId().equals(lastAppliedServiceId);
        if (switchedService) {
            svcFieldValues.clear();
            lastAppliedServiceId = view.serviceId();
        }
        List<ServiceInput> inputs = collectInputs(view);
        List<ServiceButton> buttons = collectButtons(view);

        int inputCount = Math.min(MAX_SVC_INPUTS, inputs.size());
        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            if (i < inputCount) {
                ServiceInput spec = inputs.get(i);
                svcInputSpecs[i] = spec;
                svcInputIds[i] = spec.fieldId();
                String existing = svcFieldValues.get(spec.fieldId());
                String initial = existing != null ? existing : spec.defaultValue();
                if (!svcInputs[i].getValue().equals(initial)) {
                    svcInputs[i].setValue(initial);
                }
                svcFieldValues.putIfAbsent(spec.fieldId(), initial);
                int iy = inputCount == 1 ? (topPos + 104) : (topPos + 90 + i * 14);
                ForgeUiCompat.setX(svcInputs[i], leftPos + 134);
                ForgeUiCompat.setY(svcInputs[i], iy);
                svcInputs[i].setWidth(152);
            } else {
                svcInputSpecs[i] = null;
                svcInputIds[i] = null;
            }
        }

        int btnCount = Math.min(MAX_SVC_BUTTONS, buttons.size());
        for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
            if (i < btnCount) {
                ServiceButton spec = buttons.get(i);
                svcButtonSpecs[i] = spec;
                int bx = btnCount == 1 ? (leftPos + 134) : (leftPos + 134 + i * 78);
                int bw = btnCount == 1 ? 152 : 74;
                ForgeUiCompat.setX(svcButtons[i], bx);
                ForgeUiCompat.setY(svcButtons[i], topPos + 119);
                svcButtons[i].setWidth(bw);
                svcButtons[i].setMessage(Component.literal(MneraUiWidgets.resolveServiceText(spec.labelKey())));
                svcButtons[i].active = spec.enabled();
                applyButtonStyle(svcButtons[i], spec.style());
            } else {
                svcButtonSpecs[i] = null;
            }
        }
    }

    private void invokeServiceButton(int index) {
        if (serviceSync == null || serviceSync.panelView == null || index < 0 || index >= MAX_SVC_BUTTONS) {
            return;
        }
        ServiceButton spec = svcButtonSpecs[index];
        if (spec == null || !spec.enabled()) {
            return;
        }
        Map<String, String> payload = new LinkedHashMap<>(svcFieldValues);
        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            if (svcInputIds[i] != null && svcInputs[i].visible) {
                payload.put(svcInputIds[i], svcInputs[i].getValue().trim());
            }
        }
        payload.putAll(spec.parameters());
        MneraForgeNetwork.sendToServer(C2SServiceActionPacket.invokeService(
                ServiceTarget.ATM, menu.getAtmPos(), serviceSync.panelView.serviceId(), spec.actionId(), payload
        ));
    }

    private void updateButtonLabels() {
        CurrencyDenomination denom = CurrencyDenomination.values()[selectedDenomIndex];
        denomBtn.setMessage(Component.literal(denom.value() + "x"));
        switchAcctBtn.setHighlighted(sync != null && sync.companyMode);

        tabLogBtn.setHighlighted(rightTab == TAB_LOG);
        tabCompanyBtn.setHighlighted(rightTab == TAB_COMPANY);
        tabTransferBtn.setHighlighted(rightTab == TAB_TRANSFER);
        tabServicesBtn.setHighlighted(rightTab == TAB_SERVICES);

        logPrevBtn.visible = rightTab == TAB_LOG;
        logNextBtn.visible = rightTab == TAB_LOG;

        boolean showTarget = rightTab == TAB_COMPANY || rightTab == TAB_TRANSFER;
        targetBox.visible = showTarget;
        if (showTarget) {
            ForgeUiCompat.setX(targetBox, leftPos + 134);
            ForgeUiCompat.setY(targetBox, topPos + (rightTab == TAB_COMPANY ? 71 : 81));
        } else {
            ForgeUiCompat.setEditBoxFocused(targetBox, false);
        }

        createCoBtn.visible = rightTab == TAB_COMPANY;
        joinCoBtn.visible = rightTab == TAB_COMPANY;
        leaveCoBtn.visible = rightTab == TAB_COMPANY && sync != null && !sync.activeCompanyId.isEmpty();

        transferConfirmBtn.visible = rightTab == TAB_TRANSFER;

        boolean svcTab = rightTab == TAB_SERVICES;
        int svcCount = serviceSync == null ? 0 : serviceSync.services.size();
        svcPrevBtn.visible = svcTab && svcCount > 1;
        svcNextBtn.visible = svcTab && svcCount > 1;
        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            svcInputs[i].visible = svcTab && svcInputSpecs[i] != null;
            if (!svcInputs[i].visible) {
                ForgeUiCompat.setEditBoxFocused(svcInputs[i], false);
            }
        }
        for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
            svcButtons[i].visible = svcTab && svcButtonSpecs[i] != null;
        }
    }

    private void toggleSettlementMode() {
        if (sync == null) {
            return;
        }
        if (sync.companyMode) {
            sendAction(C2SAtmActionPacket.Action.SWITCH_TO_PERSONAL, 0L, "");
        } else if (!sync.companies.isEmpty()) {
            sendAction(C2SAtmActionPacket.Action.SWITCH_TO_COMPANY, 0L, sync.companies.get(0).id());
        } else {
            switchRightTab(TAB_COMPANY);
        }
    }

    private void sendAction(C2SAtmActionPacket.Action action, long amt, String text) {
        MneraForgeNetwork.sendToServer(new C2SAtmActionPacket(menu.getAtmPos(), action, amt, selectedDenomIndex, text, ""));
    }

    private long parseAmount(long fallback) {
        try {
            long val = Long.parseLong(amountBox.getValue().trim());
            return val > 0L ? val : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static void applyButtonStyle(MneraUiWidgets.CompactButton btn, ServiceButton.ButtonStyle style) {
        btn.setHighlighted(false);
        btn.clearAccentColor();
        switch (style) {
            case PRIMARY, SUCCESS -> btn.setTheme(MneraUiWidgets.ButtonTheme.ATM_PRIMARY);
            case DANGER -> btn.setTheme(MneraUiWidgets.ButtonTheme.ATM_DANGER);
            case SECONDARY -> btn.setTheme(MneraUiWidgets.ButtonTheme.ATM_STEEL);
        }
    }

    private static List<ServiceMetric> collectMetrics(@Nullable ServicePanelView view) {
        List<ServiceMetric> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.metrics());
            }
        }
        return out;
    }

    private static List<ServiceRow> collectRows(@Nullable ServicePanelView view) {
        List<ServiceRow> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.rows());
            }
        }
        return out;
    }

    private static List<ServiceInput> collectInputs(@Nullable ServicePanelView view) {
        List<ServiceInput> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.inputs());
            }
        }
        return out;
    }

    private static List<ServiceButton> collectButtons(@Nullable ServicePanelView view) {
        List<ServiceButton> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.buttons());
            }
        }
        return out;
    }

    @Override
    protected void renderBgUi(ForgeUiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight, TEX_W, TEX_H);

        // Right Power Column: Machinera lit bolt (348,0,10x14) + segmented EU fill (332,0,12x26)
        int eu = menu.getStoredEu();
        int maxEu = menu.getMaxEu();
        if (eu > 0 && maxEu > 0) {
            g.blit(TEXTURE, leftPos + 304, topPos + 50, 348, 0, 10, 14, TEX_W, TEX_H);
            int fillH = Math.min(26, Math.max(1, (eu * 26) / maxEu));
            g.blit(TEXTURE, leftPos + 303, topPos + 67 + (26 - fillH), 332, 26 - fillH, 12, fillH, TEX_W, TEX_H);
        }

        // Personal (332,32,16x16) or Guild (332,52,16x16) icon inside Top LCD
        boolean co = sync != null && sync.companyMode;
        g.blit(TEXTURE, leftPos + 15, topPos + 24, 332, co ? 52 : 32, 16, 16, TEX_W, TEX_H);
    }

    @Override
    protected void renderLabelsUi(ForgeUiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleLabelX, titleLabelY, 0x263340, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0x263340, false);

        // Top LCD (10, 18, 308x28)
        if (sync != null) {
            String acctHeader = sync.companyMode
                    ? Component.translatable("gui.mnera.account.company_named", sync.activeCompanyName).getString()
                    : Component.translatable("gui.mnera.account.personal").getString();
            MneraUiWidgets.drawFittedString(g, font, acctHeader, 36, 21, 142, 0.70F, 0x8DE6EE);
            String balStr = Component.translatable("gui.mnera.atm.balance", sync.activeBalance()).getString();
            MneraUiWidgets.drawFittedString(g, font, balStr, 36, 33, 120, 0.70F, 0xFFE066);
            if (sync.companyMode && !sync.activeCompanyInvite.isEmpty()) {
                MneraUiWidgets.drawFittedString(g, font, sync.activeCompanyInvite, 182, 21, 58, 0.70F, 0x9AF5B0);
            }
            if (!sync.feedback.isEmpty()) {
                MneraUiWidgets.drawFittedStringScaled(g, font, sync.feedback, 158, 33, 84, 1.0F, 0.65F, 0xFFDD77, false);
            }
        }

        // Right LCD (130, 50, 162x86) below tab strip (y=67..135)
        switch (rightTab) {
            case TAB_LOG -> renderRightLogTab(g);
            case TAB_COMPANY -> renderRightCompanyTab(g);
            case TAB_TRANSFER -> renderRightTransferTab(g);
            case TAB_SERVICES -> renderRightServicesTab(g);
            default -> {
            }
        }
    }

    private void renderRightLogTab(ForgeUiGraphics g) {
        if (sync == null || sync.logs.isEmpty()) {
            MneraUiWidgets.drawFittedString(
                    g, font,
                    Component.translatable("gui.mnera.atm.no_history").getString(),
                    136, 74, 150, 0.70F, 0x8AA4BF
            );
            return;
        }
        int totalPages = Math.max(1, (sync.logs.size() + LOG_ROWS_PER_PAGE - 1) / LOG_ROWS_PER_PAGE);
        if (logPage >= totalPages) {
            logPage = totalPages - 1;
        }
        int start = logPage * LOG_ROWS_PER_PAGE;
        for (int i = 0; i < LOG_ROWS_PER_PAGE && start + i < sync.logs.size(); i++) {
            String entry = sync.logs.get(start + i);
            int col = entry.startsWith("+") ? 0x5CE88A : 0xFF7A70;
            MneraUiWidgets.drawFittedString(g, font, entry, 136, 70 + i * 10, 150, 0.68F, col);
        }
        MneraUiWidgets.drawFittedString(g, font, (logPage + 1) + " / " + totalPages, 188, 123, 96, 0.75F, 0x92A8B8);
    }

    private void renderRightCompanyTab(ForgeUiGraphics g) {
        int count = sync == null ? 0 : sync.companies.size();
        String coLine = Component.translatable("gui.mnera.account.company").getString() + ": " + count;
        MneraUiWidgets.drawFittedString(g, font, coLine, 136, 124, 150, 0.75F, 0xB0C4DE);
    }

    private void renderRightTransferTab(ForgeUiGraphics g) {
        String hint = Component.translatable("gui.mnera.atm.recipient_placeholder").getString();
        MneraUiWidgets.drawFittedString(g, font, hint, 136, 70, 150, 0.75F, 0x92A8B8);
        long amt = parseAmount(0L);
        String amtLbl = amt > 0L
                ? Component.translatable("gui.mnera.atm.amount_placeholder").getString() + ": " + amt
                : Component.translatable("gui.mnera.atm.amount_placeholder").getString();
        MneraUiWidgets.drawFittedString(g, font, amtLbl, 136, 120, 150, 0.75F, amt > 0L ? 0xFFE066 : 0x8AA4BF);
    }

    private void renderRightServicesTab(ForgeUiGraphics g) {
        if (serviceSync == null || serviceSync.services.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(
                    g, font,
                    MneraUiWidgets.translatableOrFallback("gui.mnera.services.empty", "No services").getString(),
                    134, 92, 152, 0.90F, 0.60F, 0x8AA4BF
            );
            return;
        }
        ServicePanelView view = serviceSync.panelView;
        String titleStr = view != null && !view.titleKey().isBlank()
                ? MneraUiWidgets.resolveServiceText(view.titleKey())
                : serviceSync.selectedServiceId;
        int titleX = serviceSync.services.size() > 1 ? 150 : 135;
        int titleW = serviceSync.services.size() > 1 ? 122 : 150;
        MneraUiWidgets.drawCenteredFittedString(g, font, titleStr, titleX, 71, titleW, 0.95F, 0.60F, 0x8DE6EE);

        if (view == null) {
            return;
        }
        int inputCount = Math.min(MAX_SVC_INPUTS, collectInputs(view).size());
        int contentMaxY = inputCount == 0 ? 117 : (inputCount == 1 ? 102 : 88);
        int y = 82;

        if (!view.bannerMessageKey().isBlank() && y + 8 <= contentMaxY) {
            MneraUiWidgets.drawFittedString(
                    g, font,
                    MneraUiWidgets.resolveServiceText(view.bannerMessageKey()),
                    135, y, 150, 0.65F, view.bannerIsError() ? 0xFF7766 : 0x66FF99
            );
            y += 9;
        }

        for (ServiceMetric m : collectMetrics(view)) {
            if (y + 8 > contentMaxY) {
                break;
            }
            String line = MneraUiWidgets.resolveServiceText(m.labelKey()) + ": " + m.valueText();
            int col = MneraUiWidgets.parseRgbHex(m.accentColorHex(), 0xDDEEFF);
            MneraUiWidgets.drawFittedString(g, font, line, 135, y, 150, 0.65F, col);
            y += 9;
        }

        for (ServiceRow r : collectRows(view)) {
            if (y + 8 > contentMaxY) {
                break;
            }
            String line = MneraUiWidgets.resolveServiceText(r.titleKey());
            if (!r.rightBadgeText().isBlank()) {
                line = line + " " + r.rightBadgeText();
            }
            MneraUiWidgets.drawFittedString(
                    g, font, line, 135, y, 150, 0.65F, r.highlight() ? 0xFFE066 : 0xC8DCE8
            );
            y += 9;
        }
    }

    @Override
    protected void renderOverlayUi(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderSlotTooltip(g, mouseX, mouseY);

        int relX = mouseX - leftPos;
        int relY = mouseY - topPos;
        if (relX >= 302 && relX <= 316 && relY >= 50 && relY <= 94) {
            int eu = menu.getStoredEu();
            g.renderTooltip(
                    font,
                    Component.translatable("gui.mnera.energy.eu_fe", eu, menu.getMaxEu(), (long) eu * TriModePowerMath.EU_TO_FE_RATIO),
                    mouseX, mouseY
            );
        } else if (rightTab == TAB_SERVICES) {
            for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
                ServiceButton spec = svcButtonSpecs[i];
                if (spec != null && svcButtons[i].visible && svcButtons[i].isHoveredOrFocused()
                        && !spec.tooltipKey().isBlank()) {
                    g.renderTooltip(font, Component.literal(MneraUiWidgets.resolveServiceText(spec.tooltipKey())), mouseX, mouseY);
                    break;
                }
            }
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (amountBox.isFocused() && amountBox.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (targetBox.visible && targetBox.isFocused() && targetBox.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        for (EditBox box : svcInputs) {
            if (box != null && box.visible && box.isFocused()) {
                box.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
        }
        if (amountBox.isFocused() || (targetBox.visible && targetBox.isFocused())) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
