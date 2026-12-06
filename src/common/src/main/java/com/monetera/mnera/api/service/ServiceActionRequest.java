package com.monetera.mnera.api.service;

import com.monetera.mnera.api.ledger.AccountId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-bound action request dispatched when a player activates a {@link ServiceButton} inside a
 * mounted {@link CommercialServiceModule}.
 *
 * @param serviceId target service module ID
 * @param actionId clicked button action ID
 * @param target host UI surface
 * @param actorUuid acting player UUID
 * @param activeAccountId player's active settlement account ID (nullable)
 * @param villageId active village UUID (nullable)
 * @param currentTick current server game tick
 * @param inputs submitted form values merged with static button parameters
 */
public record ServiceActionRequest(
        String serviceId,
        String actionId,
        ServiceTarget target,
        UUID actorUuid,
        AccountId activeAccountId,
        UUID villageId,
        long currentTick,
        Map<String, String> inputs) {

    public ServiceActionRequest {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId must not be blank");
        }
        if (actionId == null || actionId.isBlank()) {
            throw new IllegalArgumentException("actionId must not be blank");
        }
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(actorUuid, "actorUuid");
        inputs = (inputs == null || inputs.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
    }

    /** Convenience accessor returning a trimmed parameter string or {@code defaultValue}. */
    public String input(String key, String defaultValue) {
        String val = inputs.get(key);
        return (val == null || val.isBlank()) ? defaultValue : val.trim();
    }

    /** Convenience accessor parsing a long parameter or returning {@code defaultValue}. */
    public long inputLong(String key, long defaultValue) {
        String val = inputs.get(key);
        if (val == null || val.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }
}
