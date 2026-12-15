package com.monetera.mnera.api.currency;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.MintIngredient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic priority-ordered registry of {@link PrimitiveMintPolicy} admission callbacks.
 */
public final class PrimitiveMintPolicyRegistry {

    private static final PrimitiveMintPolicyRegistry GLOBAL = new PrimitiveMintPolicyRegistry();

    /**
     * Returns the shared global {@link PrimitiveMintPolicyRegistry} instance.
     *
     * @return global registry
     */
    public static PrimitiveMintPolicyRegistry global() {
        return GLOBAL;
    }

    private record Entry(String id, int priority, PrimitiveMintPolicy policy) {
    }

    private static final Comparator<Entry> ORDER = Comparator
            .comparingInt(Entry::priority)
            .thenComparing(Entry::id);

    private final List<Entry> entries = new ArrayList<>();

    /** Creates an empty policy registry. */
    public PrimitiveMintPolicyRegistry() {
    }

    /**
     * Registers or replaces a named primitive-mint admission policy.
     *
     * @param policyId unique policy ID
     * @param priority ordering priority (lower runs earlier)
     * @param policy admission callback
     */
    public synchronized void register(String policyId, int priority, PrimitiveMintPolicy policy) {
        if (policyId == null || policyId.isBlank()) {
            throw new IllegalArgumentException("policyId must not be blank");
        }
        Objects.requireNonNull(policy, "policy must not be null");
        String norm = policyId.trim().toLowerCase(Locale.ROOT);
        entries().removeIf(e -> e.id.equals(norm));
        entries().add(new Entry(norm, priority, policy));
        entries().sort(ORDER);
    }

    /**
     * Unregisters a policy by ID.
     *
     * @param policyId policy identifier
     * @return {@code true} if removed
     */
    public synchronized boolean unregister(String policyId) {
        if (policyId == null || policyId.isBlank()) {
            return false;
        }
        String norm = policyId.trim().toLowerCase(Locale.ROOT);
        return entries().removeIf(e -> e.id.equals(norm));
    }

    /**
     * Evaluates registered policies in priority order, returning the first explicit decision.
     *
     * @param ingredients recipe ingredients
     * @param unitFaceValueUc output unit face value in UC
     * @param requiredModId optional mod gate
     * @return explicit admission decision, or empty to defer to built-in default
     */
    public synchronized Optional<Boolean> evaluate(
            List<MintIngredient> ingredients, long unitFaceValueUc, String requiredModId) {
        for (Entry entry : entries()) {
            Optional<Boolean> decision = entry.policy.evaluate(ingredients, unitFaceValueUc, requiredModId);
            if (decision != null && decision.isPresent()) {
                return decision;
            }
        }
        return Optional.empty();
    }

    /** @return unmodifiable list of registered policy IDs in evaluation order */
    public synchronized List<String> policyIds() {
        List<String> out = new ArrayList<>(entries().size());
        for (Entry e : entries()) {
            out.add(e.id);
        }
        return Collections.unmodifiableList(out);
    }

    /** Clears all registered custom policies (for test isolation). */
    public synchronized void clear() {
        entries().clear();
    }

    private List<Entry> entries() {
        return this == GLOBAL ? RegistrationBatch.view(this, entries) : entries;
    }
}
