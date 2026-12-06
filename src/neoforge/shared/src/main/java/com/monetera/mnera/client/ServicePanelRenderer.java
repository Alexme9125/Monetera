package com.monetera.mnera.client;

import com.monetera.mnera.core.JsonLite;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/**
 * Version-neutral declarative UI renderer for {@link com.monetera.mnera.api.service.ServicePanelView}
 * snapshots inside {@link AtmMachineScreen} and {@link CommTerminalScreen} across NeoForge 1.21.1,
 * 26.1.2, and 26.2.
 *
 * <p>Renders service switcher controls, status banners, KPI metric tiles, data rows, text/numeric
 * {@link EditBox} fields, toggle/select controls, and styled action buttons dispatching
 * {@code SELECT_SERVICE} / {@code SERVICE_ACTION} payloads without requiring addon client screens.
 */
public final class ServicePanelRenderer {

    private record HitBox(int x, int y, int w, int h, Runnable onClick) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private record TooltipBox(int x, int y, int w, int h, String tooltipKey) {
        boolean contains(int px, int py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private final Map<String, String> fieldValues = new LinkedHashMap<>();
    private final Map<String, EditBox> textBoxes = new LinkedHashMap<>();
    private final List<HitBox> hitBoxes = new ArrayList<>();
    private final List<TooltipBox> tooltipBoxes = new ArrayList<>();
    private String lastInputSchemaSignature = "";

    /** Clears active EditBox bindings (call when screen rebuilds widgets). */
    public void clearWidgets() {
        syncFromTextBoxes();
        textBoxes.clear();
        hitBoxes.clear();
        tooltipBoxes.clear();
        lastInputSchemaSignature = "";
    }

    /**
     * Returns {@code true} if the server snapshot's active service or input field list changed
     * compared to the currently instantiated {@link EditBox} widgets.
     */
    public boolean needsWidgetRebuild(Map<String, Object> snapshot) {
        String sig = computeInputSchemaSignature(snapshot);
        return !sig.equals(lastInputSchemaSignature);
    }

    /**
     * Instantiates {@link EditBox} widgets for all {@code TEXT}/{@code INTEGER}/{@code CURRENCY_UC}
     * inputs in the active {@code activeServiceView} inside {@code (panelX, panelY, width, height)}.
     */
    public void buildInputWidgets(
            Map<String, Object> snapshot,
            Font font,
            int leftPos,
            int topPos,
            int panelX,
            int panelY,
            int panelW,
            int panelH,
            boolean compact,
            Consumer<EditBox> registerEditBox
    ) {
        syncFromTextBoxes();
        textBoxes.clear();
        lastInputSchemaSignature = computeInputSchemaSignature(snapshot);

        Map<String, Object> view = JsonLite.asObject(snapshot.get("activeServiceView"));
        if (view == null) {
            return;
        }
        String activeId = JsonLite.getString(view, "serviceId", "");
        List<Map<String, Object>> textInputs = collectTextInputs(view);
        if (textInputs.isEmpty()) {
            return;
        }

        // Reserve bottom area above action buttons for text/number EditBoxes cleanly
        int btnRowH = compact ? 13 : 15;
        int inputRowH = compact ? 12 : 14;
        int maxShown = compact ? Math.min(1, textInputs.size()) : Math.min(2, textInputs.size());
        int startY = panelY + panelH - btnRowH - maxShown * (inputRowH + 2) - 2;

        for (int i = 0; i < maxShown; i++) {
            Map<String, Object> inp = textInputs.get(i);
            String fieldId = JsonLite.getString(inp, "fieldId", "");
            if (fieldId.isBlank()) {
                continue;
            }
            String key = activeId + "|" + fieldId;
            String defVal = JsonLite.getString(inp, "defaultValue", "");
            String curVal = fieldValues.computeIfAbsent(key, ignored -> defVal);
            String placeholderKey = JsonLite.getString(inp, "placeholderKey", "");
            String labelKey = JsonLite.getString(inp, "labelKey", fieldId);
            Component hintComp = !placeholderKey.isBlank()
                    ? Component.translatable(placeholderKey)
                    : Component.translatable(labelKey);

            int boxX = compact ? panelX + 1 : panelX + 54;
            int boxW = compact ? Math.max(24, panelW - 2) : Math.max(40, panelW - 56);
            int boxY = startY + i * (inputRowH + 2);

            EditBox box = new EditBox(font, leftPos + boxX, topPos + boxY, boxW, inputRowH, hintComp);
            box.setMaxLength(48);
            box.setValue(curVal);
            String inputType = JsonLite.getString(inp, "inputType", "TEXT");
            boolean numericOnly = "INTEGER".equals(inputType) || "CURRENCY_UC".equals(inputType);
            box.setResponder(val -> {
                if (numericOnly && val != null && !val.matches("-?[0-9]*")) {
                    String cleaned = val.replaceAll("[^0-9-]", "");
                    if (!cleaned.equals(val)) {
                        box.setValue(cleaned);
                        fieldValues.put(key, cleaned);
                        return;
                    }
                }
                fieldValues.put(key, val == null ? "" : val);
            });
            textBoxes.put(fieldId, box);
            registerEditBox.accept(box);
        }
    }

    /**
     * Paints the declarative Services panel inside {@code (x, y, w, h)} (panel-local coordinates)
     * and records interactive hitboxes and hover tooltips for this frame.
     */
    public void paint(
            ScreenCanvas canvas,
            Map<String, Object> snapshot,
            int x,
            int y,
            int w,
            int h,
            int pmx,
            int pmy,
            boolean compact,
            BiConsumer<String, Map<String, Object>> actionSender
    ) {
        hitBoxes.clear();
        tooltipBoxes.clear();

        List<Map<String, Object>> services = extractMapList(snapshot.get("services"));
        String activeId = JsonLite.getString(snapshot, "activeServiceId", "");
        Map<String, Object> view = JsonLite.asObject(snapshot.get("activeServiceView"));

        if (services.isEmpty()) {
            canvas.fill(x, y, x + w, y + h, 0xFF0A1624);
            canvas.outline(x, y, w, h, 0xFF1E3E5A);
            MneraTheme.drawCenteredFitString(
                    canvas,
                    Component.translatable("gui.mnera.services.empty").getString(),
                    x + 3, y + 4, w - 6, h - 8, compact ? 0.48F : 0.60F, MneraTheme.MUTED_TEXT
            );
            return;
        }

        int curIdx = 0;
        for (int i = 0; i < services.size(); i++) {
            if (activeId.equalsIgnoreCase(JsonLite.getString(services.get(i), "id", ""))) {
                curIdx = i;
                break;
            }
        }
        Map<String, Object> activeMeta = services.get(curIdx);
        String resolvedId = JsonLite.getString(activeMeta, "id", activeId);

        // 1. Service switcher header bar
        int hdrH = compact ? 11 : 14;
        canvas.fill(x, y, x + w, y + hdrH, 0xFF0F2438);
        canvas.outline(x, y, w, hdrH, 0xFF2B6082);

        int arrowW = compact ? 10 : 14;
        if (services.size() > 1) {
            final int prevIdx = (curIdx - 1 + services.size()) % services.size();
            final int nextIdx = (curIdx + 1) % services.size();
            String prevId = JsonLite.getString(services.get(prevIdx), "id", "");
            String nextId = JsonLite.getString(services.get(nextIdx), "id", "");

            boolean hoverPrev = pmx >= x && pmx < x + arrowW && pmy >= y && pmy < y + hdrH;
            boolean hoverNext = pmx >= x + w - arrowW && pmx < x + w && pmy >= y && pmy < y + hdrH;
            MneraTheme.drawBevelButtonBox(canvas, x, y, arrowW, hdrH, MneraTheme.ButtonStyle.PDA_ACTION, true, hoverPrev, "<");
            MneraTheme.drawBevelButtonBox(canvas, x + w - arrowW, y, arrowW, hdrH, MneraTheme.ButtonStyle.PDA_ACTION, true, hoverNext, ">");
            hitBoxes.add(new HitBox(x, y, arrowW, hdrH, () ->
                    actionSender.accept("SELECT_SERVICE", Map.of("serviceId", prevId))));
            hitBoxes.add(new HitBox(x + w - arrowW, y, arrowW, hdrH, () ->
                    actionSender.accept("SELECT_SERVICE", Map.of("serviceId", nextId))));
        }

        String titleKey = view != null && !JsonLite.getString(view, "titleKey", "").isBlank()
                ? JsonLite.getString(view, "titleKey", "")
                : JsonLite.getString(activeMeta, "nameKey", resolvedId);
        String titleText = localizeOrLiteral(titleKey);
        if (services.size() > 1) {
            titleText = titleText + " (" + (curIdx + 1) + "/" + services.size() + ")";
        }
        int titleX = services.size() > 1 ? (x + arrowW + 2) : (x + 3);
        int titleW = services.size() > 1 ? Math.max(20, w - arrowW * 2 - 4) : (w - 6);
        MneraTheme.drawCenteredFitString(canvas, titleText, titleX, y, titleW, hdrH, compact ? 0.48F : 0.58F, MneraTheme.GOLD_TEXT);

        if (view == null) {
            return;
        }

        // Compute bottom reserved band for EditBoxes and action buttons
        List<Map<String, Object>> allButtons = collectButtons(view);
        List<Map<String, Object>> textInputs = collectTextInputs(view);
        int btnRowH = compact ? 13 : 15;
        int inputRowH = compact ? 12 : 14;
        int shownTextInputs = compact ? Math.min(1, textInputs.size()) : Math.min(2, textInputs.size());
        int buttonsTop = allButtons.isEmpty() ? (y + h) : (y + h - btnRowH);
        int inputsTop = shownTextInputs == 0 ? buttonsTop : (buttonsTop - shownTextInputs * (inputRowH + 2) - 2);

        // Paint labels next to non-compact EditBoxes
        if (!compact && shownTextInputs > 0) {
            for (int i = 0; i < shownTextInputs; i++) {
                Map<String, Object> inp = textInputs.get(i);
                String lbl = localizeOrLiteral(JsonLite.getString(inp, "labelKey", JsonLite.getString(inp, "fieldId", "")));
                int iy = inputsTop + i * (inputRowH + 2) + 3;
                MneraTheme.drawFitString(canvas, lbl, x + 2, iy, 50, 0.52F, 0xFFBCE6FA);
            }
        }

        int cursorY = y + hdrH + 2;
        int bodyBottom = inputsTop - 1;

        // 2. Optional banner message
        String bannerKey = JsonLite.getString(view, "bannerMessageKey", "");
        if (!bannerKey.isBlank() && cursorY + 10 <= bodyBottom) {
            boolean err = JsonLite.getBoolean(view, "bannerIsError", false);
            int banH = compact ? 9 : 11;
            canvas.fill(x, cursorY, x + w, cursorY + banH, err ? 0xFF331515 : 0xFF102E21);
            canvas.outline(x, cursorY, w, banH, err ? 0xFFC44242 : 0xFF2EA866);
            MneraTheme.drawFitString(
                    canvas, localizeOrLiteral(bannerKey), x + 2, cursorY + 1, w - 4,
                    compact ? 0.44F : 0.52F, err ? 0xFFFF9A9A : 0xFF8CFFBE
            );
            cursorY += banH + 2;
        }

        // 3. Subtitle if present and room permits
        String subtitle = JsonLite.getString(view, "subtitleText", "");
        if (!subtitle.isBlank() && !compact && cursorY + 9 <= bodyBottom) {
            MneraTheme.drawFitString(canvas, subtitle, x + 2, cursorY, w - 4, 0.50F, 0xFF9AC5E0);
            cursorY += 9;
        }

        // 4. Sections (metrics, rows, non-text inputs)
        List<Map<String, Object>> sections = extractMapList(view.get("sections"));
        for (Map<String, Object> sec : sections) {
            if (cursorY + 9 > bodyBottom) {
                break;
            }
            String secTitleKey = JsonLite.getString(sec, "titleKey", "");
            if (!secTitleKey.isBlank() && !compact && cursorY + 9 <= bodyBottom) {
                MneraTheme.drawFitString(canvas, localizeOrLiteral(secTitleKey), x + 2, cursorY, w - 4, 0.52F, MneraTheme.CYAN_TEXT);
                cursorY += 9;
            }

            // Metrics grid (up to 3 tiles per row in full mode, 2 in compact mode)
            List<Map<String, Object>> metrics = extractMapList(sec.get("metrics"));
            if (!metrics.isEmpty() && cursorY + (compact ? 14 : 18) <= bodyBottom) {
                int cols = compact ? Math.min(2, metrics.size()) : Math.min(3, metrics.size());
                int tileH = compact ? 14 : 18;
                int gap = 2;
                int tileW = (w - gap * (cols - 1)) / cols;
                for (int i = 0; i < cols; i++) {
                    Map<String, Object> m = metrics.get(i);
                    int tx = x + i * (tileW + gap);
                    int accent = parseHexColor(JsonLite.getString(m, "accentColorHex", ""), 0xFF42D6FF);
                    canvas.fill(tx, cursorY, tx + tileW, cursorY + tileH, 0xFF0A1826);
                    canvas.outline(tx, cursorY, tileW, tileH, 0xFF224666);
                    canvas.fill(tx, cursorY + 1, tx + 2, cursorY + tileH - 1, accent);
                    String lbl = localizeOrLiteral(JsonLite.getString(m, "labelKey", ""));
                    String val = JsonLite.getString(m, "valueText", "");
                    MneraTheme.drawFitString(canvas, lbl, tx + 4, cursorY + 1, tileW - 6, compact ? 0.40F : 0.48F, 0xFF9CB8D0);
                    MneraTheme.drawFitString(canvas, val, tx + 4, cursorY + (compact ? 7 : 9), tileW - 6, compact ? 0.44F : 0.54F, accent);
                    String tipKey = JsonLite.getString(m, "tooltipKey", "");
                    if (!tipKey.isBlank()) {
                        tooltipBoxes.add(new TooltipBox(tx, cursorY, tileW, tileH, tipKey));
                    }
                }
                cursorY += tileH + 2;
            }

            // Interactive SELECT / TOGGLE inputs rendered inline
            List<Map<String, Object>> inputs = extractMapList(sec.get("inputs"));
            for (Map<String, Object> inp : inputs) {
                String type = JsonLite.getString(inp, "inputType", "TEXT");
                if (!"SELECT".equals(type) && !"TOGGLE".equals(type)) {
                    continue;
                }
                int rowH = compact ? 11 : 13;
                if (cursorY + rowH > bodyBottom) {
                    break;
                }
                String fieldId = JsonLite.getString(inp, "fieldId", "");
                String key = resolvedId + "|" + fieldId;
                String defVal = JsonLite.getString(inp, "defaultValue", "TOGGLE".equals(type) ? "false" : "");
                String cur = fieldValues.computeIfAbsent(key, ignored -> defVal);
                String lbl = localizeOrLiteral(JsonLite.getString(inp, "labelKey", fieldId));
                List<String> opts = JsonLite.getStringList(inp, "options");

                boolean hover = pmx >= x && pmx < x + w && pmy >= cursorY && pmy < cursorY + rowH;
                canvas.fill(x, cursorY, x + w, cursorY + rowH, hover ? 0xFF15344E : 0xFF0D2032);
                canvas.outline(x, cursorY, w, rowH, hover ? 0xFF42D6FF : 0xFF244969);
                MneraTheme.drawFitString(canvas, lbl, x + 3, cursorY + 2, w / 2, compact ? 0.44F : 0.52F, MneraTheme.ICE_WHITE);
                MneraTheme.drawRightFitString(canvas, cur, x + w - 3, cursorY + 2, w / 2 - 4, compact ? 0.44F : 0.52F, MneraTheme.GOLD_TEXT);

                hitBoxes.add(new HitBox(x, cursorY, w, rowH, () -> {
                    if ("TOGGLE".equals(type)) {
                        boolean on = "true".equalsIgnoreCase(fieldValues.getOrDefault(key, defVal));
                        fieldValues.put(key, on ? "false" : "true");
                    } else if (!opts.isEmpty()) {
                        String nowVal = fieldValues.getOrDefault(key, defVal);
                        int nextI = (Math.max(0, opts.indexOf(nowVal)) + 1) % opts.size();
                        fieldValues.put(key, opts.get(nextI));
                    }
                }));
                cursorY += rowH + 2;
            }

            // Rows list
            List<Map<String, Object>> rows = extractMapList(sec.get("rows"));
            for (Map<String, Object> r : rows) {
                int rowH = compact ? 11 : 17;
                if (cursorY + rowH > bodyBottom) {
                    break;
                }
                boolean hilite = JsonLite.getBoolean(r, "highlight", false);
                canvas.fill(x, cursorY, x + w, cursorY + rowH, hilite ? 0xFF132D42 : 0xFF0B1825);
                canvas.outline(x, cursorY, w, rowH, hilite ? 0xFF42D6FF : 0xFF1F3E58);
                String rowTitle = localizeOrLiteral(JsonLite.getString(r, "titleKey", ""));
                String rowSub = JsonLite.getString(r, "subtitleText", "");
                String badge = JsonLite.getString(r, "rightBadgeText", "");
                int badgeW = badge.isBlank() ? 0 : Math.min(w / 2, Math.max(20, w / 3));
                MneraTheme.drawFitString(
                        canvas, rowTitle, x + 3, cursorY + (compact ? 2 : 2),
                        Math.max(16, w - badgeW - 6), compact ? 0.44F : 0.54F, MneraTheme.ICE_WHITE
                );
                if (!badge.isBlank()) {
                    MneraTheme.drawRightFitString(
                            canvas, badge, x + w - 3, cursorY + (compact ? 2 : 2),
                            badgeW, compact ? 0.44F : 0.54F, MneraTheme.GOLD_TEXT
                    );
                }
                if (!compact && !rowSub.isBlank()) {
                    MneraTheme.drawFitString(canvas, rowSub, x + 3, cursorY + 9, w - 6, 0.48F, 0xFF94B4CC);
                }
                cursorY += rowH + 2;
            }
        }

        // 5. Action buttons along bottom band
        if (!allButtons.isEmpty()) {
            int maxBtns = compact ? Math.min(2, allButtons.size()) : Math.min(3, allButtons.size());
            int gap = 2;
            int btnW = (w - gap * (maxBtns - 1)) / maxBtns;
            for (int i = 0; i < maxBtns; i++) {
                Map<String, Object> btn = allButtons.get(i);
                int bx = x + i * (btnW + gap);
                int by = buttonsTop;
                String actionId = JsonLite.getString(btn, "actionId", "");
                String lbl = localizeOrLiteral(JsonLite.getString(btn, "labelKey", actionId));
                boolean enabled = JsonLite.getBoolean(btn, "enabled", true);
                MneraTheme.ButtonStyle style = mapButtonStyle(JsonLite.getString(btn, "style", "PRIMARY"));
                boolean hover = enabled && pmx >= bx && pmx < bx + btnW && pmy >= by && pmy < by + btnRowH;

                MneraTheme.drawBevelButtonBox(canvas, bx, by, btnW, btnRowH, style, enabled, hover, lbl);

                String tipKey = JsonLite.getString(btn, "tooltipKey", "");
                if (!tipKey.isBlank()) {
                    tooltipBoxes.add(new TooltipBox(bx, by, btnW, btnRowH, tipKey));
                }
                if (enabled && !actionId.isBlank()) {
                    Map<String, Object> staticParams = JsonLite.asObject(btn.get("parameters"));
                    hitBoxes.add(new HitBox(bx, by, btnW, btnRowH, () -> {
                        syncFromTextBoxes();
                        Map<String, Object> mergedInputs = new LinkedHashMap<>();
                        if (staticParams != null) {
                            for (Map.Entry<String, Object> e : staticParams.entrySet()) {
                                if (e.getKey() != null && e.getValue() != null) {
                                    mergedInputs.put(e.getKey(), String.valueOf(e.getValue()));
                                }
                            }
                        }
                        String prefix = resolvedId + "|";
                        for (Map.Entry<String, String> e : fieldValues.entrySet()) {
                            if (e.getKey().startsWith(prefix)) {
                                mergedInputs.put(e.getKey().substring(prefix.length()), e.getValue());
                            }
                        }
                        Map<String, Object> payload = new LinkedHashMap<>();
                        payload.put("serviceId", resolvedId);
                        payload.put("actionId", actionId);
                        payload.put("inputs", mergedInputs);
                        actionSender.accept("SERVICE_ACTION", payload);
                    }));
                }
            }
        }
    }

    /** Handles a left-click in panel-local coordinates inside the Services tab. */
    public boolean handleClick(double pmx, double pmy) {
        for (HitBox hb : hitBoxes) {
            if (hb.contains(pmx, pmy)) {
                hb.onClick().run();
                return true;
            }
        }
        return false;
    }

    /** Renders hover tooltips for service metrics and buttons if pointer hovers a registered rect. */
    public boolean paintTooltips(ScreenCanvas canvas, int pmx, int pmy, int mouseX, int mouseY) {
        for (TooltipBox tb : tooltipBoxes) {
            if (tb.contains(pmx, pmy)) {
                canvas.drawTooltip(List.of(Component.translatable(tb.tooltipKey())), mouseX, mouseY);
                return true;
            }
        }
        return false;
    }

    private void syncFromTextBoxes() {
        for (Map.Entry<String, EditBox> e : textBoxes.entrySet()) {
            // Responders already update fieldValues; also guard against direct programmatic value changes
            String fieldId = e.getKey();
            String val = e.getValue().getValue();
            for (String k : new ArrayList<>(fieldValues.keySet())) {
                if (k.endsWith("|" + fieldId)) {
                    fieldValues.put(k, val);
                }
            }
        }
    }

    private static String computeInputSchemaSignature(Map<String, Object> snapshot) {
        if (snapshot == null) {
            return "";
        }
        Map<String, Object> view = JsonLite.asObject(snapshot.get("activeServiceView"));
        if (view == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(JsonLite.getString(view, "serviceId", ""));
        for (Map<String, Object> inp : collectTextInputs(view)) {
            sb.append('|').append(JsonLite.getString(inp, "fieldId", ""))
              .append(':').append(JsonLite.getString(inp, "inputType", ""));
        }
        return sb.toString();
    }

    private static List<Map<String, Object>> collectTextInputs(Map<String, Object> view) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> sec : extractMapList(view.get("sections"))) {
            for (Map<String, Object> inp : extractMapList(sec.get("inputs"))) {
                String type = JsonLite.getString(inp, "inputType", "TEXT");
                if ("TEXT".equals(type) || "INTEGER".equals(type) || "CURRENCY_UC".equals(type)) {
                    out.add(inp);
                }
            }
        }
        return out;
    }

    private static List<Map<String, Object>> collectButtons(Map<String, Object> view) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> sec : extractMapList(view.get("sections"))) {
            out.addAll(extractMapList(sec.get("buttons")));
        }
        return out;
    }

    private static List<Map<String, Object>> extractMapList(Object raw) {
        List<Object> arr = JsonLite.asArray(raw);
        if (arr == null || arr.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>(arr.size());
        for (Object elem : arr) {
            Map<String, Object> m = JsonLite.asObject(elem);
            if (m != null) {
                out.add(m);
            }
        }
        return out;
    }

    private static MneraTheme.ButtonStyle mapButtonStyle(String raw) {
        return switch (raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT)) {
            case "DANGER" -> MneraTheme.ButtonStyle.PDA_DANGER;
            case "SUCCESS" -> MneraTheme.ButtonStyle.PDA_BUY;
            case "SECONDARY" -> MneraTheme.ButtonStyle.PDA_ACTION;
            default -> MneraTheme.ButtonStyle.PDA_PRIMARY;
        };
    }

    private static String localizeOrLiteral(String keyOrText) {
        if (keyOrText == null || keyOrText.isBlank()) {
            return "";
        }
        return Component.translatable(keyOrText).getString();
    }

    private static int parseHexColor(String hex, int fallbackArgb) {
        if (hex == null || hex.isBlank()) {
            return fallbackArgb;
        }
        String clean = hex.trim();
        if (clean.startsWith("#")) {
            clean = clean.substring(1);
        }
        try {
            if (clean.length() == 6) {
                return 0xFF000000 | Integer.parseInt(clean, 16);
            }
            if (clean.length() == 8) {
                return (int) Long.parseLong(clean, 16);
            }
        } catch (NumberFormatException ignored) {
            // Fall through
        }
        return fallbackArgb;
    }
}
