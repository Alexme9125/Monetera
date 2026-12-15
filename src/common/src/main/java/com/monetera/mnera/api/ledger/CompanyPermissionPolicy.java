package com.monetera.mnera.api.ledger;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.BankAccountManager;

import java.util.Objects;
import java.util.UUID;

/**
 * SPI enabling guild/company RBAC (role-based access control), spending caps, and custom
 * governance rules on {@link BankAccountManager.CompanyAccount} operations.
 *
 * <p>The built-in {@link #DEFAULT} implementation preserves Monetera's standard permission model:
 * only the owner may add members or regenerate invite codes, while all members share deposit,
 * withdrawal, transfer, and trade access.
 */
@FunctionalInterface
public interface CompanyPermissionPolicy {

    /**
     * Actions subject to company governance checks.
     */
    enum CompanyAction {
        DEPOSIT,
        WITHDRAW,
        TRANSFER,
        TRADE,
        MANAGE_MEMBERS,
        REGENERATE_INVITE,
        MODIFY_SETTINGS,
        DISSOLVE
    }

    /**
     * Result of evaluating a company permission check.
     *
     * @param allowed {@code true} if permitted
     * @param denialReasonKey localization key when denied, or {@code null} when allowed
     */
    record PermissionDecision(boolean allowed, String denialReasonKey) {
        /** Singleton allowed decision. */
        public static final PermissionDecision ALLOW = new PermissionDecision(true, null);

        /**
         * Creates a denial decision with a localization key.
         *
         * @param reasonKey localization key (defaults to {@code "status.mnera.hub.not_owner"})
         * @return denied decision
         */
        public static PermissionDecision deny(String reasonKey) {
            return new PermissionDecision(
                    false,
                    reasonKey == null || reasonKey.isBlank() ? "status.mnera.hub.not_owner" : reasonKey);
        }
    }

    /**
     * Built-in default policy matching Monetera's baseline owner/member rules.
     */
    CompanyPermissionPolicy DEFAULT = (company, actorUuid, action, amountUc) -> {
        if (company == null || actorUuid == null || action == null) {
            return PermissionDecision.deny("status.mnera.hub.not_owner");
        }
        return switch (action) {
            case MANAGE_MEMBERS, REGENERATE_INVITE, MODIFY_SETTINGS -> company.ownerUuid().equals(actorUuid)
                    ? PermissionDecision.ALLOW
                    : PermissionDecision.deny("status.mnera.hub.not_owner");
            case DEPOSIT, WITHDRAW, TRANSFER, TRADE, DISSOLVE -> company.isMember(actorUuid)
                    ? PermissionDecision.ALLOW
                    : PermissionDecision.deny("status.mnera.hub.not_owner");
        };
    };

    /**
     * Evaluates whether {@code actorUuid} may execute {@code action} (optionally involving
     * {@code amountUc}) on {@code company}.
     *
     * @param company target company account
     * @param actorUuid acting player UUID
     * @param action action being attempted
     * @param amountUc UC amount involved ({@code 0L} for non-monetary actions)
     * @return permission decision (never {@code null})
     */
    PermissionDecision checkPermission(
            BankAccountManager.CompanyAccount company,
            UUID actorUuid,
            CompanyAction action,
            long amountUc);

    /**
     * Thread-safe holder for the active global {@link CompanyPermissionPolicy}.
     */
    final class Holder {
        private static volatile CompanyPermissionPolicy active = DEFAULT;

        private Holder() {
        }

        /** @return active global company permission policy */
        public static CompanyPermissionPolicy get() {
            return active;
        }

        /**
         * Installs a custom global {@link CompanyPermissionPolicy}.
         *
         * @param policy new policy (null resets to {@link #DEFAULT})
         */
        public static void set(CompanyPermissionPolicy policy) {
            RegistrationBatch.publish(() -> active = policy == null ? DEFAULT : policy);
        }

        /** Resets to {@link #DEFAULT} (for test isolation). */
        public static void reset() {
            set(DEFAULT);
        }

        /**
         * Convenience wrapper safely defaulting null returns to deny.
         *
         * @param policy policy to invoke (defaults to active)
         * @param company company account
         * @param actorUuid actor UUID
         * @param action action
         * @param amountUc UC amount
         * @return non-null decision
         */
        public static PermissionDecision evaluate(
                CompanyPermissionPolicy policy,
                BankAccountManager.CompanyAccount company,
                UUID actorUuid,
                CompanyAction action,
                long amountUc) {
            CompanyPermissionPolicy effective = policy == null ? active : policy;
            PermissionDecision decision = effective.checkPermission(company, actorUuid, action, amountUc);
            return Objects.requireNonNullElseGet(decision, () -> PermissionDecision.deny("status.mnera.hub.not_owner"));
        }
    }
}
