package com.monetera.mnera.village;

import static com.monetera.mnera.village.TerminalPanel.*;

import com.monetera.mnera.api.service.ServiceButton;
import com.monetera.mnera.api.service.ServiceInput;
import com.monetera.mnera.api.service.ServiceMetric;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceRow;
import com.monetera.mnera.api.service.ServiceSection;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.village.IndustryPanel.Display;
import com.monetera.mnera.village.TerminalLayout.Box;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Paged commercial service view, including off-page form state scoped to the current service. */
public final class TerminalServices {
    public record Service(String id, String name, String icon) {}
    public record Snapshot(List<Service> catalog, String selected, ServicePanelView view) {
        /** Converts the JSON snapshot on receipt, never during text entry or frame rendering. */
        public static Snapshot read(Map<String, Object> snapshot) {
            var catalog = list(snapshot, "services").stream().map(s ->
                    new Service(value(s, "id"), value(s, "nameKey"), value(s, "iconItemId"))).toList();
            String selected = value(snapshot, "activeServiceId");
            var view = JsonLite.asObject(snapshot.get("activeServiceView"));
            if (view == null || value(view, "serviceId").isBlank()) return new Snapshot(catalog, selected, null);
            List<ServiceSection> sections = new ArrayList<>();
            for (var s : list(view, "sections")) {
                var metrics = list(s, "metrics").stream().map(m -> new ServiceMetric(value(m, "id"),
                        value(m, "labelKey"), value(m, "valueText"), value(m, "accentColorHex"),
                        value(m, "tooltipKey"))).toList();
                var rows = list(s, "rows").stream().map(r -> new ServiceRow(value(r, "id"), value(r, "titleKey"),
                        value(r, "subtitleText"), value(r, "rightBadgeText"), flag(r, "highlight"), Map.of())).toList();
                var inputs = list(s, "inputs").stream().map(i -> new ServiceInput(value(i, "fieldId"),
                        value(i, "labelKey"), ServiceInput.InputType.valueOf(value(i, "inputType")),
                        value(i, "defaultValue"), value(i, "placeholderKey"), JsonLite.getStringList(i, "options"),
                        flag(i, "required"))).toList();
                var buttons = list(s, "buttons").stream().map(b -> {
                    var p = JsonLite.asObject(b.get("parameters"));
                    Map<String, String> params = new LinkedHashMap<>();
                    if (p != null) p.forEach((k, v) -> params.put(k, String.valueOf(v)));
                    return new ServiceButton(value(b, "actionId"), value(b, "labelKey"),
                            ServiceButton.ButtonStyle.valueOf(value(b, "style")), flag(b, "enabled"),
                            value(b, "tooltipKey"), params);
                }).toList();
                sections.add(new ServiceSection(value(s, "sectionId"), value(s, "titleKey"),
                        metrics, rows, inputs, buttons));
            }
            return new Snapshot(catalog, selected, new ServicePanelView(value(view, "serviceId"),
                    value(view, "titleKey"), value(view, "subtitleText"), sections,
                    value(view, "bannerMessageKey"), flag(view, "bannerIsError")));
        }
    }

    private record Info(String key, String subtitle, String badge, String tooltip, int accent) {}
    private Snapshot snapshot = new Snapshot(List.of(), "", null);
    private final List<Info> info = new ArrayList<>();
    private final List<ServiceInput> inputs = new ArrayList<>();
    private final List<ServiceButton> actions = new ArrayList<>();
    private final Map<String, String> values = new LinkedHashMap<>();
    private int index, page, pages = 1;

    String selected() { return snapshot.selected(); }

    void reset() {
        page = 0;
        values.clear();
        snapshot = new Snapshot(List.of(), "", null);
        info.clear();
        actions.clear();
        inputs.clear();
    }

    boolean sync(Snapshot next) {
        if (snapshot.equals(next)) return false;
        boolean different = !snapshot.selected().equals(next.selected());
        if (different) reset();
        boolean catalogChanged = !snapshot.catalog().equals(next.catalog());
        var oldInputs = List.copyOf(inputs);
        var oldActions = List.copyOf(actions);
        int oldCount = info.size();
        snapshot = next;
        index = 0;
        for (int i = 0; i < next.catalog().size(); i++) {
            if (next.catalog().get(i).id().equals(next.selected())) index = i;
        }
        info.clear();
        inputs.clear();
        actions.clear();
        ServicePanelView view = next.view();
        if (view == null) return true;
        if (!view.bannerMessageKey().isBlank()) {
            info.add(new Info(view.bannerMessageKey(), "", "", "", view.bannerIsError() ? RED : GREEN));
        }
        if (!view.subtitleText().isBlank()) info.add(new Info("", view.subtitleText(), "", "", BLUE));
        for (var section : view.sections()) {
            if (!section.titleKey().isBlank()) info.add(new Info(section.titleKey(), "", "", "", CYAN));
            for (var m : section.metrics()) {
                info.add(new Info(m.labelKey(), "", m.valueText(), m.tooltipKey(), accent(m.accentColorHex())));
            }
            for (var r : section.rows()) {
                info.add(new Info(r.titleKey(), r.subtitleText(), r.rightBadgeText(), "", r.highlight() ? GOLD : ICE));
            }
            inputs.addAll(section.inputs());
            actions.addAll(section.buttons());
        }
        for (ServiceInput spec : inputs) {
            String def = spec.defaultValue();
            if (def.isEmpty() && !spec.options().isEmpty()) def = spec.options().get(0);
            if (def.isEmpty() && spec.inputType() == ServiceInput.InputType.TOGGLE) def = "false";
            String id = spec.fieldId();
            if (oldInputs.stream().noneMatch(i -> id.equals(i.fieldId()) && i.inputType() == spec.inputType())
                    || spec.inputType() == ServiceInput.InputType.SELECT && !spec.options().contains(values.get(id))) {
                values.put(id, def);
            }
        }
        return different || catalogChanged || oldCount != info.size() || !oldInputs.equals(inputs) ||
                !oldActions.equals(actions);
    }

    private static int accent(String text) {
        if (text == null || !text.matches("#?[a-fA-F0-9]{6,8}")) return CYAN;
        return 0xFF000000 | (int) Long.parseLong(text.replace("#", ""), 16);
    }

    private int count() { return inputs.size() + actions.size(); }
    private boolean split(TerminalLayout l) {
        return l.body().w() >= 410 && count() > 0 && !info.isEmpty();
    }
    private int perPage(TerminalLayout l) { return Math.max(1, l.list().h() / 26); }

    private Box row(TerminalLayout l, int id, boolean form) {
        boolean split = split(l);
        int offset = id + (form && !split ? info.size() : 0) - page * perPage(l);
        if (offset < 0 || offset >= perPage(l)) return null;
        Box b = split ? l.list().part(form ? 1 : 0, 2, 7) : l.list();
        return b.band(offset, perPage(l), 3);
    }

    void step(Host host, int delta) {
        page = Math.max(0, Math.min(pages - 1, page + delta));
        host.rebuild();
    }

    void controls(Host host, TerminalLayout l) {
        int total = snapshot.catalog().size();
        if (total == 0) return;
        int n = split(l) ? Math.max(info.size(), count()) : info.size() + count();
        pages = Math.max(1, (n + perPage(l) - 1) / perPage(l));
        page = Math.min(page, pages - 1);
        for (int direction : new int[]{-1, 1}) {
            int service = Math.floorMod(index + direction, total);
            int offset = direction < 0 ? 0 : l.toolbar().w() - 26;
            host.addButton(l.toolbar().col(offset, 26), direction < 0 ? "<" : ">", Style.ACTION,
                    total > 1, false, () -> host.selectService(snapshot.catalog().get(service).id()));
            int x = l.footer().w() - (direction < 0 ? 104 : 26);
            host.addButton(l.footer().col(x, 26), direction < 0 ? "<" : ">", Style.ACTION,
                    direction < 0 ? page > 0 : page + 1 < pages, false, () -> step(host, direction));
        }
        for (int i = 0; i < inputs.size(); i++) {
            Box b = row(l, i, true);
            if (b == null) continue;
            ServiceInput field = inputs.get(i);
            String id = field.fieldId(), current = values.get(id);
            String label = host.tr(field.labelKey()) + (field.required() ? " *" : "");
            Box control = b.col(b.w() * 2 / 5, b.w() - b.w() * 2 / 5).inset(2);
            switch (field.inputType()) {
                case SELECT, TOGGLE -> {
                    boolean toggle = field.inputType() == ServiceInput.InputType.TOGGLE;
                    host.addButton(control, current, Style.ACTION, toggle || !field.options().isEmpty(),
                            toggle && Boolean.parseBoolean(current), () -> {
                                List<String> options = field.options();
                                values.put(id, toggle ? Boolean.toString(!Boolean.parseBoolean(current))
                                        : options.get((options.indexOf(current) + 1) % options.size()));
                                host.rebuild();
                            });
                }
                default -> host.addInput(control, field.placeholderKey().isEmpty() ? label : host.tr(field.placeholderKey()),
                        current, field.inputType() != ServiceInput.InputType.TEXT, val -> values.put(id, val));
            }
        }
        for (int i = 0; i < actions.size(); i++) {
            Box b = row(l, inputs.size() + i, true);
            if (b == null) continue;
            ServiceButton action = actions.get(i);
            Style style = switch (action.style()) {
                case DANGER -> Style.DANGER;
                case PRIMARY, SUCCESS -> Style.PRIMARY;
                default -> Style.ACTION;
            };
            host.addButton(b, host.tr(action.labelKey()), style, action.enabled(), false, () -> {
                Map<String, String> payload = new LinkedHashMap<>();
                for (var field : inputs) payload.put(field.fieldId(), values.get(field.fieldId()));
                payload.putAll(action.parameters());
                host.invokeService(snapshot.view().serviceId(), action.actionId(), payload);
            });
        }
    }

    void draw(Display d, TerminalLayout l, BiConsumer<Box, String> tooltip) {
        if (snapshot.catalog().isEmpty()) {
            empty(d, l.content(), d.translate("gui.mnera.services.empty"));
            return;
        }
        Box top = l.toolbar();
        frame(d, top, PALE, BORDER);
        Service s = snapshot.catalog().get(index);
        String key = snapshot.view() != null && !snapshot.view().titleKey().isEmpty()
                ? snapshot.view().titleKey() : s.name();
        if (!s.icon().isBlank()) d.item(s.icon(), top.x() + 32, top.midY() - 8);
        d.text(d.translate(key), top.x() + 52, top.midY() - 4, top.w() - 144, 1F, GOLD);
        d.text((index + 1) + " / " + snapshot.catalog().size(), top.right() - 83, top.midY() - 4, 52, 1F, BLUE);
        for (int i = 0; i < info.size(); i++) {
            Box r = row(l, i, false);
            if (r == null) continue;
            Info line = info.get(i);
            d.rect(r.x(), r.y(), r.w(), r.h(), i % 2 == 0 ? INK : 0xFF112739);
            d.rect(r.x(), r.y(), 2, r.h(), line.accent());
            int labelW = line.badge().isBlank() ? r.w() - 10 : r.w() * 3 / 5;
            String label = line.key().isEmpty() ? line.subtitle() : d.translate(line.key());
            boolean sub = !line.key().isBlank() && !line.subtitle().isBlank();
            d.text(label, r.x() + 6, r.midY() - (sub ? 10 : 4), labelW, 1F, line.accent());
            if (sub) d.text(line.subtitle(), r.x() + 6, r.midY() + 1, r.w() - 12, 0.95F, BLUE);
            if (!line.badge().isEmpty()) d.text(line.badge(), r.x() + labelW + 10, r.midY() - (sub ? 10 : 4),
                    r.w() - labelW - 15, 1F, GOLD);
            if (!line.tooltip().isEmpty()) tooltip.accept(r, d.translate(line.tooltip()));
        }
        for (int i = 0; i < inputs.size(); i++) {
            Box b = row(l, i, true);
            if (b == null) continue;
            ServiceInput f = inputs.get(i);
            d.rect(b.x(), b.y(), b.w(), b.h(), INK);
            d.text(d.translate(f.labelKey()) + (f.required() ? " *" : ""), b.x() + 4, b.midY() - 4,
                    b.w() * 2 / 5 - 7, 1F, ICE);
        }
        for (int i = 0; i < actions.size(); i++) {
            Box b = row(l, inputs.size() + i, true);
            String tip = actions.get(i).tooltipKey();
            if (b != null && !tip.isBlank()) tooltip.accept(b, d.translate(tip));
        }
        Box footer = l.footer();
        d.text(d.translate(HUB + "page", page + 1, pages), footer.x() + 2, footer.midY() - 4, footer.w() - 115, 1F, BLUE);
        d.text((page + 1) + "/" + pages, footer.right() - 68, footer.midY() - 4, 38, 1F, BLUE);
    }
}
