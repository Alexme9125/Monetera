package com.monetera.mnera.api.service;

import com.monetera.mnera.api.RegistrationBatch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Thread-safe, deterministic priority-ordered registry of {@link CommercialServiceModule} apps
 * mounted onto Monetera's ATM, Communication Terminal, and Cooperation Hub surfaces.
 */
public final class CommercialServiceRegistry {

    private static final CommercialServiceRegistry GLOBAL = new CommercialServiceRegistry();

    /** @return shared global {@link CommercialServiceRegistry} instance */
    public static CommercialServiceRegistry global() {
        return GLOBAL;
    }

    private static final Comparator<CommercialServiceModule> ORDER = Comparator
            .comparingInt(CommercialServiceModule::priority)
            .thenComparing(m -> m.serviceId().toLowerCase(Locale.ROOT));

    private final List<CommercialServiceModule> modules = new ArrayList<>();

    /** Creates an empty commercial service registry. */
    public CommercialServiceRegistry() {
    }

    /**
     * Registers or replaces a {@link CommercialServiceModule} by its {@link CommercialServiceModule#serviceId()}.
     *
     * @param module commercial service module
     */
    public synchronized void register(CommercialServiceModule module) {
        Objects.requireNonNull(module, "module must not be null");
        if (module.serviceId() == null || module.serviceId().isBlank()) {
            throw new IllegalArgumentException("CommercialServiceModule serviceId must not be blank");
        }
        String norm = module.serviceId().trim().toLowerCase(Locale.ROOT);
        modules().removeIf(existing -> existing.serviceId().trim().toLowerCase(Locale.ROOT).equals(norm));
        modules().add(module);
        modules().sort(ORDER);
    }

    /** Unregisters a service module by ID. */
    public synchronized boolean unregister(String serviceId) {
        if (serviceId == null || serviceId.isBlank()) {
            return false;
        }
        String norm = serviceId.trim().toLowerCase(Locale.ROOT);
        return modules().removeIf(m -> m.serviceId().trim().toLowerCase(Locale.ROOT).equals(norm));
    }

    /** Looks up a registered service module by ID. */
    public synchronized Optional<CommercialServiceModule> getById(String serviceId) {
        if (serviceId == null || serviceId.isBlank()) {
            return Optional.empty();
        }
        String norm = serviceId.trim().toLowerCase(Locale.ROOT);
        for (CommercialServiceModule m : modules()) {
            if (m.serviceId().trim().toLowerCase(Locale.ROOT).equals(norm)) {
                return Optional.of(m);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns all registered service modules mounted on {@code target} in priority order.
     *
     * @param target host UI surface
     * @return unmodifiable list of matching service modules
     */
    public synchronized List<CommercialServiceModule> servicesFor(ServiceTarget target) {
        if (target == null) {
            return List.of();
        }
        List<CommercialServiceModule> matched = new ArrayList<>();
        for (CommercialServiceModule module : modules()) {
            Set<ServiceTarget> targets = module.supportedTargets();
            if (targets == null) {
                continue;
            }
            for (ServiceTarget t : targets) {
                if (t != null && t.matches(target)) {
                    matched.add(module);
                    break;
                }
            }
        }
        return Collections.unmodifiableList(matched);
    }

    /**
     * Returns all service modules mounted on {@code context.target()} and visible to {@code context}.
     *
     * @param context viewing context
     * @return unmodifiable list of visible service modules
     */
    public List<CommercialServiceModule> visibleServicesFor(ServiceViewContext context) {
        Objects.requireNonNull(context, "context");
        List<CommercialServiceModule> matching = servicesFor(context.target());
        List<CommercialServiceModule> visible = new ArrayList<>(matching.size());
        for (CommercialServiceModule m : matching) {
            if (m.isVisibleTo(context)) {
                visible.add(m);
            }
        }
        return Collections.unmodifiableList(visible);
    }

    /**
     * Renders a specific service's {@link ServicePanelView} if mounted on {@code context.target()}.
     */
    public Optional<ServicePanelView> renderView(String serviceId, ServiceViewContext context) {
        Objects.requireNonNull(context, "context");
        Optional<CommercialServiceModule> modOpt = getById(serviceId);
        if (modOpt.isEmpty()) {
            return Optional.empty();
        }
        CommercialServiceModule mod = modOpt.get();
        if (!supportsTarget(mod, context.target()) || !mod.isVisibleTo(context)) {
            return Optional.empty();
        }
        return Optional.ofNullable(mod.renderView(context));
    }

    /**
     * Routes a {@link ServiceActionRequest} to the target module after validating target mount
     * eligibility.
     *
     * @param request server-side action request
     * @return action result (never null)
     */
    public ServiceActionResult dispatchAction(ServiceActionRequest request) {
        Objects.requireNonNull(request, "request");
        Optional<CommercialServiceModule> modOpt = getById(request.serviceId());
        if (modOpt.isEmpty()) {
            return ServiceActionResult.fail("status.mnera.service.unknown", request.serviceId());
        }
        CommercialServiceModule mod = modOpt.get();
        if (!supportsTarget(mod, request.target())) {
            return ServiceActionResult.fail("status.mnera.service.unsupported_target", request.serviceId());
        }
        ServiceActionResult res = mod.handleAction(request);
        return res == null ? ServiceActionResult.fail("status.mnera.service.failed") : res;
    }

    /** @return unmodifiable list of all registered service modules */
    public synchronized List<CommercialServiceModule> allServices() {
        return Collections.unmodifiableList(new ArrayList<>(modules()));
    }

    /** Clears all registered service modules (for test isolation). */
    public synchronized void clear() {
        modules().clear();
    }

    private static boolean supportsTarget(CommercialServiceModule mod, ServiceTarget target) {
        Set<ServiceTarget> supported = mod.supportedTargets();
        if (supported == null || target == null) {
            return false;
        }
        for (ServiceTarget t : supported) {
            if (t != null && t.matches(target)) {
                return true;
            }
        }
        return false;
    }

    private List<CommercialServiceModule> modules() {
        return this == GLOBAL ? RegistrationBatch.view(this, modules) : modules;
    }
}
