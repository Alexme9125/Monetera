package com.monetera.mnera.api.ledger;

import com.monetera.mnera.core.BankAccountManager;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Open, namespaced account identifier combining an extensible {@code scope}
 * (e.g. {@code "mnera:personal"}, {@code "mnera:company"}, {@code "mnera:village"},
 * {@code "escrow:auction"}, {@code "insurance:pool"}, {@code "treasury:tax"}, {@code "exchange:clearing"})
 * with a scope-unique {@code key}.
 *
 * @param scope lowercase namespaced account scope
 * @param key non-blank account key within {@code scope}
 */
public record AccountId(String scope, String key) {

    /** Built-in personal player account scope. */
    public static final String SCOPE_PERSONAL = "mnera:personal";

    /** Built-in shared company/guild account scope. */
    public static final String SCOPE_COMPANY = "mnera:company";

    /** Built-in partnered village municipal treasury scope. */
    public static final String SCOPE_VILLAGE = "mnera:village";

    /** Standard escrow account scope prefix. */
    public static final String SCOPE_ESCROW = "mnera:escrow";

    /** Standard insurance reserve account scope. */
    public static final String SCOPE_INSURANCE = "mnera:insurance";

    /** Standard treasury/tax account scope. */
    public static final String SCOPE_TREASURY = "mnera:treasury";

    /** Standard currency exchange clearinghouse scope. */
    public static final String SCOPE_EXCHANGE = "mnera:exchange";

    /** Validates and normalizes scope and key. */
    public AccountId {
        if (scope == null || scope.isBlank()) {
            throw new IllegalArgumentException("AccountId scope must not be blank");
        }
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("AccountId key must not be blank");
        }
        scope = normalizeScope(scope);
        key = key.trim();
    }

    /**
     * Normalizes an account scope string to lowercase {@code namespace:path} format
     * (unnamespaced scopes default to {@code "mnera:"}).
     *
     * @param rawScope raw scope string
     * @return normalized scope
     */
    public static String normalizeScope(String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            throw new IllegalArgumentException("scope must not be blank");
        }
        String lower = rawScope.trim().toLowerCase(Locale.ROOT);
        if (!lower.contains(":")) {
            return "mnera:" + lower;
        }
        return lower;
    }

    /**
     * Creates an {@link AccountId} for any scope and key.
     *
     * @param scope account scope (e.g. {@code "escrow"} &rarr; {@code "mnera:escrow"}, or {@code "modx:vault"})
     * @param key account key within scope
     * @return account ID
     */
    public static AccountId of(String scope, String key) {
        return new AccountId(scope, key);
    }

    /**
     * Creates a personal player {@link AccountId}.
     *
     * @param playerUuid player UUID
     * @return personal account ID
     */
    public static AccountId personal(UUID playerUuid) {
        return new AccountId(SCOPE_PERSONAL, Objects.requireNonNull(playerUuid, "playerUuid").toString());
    }

    /**
     * Creates a company/guild {@link AccountId}.
     *
     * @param companyId company identifier
     * @return company account ID
     */
    public static AccountId company(String companyId) {
        return new AccountId(SCOPE_COMPANY, Objects.requireNonNull(companyId, "companyId"));
    }

    /**
     * Creates a village treasury {@link AccountId}.
     *
     * @param villageId village UUID
     * @return village account ID
     */
    public static AccountId village(UUID villageId) {
        return new AccountId(SCOPE_VILLAGE, Objects.requireNonNull(villageId, "villageId").toString());
    }

    /**
     * Converts a legacy {@link BankAccountManager.AccountRef} to an open {@link AccountId}.
     *
     * @param ref legacy account reference
     * @return equivalent {@link AccountId}
     */
    public static AccountId fromLegacyRef(BankAccountManager.AccountRef ref) {
        Objects.requireNonNull(ref, "ref must not be null");
        String sc = ref.scope() == BankAccountManager.AccountScope.PERSONAL ? SCOPE_PERSONAL : SCOPE_COMPANY;
        return new AccountId(sc, ref.accountId());
    }

    /**
     * Converts this {@link AccountId} back to a legacy {@link BankAccountManager.AccountRef}
     * if it represents a personal or company account.
     *
     * @return optional legacy ref
     */
    public Optional<BankAccountManager.AccountRef> toLegacyRef() {
        if (SCOPE_PERSONAL.equals(scope)) {
            return Optional.of(new BankAccountManager.AccountRef(BankAccountManager.AccountScope.PERSONAL, key));
        }
        if (SCOPE_COMPANY.equals(scope)) {
            return Optional.of(new BankAccountManager.AccountRef(BankAccountManager.AccountScope.COMPANY, key));
        }
        return Optional.empty();
    }

    /** @return {@code true} if this account belongs to {@link #SCOPE_PERSONAL} */
    public boolean isPersonal() {
        return SCOPE_PERSONAL.equals(scope);
    }

    /** @return {@code true} if this account belongs to {@link #SCOPE_COMPANY} */
    public boolean isCompany() {
        return SCOPE_COMPANY.equals(scope);
    }

    /** @return {@code true} if this account belongs to {@link #SCOPE_VILLAGE} */
    public boolean isVillage() {
        return SCOPE_VILLAGE.equals(scope);
    }

    /** @return {@code true} if this account uses a custom external scope managed by {@link BankAccountManager} */
    public boolean isCustomScope() {
        return !isPersonal() && !isCompany() && !isVillage();
    }

    /**
     * Parses the key as a {@link UUID} (for personal or village accounts).
     *
     * @return optional UUID
     */
    public Optional<UUID> keyAsUuid() {
        try {
            return Optional.of(UUID.fromString(key));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    /**
     * Returns the canonical string form {@code "<scope>/<key>"}.
     *
     * @return canonical string representation
     */
    public String canonicalString() {
        return scope + "/" + key;
    }

    /**
     * Parses a canonical {@code "<scope>/<key>"} string into an {@link AccountId}.
     *
     * @param canonical canonical account string
     * @return parsed account ID
     */
    public static AccountId parse(String canonical) {
        if (canonical == null || canonical.isBlank()) {
            throw new IllegalArgumentException("AccountId string must not be blank");
        }
        int slash = canonical.indexOf('/');
        if (slash <= 0 || slash >= canonical.length() - 1) {
            throw new IllegalArgumentException("AccountId must follow '<scope>/<key>', got: " + canonical);
        }
        return new AccountId(canonical.substring(0, slash), canonical.substring(slash + 1));
    }

    @Override
    public String toString() {
        return canonicalString();
    }
}
