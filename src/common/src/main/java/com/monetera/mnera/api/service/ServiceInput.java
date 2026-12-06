package com.monetera.mnera.api.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Declarative form field rendered inside a {@link ServiceSection} whose user-submitted value is
 * forwarded in {@link ServiceActionRequest#inputs()}.
 *
 * @param fieldId form parameter key
 * @param labelKey localization key for field label
 * @param inputType widget input type
 * @param defaultValue initial value
 * @param placeholderKey localization key for empty placeholder text
 * @param options allowed choices when {@code inputType == InputType.SELECT}
 * @param required whether submission requires a non-blank value
 */
public record ServiceInput(
        String fieldId,
        String labelKey,
        InputType inputType,
        String defaultValue,
        String placeholderKey,
        List<String> options,
        boolean required) {

    /** Supported declarative form control types. */
    public enum InputType {
        TEXT,
        INTEGER,
        CURRENCY_UC,
        SELECT,
        TOGGLE
    }

    public ServiceInput {
        if (fieldId == null || fieldId.isBlank()) {
            throw new IllegalArgumentException("ServiceInput fieldId must not be blank");
        }
        labelKey = labelKey == null ? "" : labelKey;
        inputType = Objects.requireNonNull(inputType, "inputType");
        defaultValue = defaultValue == null ? "" : defaultValue;
        placeholderKey = placeholderKey == null ? "" : placeholderKey;
        options = (options == null || options.isEmpty())
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(options));
    }
}
