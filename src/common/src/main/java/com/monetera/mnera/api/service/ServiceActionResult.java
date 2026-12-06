package com.monetera.mnera.api.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Structured outcome returned by {@link CommercialServiceModule#handleAction}.
 *
 * @param success whether the action succeeded
 * @param messageKey localization key for status feedback
 * @param messageArgs optional format arguments for {@code messageKey}
 * @param refreshView whether the host UI should immediately re-render {@link ServicePanelView}
 * @param payload optional structured JSON-compatible payload
 */
public record ServiceActionResult(
        boolean success,
        String messageKey,
        List<String> messageArgs,
        boolean refreshView,
        Map<String, Object> payload) {

    public ServiceActionResult {
        messageKey = messageKey == null ? "" : messageKey;
        messageArgs = (messageArgs == null || messageArgs.isEmpty())
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(messageArgs));
        payload = (payload == null || payload.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }

    /** Creates a successful action result requesting immediate view refresh. */
    public static ServiceActionResult ok(String messageKey, String... args) {
        return new ServiceActionResult(
                true, messageKey, args == null ? List.of() : List.of(args), true, Map.of());
    }

    /** Creates a successful action result with structured payload. */
    public static ServiceActionResult ok(String messageKey, Map<String, Object> payload) {
        return new ServiceActionResult(true, messageKey, List.of(), true, payload);
    }

    /** Creates a failed action result. */
    public static ServiceActionResult fail(String messageKey, String... args) {
        return new ServiceActionResult(
                false,
                messageKey == null || messageKey.isBlank() ? "status.mnera.service.failed" : messageKey,
                args == null ? List.of() : List.of(args),
                false,
                Map.of());
    }
}
