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
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.client.MneraUiWidgets.ButtonTheme;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.gui.CommTerminalMenu;
import com.monetera.mnera.forge.network.C2SServiceActionPacket;
import com.monetera.mnera.forge.network.C2STerminalActionPacket;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.network.S2CServiceSyncPacket;
import com.monetera.mnera.forge.network.S2CTerminalSyncPacket;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.WorkplaceCatalog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Forge 1.19.2 Deep-Space Cyan Tactical PDA screen for {@code mnera:comm_terminal} matching
 * {@code gui/comm_terminal.png} (248x210): up to 16 bound villages on the left biome-accented
 * rail, segmented LED battery gauge at top-right, and remote Orders / Warehouse Stock / CPI Chart
 * / Growth &amp; Aid operations working across unloaded chunks.
 */
public class CommTerminalScreen extends AbstractContainerScreen<CommTerminalMenu> {

    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/comm_terminal.png");
    private static final int RAIL_VISIBLE = 8;
    private static final int ORDERS_PER_PAGE = 5;
    private static final int MAX_AID_ROWS = 3;
    private static final int SUBTAB_SERVICES = 4;
    private static final int MAX_SVC_INPUTS = 2;
    private static final int MAX_SVC_BUTTONS = 4;

    @Nullable
    private S2CTerminalSyncPacket sync;
    @Nullable
    private S2CServiceSyncPacket serviceSync;

    private int subTab = 0; // 0=Orders, 1=Stock, 2=CPI, 3=Growth, 4=Services
    private boolean growthAidMode = false; // false=Expansion, true=Aid
    private int railOffset = 0;
    private boolean showBuyOrders = false;
    private int orderPage = 0;
    private int qtyPreset = 0; // 0=1, 1=8, 2=Max
    private int selectedWorkplaceIdx = 0;
    private boolean aidLargeSize = false;

    private final VillageRailButton[] railBtns = new VillageRailButton[RAIL_VISIBLE];
    private MneraUiWidgets.CompactButton railPrevBtn;
    private MneraUiWidgets.CompactButton railNextBtn;
    private MneraUiWidgets.CompactButton unbindBtn;

    private final MneraUiWidgets.CompactButton[] subTabBtns = new MneraUiWidgets.CompactButton[4];

    // Orders sub-tab
    private MneraUiWidgets.CompactButton sideBtn;
    private MneraUiWidgets.CompactButton qtyBtn;
    private MneraUiWidgets.CompactButton orderPrevBtn;
    private MneraUiWidgets.CompactButton orderNextBtn;
    private final MneraUiWidgets.CompactButton[] orderActBtns = new MneraUiWidgets.CompactButton[ORDERS_PER_PAGE];
    private final MneraUiWidgets.CompactButton[] orderAutoBtns = new MneraUiWidgets.CompactButton[ORDERS_PER_PAGE];

    // Growth sub-tab mode switcher + Expansion & Aid controls
    private MneraUiWidgets.CompactButton growthExpModeBtn;
    private MneraUiWidgets.CompactButton growthAidModeBtn;
    private MneraUiWidgets.CompactButton upgradeBtn;
    private MneraUiWidgets.CompactButton expDeliverBtn;
    private MneraUiWidgets.CompactButton expAutoBtn;
    private MneraUiWidgets.CompactButton expPauseBtn;
    private MneraUiWidgets.CompactButton aidProfPrevBtn;
    private MneraUiWidgets.CompactButton aidProfNextBtn;
    private MneraUiWidgets.CompactButton aidSizeBtn;
    private MneraUiWidgets.CompactButton aidStartBtn;
    private final MneraUiWidgets.CompactButton[] aidCancelBtns = new MneraUiWidgets.CompactButton[MAX_AID_ROWS];

    // Declarative Commercial Services tab widgets (appended after existing QA-indexed widgets)
    private MneraUiWidgets.CompactButton servicesTabBtn;
    private MneraUiWidgets.CompactButton svcPrevBtn;
    private MneraUiWidgets.CompactButton svcNextBtn;
    private final EditBox[] svcInputs = new EditBox[MAX_SVC_INPUTS];
    private final MneraUiWidgets.CompactButton[] svcChoiceBtns = new MneraUiWidgets.CompactButton[MAX_SVC_INPUTS];
    private final String[] svcInputIds = new String[MAX_SVC_INPUTS];
    private final ServiceInput[] svcInputSpecs = new ServiceInput[MAX_SVC_INPUTS];
    private final MneraUiWidgets.CompactButton[] svcActionBtns = new MneraUiWidgets.CompactButton[MAX_SVC_BUTTONS];
    private final ServiceButton[] svcButtonSpecs = new ServiceButton[MAX_SVC_BUTTONS];
    private final Map<String, String> svcFieldValues = new LinkedHashMap<>();
    private String selectedServiceId = "";
    private String lastAppliedServiceId = "";

    /** Bespoke PDA village rail card button with biome accent pip, status LED dot, fitted name, and golden LvX pill. */
    private static final class VillageRailButton extends MneraUiWidgets.CompactButton {
        @Nullable
        private S2CTerminalSyncPacket.BoundVillageDto village;

        VillageRailButton(int x, int y, int width, int height, OnPress onPress) {
            super(x, y, width, height, Component.empty(), onPress, ButtonTheme.PDA_ACTION);
        }

        void setVillage(@Nullable S2CTerminalSyncPacket.BoundVillageDto dto, boolean selected) {
            this.village = dto;
            this.setHighlighted(selected);
            this.setMessage(dto == null ? Component.empty()
                    : Component.translatable("gui.mnera.terminal.level_prefix", dto.level(), dto.name()));
        }

        @Override
        public void renderButton(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
            if (!this.visible || village == null) {
                return;
            }
            boolean hover = this.isHoveredOrFocused();
            int border = this.highlighted ? 0xFF3CEBFF : (hover ? 0xFF2FA8C8 : 0xFF1A3449);
            int bg = this.highlighted ? 0xFF133952 : (hover ? 0xFF12283C : 0xFF0C1A27);
            fill(poseStack, this.x, this.y, this.x + this.width, this.y + this.height, border);
            fill(poseStack, this.x + 1, this.y + 1, this.x + this.width - 1, this.y + this.height - 1, bg);

            // Left 2px biome accent strip
            int biomeCol = MneraUiWidgets.biomeAccentColor(village.biomeStyleId());
            fill(poseStack, this.x + 1, this.y + 1, this.x + 3, this.y + this.height - 1, biomeCol);

            // 3x3 status dot (emerald active, amber depopulated, muted grey unpartnered)
            int dotCol = !village.partnered()
                    ? 0xFF6B7F94
                    : (village.depopulated() ? 0xFFFFAA33 : 0xFF3BF296);
            fill(poseStack, this.x + 5, this.y + 6, this.x + 8, this.y + 9, dotCol);

            // Village name cleanly fitted between status dot and golden LvX pill
            Font font = Minecraft.getInstance().font;
            int nameColor = this.highlighted ? 0xFFFFFF : (hover ? 0xE6F8FF : 0xC6DFEE);
            MneraUiWidgets.drawFittedStringScaled(
                    poseStack, font, village.name(), this.x + 10, this.y + 4, 30, 0.78F, 0.48F, nameColor, false
            );

            // Golden LvX pill on right (never collides with village name!)
            MneraUiWidgets.drawPillBadge(
                    poseStack, font, this.x + this.width - 18, this.y + 2, 16, 11,
                    this.highlighted ? 0xFF47330F : 0xFF30230C,
                    this.highlighted ? 0xFFF2C244 : 0xFFB88824,
                    "L" + village.level(),
                    0xFFE87A
            );
        }
    }

    public CommTerminalScreen(CommTerminalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 248;
        this.imageHeight = 210;
        this.titleLabelX = 25;
        this.titleLabelY = 8;
    }

    @Override
    protected void init() {
        super.init();

        // Left village rail (8, 22, 64x178) — 8 sleek cards at y=35..162 + paging + danger Unbind
        for (int i = 0; i < RAIL_VISIBLE; i++) {
            final int row = i;
            railBtns[i] = addRenderableWidget(new VillageRailButton(
                    leftPos + 10, topPos + 35 + i * 16, 60, 15,
                    btn -> {
                        int idx = railOffset + row;
                        if (sync != null && idx < sync.boundVillages.size()) {
                            orderPage = 0;
                            MneraForgeNetwork.sendToServer(new C2STerminalActionPacket(
                                    C2STerminalActionPacket.Action.SELECT_VILLAGE, idx, ""
                            ));
                        }
                    }
            ));
        }
        railPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 10, topPos + 170, 16, 12, Component.translatable("gui.mnera.prev"),
                btn -> {
                    railOffset = Math.max(0, railOffset - RAIL_VISIBLE);
                    refreshWidgets();
                },
                ButtonTheme.PDA_ACTION
        ));
        railNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 54, topPos + 170, 16, 12, Component.translatable("gui.mnera.next"),
                btn -> {
                    if (sync != null && railOffset + RAIL_VISIBLE < sync.boundVillages.size()) {
                        railOffset += RAIL_VISIBLE;
                        refreshWidgets();
                    }
                },
                ButtonTheme.PDA_ACTION
        ));
        unbindBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 10, topPos + 184, 60, 13, Component.translatable("gui.mnera.terminal.unbind"),
                btn -> MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(
                        C2STerminalActionPacket.Action.UNBIND_VILLAGE
                )),
                ButtonTheme.PDA_DANGER
        ));

        // Right Tactical Viewport (76,22,164x178): header in y=24..40, 4 PDA_TAB sub-tabs at y=43..55
        String[] subKeys = {
                "gui.mnera.terminal.tab.orders",
                "gui.mnera.terminal.tab.stock",
                "gui.mnera.terminal.tab.cpi",
                "gui.mnera.terminal.tab.growth"
        };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            subTabBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 78 + i * 40, topPos + 43, 39, 13, Component.translatable(subKeys[i]),
                    btn -> {
                        subTab = idx;
                        refreshWidgets();
                    },
                    ButtonTheme.PDA_TAB
            ));
        }

        // Orders sub-tab controls (toolbar y=58..70)
        sideBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 78, topPos + 58, 68, 12, Component.translatable("gui.mnera.hub.sell_orders"),
                btn -> {
                    showBuyOrders = !showBuyOrders;
                    orderPage = 0;
                    refreshWidgets();
                },
                ButtonTheme.PDA_ACTION
        ));
        qtyBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 148, topPos + 58, 56, 12, Component.translatable("gui.mnera.hub.qty_preset", 1),
                btn -> {
                    qtyPreset = (qtyPreset + 1) % 3;
                    refreshWidgets();
                },
                ButtonTheme.PDA_ACTION
        ));
        orderPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 206, topPos + 58, 15, 12, Component.translatable("gui.mnera.prev"),
                btn -> {
                    orderPage = Math.max(0, orderPage - 1);
                    refreshWidgets();
                },
                ButtonTheme.PDA_ACTION
        ));
        orderNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 223, topPos + 58, 15, 12, Component.translatable("gui.mnera.next"),
                btn -> {
                    orderPage++;
                    refreshWidgets();
                },
                ButtonTheme.PDA_ACTION
        ));

        for (int i = 0; i < ORDERS_PER_PAGE; i++) {
            final int row = i;
            int ry = topPos + 75 + i * 22;
            orderActBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 198, ry, 38, 14, Component.translatable("gui.mnera.hub.buy"),
                    btn -> executeRemoteOrder(row),
                    ButtonTheme.PDA_PRIMARY
            ));
            orderAutoBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 219, ry, 17, 14, Component.translatable("gui.mnera.hub.btn.auto_tiny.off"),
                    btn -> toggleRemoteOrderAuto(row),
                    ButtonTheme.PDA_ACTION
            ));
        }

        // Growth sub-tab controls (Expansion / Aid mode toggle at y=58..69)
        growthExpModeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 78, topPos + 58, 79, 11, Component.translatable("gui.mnera.hub.tab.expansion"),
                btn -> {
                    growthAidMode = false;
                    refreshWidgets();
                },
                ButtonTheme.PDA_SUBTAB
        ));
        growthAidModeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 159, topPos + 58, 79, 11, Component.translatable("gui.mnera.hub.tab.aid"),
                btn -> {
                    growthAidMode = true;
                    refreshWidgets();
                },
                ButtonTheme.PDA_SUBTAB
        ));
        upgradeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 80, topPos + 93, 156, 12,
                Component.translatable("gui.mnera.terminal.upgrade_short", TriModePowerMath.TERMINAL_COST_UPGRADE_OR_EXPANSION_EU),
                btn -> MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(
                        C2STerminalActionPacket.Action.UPGRADE_VILLAGE
                )),
                ButtonTheme.PDA_PRIMARY
        ));
        expDeliverBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 80, topPos + 135, 70, 12,
                Component.translatable("gui.mnera.terminal.deliver_short", TriModePowerMath.TERMINAL_COST_UPGRADE_OR_EXPANSION_EU),
                btn -> MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(
                        C2STerminalActionPacket.Action.DELIVER_EXPANSION
                )),
                ButtonTheme.PDA_PRIMARY
        ));
        expAutoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 152, topPos + 135, 41, 12, Component.translatable("gui.mnera.hub.auto_short.off"),
                btn -> MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(
                        C2STerminalActionPacket.Action.TOGGLE_EXPANSION_AUTO
                )),
                ButtonTheme.PDA_ACTION
        ));
        expPauseBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 195, topPos + 135, 41, 12, Component.translatable("gui.mnera.hub.pause_btn"),
                btn -> MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(
                        C2STerminalActionPacket.Action.TOGGLE_EXPANSION_PAUSE
                )),
                ButtonTheme.PDA_ACTION
        ));

        // Remote Aid Construction controls inside Growth tab
        aidProfPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 80, topPos + 90, 14, 14, Component.translatable("gui.mnera.prev"),
                btn -> stepWorkplace(-1),
                ButtonTheme.PDA_ACTION
        ));
        aidProfNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 222, topPos + 90, 14, 14, Component.translatable("gui.mnera.next"),
                btn -> stepWorkplace(1),
                ButtonTheme.PDA_ACTION
        ));
        aidSizeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 80, topPos + 106, 76, 12, Component.translatable("gui.mnera.aid.size.small"),
                btn -> {
                    aidLargeSize = !aidLargeSize;
                    refreshWidgets();
                },
                ButtonTheme.PDA_ACTION
        ));
        aidStartBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 158, topPos + 106, 78, 12,
                Component.translatable("gui.mnera.aid.start_cost_btn", TriModePowerMath.TERMINAL_COST_UPGRADE_OR_EXPANSION_EU),
                btn -> sendRemoteStartAid(),
                ButtonTheme.PDA_PRIMARY
        ));
        for (int i = 0; i < MAX_AID_ROWS; i++) {
            final int row = i;
            aidCancelBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 202, topPos + 138 + i * 14, 34, 13, Component.translatable("gui.mnera.aid.cancel_btn"),
                    btn -> sendRemoteCancelAid(row),
                    ButtonTheme.PDA_DANGER
            ));
        }

        // Declarative Services tab button (top bar, left of battery gauge; zero overlap with title or QA buttons!)
        servicesTabBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 136, topPos + 6, 40, 12,
                MneraUiWidgets.translatableOrFallback("gui.mnera.services.tab", "Services"),
                btn -> {
                    subTab = (subTab == SUBTAB_SERVICES) ? 0 : SUBTAB_SERVICES;
                    if (subTab == SUBTAB_SERVICES) {
                        requestServiceSync();
                    }
                    refreshWidgets();
                },
                ButtonTheme.PDA_TAB
        ));
        svcPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 79, topPos + 58, 13, 12, Component.translatable("gui.mnera.prev"),
                btn -> stepService(-1),
                ButtonTheme.PDA_ACTION
        ));
        svcNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 224, topPos + 58, 13, 12, Component.translatable("gui.mnera.next"),
                btn -> stepService(1),
                ButtonTheme.PDA_ACTION
        ));
        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            final int slot = i;
            EditBox box = new EditBox(font, leftPos + 82, topPos + 130, 152, 12, Component.empty());
            box.setMaxLength(64);
            box.setResponder(val -> {
                if (svcInputIds[slot] != null && !svcInputIds[slot].isEmpty()) {
                    svcFieldValues.put(svcInputIds[slot], val);
                }
            });
            box.visible = false;
            svcInputs[i] = addRenderableWidget(box);

            MneraUiWidgets.CompactButton choice = new MneraUiWidgets.CompactButton(
                    leftPos + 82, topPos + 130, 152, 12, Component.empty(),
                    btn -> cycleServiceChoiceInput(slot),
                    ButtonTheme.PDA_ACTION
            );
            choice.visible = false;
            svcChoiceBtns[i] = addRenderableWidget(choice);
        }
        for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
            final int idx = i;
            MneraUiWidgets.CompactButton actBtn = new MneraUiWidgets.CompactButton(
                    leftPos + 80, topPos + 166, 76, 13, Component.empty(),
                    btn -> invokeServiceButton(idx),
                    ButtonTheme.PDA_PRIMARY
            );
            actBtn.visible = false;
            svcActionBtns[i] = addRenderableWidget(actBtn);
        }

        refreshWidgets();
        if (menu.getLatestSync() != null) {
            onSync(menu.getLatestSync());
        }
        MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(C2STerminalActionPacket.Action.REQUEST_SYNC));
        requestServiceSync();
    }

    private int ticksSinceSync = 0;
    private Component activeFeedbackComponent = Component.empty();
    private String activeFeedback = "";
    private int feedbackTtlTicks = 0;

    public void onSync(S2CTerminalSyncPacket pkt) {
        this.sync = pkt;
        this.ticksSinceSync = 0;
        if (!pkt.feedback.isEmpty()) {
            this.activeFeedbackComponent = pkt.feedbackComponent;
            this.activeFeedback = pkt.feedback;
            this.feedbackTtlTicks = 100;
        }
        this.menu.setLatestSync(pkt);
        refreshWidgets();
    }

    public void onServiceSync(S2CServiceSyncPacket pkt) {
        if (pkt.target != ServiceTarget.COMM_TERMINAL) {
            return;
        }
        this.serviceSync = pkt;
        if (!pkt.selectedServiceId.isEmpty()) {
            this.selectedServiceId = pkt.selectedServiceId;
        }
        if (pkt.feedbackComponent != null && !pkt.feedbackComponent.getString().isEmpty()) {
            this.activeFeedbackComponent = pkt.feedbackComponent;
            this.activeFeedback = pkt.feedbackComponent.getString();
            this.feedbackTtlTicks = 100;
        }
        syncDeclarativeServiceWidgets();
        refreshWidgets();
    }

    private void requestServiceSync() {
        MneraForgeNetwork.sendToServer(
                C2SServiceActionPacket.syncServices(ServiceTarget.COMM_TERMINAL, BlockPos.ZERO, selectedServiceId)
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

    private void cycleServiceChoiceInput(int slot) {
        ServiceInput spec = svcInputSpecs[slot];
        if (spec == null) {
            return;
        }
        String cur = svcFieldValues.getOrDefault(spec.fieldId(), spec.defaultValue());
        String nextVal;
        if (spec.inputType() == ServiceInput.InputType.TOGGLE) {
            nextVal = "true".equalsIgnoreCase(cur) ? "false" : "true";
        } else if (!spec.options().isEmpty()) {
            int idx = spec.options().indexOf(cur);
            nextVal = spec.options().get((idx + 1) % spec.options().size());
        } else {
            nextVal = cur;
        }
        svcFieldValues.put(spec.fieldId(), nextVal);
        updateChoiceButtonMessage(slot, spec, nextVal);
    }

    private void updateChoiceButtonMessage(int slot, ServiceInput spec, String val) {
        String lbl = MneraUiWidgets.resolveServiceText(spec.labelKey());
        String disp = lbl.isEmpty() ? val : (lbl + ": " + val);
        svcChoiceBtns[slot].setMessage(Component.literal(disp));
        if (spec.inputType() == ServiceInput.InputType.TOGGLE) {
            svcChoiceBtns[slot].setHighlighted("true".equalsIgnoreCase(val));
        } else {
            svcChoiceBtns[slot].setHighlighted(false);
        }
    }

    private void syncDeclarativeServiceWidgets() {
        ServicePanelView view = serviceSync == null ? null : serviceSync.panelView;
        if (view != null && !view.serviceId().equals(lastAppliedServiceId)) {
            svcFieldValues.clear();
            lastAppliedServiceId = view.serviceId();
        }
        List<ServiceInput> inputs = collectServiceInputs(view);
        List<ServiceButton> buttons = collectServiceButtons(view);

        int btnCount = Math.min(MAX_SVC_BUTTONS, buttons.size());
        int btnRows = btnCount == 0 ? 0 : (btnCount <= 2 ? 1 : 2);
        int btnStartY = btnRows == 2 ? 152 : 166;

        int inputCount = Math.min(MAX_SVC_INPUTS, inputs.size());
        int inputBaseY = (btnRows == 0 ? 178 : (btnStartY - 3)) - inputCount * 14;

        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            if (i < inputCount) {
                ServiceInput spec = inputs.get(i);
                svcInputSpecs[i] = spec;
                svcInputIds[i] = spec.fieldId();
                String existing = svcFieldValues.get(spec.fieldId());
                String initial = existing != null
                        ? existing
                        : (!spec.defaultValue().isEmpty()
                        ? spec.defaultValue()
                        : (!spec.options().isEmpty() ? spec.options().get(0) : ""));
                svcFieldValues.putIfAbsent(spec.fieldId(), initial);

                int iy = topPos + inputBaseY + i * 14;
                if (spec.inputType() == ServiceInput.InputType.TOGGLE
                        || spec.inputType() == ServiceInput.InputType.SELECT) {
                    svcChoiceBtns[i].x = leftPos + 80;
                    svcChoiceBtns[i].y = iy;
                    svcChoiceBtns[i].setWidth(156);
                    updateChoiceButtonMessage(i, spec, initial);
                } else {
                    if (!svcInputs[i].getValue().equals(initial)) {
                        svcInputs[i].setValue(initial);
                    }
                    svcInputs[i].x = leftPos + 132;
                    svcInputs[i].y = iy;
                    svcInputs[i].setWidth(104);
                }
            } else {
                svcInputSpecs[i] = null;
                svcInputIds[i] = null;
            }
        }

        for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
            if (i < btnCount) {
                ServiceButton spec = buttons.get(i);
                svcButtonSpecs[i] = spec;
                int row = i / 2;
                int col = i % 2;
                int rowItems = (row == 0 && btnCount == 1) || (row == 1 && btnCount == 3) ? 1 : 2;
                int bx = leftPos + 80 + (rowItems == 1 ? 0 : col * 79);
                int bw = rowItems == 1 ? 156 : 77;
                int by = topPos + btnStartY + row * 14;
                svcActionBtns[i].x = bx;
                svcActionBtns[i].y = by;
                svcActionBtns[i].setWidth(bw);
                svcActionBtns[i].setMessage(Component.literal(MneraUiWidgets.resolveServiceText(spec.labelKey())));
                svcActionBtns[i].active = spec.enabled();
                switch (spec.style()) {
                    case PRIMARY -> {
                        svcActionBtns[i].setTheme(ButtonTheme.PDA_PRIMARY);
                        svcActionBtns[i].setAccentColor(0xFF125478);
                    }
                    case SUCCESS -> {
                        svcActionBtns[i].setTheme(ButtonTheme.PDA_PRIMARY);
                        svcActionBtns[i].setAccentColor(0xFF0F5C42);
                    }
                    case DANGER -> {
                        svcActionBtns[i].setTheme(ButtonTheme.PDA_DANGER);
                        svcActionBtns[i].clearAccentColor();
                    }
                    case SECONDARY -> {
                        svcActionBtns[i].setTheme(ButtonTheme.PDA_ACTION);
                        svcActionBtns[i].clearAccentColor();
                    }
                }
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
                ServiceTarget.COMM_TERMINAL, BlockPos.ZERO, serviceSync.panelView.serviceId(), spec.actionId(), payload
        ));
    }

    private static List<ServiceMetric> collectServiceMetrics(@Nullable ServicePanelView view) {
        List<ServiceMetric> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.metrics());
            }
        }
        return out;
    }

    private static List<ServiceRow> collectServiceRows(@Nullable ServicePanelView view) {
        List<ServiceRow> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.rows());
            }
        }
        return out;
    }

    private static List<ServiceInput> collectServiceInputs(@Nullable ServicePanelView view) {
        List<ServiceInput> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.inputs());
            }
        }
        return out;
    }

    private static List<ServiceButton> collectServiceButtons(@Nullable ServicePanelView view) {
        List<ServiceButton> out = new ArrayList<>();
        if (view != null) {
            for (ServiceSection s : view.sections()) {
                out.addAll(s.buttons());
            }
        }
        return out;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (feedbackTtlTicks > 0) {
            feedbackTtlTicks--;
            if (feedbackTtlTicks == 0) {
                activeFeedbackComponent = Component.empty();
                activeFeedback = "";
            }
        }
        if (sync != null && sync.selectedVillage != null) {
            ticksSinceSync++;
            if (ticksSinceSync % 40 == 0) {
                MneraForgeNetwork.sendToServer(C2STerminalActionPacket.simple(
                        C2STerminalActionPacket.Action.REQUEST_SYNC
                ));
            }
        }
    }

    private long liveRefreshRemaining(S2CHubSyncPacket v) {
        return Math.max(0L, v.refreshRemainingTicks - ticksSinceSync);
    }

    private List<S2CHubSyncPacket.OrderDto> filteredOrders() {
        List<S2CHubSyncPacket.OrderDto> list = new ArrayList<>();
        if (sync == null || sync.selectedVillage == null) {
            return list;
        }
        for (S2CHubSyncPacket.OrderDto o : sync.selectedVillage.orders) {
            if (o.isVillageBuy() == showBuyOrders && o.remainingQty() > 0) {
                list.add(o);
            }
        }
        return list;
    }

    private void executeRemoteOrder(int row) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int idx = orderPage * ORDERS_PER_PAGE + row;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        S2CHubSyncPacket.OrderDto o = list.get(idx);
        int qty = switch (qtyPreset) {
            case 0 -> 1;
            case 1 -> Math.min(8, o.remainingQty());
            default -> o.remainingQty();
        };
        C2STerminalActionPacket.Action act = o.isVillageBuy()
                ? C2STerminalActionPacket.Action.SELL_TO_VILLAGE
                : C2STerminalActionPacket.Action.BUY_FROM_VILLAGE;
        MneraForgeNetwork.sendToServer(new C2STerminalActionPacket(act, qty, o.orderId()));
    }

    private void toggleRemoteOrderAuto(int row) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int idx = orderPage * ORDERS_PER_PAGE + row;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        MneraForgeNetwork.sendToServer(new C2STerminalActionPacket(
                C2STerminalActionPacket.Action.TOGGLE_ORDER_AUTO, 0, list.get(idx).orderId()
        ));
    }

    private void stepWorkplace(int delta) {
        if (sync == null || sync.selectedVillage == null || sync.selectedVillage.availableWorkplaces.isEmpty()) {
            return;
        }
        int n = sync.selectedVillage.availableWorkplaces.size();
        selectedWorkplaceIdx = ((selectedWorkplaceIdx + delta) % n + n) % n;
        refreshWidgets();
    }

    @Nullable
    private S2CHubSyncPacket.WorkplaceDto currentWorkplace() {
        if (sync == null || sync.selectedVillage == null || sync.selectedVillage.availableWorkplaces.isEmpty()) {
            return null;
        }
        int idx = Math.max(0, Math.min(selectedWorkplaceIdx, sync.selectedVillage.availableWorkplaces.size() - 1));
        selectedWorkplaceIdx = idx;
        return sync.selectedVillage.availableWorkplaces.get(idx);
    }

    private void sendRemoteStartAid() {
        S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
        if (wp == null) {
            return;
        }
        MneraForgeNetwork.sendToServer(new C2STerminalActionPacket(
                C2STerminalActionPacket.Action.START_AID,
                aidLargeSize ? 1 : 0,
                wp.professionId()
        ));
    }

    private void sendRemoteCancelAid(int row) {
        if (sync == null || sync.selectedVillage == null
                || row < 0 || row >= sync.selectedVillage.aidProjects.size()) {
            return;
        }
        S2CHubSyncPacket.AidProjectDto aid = sync.selectedVillage.aidProjects.get(row);
        if (!aid.canCancel()) {
            return;
        }
        MneraForgeNetwork.sendToServer(new C2STerminalActionPacket(
                C2STerminalActionPacket.Action.CANCEL_AID,
                0,
                aid.projectId()
        ));
    }

    private void refreshWidgets() {
        int count = sync == null ? 0 : sync.boundVillages.size();
        if (railOffset >= count && railOffset > 0) {
            railOffset = Math.max(0, ((count - 1) / RAIL_VISIBLE) * RAIL_VISIBLE);
        }
        for (int i = 0; i < RAIL_VISIBLE; i++) {
            int idx = railOffset + i;
            boolean vis = sync != null && idx < count;
            railBtns[i].visible = vis;
            if (vis) {
                railBtns[i].setVillage(sync.boundVillages.get(idx), idx == sync.activeIndex);
            } else {
                railBtns[i].setVillage(null, false);
            }
        }
        railPrevBtn.visible = count > RAIL_VISIBLE;
        railNextBtn.visible = count > RAIL_VISIBLE;
        railPrevBtn.active = railOffset > 0;
        railNextBtn.active = railOffset + RAIL_VISIBLE < count;
        unbindBtn.visible = count > 0;

        boolean hasSel = sync != null && sync.selectedVillage != null;
        for (int i = 0; i < 4; i++) {
            subTabBtns[i].visible = hasSel;
            subTabBtns[i].setHighlighted(i == subTab);
        }

        boolean t0 = hasSel && subTab == 0;
        List<S2CHubSyncPacket.OrderDto> orders = filteredOrders();
        int maxPage = Math.max(0, (orders.size() - 1) / ORDERS_PER_PAGE);
        orderPage = Math.min(orderPage, maxPage);

        sideBtn.visible = t0;
        sideBtn.setMessage(Component.translatable(showBuyOrders ? "gui.mnera.hub.buy_orders" : "gui.mnera.hub.sell_orders"));
        sideBtn.setHighlighted(true);
        sideBtn.setAccentColor(showBuyOrders ? 0xFF8C5318 : 0xFF124D6B);

        qtyBtn.visible = t0;
        qtyBtn.setMessage(switch (qtyPreset) {
            case 0 -> Component.translatable("gui.mnera.hub.qty_preset", 1);
            case 1 -> Component.translatable("gui.mnera.hub.qty_preset", 8);
            default -> Component.translatable("gui.mnera.hub.qty_preset", Component.translatable("gui.mnera.hub.qty_all"));
        });
        orderPrevBtn.visible = t0;
        orderNextBtn.visible = t0;
        orderPrevBtn.active = orderPage > 0;
        orderNextBtn.active = orderPage < maxPage;

        boolean hasPowerTrade = sync != null && sync.batteryEu >= TriModePowerMath.TERMINAL_COST_TRADE_EU;
        for (int i = 0; i < ORDERS_PER_PAGE; i++) {
            int idx = orderPage * ORDERS_PER_PAGE + i;
            boolean has = t0 && idx < orders.size();
            boolean isBuy = has && orders.get(idx).isVillageBuy();
            orderActBtns[i].visible = has;
            orderActBtns[i].active = has && hasPowerTrade;
            orderAutoBtns[i].visible = isBuy;
            if (has) {
                S2CHubSyncPacket.OrderDto o = orders.get(idx);
                orderActBtns[i].x = leftPos + (isBuy ? 184 : 198);
                orderActBtns[i].setWidth(isBuy ? 33 : 38);
                orderActBtns[i].setMessage(Component.translatable(isBuy ? "gui.mnera.hub.deliver" : "gui.mnera.hub.buy"));
                orderActBtns[i].setAccentColor(isBuy ? 0xFF945817 : 0xFF0F564A);
                if (isBuy) {
                    orderAutoBtns[i].setHighlighted(o.autoFulfill());
                    if (o.autoFulfill()) {
                        orderAutoBtns[i].setAccentColor(0xFF146B52);
                    } else {
                        orderAutoBtns[i].clearAccentColor();
                    }
                    orderAutoBtns[i].setMessage(Component.translatable(
                            o.autoFulfill() ? "gui.mnera.hub.btn.auto_tiny.on" : "gui.mnera.hub.btn.auto_tiny.off"
                    ));
                }
            }
        }

        boolean t3 = hasSel && subTab == 3;
        boolean t3Exp = t3 && !growthAidMode;
        boolean t3Aid = t3 && growthAidMode;
        boolean hasPowerUpg = sync != null && sync.batteryEu >= TriModePowerMath.TERMINAL_COST_UPGRADE_OR_EXPANSION_EU;

        growthExpModeBtn.visible = t3;
        growthExpModeBtn.setHighlighted(t3Exp);
        growthAidModeBtn.visible = t3;
        growthAidModeBtn.setHighlighted(t3Aid);

        upgradeBtn.visible = t3Exp;
        upgradeBtn.active = hasSel && sync.selectedVillage.canUpgrade && hasPowerUpg;
        expDeliverBtn.visible = t3Exp;
        expDeliverBtn.active = hasSel && hasPowerUpg;
        expAutoBtn.visible = t3Exp && hasSel && sync.selectedVillage.hasExpansion;
        if (hasSel && sync.selectedVillage.hasExpansion) {
            expAutoBtn.setHighlighted(sync.selectedVillage.expAutoFulfill);
            if (sync.selectedVillage.expAutoFulfill) {
                expAutoBtn.setAccentColor(0xFF146B52);
            } else {
                expAutoBtn.clearAccentColor();
            }
            expAutoBtn.setMessage(Component.translatable(
                    sync.selectedVillage.expAutoFulfill ? "gui.mnera.hub.auto_short.on" : "gui.mnera.hub.auto_short.off"
            ));
        }
        expPauseBtn.visible = t3Exp;
        if (hasSel) {
            expPauseBtn.setHighlighted(sync.selectedVillage.expansionPaused);
            if (sync.selectedVillage.expansionPaused) {
                expPauseBtn.setAccentColor(0xFF8C5318);
            } else {
                expPauseBtn.clearAccentColor();
            }
            expPauseBtn.setMessage(Component.translatable(
                    sync.selectedVillage.expansionPaused ? "gui.mnera.hub.resume_btn" : "gui.mnera.hub.pause_btn"
            ));
        }

        // Aid sub-mode widgets inside Growth tab
        S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
        boolean hasWps = hasSel && !sync.selectedVillage.availableWorkplaces.isEmpty();
        aidProfPrevBtn.visible = t3Aid;
        aidProfPrevBtn.active = hasWps && sync.selectedVillage.availableWorkplaces.size() > 1;
        aidProfNextBtn.visible = t3Aid;
        aidProfNextBtn.active = hasWps && sync.selectedVillage.availableWorkplaces.size() > 1;
        aidSizeBtn.visible = t3Aid;
        if (wp != null) {
            if (aidLargeSize) {
                aidSizeBtn.setMessage(wp.largeUnlocked()
                        ? Component.translatable("gui.mnera.aid.size.large")
                        : Component.translatable("gui.mnera.aid.size.large_locked", wp.minLevelLarge()));
            } else {
                aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.small"));
            }
            aidSizeBtn.setHighlighted(aidLargeSize && wp.largeUnlocked());
        } else {
            aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.small"));
            aidSizeBtn.setHighlighted(false);
        }
        boolean sizeUnlocked = wp != null && (aidLargeSize ? wp.largeUnlocked() : wp.smallUnlocked());
        boolean queueOpen = hasSel && sync.selectedVillage.aidProjects.size() < sync.selectedVillage.maxQueuedAid;
        aidStartBtn.visible = t3Aid;
        aidStartBtn.active = t3Aid && wp != null && sizeUnlocked && !wp.aidLimitReached() && queueOpen
                && hasPowerUpg && !sync.selectedVillage.depopulatedPaused;

        for (int i = 0; i < MAX_AID_ROWS; i++) {
            boolean showCancel = t3Aid && hasSel && i < sync.selectedVillage.aidProjects.size()
                    && sync.selectedVillage.aidProjects.get(i).canCancel();
            aidCancelBtns[i].visible = showCancel;
            aidCancelBtns[i].active = showCancel;
        }

        // Declarative Services tab visibility (accessible even with 0 bound villages!)
        boolean t4 = subTab == SUBTAB_SERVICES;
        if (servicesTabBtn != null) {
            servicesTabBtn.visible = true;
            servicesTabBtn.setHighlighted(t4);
        }
        int svcCount = serviceSync == null ? 0 : serviceSync.services.size();
        if (svcPrevBtn != null) {
            svcPrevBtn.visible = t4 && svcCount > 1;
            svcNextBtn.visible = t4 && svcCount > 1;
        }
        for (int i = 0; i < MAX_SVC_INPUTS; i++) {
            ServiceInput spec = svcInputSpecs[i];
            boolean isChoice = spec != null && (spec.inputType() == ServiceInput.InputType.TOGGLE
                    || spec.inputType() == ServiceInput.InputType.SELECT);
            if (svcInputs[i] != null) {
                svcInputs[i].visible = t4 && spec != null && !isChoice;
                if (!svcInputs[i].visible) {
                    svcInputs[i].setFocus(false);
                }
            }
            if (svcChoiceBtns[i] != null) {
                svcChoiceBtns[i].visible = t4 && spec != null && isChoice;
            }
        }
        for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
            if (svcActionBtns[i] != null) {
                svcActionBtns[i].visible = t4 && svcButtonSpecs[i] != null;
            }
        }
    }

    private void bindTexture() {
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShaderTexture(0, TEXTURE);
    }

    @Override
    protected void renderBg(PoseStack poseStack, float partialTick, int mouseX, int mouseY) {
        bindTexture();
        blit(poseStack, leftPos, topPos, 0, 0, imageWidth, imageHeight);

        // Top segmented LED battery gauge (178,6,58x12): green-cyan (0,216,56x10) or red (0,228,56x10)
        int eu = sync == null ? 0 : sync.batteryEu;
        int maxEu = sync == null ? TriModePowerMath.TERMINAL_MAX_CAPACITY_EU : Math.max(1, sync.maxBatteryEu);
        if (eu > 0) {
            int fillW = Math.min(56, Math.max(1, (eu * 56) / maxEu));
            int spriteV = eu < 2000 ? MneraUiWidgets.PDA_BATTERY_RED_V : MneraUiWidgets.PDA_BATTERY_GREEN_V;
            blit(poseStack, leftPos + 179, topPos + 7, 0, spriteV, fillW, 10);
        }

        if (sync == null || sync.selectedVillage == null) {
            if (subTab == SUBTAB_SERVICES) {
                fill(poseStack, leftPos + 78, topPos + 183, leftPos + 238, topPos + 184, 0xFF1D435C);
                fill(poseStack, leftPos + 78, topPos + 184, leftPos + 238, topPos + 197, 0xFF08121C);
                renderServicesChrome(poseStack);
            }
            return;
        }
        S2CHubSyncPacket v = sync.selectedVillage;

        // Right Tactical Header icons inside framed y=24..40 zone:
        // Biome 10x10 (pdaBiomeU, 236), Weekly Calendar 12x12 (160, 216), Season 12x12 (pdaSeasonU, 216)
        int biomeU = MneraUiWidgets.pdaBiomeU(v.biomeStyleId);
        blit(poseStack, leftPos + 79, topPos + 27, biomeU, MneraUiWidgets.PDA_BIOME_V, 10, 10);
        blit(poseStack, leftPos + 176, topPos + 26, MneraUiWidgets.PDA_CALENDAR_U, MneraUiWidgets.PDA_ICON_V, 12, 12);
        int seasonU = MneraUiWidgets.pdaSeasonU(v.seasonKey);
        if (seasonU >= 0) {
            blit(poseStack, leftPos + 224, topPos + 26, seasonU, MneraUiWidgets.PDA_SEASON_V, 12, 12);
        }

        // Recessed tactical footer bar (78..238, y=183..197)
        fill(poseStack, leftPos + 78, topPos + 183, leftPos + 238, topPos + 184, 0xFF1D435C);
        fill(poseStack, leftPos + 78, topPos + 184, leftPos + 238, topPos + 197, 0xFF08121C);

        // Tab-specific card chrome
        switch (subTab) {
            case 0 -> renderRemoteOrdersChrome(poseStack);
            case 1 -> renderRemoteStockChrome(poseStack);
            case 2 -> renderRemoteCpiChrome(poseStack);
            case 3 -> renderRemoteGrowthChrome(poseStack);
            case SUBTAB_SERVICES -> renderServicesChrome(poseStack);
        }
    }

    private void renderServicesChrome(PoseStack poseStack) {
        // Service selector header strip (78,58,160x12)
        fill(poseStack, leftPos + 78, topPos + 58, leftPos + 238, topPos + 70, 0xFF1D445E);
        fill(poseStack, leftPos + 79, topPos + 59, leftPos + 237, topPos + 69, 0xFF0D2030);
        // Declarative service body panel (78,72,160x109)
        fill(poseStack, leftPos + 78, topPos + 72, leftPos + 238, topPos + 181, 0xFF1B3C55);
        fill(poseStack, leftPos + 79, topPos + 73, leftPos + 237, topPos + 180, 0xFF0A1622);
    }

    private void renderRemoteOrdersChrome(PoseStack poseStack) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int start = orderPage * ORDERS_PER_PAGE;
        for (int i = 0; i < ORDERS_PER_PAGE && start + i < list.size(); i++) {
            S2CHubSyncPacket.OrderDto o = list.get(start + i);
            int cardX = leftPos + 78;
            int cardY = topPos + 72 + i * 22;
            int cardW = 160;
            int cardH = 21;

            int borderCol = o.isVillageBuy() ? 0xFF47361E : 0xFF1B3B54;
            int bgCol = (i % 2 == 0) ? 0xFF0E1D2C : 0xFF0B1825;
            int accentCol = o.isVillageBuy() ? 0xFFF0A43A : 0xFF32D4FF;

            fill(poseStack, cardX, cardY, cardX + cardW, cardY + cardH, borderCol);
            fill(poseStack, cardX + 1, cardY + 1, cardX + cardW - 1, cardY + cardH - 1, bgCol);
            fill(poseStack, cardX, cardY, cardX + 2, cardY + cardH, accentCol);

            // Inline 2px bottom progress bar
            int barX = cardX + 2;
            int barW = cardW - 3;
            int barY = cardY + cardH - 2;
            fill(poseStack, barX, barY, barX + barW, barY + 2, 0xFF071019);
            if (o.totalQty() > 0 && o.fulfilledQty() > 0) {
                int fillW = Math.min(barW, Math.max(2, (barW * o.fulfilledQty()) / o.totalQty()));
                fill(poseStack, barX, barY, barX + fillW, barY + 2, accentCol);
            }

            // 8x8 Biome Specialty & Seasonal gem sprites on Row 1 right side
            boolean hasBiome = o.biomeSpecialty();
            boolean hasSeason = o.seasonalBonus();
            int rightEdge = leftPos + (o.isVillageBuy() ? 182 : 196);
            if (hasBiome || hasSeason) {
                bindTexture();
                int gx = rightEdge;
                if (hasSeason) {
                    gx -= 9;
                    blit(poseStack, gx, cardY + 2, MneraUiWidgets.PDA_TAG_SEASON_U, MneraUiWidgets.PDA_TAG_V, 8, 8);
                }
                if (hasBiome) {
                    gx -= 9;
                    blit(poseStack, gx, cardY + 2, MneraUiWidgets.PDA_TAG_BIOME_U, MneraUiWidgets.PDA_TAG_V, 8, 8);
                }
            }
        }
    }

    private void renderRemoteStockChrome(PoseStack poseStack) {
        // Compact summary header strip (78,58,160x12)
        fill(poseStack, leftPos + 78, topPos + 58, leftPos + 238, topPos + 70, 0xFF1B3B54);
        fill(poseStack, leftPos + 79, topPos + 59, leftPos + 237, topPos + 69, 0xFF0E2030);
        // Inbound box (78,72,160x53)
        fill(poseStack, leftPos + 78, topPos + 72, leftPos + 238, topPos + 125, 0xFF1D415E);
        fill(poseStack, leftPos + 79, topPos + 73, leftPos + 237, topPos + 124, 0xFF0C1A28);
        fill(poseStack, leftPos + 79, topPos + 83, leftPos + 237, topPos + 84, 0xFF17354C);
        // Outbound box (78,127,160x54)
        fill(poseStack, leftPos + 78, topPos + 127, leftPos + 238, topPos + 181, 0xFF473720);
        fill(poseStack, leftPos + 79, topPos + 128, leftPos + 237, topPos + 180, 0xFF0E1B26);
        fill(poseStack, leftPos + 79, topPos + 138, leftPos + 237, topPos + 139, 0xFF342A1B);
    }

    private void renderRemoteCpiChrome(PoseStack poseStack) {
        // KPI header card (78,58,160x24)
        fill(poseStack, leftPos + 78, topPos + 58, leftPos + 238, topPos + 82, 0xFF1D445E);
        fill(poseStack, leftPos + 79, topPos + 59, leftPos + 237, topPos + 81, 0xFF0D1D2D);
        fill(poseStack, leftPos + 81, topPos + 70, leftPos + 235, topPos + 71, 0xFF18364C);
    }

    private void renderRemoteGrowthChrome(PoseStack poseStack) {
        if (!growthAidMode) {
            // Upgrade card (78,72,160x35), Expansion card (78,108,160x41), Telemetry card (78,150,160x31)
            fill(poseStack, leftPos + 78, topPos + 72, leftPos + 238, topPos + 107, 0xFF1B3C55);
            fill(poseStack, leftPos + 79, topPos + 73, leftPos + 237, topPos + 106, 0xFF0C1B29);

            fill(poseStack, leftPos + 78, topPos + 108, leftPos + 238, topPos + 149, 0xFF1B3C55);
            fill(poseStack, leftPos + 79, topPos + 109, leftPos + 237, topPos + 148, 0xFF0C1B29);

            fill(poseStack, leftPos + 78, topPos + 150, leftPos + 238, topPos + 181, 0xFF19354A);
            fill(poseStack, leftPos + 79, topPos + 151, leftPos + 237, topPos + 180, 0xFF0A1622);
        } else {
            // Aid header & picker card (78,72,160x55) + Aid queue card (78,128,160x53)
            fill(poseStack, leftPos + 78, topPos + 72, leftPos + 238, topPos + 127, 0xFF1B3C55);
            fill(poseStack, leftPos + 79, topPos + 73, leftPos + 237, topPos + 126, 0xFF0C1B29);

            fill(poseStack, leftPos + 78, topPos + 128, leftPos + 238, topPos + 181, 0xFF1B3C55);
            fill(poseStack, leftPos + 79, topPos + 129, leftPos + 237, topPos + 180, 0xFF0C1B29);
        }
    }

    @Override
    protected void renderLabels(PoseStack poseStack, int mouseX, int mouseY) {
        MneraUiWidgets.drawFittedStringScaled(
                poseStack, font, title.getString(), titleLabelX, titleLabelY, 108, 0.90F, 0.58F, 0xD8F4FF, true
        );
        if (sync == null && subTab != SUBTAB_SERVICES) {
            return;
        }

        // Left rail clean header: "n/16" centered in y=24..32 (full label on hover!)
        if (sync != null) {
            String countStr = sync.boundVillages.size() + "/16";
            MneraUiWidgets.drawCenteredFittedString(poseStack, font, countStr, 10, 25, 60, 0.85F, 0.60F, 0x5CEEFF);
            if (sync.boundVillages.size() > RAIL_VISIBLE) {
                int curPg = (railOffset / RAIL_VISIBLE) + 1;
                int totPg = (sync.boundVillages.size() + RAIL_VISIBLE - 1) / RAIL_VISIBLE;
                MneraUiWidgets.drawCenteredFittedString(poseStack, font, curPg + "/" + totPg, 27, 173, 26, 0.78F, 0.55F, 0x9CD6EE);
            }
        }

        if (sync == null || sync.selectedVillage == null) {
            if (subTab == SUBTAB_SERVICES) {
                MneraUiWidgets.drawCenteredFittedString(
                        poseStack, font,
                        MneraUiWidgets.translatableOrFallback("gui.mnera.services.header", "Commercial Services").getString(),
                        80, 28, 156, 0.85F, 0.55F, 0x5CEEFF
                );
                renderRemoteServices(poseStack);
                if (!activeFeedback.isEmpty()) {
                    MneraUiWidgets.drawFittedStringScaled(
                            poseStack, font, activeFeedback, 81, 187, 154, 0.76F, 0.48F, 0xFFE27A, false
                    );
                }
                return;
            }
            List<FormattedCharSequence> emptyLines = font.split(Component.translatable("gui.mnera.terminal.no_villages"), 148);
            for (int i = 0; i < Math.min(3, emptyLines.size()); i++) {
                font.draw(poseStack, emptyLines.get(i), 84, 72 + i * 11, 0xFFCC66);
            }
            return;
        }

        S2CHubSyncPacket v = sync.selectedVillage;

        // Right Tactical Header (inside framed y=24..40 zone)
        MneraUiWidgets.drawPillBadge(
                poseStack, font, 91, 24, 21, 9,
                0xFF3C2B0D, 0xFFE0B038,
                "Lv" + v.level, 0xFFE87A
        );
        MneraUiWidgets.drawFittedStringScaled(
                poseStack, font, v.villageName, 114, 25, 60, 0.84F, 0.52F, 0xF2FAFF, true
        );
        String fundsLine = Component.translatable("gui.mnera.hub.village_funds", MneraUiWidgets.compactIc(v.villageBalance)).getString();
        MneraUiWidgets.drawFittedStringScaled(
                poseStack, font, fundsLine, 91, 33, 83, 0.74F, 0.48F, 0x6EF29E, false
        );

        String countdown = MneraUiWidgets.formatRefreshCountdown(liveRefreshRemaining(v));
        MneraUiWidgets.drawFittedStringScaled(
                poseStack, font, countdown, 189, 29, 34, 0.80F, 0.50F, 0xFFE27A, false
        );

        switch (subTab) {
            case 0 -> renderRemoteOrders(poseStack);
            case 1 -> renderRemoteStock(poseStack, v);
            case 2 -> renderRemoteCpi(poseStack, v);
            case 3 -> renderRemoteGrowth(poseStack, v);
            case SUBTAB_SERVICES -> renderRemoteServices(poseStack);
        }

        // Bottom tactical footer (inside y=184..197 strip)
        boolean hasFeedback = !activeFeedback.isEmpty();
        Component footerComp = hasFeedback
                ? activeFeedbackComponent
                : Component.translatable(
                        "gui.mnera.terminal.footer",
                        MneraUiWidgets.compactIc(v.activeBankBalance),
                        TriModePowerMath.TERMINAL_COST_TRADE_EU,
                        TriModePowerMath.TERMINAL_COST_UPGRADE_OR_EXPANSION_EU
                );
        String footer = footerComp.getString();
        if (hasFeedback && font.width(footer) > 260) {
            List<FormattedCharSequence> fbLines = font.split(footerComp, 330);
            poseStack.pushPose();
            poseStack.translate(81.0F, 185.0F, 0.0F);
            poseStack.scale(0.46F, 0.46F, 1.0F);
            for (int i = 0; i < Math.min(2, fbLines.size()); i++) {
                font.draw(poseStack, fbLines.get(i), 0, i * 11, 0xFFE27A);
            }
            poseStack.popPose();
        } else {
            MneraUiWidgets.drawFittedStringScaled(
                    poseStack, font, footer, 81, 187, 154, 0.76F, 0.48F,
                    hasFeedback ? 0xFFE27A : 0x7CEAD0, false
            );
        }
    }

    private void renderRemoteOrders(PoseStack poseStack) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        if (list.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(
                    poseStack, font,
                    Component.translatable("gui.mnera.hub.no_orders").getString(),
                    80, 96, 156, 0.86F, 0.56F, 0xFFAA66
            );
            return;
        }
        int start = orderPage * ORDERS_PER_PAGE;
        for (int i = 0; i < ORDERS_PER_PAGE && start + i < list.size(); i++) {
            S2CHubSyncPacket.OrderDto o = list.get(start + i);
            int cardY = 72 + i * 22;
            int rightEdge = o.isVillageBuy() ? 182 : 196;
            int gemReserve = (o.biomeSpecialty() ? 9 : 0) + (o.seasonalBonus() ? 9 : 0);
            int nameMaxW = Math.max(36, rightEdge - 99 - gemReserve - (gemReserve > 0 ? 2 : 0));

            String name = MneraIds.localizedItemName(o.itemId(), o.enchantSpec());
            int nameCol = o.seasonalBonus() ? 0xFFF08A : (o.biomeSpecialty() ? 0xD8FFE6 : 0xEEF6FF);
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, name, 99, cardY + 2, nameMaxW, 0.80F, 0.52F, nameCol, false);

            String detail = o.fulfilledQty() + "/" + o.totalQty() + " · " + MneraUiWidgets.compactIc(o.unitPrice()) + " UC";
            MneraUiWidgets.drawFittedStringScaled(
                    poseStack, font, detail, 99, cardY + 11, rightEdge - 99, 0.76F, 0.50F, 0x7CF2C4, false
            );
        }
    }

    private void renderRemoteStock(PoseStack poseStack, S2CHubSyncPacket v) {
        String compact = Component.translatable("gui.mnera.terminal.stock_compact", v.inboundUsed, v.outboundUsed).getString();
        MneraUiWidgets.drawCenteredFittedString(poseStack, font, compact, 80, 61, 156, 0.80F, 0.54F, 0x7CF4FF);

        MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                Component.translatable("gui.mnera.hub.zone.inbound").getString(),
                82, 74, 100, 0.80F, 0.56F, 0x7CC2FF, false);
        MneraUiWidgets.drawRightFittedString(poseStack, font,
                Component.translatable("gui.mnera.hub.zone.used", v.inboundUsed).getString(),
                234, 74, 58, 0.74F, 0.50F, 0x90B8D4);
        for (int i = 0; i < Math.min(4, sync.inboundSummary.size()); i++) {
            var e = sync.inboundSummary.get(i);
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, shortItemName(e.itemId()), 82, 86 + i * 9, 114, 0.76F, 0.52F, 0xDDEEFF, false);
            MneraUiWidgets.drawRightFittedString(poseStack, font, "x" + e.count(), 234, 86 + i * 9, 36, 0.76F, 0.52F, 0x7CC2FF);
        }

        MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                Component.translatable("gui.mnera.hub.zone.outbound").getString(),
                82, 129, 100, 0.80F, 0.56F, 0xFFBD6B, false);
        MneraUiWidgets.drawRightFittedString(poseStack, font,
                Component.translatable("gui.mnera.hub.zone.used", v.outboundUsed).getString(),
                234, 129, 58, 0.74F, 0.50F, 0xC8B090);
        for (int i = 0; i < Math.min(4, sync.outboundSummary.size()); i++) {
            var e = sync.outboundSummary.get(i);
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, shortItemName(e.itemId()), 82, 141 + i * 9, 114, 0.76F, 0.52F, 0xFFEECC, false);
            MneraUiWidgets.drawRightFittedString(poseStack, font, "x" + e.count(), 234, 141 + i * 9, 36, 0.76F, 0.52F, 0xFFBD6B);
        }
    }

    private void renderRemoteCpi(PoseStack poseStack, S2CHubSyncPacket v) {
        int col = v.cpi > 1.08 ? 0xFF7A5A : (v.cpi < 0.92 ? 0x5AE2FF : 0x66F298);
        String regimeKey = switch (v.inflationState) {
            case "DEFLATION" -> "gui.mnera.economy.deflation";
            case "STABLE" -> "gui.mnera.economy.stable";
            default -> "gui.mnera.economy.inflation";
        };
        String cpiLine = Component.translatable("gui.mnera.economy.cpi", String.format(Locale.ROOT, "%.2f", v.cpi)).getString()
                + " (" + Component.translatable(regimeKey).getString() + ")";
        MneraUiWidgets.drawFittedStringScaled(poseStack, font, cpiLine, 82, 61, 152, 0.80F, 0.52F, col, false);

        String moneyShort = Component.translatable("gui.mnera.economy.money_short", MneraUiWidgets.compactIc(v.moneySupply)).getString();
        String goodsShort = Component.translatable("gui.mnera.economy.goods_short", MneraUiWidgets.compactIc(Math.round(v.goodsCirculation))).getString();
        MneraUiWidgets.drawFittedStringScaled(poseStack, font, moneyShort, 82, 72, 82, 0.74F, 0.48F, 0xFFE07A, false);
        MneraUiWidgets.drawRightFittedString(poseStack, font, goodsShort, 234, 72, 72, 0.74F, 0.48F, 0x82EED2);

        MneraUiWidgets.drawCpiLineChart(poseStack, font, 78, 85, 160, 96, v.cpiHistory, true);
    }

    private void renderRemoteGrowth(PoseStack poseStack, S2CHubSyncPacket v) {
        if (growthAidMode) {
            renderRemoteAid(poseStack, v);
            return;
        }
        // Upgrade card (78,72,160x35)
        if (v.level >= 10) {
            MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                    Component.translatable("gui.mnera.hub.max_level").getString(), 82, 77, 152, 0.80F, 0.56F, 0x66F298, false);
        } else {
            MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                    Component.translatable("gui.mnera.hub.upgrade_cost", v.nextSinkCost).getString(),
                    82, 74, 152, 0.76F, 0.52F, 0xFFE070, false);
            String req = Component.translatable(
                    "gui.mnera.hub.upgrade_req",
                    v.population + "/" + v.nextMinPop,
                    MneraUiWidgets.compactIc(v.cumulativeVolume) + "/" + MneraUiWidgets.compactIc(v.nextMinVol),
                    MneraUiWidgets.compactIc(v.villageBalance) + "/" + MneraUiWidgets.compactIc(v.nextMinBal)
            ).getString();
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, req, 82, 83, 152, 0.68F, 0.46F, 0xAAD8F2, false);
        }

        // Expansion card (78,108,160x41)
        if (v.hasJob) {
            int pct = v.jobTotal > 0 ? (v.jobPlaced * 100) / v.jobTotal : 0;
            String msg = Component.translatable(
                    "gui.mnera.expansion.building",
                    Component.translatable("project.mnera." + v.jobProjectKey),
                    pct
            ).getString();
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, msg, 82, 116, 152, 0.78F, 0.52F, 0x66F298, false);
        } else if (v.hasExpansion) {
            String proj = Component.translatable(
                    "gui.mnera.expansion.project",
                    Component.translatable("project.mnera." + v.expProjectKey)
            ).getString() + " (" + v.expBudget + " UC)";
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, proj, 82, 110, 152, 0.72F, 0.48F, 0xFFE07A, false);

            int matCount = v.expMaterials.size();
            int splitIdx = matCount <= 2 ? matCount : (matCount + 1) / 2;
            StringBuilder line1 = new StringBuilder();
            StringBuilder line2 = new StringBuilder();
            boolean line1AllMet = true;
            boolean line2AllMet = true;
            for (int i = 0; i < matCount; i++) {
                S2CHubSyncPacket.MatDto m = v.expMaterials.get(i);
                boolean met = m.delivered() >= m.required();
                StringBuilder dst = i < splitIdx ? line1 : line2;
                if (i < splitIdx) {
                    line1AllMet &= met;
                } else {
                    line2AllMet &= met;
                }
                if (dst.length() > 0) {
                    dst.append(" \u00B7 ");
                }
                dst.append(shortItemName(m.itemId()))
                        .append(' ')
                        .append(m.delivered())
                        .append('/')
                        .append(m.required());
            }
            if (line1.length() > 0) {
                MneraUiWidgets.drawFittedStringScaled(
                        poseStack, font, line1.toString(), 82, 118, 152, 0.66F, 0.44F,
                        line1AllMet ? 0x66FF99 : 0xFFCC66, false
                );
            }
            if (line2.length() > 0) {
                MneraUiWidgets.drawFittedStringScaled(
                        poseStack, font, line2.toString(), 82, 126, 152, 0.66F, 0.44F,
                        line2AllMet ? 0x66FF99 : 0xFFCC66, false
                );
            }
        } else {
            MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                    Component.translatable("gui.mnera.expansion.none").getString(), 82, 118, 152, 0.76F, 0.54F, 0x8CA2B8, false);
        }

        // Bottom telemetry card (78,150,160x31)
        String unempLine = Component.translatable(
                "gui.mnera.hub.unemployment", v.unemploymentPct, v.unemployedCount, v.workforceCount
        ).getString();
        if (v.employmentBonusActive) {
            unempLine += "  " + Component.translatable(
                    "gui.mnera.hub.unemployment_bonus", v.qtyBonusPct
            ).getString();
        }
        MneraUiWidgets.drawFittedStringScaled(poseStack, font, unempLine, 82, 153, 152, 0.70F, 0.46F,
                v.employmentBonusActive ? 0x66F298 : 0xFFCC66, false);

        if (!v.nearbyTreraStations.isEmpty()) {
            MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                    Component.translatable("gui.mnera.terminal.trera_nearby", v.nearbyTreraStations.size()).getString(),
                    82, 162, 152, 0.70F, 0.50F, 0x5CEEFF, false);
            String label = TreraSoftBridge.formatStationLabel(v.nearbyTreraStations.get(0));
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, label, 82, 171, 152, 0.68F, 0.46F, 0xAAD8F2, false);
        } else {
            MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                    Component.translatable("gui.mnera.terminal.no_trera").getString(),
                    82, 165, 152, 0.72F, 0.50F, 0x7A93A8, false);
        }
    }

    private void renderRemoteAid(PoseStack poseStack, S2CHubSyncPacket v) {
        MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                Component.translatable("gui.mnera.hub.unemployment", v.unemploymentPct, v.unemployedCount, v.workforceCount).getString(),
                82, 74, 152, 0.74F, 0.50F, v.employmentBonusActive ? 0x66F298 : 0xFFCC66, false);
        String bonusLine = v.employmentBonusActive
                ? Component.translatable("gui.mnera.aid.bonus_active", v.qtyBonusPct).getString()
                : Component.translatable("gui.mnera.aid.bonus_inactive", v.lowUnempThresholdPct).getString();
        MneraUiWidgets.drawFittedStringScaled(poseStack, font, bonusLine,
                82, 82, 152, 0.64F, 0.44F, v.employmentBonusActive ? 0x66FF99 : 0x8CA2B8, false);

        S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
        if (wp != null) {
            String profName = MneraUiWidgets.localizedProfessionName(
                    wp.professionId(), wp.archetypeName(), wp.displayNameFallback()
            );
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, profName, 114, 93, 106, 0.80F, 0.52F, 0xFFE888, false);
            long cost = aidLargeSize ? wp.costLargeUc() : wp.costSmallUc();
            boolean unlocked = aidLargeSize ? wp.largeUnlocked() : wp.smallUnlocked();
            String costGather = Component.translatable("gui.mnera.aid.cost", cost).getString()
                    + " · " + Component.translatable(
                            "gui.mnera.aid.gather_rate",
                            String.format(Locale.ROOT, "%.2f", v.gatherSpeedMult),
                            v.unemployedCount
                    ).getString();
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, costGather,
                    82, 119, 152, 0.64F, 0.44F, unlocked ? 0x82EED2 : 0xFF8866, false);
        }

        MneraUiWidgets.drawFittedStringScaled(poseStack, font,
                Component.translatable("gui.mnera.aid.queue_header", v.aidProjects.size(), v.maxQueuedAid).getString(),
                82, 130, 152, 0.74F, 0.52F, 0x5CEEFF, false);
        if (v.aidProjects.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(poseStack, font,
                    Component.translatable("gui.mnera.aid.queue_empty").getString(),
                    82, 152, 152, 0.78F, 0.54F, 0x8096AA);
            return;
        }
        int rows = Math.min(MAX_AID_ROWS, v.aidProjects.size());
        for (int i = 0; i < rows; i++) {
            S2CHubSyncPacket.AidProjectDto aid = v.aidProjects.get(i);
            int ry = 138 + i * 14;
            int rowW = aid.canCancel() ? 119 : 154;
            GuiComponent.fill(poseStack, 81, ry, 81 + rowW, ry + 13, 0xFF0A1520);
            int fillW = Math.max(0, Math.min(rowW - 2, ((rowW - 2) * aid.progressPct()) / 100));
            int barCol = "BUILDING".equals(aid.statusName())
                    ? 0xFF44DD77
                    : ("NO_SITE".equals(aid.statusName()) ? 0xFFEE6644 : 0xFF44C8EE);
            if (fillW > 0) {
                GuiComponent.fill(poseStack, 82, ry + 11, 82 + fillW, ry + 13, barCol);
            }
            String profName = MneraUiWidgets.localizedProfessionName(
                    aid.professionId(), aid.archetypeName(), aid.displayNameFallback()
            );
            String line = profName + (aid.large() ? " [L] · " : " [S] · ") + MneraUiWidgets.formatAidStatus(aid);
            int col = "NO_SITE".equals(aid.statusName()) ? 0xFF9966 : 0xFFE888;
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, line, 83, ry + 2, rowW - 4, 0.68F, 0.46F, col, false);
        }
    }

    private void renderRemoteServices(PoseStack poseStack) {
        if (serviceSync == null || serviceSync.services.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(
                    poseStack, font,
                    MneraUiWidgets.translatableOrFallback("gui.mnera.services.tab", "Services").getString(),
                    82, 60, 152, 0.80F, 0.54F, 0x5CEEFF
            );
            MneraUiWidgets.drawCenteredFittedString(
                    poseStack, font,
                    MneraUiWidgets.translatableOrFallback(
                            "gui.mnera.services.empty",
                            "No commercial services installed"
                    ).getString(),
                    82, 114, 152, 0.78F, 0.50F, 0x8CA2B8
            );
            return;
        }

        ServicePanelView view = serviceSync.panelView;
        String titleStr = view != null && !view.titleKey().isBlank()
                ? MneraUiWidgets.resolveServiceText(view.titleKey())
                : serviceSync.selectedServiceId;
        int hdrX = serviceSync.services.size() > 1 ? 94 : 82;
        int hdrW = serviceSync.services.size() > 1 ? 128 : 152;
        MneraUiWidgets.drawCenteredFittedString(poseStack, font, titleStr, hdrX, 60, hdrW, 0.80F, 0.52F, 0x7CF4FF);

        if (view == null) {
            return;
        }

        List<ServiceInput> inputs = collectServiceInputs(view);
        List<ServiceButton> buttons = collectServiceButtons(view);
        int btnCount = Math.min(MAX_SVC_BUTTONS, buttons.size());
        int btnRows = btnCount == 0 ? 0 : (btnCount <= 2 ? 1 : 2);
        int btnStartY = btnRows == 2 ? 152 : 166;
        int inputCount = Math.min(MAX_SVC_INPUTS, inputs.size());
        int inputBaseY = (btnRows == 0 ? 178 : (btnStartY - 3)) - inputCount * 14;
        int contentMaxY = inputBaseY - 2;

        int y = 75;
        if (!view.subtitleText().isBlank() && y + 8 <= contentMaxY) {
            MneraUiWidgets.drawFittedStringScaled(poseStack, font, view.subtitleText(), 82, y, 152, 0.70F, 0.46F, 0x9AC4DC, false);
            y += 9;
        }
        if (!view.bannerMessageKey().isBlank() && y + 10 <= contentMaxY) {
            int bg = view.bannerIsError() ? 0xFF3A1418 : 0xFF103326;
            int fg = view.bannerIsError() ? 0xFFFF8A80 : 0xFF72FFB4;
            GuiComponent.fill(poseStack, 81, y, 235, y + 10, bg);
            MneraUiWidgets.drawFittedStringScaled(
                    poseStack, font, MneraUiWidgets.resolveServiceText(view.bannerMessageKey()),
                    83, y + 2, 148, 0.70F, 0.46F, fg & 0xFFFFFF, false
            );
            y += 12;
        }

        // KPI metrics 2-up tiles
        List<ServiceMetric> metrics = collectServiceMetrics(view);
        if (!metrics.isEmpty() && y + 16 <= contentMaxY) {
            int shown = Math.min(4, metrics.size());
            for (int i = 0; i < shown; i++) {
                int col = i % 2;
                int row = i / 2;
                int ty = y + row * 18;
                if (ty + 16 > contentMaxY) {
                    break;
                }
                int tx = 81 + col * 78;
                ServiceMetric m = metrics.get(i);
                GuiComponent.fill(poseStack, tx, ty, tx + 76, ty + 16, 0xFF0E2132);
                MneraUiWidgets.drawFittedStringScaled(
                        poseStack, font, MneraUiWidgets.resolveServiceText(m.labelKey()),
                        tx + 3, ty + 2, 70, 0.64F, 0.44F, 0x8CB8D0, false
                );
                int valCol = MneraUiWidgets.parseRgbHex(m.accentColorHex(), 0xFFE27A);
                MneraUiWidgets.drawFittedStringScaled(
                        poseStack, font, m.valueText(),
                        tx + 3, ty + 9, 70, 0.72F, 0.48F, valCol, false
                );
            }
            y += ((shown + 1) / 2) * 18 + 2;
        }

        // Data rows
        for (ServiceRow r : collectServiceRows(view)) {
            int rowH = r.subtitleText().isBlank() ? 11 : 17;
            if (y + rowH > contentMaxY) {
                break;
            }
            int bg = r.highlight() ? 0xFF132D42 : 0xFF0D1B2A;
            GuiComponent.fill(poseStack, 81, y, 235, y + rowH - 1, bg);
            int badgeW = r.rightBadgeText().isBlank() ? 0 : 44;
            MneraUiWidgets.drawFittedStringScaled(
                    poseStack, font, MneraUiWidgets.resolveServiceText(r.titleKey()),
                    83, y + 2, 148 - badgeW, 0.72F, 0.48F, r.highlight() ? 0xFFE888 : 0xDCEEFF, false
            );
            if (!r.rightBadgeText().isBlank()) {
                MneraUiWidgets.drawRightFittedString(
                        poseStack, font, r.rightBadgeText(), 233, y + 2, 42, 0.70F, 0.46F, 0x6EF29E
                );
            }
            if (!r.subtitleText().isBlank()) {
                MneraUiWidgets.drawFittedStringScaled(
                        poseStack, font, r.subtitleText(), 83, y + 9, 148, 0.62F, 0.44F, 0x8CA8C0, false
                );
            }
            y += rowH;
        }

        // Labels next to text EditBox inputs
        for (int i = 0; i < inputCount; i++) {
            ServiceInput spec = svcInputSpecs[i];
            if (spec != null && svcInputs[i].visible) {
                int iy = inputBaseY + i * 14;
                MneraUiWidgets.drawFittedStringScaled(
                        poseStack, font, MneraUiWidgets.resolveServiceText(spec.labelKey()),
                        81, iy + 2, 49, 0.70F, 0.46F, 0x9CE0F8, false
                );
            }
        }
    }

    private static String shortItemName(String itemId) {
        return MneraIds.localizedItemName(itemId, null);
    }

    @Override
    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        renderBackground(poseStack);
        super.render(poseStack, mouseX, mouseY, partialTick);

        ItemStack hovered = ItemStack.EMPTY;
        List<Component> hoveredTips = null;
        int relX = mouseX - leftPos;
        int relY = mouseY - topPos;

        if (sync != null && sync.selectedVillage != null && subTab == 0) {
            List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
            int start = orderPage * ORDERS_PER_PAGE;
            for (int i = 0; i < ORDERS_PER_PAGE && start + i < list.size(); i++) {
                S2CHubSyncPacket.OrderDto o = list.get(start + i);
                ItemStack icon = MneraIds.createStack(o.itemId(), 1, "", o.enchantSpec());
                int cardY = 72 + i * 22;
                int ix = leftPos + 81;
                int iy = topPos + cardY + 2;
                if (!icon.isEmpty()) {
                    itemRenderer.renderAndDecorateItem(icon, ix, iy);
                    if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                        if (o.isVillageBuy() && o.optionalTag() != null && !o.optionalTag().isEmpty()) {
                            List<Component> lines = new ArrayList<>(getTooltipFromItem(icon));
                            lines.add(Component.translatable("gui.mnera.order.tooltip.accepts_tag", o.optionalTag())
                                    .withStyle(ChatFormatting.GOLD));
                            hoveredTips = lines;
                        } else {
                            hovered = icon;
                        }
                    }
                }
                if (hoveredTips == null && relY >= cardY && relY <= cardY + 14) {
                    int rightEdge = o.isVillageBuy() ? 182 : 196;
                    boolean hasBiome = o.biomeSpecialty();
                    boolean hasSeason = o.seasonalBonus();
                    int gx = rightEdge;
                    if (hasSeason) {
                        gx -= 9;
                        if (relX >= gx && relX <= gx + 8) {
                            hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                    ? "gui.mnera.order.tooltip.season_buy"
                                    : "gui.mnera.order.tooltip.season_sell").withStyle(ChatFormatting.AQUA));
                        }
                    }
                    if (hoveredTips == null && hasBiome) {
                        gx -= 9;
                        if (relX >= gx && relX <= gx + 8) {
                            hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                    ? "gui.mnera.order.tooltip.biome_buy"
                                    : "gui.mnera.order.tooltip.biome_sell").withStyle(ChatFormatting.GREEN));
                        }
                    }
                    if (hoveredTips == null && o.isVillageBuy() && relX >= 219 && relX <= 236) {
                        hoveredTips = List.of(Component.translatable(o.autoFulfill()
                                ? "gui.mnera.hub.auto_fulfill.on"
                                : "gui.mnera.hub.auto_fulfill.off").withStyle(
                                o.autoFulfill() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
                    }
                }
            }
        } else if (sync != null && sync.selectedVillage != null && subTab == 3 && growthAidMode) {
            S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
            if (wp != null) {
                ItemStack wsIcon = MneraIds.createBlockOrItemIcon(wp.workstationBlockId());
                int ix = leftPos + 96;
                int iy = topPos + 89;
                if (!wsIcon.isEmpty()) {
                    itemRenderer.renderAndDecorateItem(wsIcon, ix, iy);
                    if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                        hovered = wsIcon;
                    }
                }
                if (hovered.isEmpty() && wp.aidLimitReached()
                        && relX >= 158 && relX < 236 && relY >= 106 && relY < 118) {
                    hoveredTips = List.of(Component.translatable(
                            "status.mnera.aid.profession_limit",
                            WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION
                    ).withStyle(ChatFormatting.RED));
                }
            }
            if (hoveredTips == null) {
                int rows = Math.min(MAX_AID_ROWS, sync.selectedVillage.aidProjects.size());
                for (int i = 0; i < rows; i++) {
                    S2CHubSyncPacket.AidProjectDto aid = sync.selectedVillage.aidProjects.get(i);
                    int ry = 138 + i * 14;
                    int maxHoverX = aid.canCancel() ? 200 : 235;
                    if (relX >= 81 && relX <= maxHoverX && relY >= ry && relY <= ry + 13) {
                        hoveredTips = MneraUiWidgets.buildAidMaterialsTooltip(aid);
                        break;
                    }
                }
            }
        }

        // Hover tooltips for Left Rail header/cards & Right Tactical Header icons
        if (sync != null && hovered.isEmpty() && hoveredTips == null) {
            if (relX >= 9 && relX <= 70 && relY >= 23 && relY <= 33) {
                hoveredTips = List.of(Component.translatable("gui.mnera.terminal.bound_count", sync.boundVillages.size())
                        .withStyle(ChatFormatting.AQUA));
            } else if (relX >= 10 && relX <= 70 && relY >= 35 && relY < 35 + RAIL_VISIBLE * 16) {
                int row = (relY - 35) / 16;
                int idx = railOffset + row;
                if (idx >= 0 && idx < sync.boundVillages.size()) {
                    S2CTerminalSyncPacket.BoundVillageDto bv = sync.boundVillages.get(idx);
                    hoveredTips = List.of(
                            Component.translatable("gui.mnera.hub.level", bv.level(), bv.name()).withStyle(ChatFormatting.GOLD),
                            Component.translatable("gui.mnera.hub.biome_tooltip",
                                    Component.translatable("biome.mnera." + bv.biomeStyleId())).withStyle(ChatFormatting.AQUA),
                            Component.translatable("gui.mnera.hub.village_funds", MneraUiWidgets.compactIc(bv.balance()))
                                    .withStyle(ChatFormatting.GREEN)
                    );
                }
            } else if (sync.selectedVillage != null && relY >= 24 && relY <= 40) {
                S2CHubSyncPacket v = sync.selectedVillage;
                if (relX >= 78 && relX <= 90) {
                    hoveredTips = List.of(Component.translatable("gui.mnera.hub.biome_tooltip",
                            Component.translatable("biome.mnera." + v.biomeStyleId)).withStyle(ChatFormatting.GOLD));
                } else if (relX >= 175 && relX <= 223) {
                    hoveredTips = List.of(Component.translatable("gui.mnera.hub.refresh_tooltip",
                            MneraUiWidgets.formatRefreshCountdown(liveRefreshRemaining(v))).withStyle(ChatFormatting.YELLOW));
                } else if (relX >= 224 && relX <= 237 && MneraUiWidgets.pdaSeasonU(v.seasonKey) >= 0) {
                    hoveredTips = List.of(Component.translatable("gui.mnera.hub.season_tooltip",
                            Component.translatable("season.mnera." + v.seasonKey)).withStyle(ChatFormatting.AQUA));
                }
            }
        }

        if (subTab == SUBTAB_SERVICES && hoveredTips == null) {
            for (int i = 0; i < MAX_SVC_BUTTONS; i++) {
                ServiceButton spec = svcButtonSpecs[i];
                if (spec != null && svcActionBtns[i] != null && svcActionBtns[i].visible
                        && svcActionBtns[i].isHoveredOrFocused() && !spec.tooltipKey().isBlank()) {
                    hoveredTips = List.of(Component.literal(MneraUiWidgets.resolveServiceText(spec.tooltipKey()))
                            .withStyle(ChatFormatting.AQUA));
                    break;
                }
            }
        }

        if (!hovered.isEmpty()) {
            renderTooltip(poseStack, hovered, mouseX, mouseY);
        } else if (hoveredTips != null && !hoveredTips.isEmpty()) {
            renderComponentTooltip(poseStack, hoveredTips, mouseX, mouseY);
        } else if (sync != null && relX >= 178 && relX <= 236 && relY >= 6 && relY <= 18) {
            renderTooltip(
                    poseStack,
                    Component.translatable("gui.mnera.terminal.battery", sync.batteryEu, sync.maxBatteryEu),
                    mouseX, mouseY
            );
        } else if (sync != null && !activeFeedback.isEmpty()
                && relX >= 78 && relX <= 238 && relY >= 183 && relY <= 197) {
            renderTooltip(poseStack, font.split(activeFeedbackComponent, 220), mouseX, mouseY);
        } else {
            renderTooltip(poseStack, mouseX, mouseY);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (subTab == SUBTAB_SERVICES) {
            for (EditBox box : svcInputs) {
                if (box != null && box.visible && box.isFocused()) {
                    box.keyPressed(keyCode, scanCode, modifiers);
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
