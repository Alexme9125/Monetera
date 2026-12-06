package com.monetera.mnera.api.service;

import com.monetera.mnera.core.TriModePowerMath;

import java.util.Set;

/**
 * Pluggable "App" SPI for financial and commercial services (loans, savings interest, insurance,
 * securities, bonds, auction house, freight dispatch, tax filing) mounted into Monetera's ATM,
 * Communication Terminal, and Cooperation Hub interfaces via declarative pure-Java UI views.
 */
public interface CommercialServiceModule {

    /**
     * Unique namespaced service ID (e.g. {@code "bankmod:loans"}, {@code "mnera:auction_house"}).
     *
     * @return non-blank service ID
     */
    String serviceId();

    /**
     * Localization key for the app tab/launcher title.
     *
     * @return translation key
     */
    String displayNameKey();

    /**
     * Optional item ID rendered as the service tab icon (defaults to {@code "mnera:coin_100"}).
     *
     * @return item registry ID
     */
    default String iconItemId() {
        return "mnera:coin_100";
    }

    /**
     * Tab ordering priority (ascending: lower values appear first; default {@code 0}).
     *
     * @return priority value
     */
    default int priority() {
        return 0;
    }

    /**
     * Host surfaces on which this service module should be mounted.
     *
     * @return non-empty set of {@link ServiceTarget}s
     */
    Set<ServiceTarget> supportedTargets();

    /**
     * EU cost deducted from a handheld Communication Terminal when invoking {@code actionId}
     * remotely (defaults to {@link TriModePowerMath#TERMINAL_COST_TRADE_EU}).
     *
     * @param actionId clicked action ID
     * @return non-negative EU cost
     */
    default int terminalActionCostEu(String actionId) {
        return TriModePowerMath.TERMINAL_COST_TRADE_EU;
    }

    /**
     * Dynamic visibility predicate (e.g. hide guild-only treasury apps for solo players).
     *
     * @param context viewing context
     * @return {@code true} if visible
     */
    default boolean isVisibleTo(ServiceViewContext context) {
        return true;
    }

    /**
     * Renders the declarative pure-Java UI state snapshot for {@code context}.
     *
     * @param context viewing context
     * @return panel view snapshot
     */
    ServicePanelView renderView(ServiceViewContext context);

    /**
     * Handles an interactive action submitted from a rendered {@link ServicePanelView}.
     *
     * @param request server-side action request
     * @return structured action result
     */
    ServiceActionResult handleAction(ServiceActionRequest request);
}
