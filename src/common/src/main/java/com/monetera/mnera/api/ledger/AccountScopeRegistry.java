package com.monetera.mnera.api.ledger;

import com.monetera.mnera.api.RegistrationBatch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Registry of open account scopes supported by {@link LedgerService} and
 * {@link com.monetera.mnera.core.BankAccountManager}.
 *
 * <p>Pre-registers built-in scopes ({@code mnera:personal}, {@code mnera:company},
 * {@code mnera:village}) and standard commercial scopes ({@code mnera:escrow},
 * {@code mnera:insurance}, {@code mnera:treasury}, {@code mnera:exchange}). Addons may register
 * additional scopes with custom metadata; all custom account balances are persisted and strictly
 * included in global money supply {@code M}.
 */
public final class AccountScopeRegistry {

    private static final AccountScopeRegistry GLOBAL = createDefault();

    /** @return shared global account scope registry */
    public static AccountScopeRegistry global() {
        return GLOBAL;
    }

    /**
     * Metadata descriptor for a registered account scope.
     *
     * @param scopeId normalized lowercase scope ID (e.g. {@code "mnera:escrow"} or {@code "bankmod:vault"})
     * @param displayNameKey localization key for UI display
     * @param autoCreateOnCredit whether {@link LedgerService} may auto-create custom accounts in this scope on first credit
     * @param includedInMoneySupply whether balances count toward global {@code M} (always {@code true} for UC accounts)
     */
    public record AccountScopeSpec(
            String scopeId,
            String displayNameKey,
            boolean autoCreateOnCredit,
            boolean includedInMoneySupply) {
        public AccountScopeSpec {
            scopeId = AccountId.normalizeScope(scopeId);
            displayNameKey = (displayNameKey == null || displayNameKey.isBlank())
                    ? "account_scope." + scopeId.replace(':', '.')
                    : displayNameKey.trim();
        }
    }

    private final Map<String, AccountScopeSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, AccountScopeSpec> registered = new LinkedHashMap<>();

    /** Creates an empty scope registry. */
    public AccountScopeRegistry() {
    }

    /** @return scope registry pre-populated with built-in scopes */
    public static AccountScopeRegistry createDefault() {
        AccountScopeRegistry reg = new AccountScopeRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates built-in core and standard commercial account scopes. */
    public synchronized void registerBuiltInDefaults() {
        putBuiltIn(new AccountScopeSpec(AccountId.SCOPE_PERSONAL, "scope.mnera.personal", false, true));
        putBuiltIn(new AccountScopeSpec(AccountId.SCOPE_COMPANY, "scope.mnera.company", false, true));
        putBuiltIn(new AccountScopeSpec(AccountId.SCOPE_VILLAGE, "scope.mnera.village", false, true));
        putBuiltIn(new AccountScopeSpec(AccountId.SCOPE_ESCROW, "scope.mnera.escrow", true, true));
        putBuiltIn(new AccountScopeSpec(AccountId.SCOPE_INSURANCE, "scope.mnera.insurance", true, true));
        putBuiltIn(new AccountScopeSpec(AccountId.SCOPE_TREASURY, "scope.mnera.treasury", true, true));
        putBuiltIn(new AccountScopeSpec(AccountId.SCOPE_EXCHANGE, "scope.mnera.exchange", true, true));
    }

    private void putBuiltIn(AccountScopeSpec spec) {
        builtIn.put(spec.scopeId(), spec);
    }

    /**
     * Registers a custom account scope.
     *
     * @param spec scope descriptor
     */
    public synchronized void register(AccountScopeSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        registered().put(spec.scopeId(), spec);
    }

    /**
     * Convenience helper registering a custom scope with auto-creation enabled and full {@code M} inclusion.
     *
     * @param scopeId scope identifier (e.g. {@code "bankmod:loan_reserve"})
     * @param displayNameKey localization key
     */
    public void register(String scopeId, String displayNameKey) {
        register(new AccountScopeSpec(scopeId, displayNameKey, true, true));
    }

    /**
     * Unregisters a custom scope by ID (built-in scopes remain intact).
     *
     * @param scopeId scope ID
     * @return {@code true} if removed
     */
    public synchronized boolean unregister(String scopeId) {
        if (scopeId == null || scopeId.isBlank()) {
            return false;
        }
        return registered().remove(AccountId.normalizeScope(scopeId)) != null;
    }

    /**
     * Looks up a registered scope descriptor.
     *
     * @param scopeId scope ID
     * @return optional scope descriptor
     */
    public synchronized Optional<AccountScopeSpec> get(String scopeId) {
        if (scopeId == null || scopeId.isBlank()) {
            return Optional.empty();
        }
        String norm = AccountId.normalizeScope(scopeId);
        AccountScopeSpec custom = registered().get(norm);
        return custom != null ? Optional.of(custom) : Optional.ofNullable(builtIn.get(norm));
    }

    /**
     * Returns whether {@code scopeId} is registered.
     *
     * @param scopeId scope ID
     * @return {@code true} if registered
     */
    public boolean isRegistered(String scopeId) {
        return get(scopeId).isPresent();
    }

    /** @return unmodifiable list of all registered scopes */
    public synchronized List<AccountScopeSpec> allScopes() {
        Map<String, AccountScopeSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(registered());
        return Collections.unmodifiableList(new ArrayList<>(merged.values()));
    }

    /** Resets custom registrations back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        registered().clear();
    }

    private Map<String, AccountScopeSpec> registered() {
        return this == GLOBAL ? RegistrationBatch.view(this, registered) : registered;
    }
}
