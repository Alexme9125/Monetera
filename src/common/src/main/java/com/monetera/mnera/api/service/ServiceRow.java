package com.monetera.mnera.api.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Declarative list/table row displayed inside a {@link ServiceSection} (e.g. active loan,
 * insurance policy, bond position, auction lot, or freight contract).
 *
 * @param id stable row identifier
 * @param titleKey localization key or literal display title
 * @param subtitleText secondary detail line
 * @param rightBadgeText right-aligned status or value badge
 * @param highlight whether to render with emphasized visual framing
 * @param payload optional string key-value metadata carried back when selecting this row
 */
public record ServiceRow(
        String id,
        String titleKey,
        String subtitleText,
        String rightBadgeText,
        boolean highlight,
        Map<String, String> payload) {

    public ServiceRow {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("ServiceRow id must not be blank");
        }
        titleKey = titleKey == null ? "" : titleKey;
        subtitleText = subtitleText == null ? "" : subtitleText;
        rightBadgeText = rightBadgeText == null ? "" : rightBadgeText;
        payload = (payload == null || payload.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }
}
