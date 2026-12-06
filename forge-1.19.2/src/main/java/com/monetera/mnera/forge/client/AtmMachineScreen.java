package com.monetera.mnera.forge.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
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
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

/**
 * Forge 1.19.2 screen for {@code mnera:atm_machine} matching {@code gui/atm_machine.png} (220x214).
 * Supports Personal/Company banking, denomination withdrawal, transfers, transaction log, and
 * pluggable declarative {@link com.monetera.mnera.api.service.CommercialServiceModule} services.
 */
public class AtmMachineScreen extends AbstractContainerScreen<AtmMachineMenu> {

    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/atm_machine.png");
    private static final int TAB_LOG = 0;
    private static final int TAB_COMPANY = 1;
    private static final int TAB_TRANSFER = 2;
    private static final int TAB_SERVICES = 3;
    private static final int MAX_SVC_INPUTS = 2;
    private static final int MAX_SVC_BUTTONS = 2;

    @Nullable
    private S2CAtmSyncPacket sync;
    @Nullable
    private S2CServiceSyncPacket serviceSync;

    private EditBox amountBox;
    private EditBox targetBox;
    private MneraUiWidgets.CompactButton denomBtn;
    private MneraUiWidgets.CompactButton modeBtn;
    private MneraUiWidgets.CompactButton companyPanelBtn;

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
        this.imageWidth = 220;
        this.imageHeight = 214;
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 29;
        this.inventoryLabelY = 122;
    }

    @Override
    protected void init() {
        super.init();

        // Controls panel (35, 56, 72x68)
        amountBox = new EditBox(font, leftPos + 37, topPos + 58, 68, 11, Component.translatable("gui.mnera.atm.amount_placeholder"));
        amountBox.setMaxLength(12);
        amountBox.setValue("100");
        addRenderableWidget(amountBox);

        targetBox = new EditBox(font, leftPos + 37, topPos + 71, 68, 11, Component.translatable("gui.mnera.atm.recipient_placeholder"));
        targetBox.setMaxLength(32);
        addRenderableWidget(targetBox);

        // Row 1: Deposit / Deposit All / Withdraw (100% localized)
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 36, topPos + 84, 22, 12, Component.translatable("gui.mnera.atm.btn.deposit_short"),
                btn -> sendAction(C2SAtmActionPacket.Action.DEPOSIT_SLOT, 0L, "")
        ));
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 59, topPos + 84, 22, 12, Component.translatable("gui.mnera.atm.btn.deposit_all_short"),
                btn -> sendAction(C2SAtmActionPacket.Action.DEPOSIT_ALL, 0L, "")
        ));
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 82, topPos + 84, 24, 12, Component.translatable("gui.mnera.atm.btn.withdraw_short"),
                btn -> sendAction(C2SAtmActionPacket.Action.WITHDRAW_AMOUNT, parseAmount(100L), "")
        ));

        // Row 2: Denomination picker & exact withdraw
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 36, topPos + 97, 11, 12, Component.translatable("gui.mnera.prev"),
                btn -> {
                    selectedDenomIndex = Math.floorMod(selectedDenomIndex - 1, CurrencyDenomination.values().length);
                    updateButtonLabels();
                }
        ));
        denomBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 48, topPos + 97, 46, 12, Component.translatable("gui.mnera.atm.withdraw_denom", 100),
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
                }
        ));
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 95, topPos + 97, 11, 12, Component.translatable("gui.mnera.next"),
                btn -> {
                    selectedDenomIndex = Math.floorMod(selectedDenomIndex + 1, CurrencyDenomination.values().length);
                    updateButtonLabels();
                }
        ));

        // Row 3: Transfer / Personal-Company switch / Company quick-jump
        addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 36, topPos + 110, 23, 12, Component.translatable("gui.mnera.atm.btn.send"),
                btn -> sendAction(C2SAtmActionPacket.Action.TRANSFER, parseAmount(0L), targetBox.getValue())
        ));
        modeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 60, topPos + 110, 26, 12, Component.translatable("gui.mnera.atm.btn.switch_acct"),
                btn -> toggleSettlementMode()
        ));
        companyPanelBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 87, topPos + 110, 19, 12, Component.translatable("gui.mnera.atm.btn.company"),
                btn -> switchRightTab(rightTab == TAB_COMPANY ? TAB_LOG : TAB_COMPANY)
        ));

        // Right LCD (111, 56, 75x68) 4-tab bar: Log / Company / Send / Services
        tabLogBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 112, topPos + 57, 18, 11, Component.translatable("gui.mnera.atm.btn.log"),
                btn -> switchRightTab(TAB_LOG)
        ));
        tabCompanyBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 131, topPos + 57, 18, 11, Component.translatable("gui.mnera.atm.btn.company"),
                btn -> switchRightTab(TAB_COMPANY)
        ));
        tabTransferBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 150, topPos + 57, 18, 11, Component.translatable("gui.mnera.atm.btn.send"),
                btn -> switchRightTab(TAB_TRANSFER)
        ));
        tabServicesBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 169, topPos + 57, 17, 11,
                MneraUiWidgets.translatableOrFallback("gui.mnera.services.tab_short", "Svc"),
                btn -> switchRightTab(TAB_SERVICES)
        ));

        // Tab 0 (Log): pagination
        logPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 157, topPos + 111, 12, 11, Component.translatable("gui.mnera.prev"),
                btn -> logPage = Math.max(0, logPage - 1)
        ));
        logNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 171, topPos + 111, 12, 11, Component.translatable("gui.mnera.next"),
                btn -> logPage = Math.min(5, logPage + 1)
        ));

        // Tab 1 (Company): create / join / leave
        createCoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 114, topPos + 72, 69, 12, Component.translatable("gui.mnera.account.create_company"),
                btn -> sendAction(C2SAtmActionPacket.Action.CREATE_COMPANY, 0L, targetBox.getValue())
        ));
        joinCoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 114, topPos + 86, 69, 12, Component.translatable("gui.mnera.account.join_company"),
                btn -> sendAction(C2SAtmActionPacket.Action.JOIN_COMPANY, 0L, targetBox.getValue())
        ));
        leaveCoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 114, topPos + 100, 69, 12, Component.translatable("gui.mnera.account.leave_company"),
                btn -> sendAction(C2SAtmActionPacket.Action.LEAVE_COMPANY, 0L, sync == null ? "" : sync.activeCompanyId)
        ));

        // Tab 2 (Transfer): confirm transfer CTA
        transferConfirmBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 114, topPos + 98, 69, 13, Component.translatable("gui.mnera.atm.transfer"),
                btn -> sendAction(C2SAtmActionPacket.Action.TRANSFER, parseAmount(0L), targetBox.getValue())
        ));

        // Tab 3 (Services): service switcher + pooled inputs & declarative action buttons
        svcPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 113, topPos + 70, 10, 10, Component.translatable("gui.mnera.prev"),
                btn -> stepService(-1)
        ));
        svcNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 174, topPos + 70, 10, 10, Component.translatable("gui.mnera.next"),
                btn -> stepService(1)
        ));
        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            final int slot = i;
            EditBox box = new EditBox(font, leftPos + 114, topPos + 97, 69, 11, Component.empty());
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
                    leftPos + 114, topPos + 111, 69, 11, Component.empty(),
                    btn -> invokeServiceButton(idx)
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
                // Place inputs cleanly above the action button bar (y=111)
                int iy = inputCount == 1 ? (topPos + 98) : (topPos + 85 + i * 13);
                svcInputs[i].x = leftPos + 114;
                svcInputs[i].y = iy;
                svcInputs[i].setWidth(69);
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
                int bx = btnCount == 1 ? (leftPos + 114) : (leftPos + 114 + i * 35);
                int bw = btnCount == 1 ? 69 : 34;
                svcButtons[i].x = bx;
                svcButtons[i].y = topPos + 111;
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
        denomBtn.setMessage(Component.translatable("gui.mnera.atm.withdraw_denom", denom.value()));
        companyPanelBtn.setHighlighted(rightTab == TAB_COMPANY);
        modeBtn.setHighlighted(sync != null && sync.companyMode);

        tabLogBtn.setHighlighted(rightTab == TAB_LOG);
        tabCompanyBtn.setHighlighted(rightTab == TAB_COMPANY);
        tabTransferBtn.setHighlighted(rightTab == TAB_TRANSFER);
        tabServicesBtn.setHighlighted(rightTab == TAB_SERVICES);

        logPrevBtn.visible = rightTab == TAB_LOG;
        logNextBtn.visible = rightTab == TAB_LOG;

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
                svcInputs[i].setFocus(false);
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
        btn.setHighlighted(style == ServiceButton.ButtonStyle.PRIMARY || style == ServiceButton.ButtonStyle.SUCCESS);
        switch (style) {
            case PRIMARY -> btn.setAccentColor(0xFF245A92);
            case SUCCESS -> btn.setAccentColor(0xFF1F6E42);
            case DANGER -> btn.setAccentColor(0xFF8C252A);
            case SECONDARY -> btn.clearAccentColor();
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
    protected void renderBg(PoseStack poseStack, float partialTick, int mouseX, int mouseY) {
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShaderTexture(0, TEXTURE);

        blit(poseStack, leftPos, topPos, 0, 0, imageWidth, imageHeight);

        // Mini EU bar (196,56,14x30) -> fill sprite (224,0,12x28)
        int eu = menu.getStoredEu();
        int maxEu = menu.getMaxEu();
        if (eu > 0) {
            int fillH = Math.min(28, Math.max(1, (eu * 28) / maxEu));
            blit(poseStack, leftPos + 197, topPos + 57 + (28 - fillH), 224, 28 - fillH, 12, fillH);
        }

        // Personal (224,32,16x16) or Guild (224,52,16x16) icon inside Top LCD
        boolean co = sync != null && sync.companyMode;
        blit(poseStack, leftPos + 12, topPos + 25, 224, co ? 52 : 32, 16, 16);
    }

    @Override
    protected void renderLabels(PoseStack poseStack, int mouseX, int mouseY) {
        font.draw(poseStack, title, titleLabelX, titleLabelY, 0x303840);
        font.draw(poseStack, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0x404040);

        // Top LCD (8, 18, 204x32)
        if (sync != null) {
            String acctHeader = sync.companyMode
                    ? Component.translatable("gui.mnera.account.company_named", sync.activeCompanyName).getString()
                    : Component.translatable("gui.mnera.account.personal").getString();
            font.draw(poseStack, font.plainSubstrByWidth(acctHeader, 110), 32, 21, 0x55FFFF);
            String balStr = Component.translatable("gui.mnera.atm.balance", sync.activeBalance()).getString();
            font.draw(poseStack, balStr, 32, 31, 0x66FF88);
            if (sync.companyMode && !sync.activeCompanyInvite.isEmpty()) {
                font.draw(poseStack, sync.activeCompanyInvite, 146, 21, 0xFFCC44);
            }
            if (!sync.feedback.isEmpty()) {
                MneraUiWidgets.drawFittedStringScaled(poseStack, font, sync.feedback, 32, 41, 176, 1.0F, 0.65F, 0xFFDD77, false);
            }
        }

        // Right LCD (111, 56, 75x68) below tab strip (y=70..122)
        switch (rightTab) {
            case TAB_LOG -> renderRightLogTab(poseStack);
            case TAB_COMPANY -> renderRightCompanyTab(poseStack);
            case TAB_TRANSFER -> renderRightTransferTab(poseStack);
            case TAB_SERVICES -> renderRightServicesTab(poseStack);
            default -> {
            }
        }
    }

    private void renderRightLogTab(PoseStack poseStack) {
        if (sync == null || sync.logs.isEmpty()) {
            MneraUiWidgets.drawFittedString(
                    poseStack, font,
                    Component.translatable("gui.mnera.atm.no_history").getString(),
                    114, 73, 69, 0.60F, 0x8899AA
            );
            return;
        }
        int start = logPage * 5;
        for (int i = 0; i < 5 && start + i < sync.logs.size(); i++) {
            String entry = sync.logs.get(start + i);
            int col = entry.startsWith("+") ? 0x66FF88 : 0xFF8877;
            MneraUiWidgets.drawFittedString(poseStack, font, entry, 114, 70 + i * 8, 69, 0.58F, col);
        }
    }

    private void renderRightCompanyTab(PoseStack poseStack) {
        int count = sync == null ? 0 : sync.companies.size();
        String coLine = Component.translatable("gui.mnera.account.company").getString() + ": " + count;
        MneraUiWidgets.drawFittedString(poseStack, font, coLine, 114, 114, 69, 0.58F, 0xA8C8E0);
    }

    private void renderRightTransferTab(PoseStack poseStack) {
        String recipient = targetBox == null ? "" : targetBox.getValue().trim();
        long amt = parseAmount(0L);
        String toLbl = recipient.isEmpty()
                ? Component.translatable("gui.mnera.atm.recipient_placeholder").getString()
                : recipient;
        MneraUiWidgets.drawFittedString(poseStack, font, toLbl, 114, 72, 69, 0.58F, recipient.isEmpty() ? 0x8899AA : 0x66EEFF);
        String amtLbl = amt > 0L ? (amt + " UC") : Component.translatable("gui.mnera.atm.amount_placeholder").getString();
        MneraUiWidgets.drawFittedString(poseStack, font, amtLbl, 114, 83, 69, 0.60F, amt > 0L ? 0xFFE066 : 0x8899AA);
    }

    private void renderRightServicesTab(PoseStack poseStack) {
        if (serviceSync == null || serviceSync.services.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(
                    poseStack, font,
                    MneraUiWidgets.translatableOrFallback("gui.mnera.services.empty", "No services").getString(),
                    113, 86, 71, 0.72F, 0.50F, 0x8899AA
            );
            return;
        }
        ServicePanelView view = serviceSync.panelView;
        String titleStr = view != null && !view.titleKey().isBlank()
                ? MneraUiWidgets.resolveServiceText(view.titleKey())
                : serviceSync.selectedServiceId;
        int titleX = serviceSync.services.size() > 1 ? 124 : 114;
        int titleW = serviceSync.services.size() > 1 ? 49 : 69;
        MneraUiWidgets.drawCenteredFittedString(poseStack, font, titleStr, titleX, 71, titleW, 0.76F, 0.48F, 0x66EEFF);

        if (view == null) {
            return;
        }
        int inputCount = Math.min(MAX_SVC_INPUTS, collectInputs(view).size());
        int contentMaxY = inputCount == 0 ? 109 : (inputCount == 1 ? 96 : 84);
        int y = 81;

        if (!view.bannerMessageKey().isBlank() && y + 7 <= contentMaxY) {
            MneraUiWidgets.drawFittedString(
                    poseStack, font,
                    MneraUiWidgets.resolveServiceText(view.bannerMessageKey()),
                    114, y, 69, 0.52F, view.bannerIsError() ? 0xFF7766 : 0x66FF99
            );
            y += 8;
        }

        for (ServiceMetric m : collectMetrics(view)) {
            if (y + 7 > contentMaxY) {
                break;
            }
            String line = MneraUiWidgets.resolveServiceText(m.labelKey()) + ": " + m.valueText();
            int col = MneraUiWidgets.parseRgbHex(m.accentColorHex(), 0xDDEEFF);
            MneraUiWidgets.drawFittedString(poseStack, font, line, 114, y, 69, 0.52F, col);
            y += 8;
        }

        for (ServiceRow r : collectRows(view)) {
            if (y + 7 > contentMaxY) {
                break;
            }
            String line = MneraUiWidgets.resolveServiceText(r.titleKey());
            if (!r.rightBadgeText().isBlank()) {
                line = line + " " + r.rightBadgeText();
            }
            MneraUiWidgets.drawFittedString(
                    poseStack, font, line, 114, y, 69, 0.52F, r.highlight() ? 0xFFE066 : 0xC8DCE8
            );
            y += 8;
        }
    }

    @Override
    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        renderBackground(poseStack);
        super.render(poseStack, mouseX, mouseY, partialTick);
        renderTooltip(poseStack, mouseX, mouseY);

        int relX = mouseX - leftPos;
        int relY = mouseY - topPos;
        if (relX >= 196 && relX <= 210 && relY >= 56 && relY <= 86) {
            int eu = menu.getStoredEu();
            renderTooltip(
                    poseStack,
                    Component.translatable("gui.mnera.energy.eu_fe", eu, menu.getMaxEu(), (long) eu * TriModePowerMath.EU_TO_FE_RATIO),
                    mouseX, mouseY
            );
        } else if (rightTab == TAB_SERVICES) {
            for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
                ServiceButton spec = svcButtonSpecs[i];
                if (spec != null && svcButtons[i].visible && svcButtons[i].isHoveredOrFocused()
                        && !spec.tooltipKey().isBlank()) {
                    renderTooltip(poseStack, Component.literal(MneraUiWidgets.resolveServiceText(spec.tooltipKey())), mouseX, mouseY);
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
        if (targetBox.isFocused() && targetBox.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        for (EditBox box : svcInputs) {
            if (box != null && box.visible && box.isFocused()) {
                box.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
        }
        if (amountBox.isFocused() || targetBox.isFocused()) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
