package com.monetera.mnera.api.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java declarative UI view snapshot returned by {@link CommercialServiceModule#renderView}
 * and serialized cleanly over network packets to ATM, Communication Terminal, or Cooperation Hub
 * client screens without requiring addon-specific client screen code.
 *
 * @param serviceId owning service module ID
 * @param titleKey localization key for panel title
 * @param subtitleText optional header subtitle
 * @param sections ordered declarative sections
 * @param bannerMessageKey optional status banner localization key
 * @param bannerIsError {@code true} if status banner represents an error/warning
 */
public record ServicePanelView(
        String serviceId,
        String titleKey,
        String subtitleText,
        List<ServiceSection> sections,
        String bannerMessageKey,
        boolean bannerIsError) {

    public ServicePanelView {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("ServicePanelView serviceId must not be blank");
        }
        titleKey = titleKey == null ? "" : titleKey;
        subtitleText = subtitleText == null ? "" : subtitleText;
        sections = sections == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(sections));
        bannerMessageKey = bannerMessageKey == null ? "" : bannerMessageKey;
    }
}
