package com.monetera.mnera.forge.network;

import com.monetera.mnera.api.service.ServiceButton;
import com.monetera.mnera.api.service.ServiceInput;
import com.monetera.mnera.api.service.ServiceMetric;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceRow;
import com.monetera.mnera.api.service.ServiceSection;
import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.forge.client.MneraClientHandlers;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * S2C synchronization packet delivering the mounted {@link com.monetera.mnera.api.service.CommercialServiceModule}
 * catalog and declarative {@link ServicePanelView} snapshot to ATM, Communication Terminal, or
 * Cooperation Hub client screens.
 */
public final class S2CServiceSyncPacket {

    /** Lightweight launcher metadata for a mounted commercial service app. */
    public record ServiceBrief(String serviceId, String displayNameKey, String iconItemId) {
    }

    public final ServiceTarget target;
    public final List<ServiceBrief> services;
    public final String selectedServiceId;
    @Nullable
    public final ServicePanelView panelView;
    public final Component feedbackComponent;
    public final boolean feedbackIsError;

    public S2CServiceSyncPacket(
            ServiceTarget target,
            List<ServiceBrief> services,
            String selectedServiceId,
            @Nullable ServicePanelView panelView,
            Component feedbackComponent,
            boolean feedbackIsError
    ) {
        this.target = target == null ? ServiceTarget.ATM : target;
        this.services = services == null ? List.of() : List.copyOf(services);
        this.selectedServiceId = selectedServiceId == null ? "" : selectedServiceId;
        this.panelView = panelView;
        this.feedbackComponent = feedbackComponent == null ? Component.empty() : feedbackComponent;
        this.feedbackIsError = feedbackIsError;
    }

    public static void encode(S2CServiceSyncPacket pkt, FriendlyByteBuf buf) {
        buf.writeEnum(pkt.target);
        buf.writeVarInt(pkt.services.size());
        for (ServiceBrief b : pkt.services) {
            buf.writeUtf(b.serviceId(), 128);
            buf.writeUtf(b.displayNameKey(), 192);
            buf.writeUtf(b.iconItemId(), 128);
        }
        buf.writeUtf(pkt.selectedServiceId, 128);
        buf.writeComponent(pkt.feedbackComponent);
        buf.writeBoolean(pkt.feedbackIsError);

        buf.writeBoolean(pkt.panelView != null);
        if (pkt.panelView != null) {
            encodeView(pkt.panelView, buf);
        }
    }

    public static S2CServiceSyncPacket decode(FriendlyByteBuf buf) {
        ServiceTarget target = buf.readEnum(ServiceTarget.class);
        int svcCount = Math.min(64, Math.max(0, buf.readVarInt()));
        List<ServiceBrief> services = new ArrayList<>(svcCount);
        for (int i = 0; i < svcCount; i++) {
            services.add(new ServiceBrief(buf.readUtf(128), buf.readUtf(192), buf.readUtf(128)));
        }
        String selectedId = buf.readUtf(128);
        Component feedback = buf.readComponent();
        boolean isError = buf.readBoolean();
        ServicePanelView view = buf.readBoolean() ? decodeView(buf) : null;
        return new S2CServiceSyncPacket(target, services, selectedId, view, feedback, isError);
    }

    private static void encodeView(ServicePanelView view, FriendlyByteBuf buf) {
        buf.writeUtf(view.serviceId(), 128);
        buf.writeUtf(view.titleKey(), 192);
        buf.writeUtf(view.subtitleText(), 256);
        buf.writeUtf(view.bannerMessageKey(), 192);
        buf.writeBoolean(view.bannerIsError());

        List<ServiceSection> sections = view.sections();
        buf.writeVarInt(sections.size());
        for (ServiceSection sec : sections) {
            buf.writeUtf(sec.sectionId(), 128);
            buf.writeUtf(sec.titleKey(), 192);

            buf.writeVarInt(sec.metrics().size());
            for (ServiceMetric m : sec.metrics()) {
                buf.writeUtf(m.id(), 128);
                buf.writeUtf(m.labelKey(), 192);
                buf.writeUtf(m.valueText(), 128);
                buf.writeUtf(m.accentColorHex(), 16);
                buf.writeUtf(m.tooltipKey(), 192);
            }

            buf.writeVarInt(sec.rows().size());
            for (ServiceRow r : sec.rows()) {
                buf.writeUtf(r.id(), 128);
                buf.writeUtf(r.titleKey(), 192);
                buf.writeUtf(r.subtitleText(), 256);
                buf.writeUtf(r.rightBadgeText(), 96);
                buf.writeBoolean(r.highlight());
                writeStringMap(r.payload(), buf);
            }

            buf.writeVarInt(sec.inputs().size());
            for (ServiceInput in : sec.inputs()) {
                buf.writeUtf(in.fieldId(), 128);
                buf.writeUtf(in.labelKey(), 192);
                buf.writeEnum(in.inputType());
                buf.writeUtf(in.defaultValue(), 128);
                buf.writeUtf(in.placeholderKey(), 192);
                buf.writeVarInt(in.options().size());
                for (String opt : in.options()) {
                    buf.writeUtf(opt, 128);
                }
                buf.writeBoolean(in.required());
            }

            buf.writeVarInt(sec.buttons().size());
            for (ServiceButton btn : sec.buttons()) {
                buf.writeUtf(btn.actionId(), 128);
                buf.writeUtf(btn.labelKey(), 192);
                buf.writeEnum(btn.style());
                buf.writeBoolean(btn.enabled());
                buf.writeUtf(btn.tooltipKey(), 192);
                writeStringMap(btn.parameters(), buf);
            }
        }
    }

    private static ServicePanelView decodeView(FriendlyByteBuf buf) {
        String serviceId = buf.readUtf(128);
        String titleKey = buf.readUtf(192);
        String subtitle = buf.readUtf(256);
        String bannerKey = buf.readUtf(192);
        boolean bannerErr = buf.readBoolean();

        int secCount = Math.min(32, Math.max(0, buf.readVarInt()));
        List<ServiceSection> sections = new ArrayList<>(secCount);
        for (int s = 0; s < secCount; s++) {
            String secId = buf.readUtf(128);
            String secTitle = buf.readUtf(192);

            int mCount = Math.min(32, Math.max(0, buf.readVarInt()));
            List<ServiceMetric> metrics = new ArrayList<>(mCount);
            for (int i = 0; i < mCount; i++) {
                metrics.add(new ServiceMetric(
                        buf.readUtf(128), buf.readUtf(192), buf.readUtf(128), buf.readUtf(16), buf.readUtf(192)
                ));
            }

            int rCount = Math.min(64, Math.max(0, buf.readVarInt()));
            List<ServiceRow> rows = new ArrayList<>(rCount);
            for (int i = 0; i < rCount; i++) {
                rows.add(new ServiceRow(
                        buf.readUtf(128), buf.readUtf(192), buf.readUtf(256), buf.readUtf(96),
                        buf.readBoolean(), readStringMap(buf)
                ));
            }

            int inCount = Math.min(16, Math.max(0, buf.readVarInt()));
            List<ServiceInput> inputs = new ArrayList<>(inCount);
            for (int i = 0; i < inCount; i++) {
                String fid = buf.readUtf(128);
                String lbl = buf.readUtf(192);
                ServiceInput.InputType type = buf.readEnum(ServiceInput.InputType.class);
                String def = buf.readUtf(128);
                String ph = buf.readUtf(192);
                int optCount = Math.min(32, Math.max(0, buf.readVarInt()));
                List<String> opts = new ArrayList<>(optCount);
                for (int o = 0; o < optCount; o++) {
                    opts.add(buf.readUtf(128));
                }
                boolean req = buf.readBoolean();
                inputs.add(new ServiceInput(fid, lbl, type, def, ph, opts, req));
            }

            int bCount = Math.min(16, Math.max(0, buf.readVarInt()));
            List<ServiceButton> buttons = new ArrayList<>(bCount);
            for (int i = 0; i < bCount; i++) {
                buttons.add(new ServiceButton(
                        buf.readUtf(128),
                        buf.readUtf(192),
                        buf.readEnum(ServiceButton.ButtonStyle.class),
                        buf.readBoolean(),
                        buf.readUtf(192),
                        readStringMap(buf)
                ));
            }

            sections.add(new ServiceSection(secId, secTitle, metrics, rows, inputs, buttons));
        }

        return new ServicePanelView(serviceId, titleKey, subtitle, sections, bannerKey, bannerErr);
    }

    private static void writeStringMap(Map<String, String> map, FriendlyByteBuf buf) {
        buf.writeVarInt(map.size());
        for (Map.Entry<String, String> e : map.entrySet()) {
            buf.writeUtf(e.getKey() == null ? "" : e.getKey(), 128);
            buf.writeUtf(e.getValue() == null ? "" : e.getValue(), 256);
        }
    }

    private static Map<String, String> readStringMap(FriendlyByteBuf buf) {
        int n = Math.min(32, Math.max(0, buf.readVarInt()));
        Map<String, String> map = new LinkedHashMap<>(n);
        for (int i = 0; i < n; i++) {
            map.put(buf.readUtf(128), buf.readUtf(256));
        }
        return map;
    }

    public static void handle(S2CServiceSyncPacket pkt, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MneraClientHandlers.handleServiceSync(pkt));
        ctx.setPacketHandled(true);
    }
}
