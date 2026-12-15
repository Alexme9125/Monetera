package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Thread-safe, deterministic priority-ordered registry for {@link OrderSource} and
 * {@link OrderWeightModifier} extensions consumed by {@link com.monetera.mnera.core.DemandGenerator}.
 */
public final class OrderExtensionRegistry {

    private static final OrderExtensionRegistry GLOBAL = new OrderExtensionRegistry();

    /** @return shared global {@link OrderExtensionRegistry} instance */
    public static OrderExtensionRegistry global() {
        return GLOBAL;
    }

    private static final Comparator<OrderSource> SOURCE_ORDER = Comparator
            .comparingInt(OrderSource::priority)
            .thenComparing(s -> s.sourceId().toLowerCase(Locale.ROOT));

    private static final Comparator<OrderWeightModifier> MODIFIER_ORDER = Comparator
            .comparingInt(OrderWeightModifier::priority)
            .thenComparing(m -> m.modifierId().toLowerCase(Locale.ROOT));

    private final List<OrderSource> sources = new ArrayList<>();
    private final List<OrderWeightModifier> modifiers = new ArrayList<>();

    /** Creates an empty order extension registry. */
    public OrderExtensionRegistry() {
    }

    /** Registers or replaces an {@link OrderSource}. */
    public synchronized void registerOrderSource(OrderSource source) {
        Objects.requireNonNull(source, "source must not be null");
        String norm = requireId(source.sourceId(), "sourceId");
        sources().removeIf(s -> s.sourceId().trim().toLowerCase(Locale.ROOT).equals(norm));
        sources().add(source);
        sources().sort(SOURCE_ORDER);
    }

    /** Unregisters an {@link OrderSource} by ID. */
    public synchronized boolean unregisterOrderSource(String sourceId) {
        if (sourceId == null || sourceId.isBlank()) {
            return false;
        }
        String norm = sourceId.trim().toLowerCase(Locale.ROOT);
        return sources().removeIf(s -> s.sourceId().trim().toLowerCase(Locale.ROOT).equals(norm));
    }

    /** @return unmodifiable list of registered {@link OrderSource}s in priority order */
    public synchronized List<OrderSource> orderSources() {
        return Collections.unmodifiableList(new ArrayList<>(sources()));
    }

    /** Registers or replaces an {@link OrderWeightModifier}. */
    public synchronized void registerWeightModifier(OrderWeightModifier modifier) {
        Objects.requireNonNull(modifier, "modifier must not be null");
        String norm = requireId(modifier.modifierId(), "modifierId");
        modifiers().removeIf(m -> m.modifierId().trim().toLowerCase(Locale.ROOT).equals(norm));
        modifiers().add(modifier);
        modifiers().sort(MODIFIER_ORDER);
    }

    /** Unregisters an {@link OrderWeightModifier} by ID. */
    public synchronized boolean unregisterWeightModifier(String modifierId) {
        if (modifierId == null || modifierId.isBlank()) {
            return false;
        }
        String norm = modifierId.trim().toLowerCase(Locale.ROOT);
        return modifiers().removeIf(m -> m.modifierId().trim().toLowerCase(Locale.ROOT).equals(norm));
    }

    /** @return unmodifiable list of registered {@link OrderWeightModifier}s in priority order */
    public synchronized List<OrderWeightModifier> weightModifiers() {
        return Collections.unmodifiableList(new ArrayList<>(modifiers()));
    }

    /**
     * Applies all registered {@link OrderWeightModifier}s in priority order to {@code baseWeight}.
     *
     * @param context candidate context
     * @param baseWeight initial candidate weight
     * @return final adjusted weight ({@code <= 0.0} indicates exclusion)
     */
    public double applyWeightModifiers(OrderWeightModifier.OrderWeightContext context, double baseWeight) {
        List<OrderWeightModifier> snapshot;
        synchronized (this) {
            if (modifiers().isEmpty()) {
                return baseWeight;
            }
            snapshot = new ArrayList<>(modifiers());
        }
        double weight = baseWeight;
        for (OrderWeightModifier mod : snapshot) {
            double next = mod.modifyWeight(context, weight);
            if (!Double.isFinite(next)) {
                continue;
            }
            weight = next;
            if (weight <= 0.0) {
                return 0.0;
            }
        }
        return weight;
    }

    /** Clears all sources and modifiers (for test isolation). */
    public synchronized void clear() {
        sources().clear();
        modifiers().clear();
    }

    private static String requireId(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private List<OrderSource> sources() {
        return this == GLOBAL ? RegistrationBatch.view(this, sources) : sources;
    }

    private List<OrderWeightModifier> modifiers() {
        return this == GLOBAL ? RegistrationBatch.view(this, modifiers) : modifiers;
    }
}
