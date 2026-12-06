package com.monetera.mnera.api.service;

import com.monetera.mnera.api.ledger.AccountId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Read-only context supplied to {@link CommercialServiceModule#renderView} and
 * {@link CommercialServiceModule#isVisibleTo}.
 *
 * @param target host UI surface
 * @param actorUuid viewing player UUID
 * @param activeAccountId player's active settlement account ID (nullable)
 * @param villageId active village UUID when opened at a Hub or bound terminal village (nullable)
 * @param currentTick current server game tick
 * @param queryParams optional UI filter/tab parameters
 */
public record ServiceViewContext(
        ServiceTarget target,
        UUID actorUuid,
        AccountId activeAccountId,
        UUID villageId,
        long currentTick,
        Map<String, String> queryParams) {

    public ServiceViewContext {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(actorUuid, "actorUuid");
        queryParams = (queryParams == null || queryParams.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(queryParams));
    }
}
