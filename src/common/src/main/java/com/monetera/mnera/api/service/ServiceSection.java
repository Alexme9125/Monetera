package com.monetera.mnera.api.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Logical panel section grouping metrics, data rows, form inputs, and action buttons inside a
 * {@link ServicePanelView}.
 *
 * @param sectionId stable section identifier
 * @param titleKey localization key for section header
 * @param metrics KPI tiles
 * @param rows list/table rows
 * @param inputs form fields
 * @param buttons action buttons
 */
public record ServiceSection(
        String sectionId,
        String titleKey,
        List<ServiceMetric> metrics,
        List<ServiceRow> rows,
        List<ServiceInput> inputs,
        List<ServiceButton> buttons) {

    public ServiceSection {
        if (sectionId == null || sectionId.isBlank()) {
            throw new IllegalArgumentException("ServiceSection sectionId must not be blank");
        }
        titleKey = titleKey == null ? "" : titleKey;
        metrics = metrics == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(metrics));
        rows = rows == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(rows));
        inputs = inputs == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(inputs));
        buttons = buttons == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(buttons));
    }
}
