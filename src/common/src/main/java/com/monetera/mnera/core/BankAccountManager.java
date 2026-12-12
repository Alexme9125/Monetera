package com.monetera.mnera.core;

import com.monetera.mnera.api.event.BankTransactionEvent;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.event.PartnershipLifecycleEvent;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.ledger.LedgerLeg;
import com.monetera.mnera.api.ledger.MonetaryFlowKind;
import com.monetera.mnera.api.ledger.TransactionKind;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure-Java banking engine managing Personal Player Accounts, Guild/Company Shared Accounts,
 * and extensible Custom-Scope Accounts (such as escrow, insurance, treasury, and exchange
 * clearing accounts), supporting instant 1:1 deposits, withdrawals, transfers, active settlement
 * routing, RBAC via {@link CompanyPermissionPolicy}, namespaced extension slots, bounded 32-entry
 * transaction logs, and SavedData-ready serialization.
 */
public final class BankAccountManager {

    /** Maximum number of transaction log entries retained per account. */
    public static final int MAX_TRANSACTION_LOGS = 32;

    /** Maximum number of companies a single player may belong to at once. */
    public static final int MAX_COMPANIES_PER_PLAYER = 16;

    /** Maximum display name length for a company/guild account. */
    public static final int MAX_COMPANY_NAME_LENGTH = 32;

    /** Canonical prefix for newly generated company invite codes. */
    public static final String INVITE_CODE_PREFIX = "MNERA-";

    private static final SecureRandom INVITE_RANDOM = new SecureRandom();
    private static final char[] INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    /**
     * Scope of a legacy personal/company settlement account.
     */
    public enum AccountScope {
        PERSONAL,
        COMPANY
    }

    /**
     * Categorized banking ledger event types.
     */
    public enum TransactionType {
        DEPOSIT,
        WITHDRAW,
        TRANSFER_OUT,
        TRANSFER_IN,
        TRADE_BUY,
        TRADE_SELL,
        NEGOTIATION,
        COMPANY_DISSOLVE,
        SYSTEM_ADJUST,
        VILLAGE_WAGES
    }

    /**
     * Immutable pointer identifying a personal or company account.
     *
     * @param scope personal or company scope
     * @param accountId player UUID string (personal) or companyId (company)
     */
    public record AccountRef(AccountScope scope, String accountId) {
        /**
         * Creates a personal account reference.
         *
         * @param playerUuid player UUID
         * @return personal account ref
         */
        public static AccountRef personal(UUID playerUuid) {
            return new AccountRef(AccountScope.PERSONAL, Objects.requireNonNull(playerUuid).toString());
        }

        /**
         * Creates a company account reference.
         *
         * @param companyId company identifier
         * @return company account ref
         */
        public static AccountRef company(String companyId) {
            return new AccountRef(AccountScope.COMPANY, Objects.requireNonNull(companyId));
        }

        /**
         * Converts this legacy reference into an open namespaced {@link AccountId}.
         *
         * @return equivalent {@link AccountId}
         */
        public AccountId toAccountId() {
            return AccountId.fromLegacyRef(this);
        }
    }

    /**
     * Immutable single transaction record stored in an account's ledger.
     *
     * @param timestamp world tick or epoch millis
     * @param type transaction category
     * @param delta signed UC balance change (+credit, -debit)
     * @param balanceAfter resulting balance after the transaction
     * @param counterparty player/company/village label involved
     * @param memo optional note
     */
    public record BankTransactionLog(
            long timestamp,
            TransactionType type,
            long delta,
            long balanceAfter,
            String counterparty,
            String memo
    ) {
        /**
         * Serializes this log entry into a JSON-compatible map.
         *
         * @return map representation
         */
        public Map<String, Object> toDataMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("timestamp", timestamp);
            map.put("type", type.name());
            map.put("delta", delta);
            map.put("balanceAfter", balanceAfter);
            map.put("counterparty", counterparty == null ? "" : counterparty);
            map.put("memo", memo == null ? "" : memo);
            return map;
        }

        /**
         * Deserializes a log entry from a map.
         *
         * @param map source map
         * @return parsed transaction log
         */
        public static BankTransactionLog fromDataMap(Map<String, Object> map) {
            long ts = JsonLite.getLong(map, "timestamp", 0L);
            String typeName = JsonLite.getString(map, "type", TransactionType.SYSTEM_ADJUST.name());
            TransactionType type;
            try {
                type = TransactionType.valueOf(typeName);
            } catch (IllegalArgumentException ex) {
                type = TransactionType.SYSTEM_ADJUST;
            }
            long delta = JsonLite.getLong(map, "delta", 0L);
            long balAfter = JsonLite.getLong(map, "balanceAfter", 0L);
            String cp = JsonLite.getString(map, "counterparty", "");
            String memo = JsonLite.getString(map, "memo", "");
            return new BankTransactionLog(ts, type, delta, balAfter, cp, memo);
        }
    }

    /**
     * Outcome returned by banking operations.
     *
     * @param success whether the operation succeeded
     * @param errorKey localized error key when {@code success == false}, or {@code null} on success
     * @param accountRef affected account reference (may be {@code null} if lookup failed)
     * @param newBalance resulting balance of the primary affected account
     */
    public record BankResult(boolean success, String errorKey, AccountRef accountRef, long newBalance) {
        static BankResult ok(AccountRef ref, long balance) {
            return new BankResult(true, null, ref, balance);
        }

        static BankResult fail(String errorKey, AccountRef ref, long balance) {
            return new BankResult(false, errorKey, ref, balance);
        }
    }

    /** Per-account payroll floor in UC. The transient revision rejects stale edits from other villages. */
    public record PayrollReserve(long amount, long revision) {
        private static final PayrollReserve NONE = new PayrollReserve(0L, 0L);

        private static PayrollReserve read(Map<String, Object> map) {
            return new PayrollReserve(Math.max(0L, JsonLite.getLong(map, "payrollReserveUc", 0L)), 0L);
        }
    }

    /**
     * Mutable personal bank account bound to a Minecraft player UUID.
     */
    public static final class PersonalAccount {
        private final UUID playerUuid;
        private String displayName;
        private long balance;
        private String activeCompanyId;
        private PayrollReserve payrollReserve = PayrollReserve.NONE;
        private final Deque<BankTransactionLog> logs = new ArrayDeque<>(MAX_TRANSACTION_LOGS);
        private final Map<String, Object> extensions = new LinkedHashMap<>();

        PersonalAccount(UUID playerUuid, String displayName, long balance, String activeCompanyId) {
            this.playerUuid = Objects.requireNonNull(playerUuid, "playerUuid must not be null");
            this.displayName = (displayName == null || displayName.isBlank()) ? playerUuid.toString() : displayName;
            this.balance = Math.max(0L, balance);
            this.activeCompanyId = (activeCompanyId == null || activeCompanyId.isBlank()) ? null : activeCompanyId;
        }

        /** @return owner player UUID */
        public UUID playerUuid() {
            return playerUuid;
        }

        /** @return open {@link AccountId} for this personal account */
        public AccountId accountId() {
            return AccountId.personal(playerUuid);
        }

        /** @return latest known player display name */
        public String displayName() {
            return displayName;
        }

        /** @return current personal balance in UC */
        public long balance() {
            return balance;
        }

        /** @return active company ID if settling through a guild/company, otherwise {@code null} */
        public String activeCompanyId() {
            return activeCompanyId;
        }

        /** @return unmodifiable chronological list of up to 32 recent transactions */
        public List<BankTransactionLog> transactionLogs() {
            return Collections.unmodifiableList(new ArrayList<>(logs));
        }

        /** @return unmodifiable view of persisted namespaced extension attachments */
        public Map<String, Object> extensions() {
            return Collections.unmodifiableMap(extensions);
        }

        /**
         * Reads a persisted extension attachment by namespaced key (e.g. {@code "bankmod:credit_score"}).
         *
         * @param key namespaced key
         * @return attached JSON-compatible value, or {@code null}
         */
        public Object getExtension(String key) {
            return key == null ? null : extensions.get(key.trim());
        }

        /**
         * Stores or removes (when {@code value == null}) a JSON-compatible namespaced extension value.
         *
         * @param key non-blank namespaced key
         * @param value JSON-compatible value (String, Number, Boolean, List, Map, or null to remove)
         */
        public void putExtension(String key, Object value) {
            putExtensionEntry(extensions, key, value);
        }

        /**
         * Removes an extension attachment by key.
         *
         * @param key extension key
         * @return previous value or {@code null}
         */
        public Object removeExtension(String key) {
            return key == null ? null : extensions.remove(key.trim());
        }

        /** Clears all extension attachments on this account. */
        public void clearExtensions() {
            extensions.clear();
        }

        void appendLog(BankTransactionLog entry) {
            while (logs.size() >= MAX_TRANSACTION_LOGS) {
                logs.removeFirst();
            }
            logs.addLast(entry);
        }

        Map<String, Object> toDataMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("playerUuid", playerUuid.toString());
            map.put("displayName", displayName);
            map.put("balance", balance);
            if (payrollReserve.amount() > 0L) map.put("payrollReserveUc", payrollReserve.amount());
            if (activeCompanyId != null) {
                map.put("activeCompanyId", activeCompanyId);
            }
            List<Map<String, Object>> logMaps = new ArrayList<>(logs.size());
            for (BankTransactionLog log : logs) {
                logMaps.add(log.toDataMap());
            }
            map.put("logs", logMaps);
            if (!extensions.isEmpty()) {
                map.put("extensions", deepCopyJsonValue(extensions));
            }
            return map;
        }
    }

    /**
     * Mutable shared Guild/Company bank account accessible by members according to
     * {@link CompanyPermissionPolicy}.
     */
    public static final class CompanyAccount {
        private final String companyId;
        private String name;
        private UUID ownerUuid;
        private final Set<UUID> memberUuids = new LinkedHashSet<>();
        private String inviteCode;
        private long balance;
        private PayrollReserve payrollReserve = PayrollReserve.NONE;
        private final Deque<BankTransactionLog> logs = new ArrayDeque<>(MAX_TRANSACTION_LOGS);
        private final Map<String, Object> extensions = new LinkedHashMap<>();

        CompanyAccount(String companyId, String name, UUID ownerUuid, String inviteCode, long balance) {
            this.companyId = Objects.requireNonNull(companyId, "companyId must not be null");
            this.name = Objects.requireNonNull(name, "company name must not be null");
            this.ownerUuid = Objects.requireNonNull(ownerUuid, "ownerUuid must not be null");
            this.memberUuids.add(ownerUuid);
            this.inviteCode = Objects.requireNonNull(inviteCode, "inviteCode must not be null");
            this.balance = Math.max(0L, balance);
        }

        /** @return unique company identifier */
        public String companyId() {
            return companyId;
        }

        /** @return open {@link AccountId} for this company */
        public AccountId accountId() {
            return AccountId.company(companyId);
        }

        /** @return display name of the guild/company */
        public String name() {
            return name;
        }

        /** @return current company owner UUID */
        public UUID ownerUuid() {
            return ownerUuid;
        }

        /** @return unmodifiable set of member UUIDs (always includes owner) */
        public Set<UUID> memberUuids() {
            return Collections.unmodifiableSet(memberUuids);
        }

        /** @return current invite code for joining this company */
        public String inviteCode() {
            return inviteCode;
        }

        /** @return shared company balance in UC */
        public long balance() {
            return balance;
        }

        /** @return unmodifiable chronological list of up to 32 recent transactions */
        public List<BankTransactionLog> transactionLogs() {
            return Collections.unmodifiableList(new ArrayList<>(logs));
        }

        /** @return unmodifiable view of persisted namespaced extension attachments */
        public Map<String, Object> extensions() {
            return Collections.unmodifiableMap(extensions);
        }

        /**
         * Reads a persisted extension attachment by namespaced key.
         *
         * @param key namespaced key
         * @return attached value or {@code null}
         */
        public Object getExtension(String key) {
            return key == null ? null : extensions.get(key.trim());
        }

        /**
         * Stores or removes a JSON-compatible namespaced extension value.
         *
         * @param key non-blank namespaced key
         * @param value JSON-compatible value (or null to remove)
         */
        public void putExtension(String key, Object value) {
            putExtensionEntry(extensions, key, value);
        }

        /**
         * Removes an extension attachment by key.
         *
         * @param key extension key
         * @return previous value or {@code null}
         */
        public Object removeExtension(String key) {
            return key == null ? null : extensions.remove(key.trim());
        }

        /** Clears all extension attachments. */
        public void clearExtensions() {
            extensions.clear();
        }

        /**
         * Checks whether a player UUID is a member of this company.
         *
         * @param playerUuid candidate UUID
         * @return {@code true} if member
         */
        public boolean isMember(UUID playerUuid) {
            return playerUuid != null && memberUuids.contains(playerUuid);
        }

        void appendLog(BankTransactionLog entry) {
            while (logs.size() >= MAX_TRANSACTION_LOGS) {
                logs.removeFirst();
            }
            logs.addLast(entry);
        }

        Map<String, Object> toDataMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("companyId", companyId);
            map.put("name", name);
            map.put("ownerUuid", ownerUuid.toString());
            List<String> members = new ArrayList<>(memberUuids.size());
            for (UUID member : memberUuids) {
                members.add(member.toString());
            }
            map.put("memberUuids", members);
            map.put("inviteCode", inviteCode);
            map.put("balance", balance);
            if (payrollReserve.amount() > 0L) map.put("payrollReserveUc", payrollReserve.amount());
            List<Map<String, Object>> logMaps = new ArrayList<>(logs.size());
            for (BankTransactionLog log : logs) {
                logMaps.add(log.toDataMap());
            }
            map.put("logs", logMaps);
            if (!extensions.isEmpty()) {
                map.put("extensions", deepCopyJsonValue(extensions));
            }
            return map;
        }
    }

    /**
     * Mutable external custom-scope account (e.g. {@code mnera:escrow}, {@code mnera:insurance},
     * {@code mnera:treasury}, {@code mnera:exchange}, or any addon scope) whose balance is
     * strictly persisted and counted in global money supply {@code M}.
     */
    public static final class CustomAccount {
        private final AccountId accountId;
        private String displayName;
        private long balance;
        private final Deque<BankTransactionLog> logs = new ArrayDeque<>(MAX_TRANSACTION_LOGS);
        private final Map<String, Object> extensions = new LinkedHashMap<>();

        CustomAccount(AccountId accountId, String displayName, long balance) {
            Objects.requireNonNull(accountId, "accountId must not be null");
            if (!accountId.isCustomScope()) {
                throw new IllegalArgumentException(
                        "CustomAccount requires a custom scope (not personal/company/village): " + accountId);
            }
            this.accountId = accountId;
            this.displayName = (displayName == null || displayName.isBlank())
                    ? accountId.canonicalString()
                    : displayName.trim();
            this.balance = Math.max(0L, balance);
        }

        /** @return open namespaced account ID */
        public AccountId accountId() {
            return accountId;
        }

        /** @return display label for this external account */
        public String displayName() {
            return displayName;
        }

        /** @return current balance in UC */
        public long balance() {
            return balance;
        }

        /** @return unmodifiable list of up to 32 recent transaction logs */
        public List<BankTransactionLog> transactionLogs() {
            return Collections.unmodifiableList(new ArrayList<>(logs));
        }

        /** @return unmodifiable view of persisted namespaced extension attachments */
        public Map<String, Object> extensions() {
            return Collections.unmodifiableMap(extensions);
        }

        /** Reads a persisted extension attachment by key. */
        public Object getExtension(String key) {
            return key == null ? null : extensions.get(key.trim());
        }

        /** Stores or removes a JSON-compatible namespaced extension value. */
        public void putExtension(String key, Object value) {
            putExtensionEntry(extensions, key, value);
        }

        /** Removes an extension attachment by key. */
        public Object removeExtension(String key) {
            return key == null ? null : extensions.remove(key.trim());
        }

        /** Clears all extension attachments. */
        public void clearExtensions() {
            extensions.clear();
        }

        void appendLog(BankTransactionLog entry) {
            while (logs.size() >= MAX_TRANSACTION_LOGS) {
                logs.removeFirst();
            }
            logs.addLast(entry);
        }

        Map<String, Object> toDataMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("scope", accountId.scope());
            map.put("key", accountId.key());
            map.put("displayName", displayName);
            map.put("balance", balance);
            List<Map<String, Object>> logMaps = new ArrayList<>(logs.size());
            for (BankTransactionLog log : logs) {
                logMaps.add(log.toDataMap());
            }
            map.put("logs", logMaps);
            if (!extensions.isEmpty()) {
                map.put("extensions", deepCopyJsonValue(extensions));
            }
            return map;
        }
    }

    private final Map<UUID, PersonalAccount> personalAccounts = new LinkedHashMap<>();
    private final Map<String, CompanyAccount> companyAccounts = new LinkedHashMap<>();
    private final Map<AccountId, CustomAccount> customAccounts = new LinkedHashMap<>();
    private long nextCompanySequence = 1L;
    private CompanyPermissionPolicy instancePermissionPolicy;
    private EconomyEventBus instanceEventBus;

    /**
     * Creates an empty bank manager.
     */
    public BankAccountManager() {
    }

    /**
     * Overrides the {@link CompanyPermissionPolicy} for this manager instance
     * (null delegates to {@link CompanyPermissionPolicy.Holder#get()}).
     *
     * @param policy custom RBAC policy or null
     * @return this manager
     */
    public BankAccountManager setPermissionPolicy(CompanyPermissionPolicy policy) {
        this.instancePermissionPolicy = policy;
        return this;
    }

    /**
     * Overrides the {@link EconomyEventBus} for this manager instance
     * (null delegates to {@link EconomyEventBus#global()}).
     *
     * @param eventBus custom event bus or null
     * @return this manager
     */
    public BankAccountManager setEventBus(EconomyEventBus eventBus) {
        this.instanceEventBus = eventBus;
        return this;
    }

    private EconomyEventBus eventBus() {
        return instanceEventBus != null ? instanceEventBus : EconomyEventBus.global();
    }

    private CompanyPermissionPolicy.PermissionDecision checkCompanyPermission(
            CompanyAccount company,
            UUID actorUuid,
            CompanyPermissionPolicy.CompanyAction action,
            long amountUc) {
        return CompanyPermissionPolicy.Holder.evaluate(instancePermissionPolicy, company, actorUuid, action, amountUc);
    }

    /**
     * Returns an existing personal account or creates one with balance {@code 0}.
     * Also updates the cached display name when non-blank.
     *
     * @param playerUuid player UUID
     * @param displayName current player username
     * @return personal account
     */
    public synchronized PersonalAccount getOrCreatePersonal(UUID playerUuid, String displayName) {
        Objects.requireNonNull(playerUuid, "playerUuid must not be null");
        PersonalAccount existing = personalAccounts.get(playerUuid);
        if (existing != null) {
            if (displayName != null && !displayName.isBlank()) {
                existing.displayName = displayName;
            }
            return existing;
        }
        PersonalAccount created = new PersonalAccount(playerUuid, displayName, 0L, null);
        personalAccounts.put(playerUuid, created);
        return created;
    }

    /**
     * Looks up a personal account by player UUID.
     *
     * @param playerUuid player UUID
     * @return optional personal account
     */
    public synchronized Optional<PersonalAccount> getPersonal(UUID playerUuid) {
        return Optional.ofNullable(personalAccounts.get(playerUuid));
    }

    /**
     * Looks up a personal account by case-insensitive display name.
     *
     * @param displayName player name
     * @return optional matching account
     */
    public synchronized Optional<PersonalAccount> findPersonalByName(String displayName) {
        if (displayName == null || displayName.isBlank()) {
            return Optional.empty();
        }
        String needle = displayName.trim();
        for (PersonalAccount account : personalAccounts.values()) {
            if (account.displayName.equalsIgnoreCase(needle)) {
                return Optional.of(account);
            }
        }
        return Optional.empty();
    }

    /**
     * Looks up a company account by ID.
     *
     * @param companyId company identifier
     * @return optional company account
     */
    public synchronized Optional<CompanyAccount> getCompany(String companyId) {
        if (companyId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(companyAccounts.get(companyId));
    }

    /**
     * Returns an existing custom-scope account or creates one with balance {@code 0}.
     *
     * @param accountId custom-scope {@link AccountId} (e.g. {@code AccountId.of("mnera:escrow", "auction_1")})
     * @param displayName optional human-readable label
     * @return custom account
     */
    public synchronized CustomAccount getOrCreateCustomAccount(AccountId accountId, String displayName) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        if (!accountId.isCustomScope()) {
            throw new IllegalArgumentException("Expected custom scope AccountId, got: " + accountId);
        }
        CustomAccount existing = customAccounts.get(accountId);
        if (existing != null) {
            if (displayName != null && !displayName.isBlank()) {
                existing.displayName = displayName.trim();
            }
            return existing;
        }
        CustomAccount created = new CustomAccount(accountId, displayName, 0L);
        customAccounts.put(accountId, created);
        return created;
    }

    /**
     * Looks up a custom-scope account by {@link AccountId}.
     *
     * @param accountId custom account identifier
     * @return optional custom account
     */
    public synchronized Optional<CustomAccount> getCustomAccount(AccountId accountId) {
        return accountId == null ? Optional.empty() : Optional.ofNullable(customAccounts.get(accountId));
    }

    /**
     * Removes a custom-scope account ONLY when its balance is {@code 0}, preventing accidental
     * destruction of active money supply {@code M}.
     *
     * @param accountId custom account identifier
     * @return {@code true} if present, empty (0 UC), and removed
     */
    public synchronized boolean removeCustomAccount(AccountId accountId) {
        if (accountId == null) {
            return false;
        }
        CustomAccount existing = customAccounts.get(accountId);
        if (existing == null || existing.balance != 0L) {
            return false;
        }
        existing.clearExtensions();
        customAccounts.remove(accountId);
        return true;
    }

    /** @return unmodifiable map of all custom-scope accounts */
    public synchronized Map<AccountId, CustomAccount> allCustomAccounts() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(customAccounts));
    }

    /**
     * Returns all companies that the given player belongs to.
     *
     * @param playerUuid player UUID
     * @return list of companies
     */
    public synchronized List<CompanyAccount> getCompaniesForPlayer(UUID playerUuid) {
        if (playerUuid == null) {
            return Collections.emptyList();
        }
        List<CompanyAccount> result = new ArrayList<>();
        for (CompanyAccount company : companyAccounts.values()) {
            if (company.isMember(playerUuid)) {
                result.add(company);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Checks whether a player can create or join another company without exceeding
     * {@link #MAX_COMPANIES_PER_PLAYER}.
     *
     * @param playerUuid player UUID
     * @return {@code true} if below the per-player company limit
     */
    public boolean canJoinAnotherCompany(UUID playerUuid) {
        return getCompaniesForPlayer(playerUuid).size() < MAX_COMPANIES_PER_PLAYER;
    }

    /**
     * Creates a new shared Guild/Company account owned by {@code ownerUuid}.
     *
     * @param ownerUuid founding player UUID
     * @param ownerName founding player display name
     * @param companyName desired company name (trimmed and capped at {@value #MAX_COMPANY_NAME_LENGTH} chars)
     * @return created company account
     * @throws IllegalArgumentException if {@code companyName} is blank
     * @throws IllegalStateException if the player already belongs to {@value #MAX_COMPANIES_PER_PLAYER} companies
     */
    public synchronized CompanyAccount createCompany(UUID ownerUuid, String ownerName, String companyName) {
        Objects.requireNonNull(ownerUuid, "ownerUuid must not be null");
        if (companyName == null || companyName.isBlank()) {
            throw new IllegalArgumentException("Company name must not be blank");
        }
        if (!canJoinAnotherCompany(ownerUuid)) {
            throw new IllegalStateException("status.mnera.atm.company_limit");
        }
        String trimmedName = companyName.trim();
        if (trimmedName.length() > MAX_COMPANY_NAME_LENGTH) {
            trimmedName = trimmedName.substring(0, MAX_COMPANY_NAME_LENGTH);
        }
        getOrCreatePersonal(ownerUuid, ownerName);
        String id = "co_" + nextCompanySequence++;
        while (companyAccounts.containsKey(id)) {
            id = "co_" + nextCompanySequence++;
        }
        EconomyEventBus bus = eventBus();
        if (bus.hasListeners(PartnershipLifecycleEvent.Pre.class)) {
            PartnershipLifecycleEvent.Pre pre = bus.post(new PartnershipLifecycleEvent.Pre(
                    PartnershipLifecycleEvent.Phase.COMPANY_CREATED,
                    null, ownerUuid, id, 0L, 0, 0, Map.of(), 0L));
            if (pre.isCancelled()) {
                throw new IllegalStateException(pre.cancelReason());
            }
        }
        String code = generateUniqueInviteCode();
        CompanyAccount company = new CompanyAccount(id, trimmedName, ownerUuid, code, 0L);
        companyAccounts.put(id, company);
        if (bus.hasListeners(PartnershipLifecycleEvent.Post.class)) {
            bus.post(new PartnershipLifecycleEvent.Post(
                    PartnershipLifecycleEvent.Phase.COMPANY_CREATED,
                    null, ownerUuid, id, 0L, 0, 0, Map.of(), 0L));
        }
        return company;
    }

    /**
     * Adds a member to a company account (governed by {@link CompanyPermissionPolicy}).
     *
     * @param actorUuid requesting player UUID
     * @param companyId target company ID
     * @param targetUuid player UUID to add
     * @param targetName display name of added player
     * @return operation result
     */
    public synchronized BankResult addCompanyMember(UUID actorUuid, String companyId, UUID targetUuid, String targetName) {
        CompanyAccount company = companyAccounts.get(companyId);
        if (company == null) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", null, 0L);
        }
        CompanyPermissionPolicy.PermissionDecision decision = checkCompanyPermission(
                company, actorUuid, CompanyPermissionPolicy.CompanyAction.MANAGE_MEMBERS, 0L);
        if (!decision.allowed()) {
            return BankResult.fail(decision.denialReasonKey(), AccountRef.company(companyId), company.balance);
        }
        if (!company.isMember(targetUuid) && !canJoinAnotherCompany(targetUuid)) {
            return BankResult.fail("status.mnera.atm.company_limit", AccountRef.company(companyId), company.balance);
        }
        getOrCreatePersonal(targetUuid, targetName);
        company.memberUuids.add(targetUuid);
        return BankResult.ok(AccountRef.company(companyId), company.balance);
    }

    /**
     * Joins a company account using its invite code (case-insensitive; supports both current
     * {@code MNERA-} codes and legacy saved codes).
     *
     * @param playerUuid joining player UUID
     * @param displayName joining player name
     * @param inviteCode invite code
     * @return operation result referencing the joined company on success
     */
    public synchronized BankResult joinCompanyByInviteCode(UUID playerUuid, String displayName, String inviteCode) {
        if (inviteCode == null || inviteCode.isBlank()) {
            return BankResult.fail("status.mnera.atm.invalid_invite", null, 0L);
        }
        String normalized = inviteCode.trim().toUpperCase(Locale.ROOT);
        for (CompanyAccount company : companyAccounts.values()) {
            if (company.inviteCode.equalsIgnoreCase(normalized)) {
                if (!company.isMember(playerUuid) && !canJoinAnotherCompany(playerUuid)) {
                    return BankResult.fail("status.mnera.atm.company_limit", AccountRef.company(company.companyId), company.balance);
                }
                getOrCreatePersonal(playerUuid, displayName);
                company.memberUuids.add(playerUuid);
                return BankResult.ok(AccountRef.company(company.companyId), company.balance);
            }
        }
        return BankResult.fail("status.mnera.atm.invalid_invite", null, 0L);
    }

    /**
     * Regenerates a company's invite code (governed by {@link CompanyPermissionPolicy}).
     *
     * @param actorUuid requesting player UUID
     * @param companyId company ID
     * @return new invite code, or empty if unauthorized or company missing
     */
    public synchronized Optional<String> regenerateInviteCode(UUID actorUuid, String companyId) {
        CompanyAccount company = companyAccounts.get(companyId);
        if (company == null) {
            return Optional.empty();
        }
        CompanyPermissionPolicy.PermissionDecision decision = checkCompanyPermission(
                company, actorUuid, CompanyPermissionPolicy.CompanyAction.REGENERATE_INVITE, 0L);
        if (!decision.allowed()) {
            return Optional.empty();
        }
        company.inviteCode = generateUniqueInviteCode();
        return Optional.of(company.inviteCode);
    }

    /**
     * Removes a player from a company account.
     *
     * <p>If the owner leaves while other members remain, ownership transfers to the next member.
     * If the last member leaves, any remaining balance is refunded to their personal account,
     * a {@link PartnershipLifecycleEvent.Post} ({@code COMPANY_DISSOLVED}) notification carrying a
     * snapshot of the company's persisted {@code extensions} is fired for addon cleanup, and the
     * company is dissolved so no funds are ever lost.
     *
     * @param playerUuid leaving player UUID
     * @param companyId company ID
     * @param timestamp world tick or epoch millis
     * @return operation result
     */
    public synchronized BankResult leaveCompany(UUID playerUuid, String companyId, long timestamp) {
        CompanyAccount company = companyAccounts.get(companyId);
        if (company == null) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", null, 0L);
        }
        if (!company.isMember(playerUuid)) {
            return BankResult.fail("status.mnera.hub.not_owner", AccountRef.company(companyId), company.balance);
        }

        boolean willDissolve = company.memberUuids.size() == 1;
        Map<String, Object> extSnapshot = willDissolve ? new LinkedHashMap<>(company.extensions) : Map.of();
        EconomyEventBus bus = eventBus();
        if (willDissolve && bus.hasListeners(PartnershipLifecycleEvent.Pre.class)) {
            PartnershipLifecycleEvent.Pre pre = bus.post(new PartnershipLifecycleEvent.Pre(
                    PartnershipLifecycleEvent.Phase.COMPANY_DISSOLVED,
                    null, playerUuid, companyId, company.balance, 0, 0, extSnapshot, timestamp));
            if (pre.isCancelled()) {
                return BankResult.fail(pre.cancelReason(), AccountRef.company(companyId), company.balance);
            }
        }

        company.memberUuids.remove(playerUuid);
        PersonalAccount personal = getOrCreatePersonal(playerUuid, null);
        if (companyId.equals(personal.activeCompanyId)) {
            personal.activeCompanyId = null;
        }

        if (company.memberUuids.isEmpty()) {
            long remaining = company.balance;
            company.balance = 0L;
            if (remaining > 0L) {
                personal.balance = saturatedAdd(personal.balance, remaining);
                personal.appendLog(new BankTransactionLog(
                        timestamp,
                        TransactionType.COMPANY_DISSOLVE,
                        remaining,
                        personal.balance,
                        company.name,
                        "Company dissolved refund"
                ));
            }
            company.clearExtensions();
            companyAccounts.remove(companyId);
            if (bus.hasListeners(PartnershipLifecycleEvent.Post.class)) {
                bus.post(new PartnershipLifecycleEvent.Post(
                        PartnershipLifecycleEvent.Phase.COMPANY_DISSOLVED,
                        null, playerUuid, companyId, remaining, 0, 0, extSnapshot, timestamp));
            }
            return BankResult.ok(AccountRef.personal(playerUuid), personal.balance);
        }

        if (company.ownerUuid.equals(playerUuid)) {
            company.ownerUuid = company.memberUuids.iterator().next();
        }
        return BankResult.ok(AccountRef.personal(playerUuid), personal.balance);
    }

    /**
     * Switches a player's active settlement account to a company (if non-null and player is a member)
     * or back to their personal account (if {@code companyId == null}).
     *
     * @param playerUuid player UUID
     * @param companyId target company ID, or {@code null} for personal settlement
     * @return operation result
     */
    public synchronized BankResult setActiveCompany(UUID playerUuid, String companyId) {
        PersonalAccount personal = getOrCreatePersonal(playerUuid, null);
        if (companyId == null || companyId.isBlank()) {
            personal.activeCompanyId = null;
            return BankResult.ok(AccountRef.personal(playerUuid), personal.balance);
        }
        CompanyAccount company = companyAccounts.get(companyId);
        if (company == null) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", AccountRef.personal(playerUuid), personal.balance);
        }
        if (!company.isMember(playerUuid)) {
            return BankResult.fail("status.mnera.hub.not_owner", AccountRef.personal(playerUuid), personal.balance);
        }
        personal.activeCompanyId = companyId;
        return BankResult.ok(AccountRef.company(companyId), company.balance);
    }

    /**
     * Resolves the effective settlement account (personal vs company) for a player.
     * Falls back cleanly to personal if the active company was dissolved or membership ended.
     *
     * @param playerUuid player UUID
     * @return active settlement account reference
     */
    public synchronized AccountRef resolveSettlementAccount(UUID playerUuid) {
        PersonalAccount personal = getOrCreatePersonal(playerUuid, null);
        if (personal.activeCompanyId != null) {
            CompanyAccount company = companyAccounts.get(personal.activeCompanyId);
            if (company != null && company.isMember(playerUuid)) {
                return AccountRef.company(company.companyId);
            }
            personal.activeCompanyId = null;
        }
        return AccountRef.personal(playerUuid);
    }

    /**
     * Returns the current UC balance of a player's active settlement account.
     *
     * @param playerUuid player UUID
     * @return balance in UC
     */
    public long getActiveBalance(UUID playerUuid) {
        return getBalance(resolveSettlementAccount(playerUuid));
    }

    /** Looks up the wage-only spending limit for the signed account without creating it. */
    public synchronized PayrollReserve payrollReserve(AccountId account) {
        if (account == null) return PayrollReserve.NONE;
        if (account.isPersonal()) {
            return account.keyAsUuid().map(personalAccounts::get).map(a -> a.payrollReserve)
                    .orElse(PayrollReserve.NONE);
        }
        CompanyAccount company = account.isCompany() ? companyAccounts.get(account.key()) : null;
        return company == null ? PayrollReserve.NONE : company.payrollReserve;
    }

    /** Only the personal account owner or company owner may disclose or change the shared floor. */
    public synchronized boolean canManagePayrollReserve(AccountId account, UUID actor) {
        if (account == null || actor == null) return false;
        if (account.isPersonal()) return account.key().equals(actor.toString()) && personalAccounts.containsKey(actor);
        CompanyAccount company = account.isCompany() ? companyAccounts.get(account.key()) : null;
        return company != null && actor.equals(company.ownerUuid()) && checkCompanyPermission(company, actor,
                CompanyPermissionPolicy.CompanyAction.MODIFY_SETTINGS, 0L).allowed();
    }

    /** Changes the floor without moving money or altering a different village's paid work. */
    public synchronized boolean setPayrollReserve(AccountId account, UUID actor, long expectedRevision, long amount) {
        if (amount < 0L || !canManagePayrollReserve(account, actor)) return false;
        PayrollReserve current = payrollReserve(account);
        if (current.revision() != expectedRevision || amount == current.amount()) return false;
        PayrollReserve updated = new PayrollReserve(amount, current.revision() + 1L);
        if (account.isPersonal()) personalAccounts.get(actor).payrollReserve = updated;
        else companyAccounts.get(account.key()).payrollReserve = updated;
        return true;
    }

    /**
     * Returns the current UC balance for a specific legacy account reference.
     *
     * @param ref account reference
     * @return balance in UC, or {@code 0} if not found
     */
    public synchronized long getBalance(AccountRef ref) {
        if (ref == null) {
            return 0L;
        }
        if (ref.scope() == AccountScope.PERSONAL) {
            PersonalAccount acc = personalAccounts.get(UUID.fromString(ref.accountId()));
            return acc == null ? 0L : acc.balance;
        }
        CompanyAccount company = companyAccounts.get(ref.accountId());
        return company == null ? 0L : company.balance;
    }

    /**
     * Returns the current UC balance for any personal, company, or custom-scope {@link AccountId}.
     *
     * @param accountId open account ID
     * @return balance in UC, or {@code 0L} if absent
     */
    public synchronized long getBalance(AccountId accountId) {
        if (accountId == null) {
            return 0L;
        }
        if (accountId.isPersonal()) {
            return accountId.keyAsUuid().map(personalAccounts::get).map(a -> a.balance).orElse(0L);
        }
        if (accountId.isCompany()) {
            CompanyAccount co = companyAccounts.get(accountId.key());
            return co == null ? 0L : co.balance;
        }
        if (accountId.isCustomScope()) {
            CustomAccount custom = customAccounts.get(accountId);
            return custom == null ? 0L : custom.balance;
        }
        return 0L;
    }

    /**
     * Returns whether an account exists in this manager for the given open {@link AccountId}
     * (personal, company, or custom scope).
     *
     * @param accountId open account ID
     * @return {@code true} if present
     */
    public synchronized boolean accountExists(AccountId accountId) {
        if (accountId == null) {
            return false;
        }
        if (accountId.isPersonal()) {
            return accountId.keyAsUuid().map(personalAccounts::containsKey).orElse(false);
        }
        if (accountId.isCompany()) {
            return companyAccounts.containsKey(accountId.key());
        }
        if (accountId.isCustomScope()) {
            return customAccounts.containsKey(accountId);
        }
        return false;
    }

    /**
     * Returns recent transaction logs for a legacy account reference.
     *
     * @param ref account reference
     * @return unmodifiable list of up to 32 recent logs
     */
    public synchronized List<BankTransactionLog> getTransactionLogs(AccountRef ref) {
        if (ref == null) {
            return Collections.emptyList();
        }
        if (ref.scope() == AccountScope.PERSONAL) {
            PersonalAccount acc = personalAccounts.get(UUID.fromString(ref.accountId()));
            return acc == null ? Collections.emptyList() : acc.transactionLogs();
        }
        CompanyAccount company = companyAccounts.get(ref.accountId());
        return company == null ? Collections.emptyList() : company.transactionLogs();
    }

    /**
     * Returns recent transaction logs for any personal, company, or custom-scope {@link AccountId}.
     *
     * @param accountId open account ID
     * @return unmodifiable list of up to 32 recent logs
     */
    public synchronized List<BankTransactionLog> getTransactionLogs(AccountId accountId) {
        if (accountId == null) {
            return Collections.emptyList();
        }
        if (accountId.isPersonal()) {
            return accountId.keyAsUuid()
                    .map(personalAccounts::get)
                    .map(PersonalAccount::transactionLogs)
                    .orElse(Collections.emptyList());
        }
        if (accountId.isCompany()) {
            CompanyAccount co = companyAccounts.get(accountId.key());
            return co == null ? Collections.emptyList() : co.transactionLogs();
        }
        if (accountId.isCustomScope()) {
            CustomAccount custom = customAccounts.get(accountId);
            return custom == null ? Collections.emptyList() : custom.transactionLogs();
        }
        return Collections.emptyList();
    }

    /**
     * Deposits a positive UC cash amount 1:1 into the player's active settlement account.
     *
     * @param playerUuid player UUID
     * @param amount positive UC amount
     * @param timestamp world tick or epoch millis
     * @param memo optional memo
     * @return bank result
     */
    public synchronized BankResult deposit(UUID playerUuid, long amount, long timestamp, String memo) {
        AccountRef ref = resolveSettlementAccount(playerUuid);
        if (ref.scope() == AccountScope.COMPANY) {
            CompanyAccount co = companyAccounts.get(ref.accountId());
            CompanyPermissionPolicy.PermissionDecision decision = checkCompanyPermission(
                    co, playerUuid, CompanyPermissionPolicy.CompanyAction.DEPOSIT, amount);
            if (!decision.allowed()) {
                return BankResult.fail(decision.denialReasonKey(), ref, getBalance(ref));
            }
        }
        return creditAccount(ref, amount, TransactionType.DEPOSIT, timestamp, "ATM Cash", memo);
    }

    /**
     * Deposits a map of physical coins into the player's active settlement account.
     *
     * @param playerUuid player UUID
     * @param coins coin counts by denomination
     * @param timestamp world tick or epoch millis
     * @param memo optional memo
     * @return bank result
     */
    public BankResult depositCoins(
            UUID playerUuid,
            Map<CurrencyDenomination, Integer> coins,
            long timestamp,
            String memo
    ) {
        long value = CurrencyDenomination.totalValue(coins);
        return deposit(playerUuid, value, timestamp, memo);
    }

    /**
     * Withdraws a positive UC cash amount 1:1 from the player's active settlement account.
     *
     * @param playerUuid player UUID
     * @param amount positive UC amount
     * @param timestamp world tick or epoch millis
     * @param memo optional memo
     * @return bank result
     */
    public synchronized BankResult withdraw(UUID playerUuid, long amount, long timestamp, String memo) {
        AccountRef ref = resolveSettlementAccount(playerUuid);
        if (ref.scope() == AccountScope.COMPANY) {
            CompanyAccount co = companyAccounts.get(ref.accountId());
            CompanyPermissionPolicy.PermissionDecision decision = checkCompanyPermission(
                    co, playerUuid, CompanyPermissionPolicy.CompanyAction.WITHDRAW, amount);
            if (!decision.allowed()) {
                return BankResult.fail(decision.denialReasonKey(), ref, getBalance(ref));
            }
        }
        return debitAccount(ref, amount, TransactionType.WITHDRAW, timestamp, "ATM Cash", memo);
    }

    /**
     * Withdraws a specific count of a chosen denomination from the player's active settlement account.
     *
     * @param playerUuid player UUID
     * @param denomination requested coin denomination
     * @param count requested coin count (>= 1)
     * @param timestamp world tick or epoch millis
     * @param memo optional memo
     * @return bank result
     */
    public BankResult withdrawDenominated(
            UUID playerUuid,
            CurrencyDenomination denomination,
            int count,
            long timestamp,
            String memo
    ) {
        Objects.requireNonNull(denomination, "denomination must not be null");
        if (count <= 0) {
            AccountRef ref = resolveSettlementAccount(playerUuid);
            return BankResult.fail("status.mnera.atm.invalid_amount", ref, getBalance(ref));
        }
        long amount = Math.multiplyExact(denomination.value(), count);
        return withdraw(playerUuid, amount, timestamp, memo);
    }

    /**
     * Transfers UC 1:1 from the sender's active settlement account to a target player's personal account.
     *
     * @param senderUuid sending player UUID
     * @param targetPlayerUuid receiving player UUID
     * @param amount positive UC amount
     * @param timestamp world tick or epoch millis
     * @param memo optional memo
     * @return bank result for sender's account
     */
    public synchronized BankResult transferToPlayer(
            UUID senderUuid,
            UUID targetPlayerUuid,
            long amount,
            long timestamp,
            String memo
    ) {
        AccountRef from = resolveSettlementAccount(senderUuid);
        if (from.scope() == AccountScope.COMPANY) {
            CompanyAccount co = companyAccounts.get(from.accountId());
            CompanyPermissionPolicy.PermissionDecision decision = checkCompanyPermission(
                    co, senderUuid, CompanyPermissionPolicy.CompanyAction.TRANSFER, amount);
            if (!decision.allowed()) {
                return BankResult.fail(decision.denialReasonKey(), from, getBalance(from));
            }
        }
        getOrCreatePersonal(targetPlayerUuid, null);
        return transfer(from, AccountRef.personal(targetPlayerUuid), amount, timestamp, memo);
    }

    /**
     * Transfers UC 1:1 from the sender's active settlement account to a target company account.
     *
     * @param senderUuid sending player UUID
     * @param targetCompanyId receiving company ID
     * @param amount positive UC amount
     * @param timestamp world tick or epoch millis
     * @param memo optional memo
     * @return bank result for sender's account
     */
    public synchronized BankResult transferToCompany(
            UUID senderUuid,
            String targetCompanyId,
            long amount,
            long timestamp,
            String memo
    ) {
        AccountRef from = resolveSettlementAccount(senderUuid);
        if (from.scope() == AccountScope.COMPANY) {
            CompanyAccount co = companyAccounts.get(from.accountId());
            CompanyPermissionPolicy.PermissionDecision decision = checkCompanyPermission(
                    co, senderUuid, CompanyPermissionPolicy.CompanyAction.TRANSFER, amount);
            if (!decision.allowed()) {
                return BankResult.fail(decision.denialReasonKey(), from, getBalance(from));
            }
        }
        if (!companyAccounts.containsKey(targetCompanyId)) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", from, getBalance(from));
        }
        return transfer(from, AccountRef.company(targetCompanyId), amount, timestamp, memo);
    }

    /**
     * Executes an atomic 1:1 transfer between any two valid {@link AccountRef}s, dispatching
     * two-phase {@link BankTransactionEvent} hooks (including balanced tax/fee split legs).
     *
     * @param from source account
     * @param to destination account
     * @param amount positive UC amount
     * @param timestamp world tick or epoch millis
     * @param memo optional transfer note
     * @return bank result for source account
     */
    public synchronized BankResult transfer(AccountRef from, AccountRef to, long amount, long timestamp, String memo) {
        if (from == null || to == null) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", from, 0L);
        }
        if (from.equals(to)) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", from, getBalance(from));
        }
        if (amount <= 0L) {
            return BankResult.fail("status.mnera.atm.invalid_amount", from, getBalance(from));
        }
        if (!accountExists(from) || !accountExists(to)) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", from, getBalance(from));
        }

        AccountId fromId = from.toAccountId();
        AccountId toId = to.toAccountId();
        long effectiveAmount = amount;
        List<LedgerLeg> extraLegs = List.of();
        String txId = "bank_tx_" + timestamp + "_" + from.accountId();
        EconomyEventBus bus = eventBus();
        if (bus.hasListeners(BankTransactionEvent.Pre.class)) {
            List<LedgerLeg> baseLegs = List.of(
                    LedgerLeg.debit(fromId, amount, TransactionKind.TRANSFER_OUT, describeAccount(to), memo),
                    LedgerLeg.credit(toId, amount, TransactionKind.TRANSFER_IN, describeAccount(from), memo));
            BankTransactionEvent.Pre pre = bus.post(new BankTransactionEvent.Pre(
                    txId,
                    MonetaryFlowKind.TRANSFER,
                    TransactionKind.TRANSFER_OUT,
                    fromId,
                    toId,
                    amount,
                    baseLegs,
                    memo,
                    timestamp));
            if (pre.isCancelled()) {
                return BankResult.fail(pre.cancelReason(), from, getBalance(from));
            }
            effectiveAmount = pre.amountUc();
            extraLegs = pre.extraLegs();
        }

        List<LedgerLeg> allLegs = new ArrayList<>(2 + extraLegs.size());
        allLegs.add(LedgerLeg.debit(fromId, effectiveAmount, TransactionKind.TRANSFER_OUT, describeAccount(to), memo));
        allLegs.add(LedgerLeg.credit(toId, effectiveAmount, TransactionKind.TRANSFER_IN, describeAccount(from), memo));
        allLegs.addAll(extraLegs);

        // Conservation & atomic solvency validation across all legs (including any Pre-event split legs)
        long sum = 0L;
        Map<AccountId, Long> netDeltas = new LinkedHashMap<>();
        try {
            for (LedgerLeg leg : allLegs) {
                sum = Math.addExact(sum, leg.deltaUc());
                netDeltas.merge(leg.accountId(), leg.deltaUc(), Math::addExact);
            }
        } catch (ArithmeticException ex) {
            return BankResult.fail("status.mnera.atm.invalid_amount", from, getBalance(from));
        }
        if (sum != 0L) {
            return BankResult.fail("status.mnera.ledger.unbalanced_transfer", from, getBalance(from));
        }

        for (Map.Entry<AccountId, Long> entry : netDeltas.entrySet()) {
            AccountId accId = entry.getKey();
            long delta = entry.getValue();
            if (!accountExists(accId)) {
                if (accId.isCustomScope() && delta > 0L) {
                    getOrCreateCustomAccount(accId, accId.canonicalString());
                } else {
                    return BankResult.fail("status.mnera.atm.invalid_recipient", from, getBalance(from));
                }
            }
            long cur = getBalance(accId);
            if (delta < 0L && cur < Math.negateExact(delta)) {
                return BankResult.fail("status.mnera.atm.insufficient_balance", from, getBalance(from));
            }
            if (delta > 0L && Long.MAX_VALUE - cur < delta) {
                return BankResult.fail("status.mnera.atm.invalid_amount", from, getBalance(from));
            }
        }

        for (LedgerLeg leg : allLegs) {
            applyDirectBalanceDelta(
                    leg.accountId(), leg.deltaUc(), leg.kind(), timestamp, leg.counterparty(), leg.memo());
        }

        if (bus.hasListeners(BankTransactionEvent.Post.class)) {
            bus.post(new BankTransactionEvent.Post(
                    txId,
                    MonetaryFlowKind.TRANSFER,
                    TransactionKind.TRANSFER_OUT,
                    allLegs,
                    0L,
                    memo,
                    timestamp));
        }
        return BankResult.ok(from, getBalance(from));
    }

    /**
     * Credits a specific personal or company account directly (used by trade settlements and deposits).
     *
     * @param ref account reference
     * @param amount positive UC amount
     * @param type transaction log type
     * @param timestamp world tick or epoch millis
     * @param counterparty label of counterparty
     * @param memo optional note
     * @return bank result
     */
    public synchronized BankResult creditAccount(
            AccountRef ref,
            long amount,
            TransactionType type,
            long timestamp,
            String counterparty,
            String memo
    ) {
        if (ref == null || !accountExists(ref)) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", ref, 0L);
        }
        if (amount <= 0L) {
            return BankResult.fail("status.mnera.atm.invalid_amount", ref, getBalance(ref));
        }
        AccountId accId = ref.toAccountId();
        TransactionKind kind = TransactionKind.fromLegacy(type == null ? TransactionType.SYSTEM_ADJUST : type);
        long effectiveAmount = amount;
        EconomyEventBus bus = eventBus();
        if (bus.hasListeners(BankTransactionEvent.Pre.class)) {
            BankTransactionEvent.Pre pre = bus.post(new BankTransactionEvent.Pre(
                    "credit_" + timestamp + "_" + ref.accountId(),
                    MonetaryFlowKind.TRANSFER,
                    kind,
                    accId,
                    null,
                    amount,
                    List.of(LedgerLeg.credit(accId, amount, kind, counterparty, memo)),
                    memo,
                    timestamp));
            if (pre.isCancelled()) {
                return BankResult.fail(pre.cancelReason(), ref, getBalance(ref));
            }
            effectiveAmount = pre.amountUc();
        }
        long newBal = applyDirectBalanceDelta(accId, effectiveAmount, kind, timestamp, counterparty, memo);
        if (bus.hasListeners(BankTransactionEvent.Post.class)) {
            bus.post(new BankTransactionEvent.Post(
                    "credit_" + timestamp + "_" + ref.accountId(),
                    MonetaryFlowKind.TRANSFER,
                    kind,
                    List.of(LedgerLeg.credit(accId, effectiveAmount, kind, counterparty, memo)),
                    0L,
                    memo,
                    timestamp));
        }
        return BankResult.ok(ref, newBal);
    }

    /**
     * Debits a specific personal or company account if sufficient balance is available.
     *
     * @param ref account reference
     * @param amount positive UC amount
     * @param type transaction log type
     * @param timestamp world tick or epoch millis
     * @param counterparty label of counterparty
     * @param memo optional note
     * @return bank result
     */
    public synchronized BankResult debitAccount(
            AccountRef ref,
            long amount,
            TransactionType type,
            long timestamp,
            String counterparty,
            String memo
    ) {
        if (ref == null || !accountExists(ref)) {
            return BankResult.fail("status.mnera.atm.invalid_recipient", ref, 0L);
        }
        if (amount <= 0L) {
            return BankResult.fail("status.mnera.atm.invalid_amount", ref, getBalance(ref));
        }
        AccountId accId = ref.toAccountId();
        TransactionKind kind = TransactionKind.fromLegacy(type == null ? TransactionType.SYSTEM_ADJUST : type);
        long effectiveAmount = amount;
        EconomyEventBus bus = eventBus();
        if (bus.hasListeners(BankTransactionEvent.Pre.class)) {
            BankTransactionEvent.Pre pre = bus.post(new BankTransactionEvent.Pre(
                    "debit_" + timestamp + "_" + ref.accountId(),
                    MonetaryFlowKind.TRANSFER,
                    kind,
                    accId,
                    null,
                    amount,
                    List.of(LedgerLeg.debit(accId, amount, kind, counterparty, memo)),
                    memo,
                    timestamp));
            if (pre.isCancelled()) {
                return BankResult.fail(pre.cancelReason(), ref, getBalance(ref));
            }
            effectiveAmount = pre.amountUc();
        }
        long currentBal = getBalance(ref);
        if (currentBal < effectiveAmount) {
            return BankResult.fail("status.mnera.atm.insufficient_balance", ref, currentBal);
        }
        long newBal = applyDirectBalanceDelta(accId, -effectiveAmount, kind, timestamp, counterparty, memo);
        if (bus.hasListeners(BankTransactionEvent.Post.class)) {
            bus.post(new BankTransactionEvent.Post(
                    "debit_" + timestamp + "_" + ref.accountId(),
                    MonetaryFlowKind.TRANSFER,
                    kind,
                    List.of(LedgerLeg.debit(accId, effectiveAmount, kind, counterparty, memo)),
                    0L,
                    memo,
                    timestamp));
        }
        return BankResult.ok(ref, newBal);
    }

    /**
     * Low-level balance mutation primitive invoked by {@link com.monetera.mnera.api.ledger.LedgerService}
     * after atomic multi-leg conservation and solvency validation have already succeeded.
     *
     * <p>External callers should use {@link com.monetera.mnera.api.ledger.LedgerService#execute}
     * rather than calling this method directly so global {@code M} remains strictly conserved.
     *
     * @param accountId target personal, company, or custom-scope account
     * @param deltaUc signed balance delta
     * @param kind open transaction kind
     * @param timestamp world tick
     * @param counterparty counterparty label
     * @param memo optional memo
     * @return new account balance after mutation
     */
    public synchronized long applyLedgerDeltaInternal(
            AccountId accountId,
            long deltaUc,
            TransactionKind kind,
            long timestamp,
            String counterparty,
            String memo) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        if (accountId.isVillage()) {
            throw new IllegalArgumentException("Village accounts are managed by VillageAccountAdapter, not BankAccountManager");
        }
        return applyDirectBalanceDelta(accountId, deltaUc, kind, timestamp, counterparty, memo);
    }

    private long applyDirectBalanceDelta(
            AccountId accountId,
            long deltaUc,
            TransactionKind kind,
            long timestamp,
            String counterparty,
            String memo) {
        TransactionType legacyType = kind == null ? TransactionType.SYSTEM_ADJUST : kind.toLegacyOrSystemAdjust();
        String effectiveMemo = (memo == null || memo.isBlank()) && kind != null ? kind.id() : memo;
        if (accountId.isPersonal()) {
            PersonalAccount acc = personalAccounts.get(UUID.fromString(accountId.key()));
            if (acc == null) {
                throw new IllegalStateException("Personal account not found: " + accountId);
            }
            acc.balance = deltaUc >= 0L ? saturatedAdd(acc.balance, deltaUc) : Math.max(0L, acc.balance + deltaUc);
            acc.appendLog(new BankTransactionLog(timestamp, legacyType, deltaUc, acc.balance, counterparty, effectiveMemo));
            return acc.balance;
        }
        if (accountId.isCompany()) {
            CompanyAccount co = companyAccounts.get(accountId.key());
            if (co == null) {
                throw new IllegalStateException("Company account not found: " + accountId);
            }
            co.balance = deltaUc >= 0L ? saturatedAdd(co.balance, deltaUc) : Math.max(0L, co.balance + deltaUc);
            co.appendLog(new BankTransactionLog(timestamp, legacyType, deltaUc, co.balance, counterparty, effectiveMemo));
            return co.balance;
        }
        CustomAccount custom = customAccounts.get(accountId);
        if (custom == null) {
            throw new IllegalStateException("Custom account not found: " + accountId);
        }
        custom.balance = deltaUc >= 0L ? saturatedAdd(custom.balance, deltaUc) : Math.max(0L, custom.balance + deltaUc);
        custom.appendLog(new BankTransactionLog(timestamp, legacyType, deltaUc, custom.balance, counterparty, effectiveMemo));
        return custom.balance;
    }

    /**
     * Sums all custom-scope external account balances.
     *
     * @return combined UC across all custom-scope accounts
     */
    public synchronized long getTotalCustomAccountsBalance() {
        long sum = 0L;
        for (CustomAccount custom : customAccounts.values()) {
            sum = saturatedAdd(sum, custom.balance);
        }
        return sum;
    }

    /**
     * Sums ALL personal, company, and custom-scope external account balances for
     * {@link MacroEconomyEngine} money supply {@code M} tracking.
     *
     * @return combined UC across all personal, guild, and custom-scope accounts
     */
    public synchronized long getTotalCombinedBalance() {
        long sum = 0L;
        for (PersonalAccount acc : personalAccounts.values()) {
            sum = saturatedAdd(sum, acc.balance);
        }
        for (CompanyAccount co : companyAccounts.values()) {
            sum = saturatedAdd(sum, co.balance);
        }
        for (CustomAccount custom : customAccounts.values()) {
            sum = saturatedAdd(sum, custom.balance);
        }
        return sum;
    }

    /** @return unmodifiable collection of all personal accounts */
    public synchronized Map<UUID, PersonalAccount> allPersonalAccounts() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(personalAccounts));
    }

    /** @return unmodifiable map of all company accounts */
    public synchronized Map<String, CompanyAccount> allCompanyAccounts() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(companyAccounts));
    }

    /**
     * Exports full banking state (including custom-scope accounts and entity extension maps)
     * to a pure-Java structured map for NBT or JSON persistence.
     *
     * @return structured data map
     */
    public synchronized Map<String, Object> toDataMap() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("nextCompanySequence", nextCompanySequence);
        List<Map<String, Object>> personals = new ArrayList<>(personalAccounts.size());
        for (PersonalAccount acc : personalAccounts.values()) {
            personals.add(acc.toDataMap());
        }
        root.put("personalAccounts", personals);

        List<Map<String, Object>> companies = new ArrayList<>(companyAccounts.size());
        for (CompanyAccount co : companyAccounts.values()) {
            companies.add(co.toDataMap());
        }
        root.put("companyAccounts", companies);

        if (!customAccounts.isEmpty()) {
            List<Map<String, Object>> customs = new ArrayList<>(customAccounts.size());
            for (CustomAccount custom : customAccounts.values()) {
                customs.add(custom.toDataMap());
            }
            root.put("customAccounts", customs);
        }
        return root;
    }

    /**
     * Serializes full banking state into JSON text.
     *
     * @return JSON string
     */
    public String toJson() {
        return JsonLite.toJson(toDataMap());
    }

    /**
     * Restores a {@link BankAccountManager} from a structured data map (fully compatible with
     * legacy saves lacking {@code customAccounts} or {@code extensions} fields).
     *
     * @param root persisted data map
     * @return restored manager
     */
    public static BankAccountManager fromDataMap(Map<String, Object> root) {
        BankAccountManager manager = new BankAccountManager();
        if (root == null) {
            return manager;
        }
        manager.nextCompanySequence = Math.max(1L, JsonLite.getLong(root, "nextCompanySequence", 1L));

        List<Object> companies = JsonLite.asArray(root.get("companyAccounts"));
        if (companies != null) {
            for (Object item : companies) {
                Map<String, Object> map = JsonLite.asObject(item);
                if (map == null) {
                    continue;
                }
                String coId = JsonLite.requireString(map, "companyId");
                String name = JsonLite.requireString(map, "name");
                UUID owner = UUID.fromString(JsonLite.requireString(map, "ownerUuid"));
                String code = JsonLite.getString(map, "inviteCode", generateInviteCode(coId, owner));
                long balance = JsonLite.getLong(map, "balance", 0L);
                CompanyAccount co = new CompanyAccount(coId, name, owner, code, balance);
                co.payrollReserve = PayrollReserve.read(map);
                for (String memberStr : JsonLite.getStringList(map, "memberUuids")) {
                    co.memberUuids.add(UUID.fromString(memberStr));
                }
                List<Object> logs = JsonLite.asArray(map.get("logs"));
                if (logs != null) {
                    for (Object logObj : logs) {
                        Map<String, Object> logMap = JsonLite.asObject(logObj);
                        if (logMap != null) {
                            co.appendLog(BankTransactionLog.fromDataMap(logMap));
                        }
                    }
                }
                restoreExtensions(co.extensions, JsonLite.asObject(map.get("extensions")));
                manager.companyAccounts.put(coId, co);
            }
        }

        List<Object> personals = JsonLite.asArray(root.get("personalAccounts"));
        if (personals != null) {
            for (Object item : personals) {
                Map<String, Object> map = JsonLite.asObject(item);
                if (map == null) {
                    continue;
                }
                UUID uuid = UUID.fromString(JsonLite.requireString(map, "playerUuid"));
                String name = JsonLite.getString(map, "displayName", uuid.toString());
                long balance = JsonLite.getLong(map, "balance", 0L);
                String activeCo = JsonLite.getString(map, "activeCompanyId", null);
                PersonalAccount acc = new PersonalAccount(uuid, name, balance, activeCo);
                acc.payrollReserve = PayrollReserve.read(map);
                List<Object> logs = JsonLite.asArray(map.get("logs"));
                if (logs != null) {
                    for (Object logObj : logs) {
                        Map<String, Object> logMap = JsonLite.asObject(logObj);
                        if (logMap != null) {
                            acc.appendLog(BankTransactionLog.fromDataMap(logMap));
                        }
                    }
                }
                restoreExtensions(acc.extensions, JsonLite.asObject(map.get("extensions")));
                manager.personalAccounts.put(uuid, acc);
            }
        }

        List<Object> customs = JsonLite.asArray(root.get("customAccounts"));
        if (customs != null) {
            for (Object item : customs) {
                Map<String, Object> map = JsonLite.asObject(item);
                if (map == null) {
                    continue;
                }
                String scope = JsonLite.getString(map, "scope", null);
                String key = JsonLite.getString(map, "key", null);
                if (scope == null || scope.isBlank() || key == null || key.isBlank()) {
                    continue;
                }
                AccountId id = AccountId.of(scope, key);
                if (!id.isCustomScope()) {
                    continue;
                }
                String displayName = JsonLite.getString(map, "displayName", id.canonicalString());
                long balance = JsonLite.getLong(map, "balance", 0L);
                CustomAccount custom = new CustomAccount(id, displayName, balance);
                List<Object> logs = JsonLite.asArray(map.get("logs"));
                if (logs != null) {
                    for (Object logObj : logs) {
                        Map<String, Object> logMap = JsonLite.asObject(logObj);
                        if (logMap != null) {
                            custom.appendLog(BankTransactionLog.fromDataMap(logMap));
                        }
                    }
                }
                restoreExtensions(custom.extensions, JsonLite.asObject(map.get("extensions")));
                manager.customAccounts.put(id, custom);
            }
        }
        return manager;
    }

    /**
     * Restores a {@link BankAccountManager} from JSON text.
     *
     * @param json JSON object string
     * @return restored manager
     */
    public static BankAccountManager fromJson(String json) {
        return fromDataMap(JsonLite.parseObject(json));
    }

    private boolean accountExists(AccountRef ref) {
        if (ref.scope() == AccountScope.PERSONAL) {
            try {
                return personalAccounts.containsKey(UUID.fromString(ref.accountId()));
            } catch (IllegalArgumentException ex) {
                return false;
            }
        }
        return companyAccounts.containsKey(ref.accountId());
    }

    private String describeAccount(AccountRef ref) {
        if (ref.scope() == AccountScope.PERSONAL) {
            PersonalAccount acc = personalAccounts.get(UUID.fromString(ref.accountId()));
            return acc == null ? ref.accountId() : acc.displayName;
        }
        CompanyAccount co = companyAccounts.get(ref.accountId());
        return co == null ? ref.accountId() : co.name;
    }

    private String generateUniqueInviteCode() {
        for (int attempt = 0; attempt < 64; attempt++) {
            String candidate = generateRandomInviteCode();
            boolean collision = false;
            for (CompanyAccount existing : companyAccounts.values()) {
                if (existing.inviteCode.equalsIgnoreCase(candidate)) {
                    collision = true;
                    break;
                }
            }
            if (!collision) {
                return candidate;
            }
        }
        return generateRandomInviteCode();
    }

    private static String generateInviteCode(String companyId, UUID seedUuid) {
        return generateRandomInviteCode();
    }

    private static String generateRandomInviteCode() {
        StringBuilder sb = new StringBuilder(INVITE_CODE_PREFIX.length() + 6);
        sb.append(INVITE_CODE_PREFIX);
        for (int i = 0; i < 6; i++) {
            sb.append(INVITE_ALPHABET[INVITE_RANDOM.nextInt(INVITE_ALPHABET.length)]);
        }
        return sb.toString();
    }

    private static void putExtensionEntry(Map<String, Object> target, String key, Object value) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Extension key must not be blank");
        }
        String trimmed = key.trim();
        if (value == null) {
            target.remove(trimmed);
        } else {
            target.put(trimmed, deepCopyJsonValue(value));
        }
    }

    private static void restoreExtensions(Map<String, Object> target, Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                target.put(entry.getKey().trim(), deepCopyJsonValue(entry.getValue()));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Object deepCopyJsonValue(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    copy.put(entry.getKey().toString(), deepCopyJsonValue(entry.getValue()));
                }
            }
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object elem : list) {
                copy.add(deepCopyJsonValue(elem));
            }
            return copy;
        }
        return value.toString();
    }

    private static long saturatedAdd(long a, long b) {
        if (b <= 0L) {
            return Math.max(0L, a + b);
        }
        if (a <= 0L) {
            return b;
        }
        return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
    }
}
