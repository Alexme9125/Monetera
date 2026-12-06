package com.monetera.mnera.api.service;

/**
 * Declarative KPI metric tile rendered inside a {@link ServiceSection}.
 *
 * @param id stable metric identifier within its section
 * @param labelKey localization key for metric title
 * @param valueText formatted value string (e.g. {@code "1,250 UC"}, {@code "4.5%"})
 * @param accentColorHex optional RGB hex color (e.g. {@code "#44CC77"}, normalized to {@code ""})
 * @param tooltipKey optional hover tooltip localization key
 */
public record ServiceMetric(
        String id,
        String labelKey,
        String valueText,
        String accentColorHex,
        String tooltipKey) {

    public ServiceMetric {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("ServiceMetric id must not be blank");
        }
        labelKey = labelKey == null ? "" : labelKey;
        valueText = valueText == null ? "" : valueText;
        accentColorHex = accentColorHex == null ? "" : accentColorHex;
        tooltipKey = tooltipKey == null ? "" : tooltipKey;
    }
}
