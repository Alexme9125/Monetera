package com.monetera.mnera.api.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Declarative action button inside a {@link ServiceSection} triggering a server-side
 * {@link ServiceActionRequest} on click.
 *
 * @param actionId action identifier routed to {@link CommercialServiceModule#handleAction}
 * @param labelKey localization key for button text
 * @param style semantic visual style
 * @param enabled whether button is clickable
 * @param tooltipKey optional hover tooltip localization key
 * @param parameters static parameters merged into the resulting {@link ServiceActionRequest}
 */
public record ServiceButton(
        String actionId,
        String labelKey,
        ButtonStyle style,
        boolean enabled,
        String tooltipKey,
        Map<String, String> parameters) {

    /** Visual emphasis categories for declarative service buttons. */
    public enum ButtonStyle {
        PRIMARY,
        SECONDARY,
        SUCCESS,
        DANGER
    }

    public ServiceButton {
        if (actionId == null || actionId.isBlank()) {
            throw new IllegalArgumentException("ServiceButton actionId must not be blank");
        }
        labelKey = labelKey == null ? "" : labelKey;
        style = style == null ? ButtonStyle.PRIMARY : style;
        tooltipKey = tooltipKey == null ? "" : tooltipKey;
        parameters = (parameters == null || parameters.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }
}
