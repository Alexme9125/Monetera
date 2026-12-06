package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageTradeOrder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Generalized commercial contract model unifying standard village spot orders with higher-order
 * instruments: recurring supply agreements, inter-village arbitrage mandates, company procurement
 * tenders, auction escrow contracts, and custom addon contracts.
 *
 * <p>Can project cleanly to a {@link VillageTradeOrder} via {@link #toVillageTradeOrder(OrderSide, boolean)}
 * so Cooperation Hub dual-zone warehousing and auto-fulfillment pipelines work uniformly across
 * all contract types.
 */
public final class CommercialContract {

    /** Built-in commercial contract archetypes. */
    public enum ContractType {
        SPOT_ORDER,
        RECURRING_SUPPLY,
        INTER_VILLAGE_ARBITRAGE,
        COMPANY_TENDER,
        AUCTION_ESCROW,
        CUSTOM
    }

    /** Lifecycle status of a commercial contract. */
    public enum ContractStatus {
        OPEN,
        ACTIVE,
        FULFILLED,
        EXPIRED,
        CANCELLED,
        DEFAULTED
    }

    private final String contractId;
    private final ContractType contractType;
    private final String customTypeId;
    private final ContractStatus status;
    private final AccountId issuerAccount;
    private final AccountId counterpartyAccount;
    private final AccountId escrowAccount;
    private final UUID originVillageId;
    private final UUID destinationVillageId;
    private final String itemId;
    private final String optionalTag;
    private final int quantityPerCycle;
    private final int fulfilledQtyThisCycle;
    private final long unitPriceUc;
    private final long escrowDepositUc;
    private final long penaltyUc;
    private final int cyclesTotal;
    private final int cyclesCompleted;
    private final long createdTick;
    private final long cycleIntervalTicks;
    private final long nextDueTick;
    private final long expiresTick;
    private final Map<String, Object> metadata;

    private CommercialContract(Builder b) {
        if (b.contractId == null || b.contractId.isBlank()) {
            throw new IllegalArgumentException("contractId must not be blank");
        }
        if (b.itemId == null || b.itemId.isBlank()) {
            throw new IllegalArgumentException("itemId must not be blank");
        }
        if (b.quantityPerCycle < 1) {
            throw new IllegalArgumentException("quantityPerCycle must be >= 1");
        }
        if (b.fulfilledQtyThisCycle < 0 || b.fulfilledQtyThisCycle > b.quantityPerCycle) {
            throw new IllegalArgumentException("fulfilledQtyThisCycle out of range");
        }
        if (b.unitPriceUc < 1L) {
            throw new IllegalArgumentException("unitPriceUc must be >= 1");
        }
        if (b.cyclesTotal < 1 || b.cyclesCompleted < 0 || b.cyclesCompleted > b.cyclesTotal) {
            throw new IllegalArgumentException("Invalid cycle bounds");
        }
        this.contractId = b.contractId.trim();
        this.contractType = Objects.requireNonNull(b.contractType, "contractType");
        this.customTypeId = (b.customTypeId == null || b.customTypeId.isBlank())
                ? "" : b.customTypeId.trim().toLowerCase(Locale.ROOT);
        this.status = b.status == null ? ContractStatus.OPEN : b.status;
        this.issuerAccount = Objects.requireNonNull(b.issuerAccount, "issuerAccount");
        this.counterpartyAccount = b.counterpartyAccount;
        this.escrowAccount = b.escrowAccount;
        this.originVillageId = b.originVillageId;
        this.destinationVillageId = b.destinationVillageId;
        this.itemId = b.itemId.trim().toLowerCase(Locale.ROOT);
        this.optionalTag = (b.optionalTag == null || b.optionalTag.isBlank())
                ? "" : b.optionalTag.trim().toLowerCase(Locale.ROOT);
        this.quantityPerCycle = b.quantityPerCycle;
        this.fulfilledQtyThisCycle = b.fulfilledQtyThisCycle;
        this.unitPriceUc = b.unitPriceUc;
        this.escrowDepositUc = Math.max(0L, b.escrowDepositUc);
        this.penaltyUc = Math.max(0L, b.penaltyUc);
        this.cyclesTotal = b.cyclesTotal;
        this.cyclesCompleted = b.cyclesCompleted;
        this.createdTick = Math.max(0L, b.createdTick);
        this.cycleIntervalTicks = Math.max(0L, b.cycleIntervalTicks);
        this.nextDueTick = Math.max(0L, b.nextDueTick);
        this.expiresTick = Math.max(0L, b.expiresTick);
        this.metadata = (b.metadata == null || b.metadata.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(b.metadata));
    }

    /** Creates a fluent builder for a {@link CommercialContract}. */
    public static Builder builder(
            String contractId,
            ContractType contractType,
            AccountId issuerAccount,
            String itemId,
            int quantityPerCycle,
            long unitPriceUc) {
        return new Builder(contractId, contractType, issuerAccount, itemId, quantityPerCycle, unitPriceUc);
    }

    public String contractId() {
        return contractId;
    }

    public ContractType contractType() {
        return contractType;
    }

    public String customTypeId() {
        return customTypeId;
    }

    public ContractStatus status() {
        return status;
    }

    public AccountId issuerAccount() {
        return issuerAccount;
    }

    public AccountId counterpartyAccount() {
        return counterpartyAccount;
    }

    public AccountId escrowAccount() {
        return escrowAccount;
    }

    public UUID originVillageId() {
        return originVillageId;
    }

    public UUID destinationVillageId() {
        return destinationVillageId;
    }

    public String itemId() {
        return itemId;
    }

    public String optionalTag() {
        return optionalTag;
    }

    public int quantityPerCycle() {
        return quantityPerCycle;
    }

    public int fulfilledQtyThisCycle() {
        return fulfilledQtyThisCycle;
    }

    public int remainingQtyThisCycle() {
        return quantityPerCycle - fulfilledQtyThisCycle;
    }

    public long unitPriceUc() {
        return unitPriceUc;
    }

    public long totalValueThisCycle() {
        return Math.multiplyExact(unitPriceUc, (long) quantityPerCycle);
    }

    public long escrowDepositUc() {
        return escrowDepositUc;
    }

    public long penaltyUc() {
        return penaltyUc;
    }

    public int cyclesTotal() {
        return cyclesTotal;
    }

    public int cyclesCompleted() {
        return cyclesCompleted;
    }

    public long createdTick() {
        return createdTick;
    }

    public long cycleIntervalTicks() {
        return cycleIntervalTicks;
    }

    public long nextDueTick() {
        return nextDueTick;
    }

    public long expiresTick() {
        return expiresTick;
    }

    public Map<String, Object> metadata() {
        return metadata;
    }

    public boolean isCycleComplete() {
        return fulfilledQtyThisCycle >= quantityPerCycle;
    }

    public boolean isFullyCompleted() {
        return status == ContractStatus.FULFILLED || cyclesCompleted >= cyclesTotal;
    }

    public boolean isExpired(long currentTick) {
        return expiresTick > 0L && currentTick >= expiresTick;
    }

    /**
     * Records fulfillment of {@code deltaQty} items in the current cycle, automatically advancing
     * to {@link ContractStatus#FULFILLED} when the final cycle finishes.
     */
    public CommercialContract withAddedFulfillment(int deltaQty) {
        if (deltaQty < 0 || fulfilledQtyThisCycle + deltaQty > quantityPerCycle) {
            throw new IllegalArgumentException("Invalid fulfillment delta: " + deltaQty);
        }
        int nextFulfilled = fulfilledQtyThisCycle + deltaQty;
        int nextCyclesCompleted = cyclesCompleted;
        ContractStatus nextStatus = status == ContractStatus.OPEN ? ContractStatus.ACTIVE : status;
        if (nextFulfilled >= quantityPerCycle) {
            nextCyclesCompleted = Math.min(cyclesTotal, cyclesCompleted + 1);
            if (nextCyclesCompleted >= cyclesTotal) {
                nextStatus = ContractStatus.FULFILLED;
            }
        }
        return toBuilder()
                .fulfilledQtyThisCycle(nextFulfilled)
                .cyclesCompleted(nextCyclesCompleted)
                .status(nextStatus)
                .build();
    }

    /**
     * Resets the current cycle's fulfilled counter for the next recurring delivery window.
     *
     * @param newNextDueTick next cycle deadline tick
     * @return updated contract
     */
    public CommercialContract advanceToNextCycle(long newNextDueTick) {
        if (cyclesCompleted >= cyclesTotal) {
            return withStatus(ContractStatus.FULFILLED);
        }
        return toBuilder()
                .fulfilledQtyThisCycle(0)
                .nextDueTick(newNextDueTick)
                .status(ContractStatus.ACTIVE)
                .build();
    }

    /** Returns a copy with updated {@link ContractStatus}. */
    public CommercialContract withStatus(ContractStatus nextStatus) {
        return toBuilder().status(Objects.requireNonNull(nextStatus, "nextStatus")).build();
    }

    /** Returns a copy binding a counterparty account and activating the contract. */
    public CommercialContract acceptBy(AccountId counterparty) {
        return toBuilder()
                .counterpartyAccount(Objects.requireNonNull(counterparty, "counterparty"))
                .status(ContractStatus.ACTIVE)
                .build();
    }

    /**
     * Projects this contract's active cycle into a {@link VillageTradeOrder} so Cooperation Hubs
     * can reuse existing Inbound/Outbound auto-fulfillment pipelines seamlessly.
     *
     * @param side village-relative trade side
     * @param autoFulfill whether Hub auto-fulfillment is enabled
     * @return equivalent {@link VillageTradeOrder}
     */
    public VillageTradeOrder toVillageTradeOrder(OrderSide side, boolean autoFulfill) {
        return new VillageTradeOrder(
                contractId,
                Objects.requireNonNull(side, "side"),
                itemId,
                contractType.name(),
                "",
                quantityPerCycle,
                fulfilledQtyThisCycle,
                unitPriceUc,
                createdTick,
                expiresTick > 0L ? expiresTick : (nextDueTick > 0L ? nextDueTick : Long.MAX_VALUE),
                autoFulfill,
                false,
                false,
                optionalTag);
    }

    /** Serializes this contract into a JSON-compatible map. */
    public Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("contractId", contractId);
        map.put("contractType", contractType.name());
        if (!customTypeId.isEmpty()) {
            map.put("customTypeId", customTypeId);
        }
        map.put("status", status.name());
        map.put("issuerAccount", issuerAccount.canonicalString());
        if (counterpartyAccount != null) {
            map.put("counterpartyAccount", counterpartyAccount.canonicalString());
        }
        if (escrowAccount != null) {
            map.put("escrowAccount", escrowAccount.canonicalString());
        }
        if (originVillageId != null) {
            map.put("originVillageId", originVillageId.toString());
        }
        if (destinationVillageId != null) {
            map.put("destinationVillageId", destinationVillageId.toString());
        }
        map.put("itemId", itemId);
        if (!optionalTag.isEmpty()) {
            map.put("optionalTag", optionalTag);
        }
        map.put("quantityPerCycle", quantityPerCycle);
        map.put("fulfilledQtyThisCycle", fulfilledQtyThisCycle);
        map.put("unitPriceUc", unitPriceUc);
        map.put("escrowDepositUc", escrowDepositUc);
        map.put("penaltyUc", penaltyUc);
        map.put("cyclesTotal", cyclesTotal);
        map.put("cyclesCompleted", cyclesCompleted);
        map.put("createdTick", createdTick);
        map.put("cycleIntervalTicks", cycleIntervalTicks);
        map.put("nextDueTick", nextDueTick);
        map.put("expiresTick", expiresTick);
        if (!metadata.isEmpty()) {
            map.put("metadata", new LinkedHashMap<>(metadata));
        }
        return map;
    }

    /** Deserializes a {@link CommercialContract} from a JSON-compatible map. */
    public static CommercialContract fromDataMap(Map<String, Object> map) {
        Objects.requireNonNull(map, "CommercialContract map must not be null");
        String id = JsonLite.requireString(map, "contractId");
        ContractType type;
        try {
            type = ContractType.valueOf(
                    JsonLite.getString(map, "contractType", ContractType.SPOT_ORDER.name()).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            type = ContractType.CUSTOM;
        }
        ContractStatus status;
        try {
            status = ContractStatus.valueOf(
                    JsonLite.getString(map, "status", ContractStatus.OPEN.name()).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            status = ContractStatus.OPEN;
        }
        AccountId issuer = AccountId.parse(JsonLite.requireString(map, "issuerAccount"));
        String cpStr = JsonLite.getString(map, "counterpartyAccount", null);
        String escStr = JsonLite.getString(map, "escrowAccount", null);
        String origVid = JsonLite.getString(map, "originVillageId", null);
        String destVid = JsonLite.getString(map, "destinationVillageId", null);

        return builder(
                id,
                type,
                issuer,
                JsonLite.requireString(map, "itemId"),
                JsonLite.getInt(map, "quantityPerCycle", 1),
                JsonLite.getLong(map, "unitPriceUc", 1L))
                .customTypeId(JsonLite.getString(map, "customTypeId", ""))
                .status(status)
                .counterpartyAccount(cpStr == null ? null : AccountId.parse(cpStr))
                .escrowAccount(escStr == null ? null : AccountId.parse(escStr))
                .originVillageId(origVid == null ? null : UUID.fromString(origVid))
                .destinationVillageId(destVid == null ? null : UUID.fromString(destVid))
                .optionalTag(JsonLite.getString(map, "optionalTag", ""))
                .fulfilledQtyThisCycle(JsonLite.getInt(map, "fulfilledQtyThisCycle", 0))
                .escrowDepositUc(JsonLite.getLong(map, "escrowDepositUc", 0L))
                .penaltyUc(JsonLite.getLong(map, "penaltyUc", 0L))
                .cyclesTotal(JsonLite.getInt(map, "cyclesTotal", 1))
                .cyclesCompleted(JsonLite.getInt(map, "cyclesCompleted", 0))
                .createdTick(JsonLite.getLong(map, "createdTick", 0L))
                .cycleIntervalTicks(JsonLite.getLong(map, "cycleIntervalTicks", 0L))
                .nextDueTick(JsonLite.getLong(map, "nextDueTick", 0L))
                .expiresTick(JsonLite.getLong(map, "expiresTick", 0L))
                .metadata(JsonLite.asObject(map.get("metadata")))
                .build();
    }

    private Builder toBuilder() {
        return new Builder(contractId, contractType, issuerAccount, itemId, quantityPerCycle, unitPriceUc)
                .customTypeId(customTypeId)
                .status(status)
                .counterpartyAccount(counterpartyAccount)
                .escrowAccount(escrowAccount)
                .originVillageId(originVillageId)
                .destinationVillageId(destinationVillageId)
                .optionalTag(optionalTag)
                .fulfilledQtyThisCycle(fulfilledQtyThisCycle)
                .escrowDepositUc(escrowDepositUc)
                .penaltyUc(penaltyUc)
                .cyclesTotal(cyclesTotal)
                .cyclesCompleted(cyclesCompleted)
                .createdTick(createdTick)
                .cycleIntervalTicks(cycleIntervalTicks)
                .nextDueTick(nextDueTick)
                .expiresTick(expiresTick)
                .metadata(metadata);
    }

    /** Fluent builder for {@link CommercialContract}. */
    public static final class Builder {
        private final String contractId;
        private final ContractType contractType;
        private String customTypeId = "";
        private ContractStatus status = ContractStatus.OPEN;
        private final AccountId issuerAccount;
        private AccountId counterpartyAccount;
        private AccountId escrowAccount;
        private UUID originVillageId;
        private UUID destinationVillageId;
        private final String itemId;
        private String optionalTag = "";
        private final int quantityPerCycle;
        private int fulfilledQtyThisCycle = 0;
        private final long unitPriceUc;
        private long escrowDepositUc = 0L;
        private long penaltyUc = 0L;
        private int cyclesTotal = 1;
        private int cyclesCompleted = 0;
        private long createdTick = 0L;
        private long cycleIntervalTicks = 0L;
        private long nextDueTick = 0L;
        private long expiresTick = 0L;
        private Map<String, Object> metadata = Collections.emptyMap();

        Builder(
                String contractId,
                ContractType contractType,
                AccountId issuerAccount,
                String itemId,
                int quantityPerCycle,
                long unitPriceUc) {
            this.contractId = contractId;
            this.contractType = contractType;
            this.issuerAccount = issuerAccount;
            this.itemId = itemId;
            this.quantityPerCycle = quantityPerCycle;
            this.unitPriceUc = unitPriceUc;
        }

        public Builder customTypeId(String customTypeId) {
            this.customTypeId = customTypeId;
            return this;
        }

        public Builder status(ContractStatus status) {
            this.status = status;
            return this;
        }

        public Builder counterpartyAccount(AccountId counterpartyAccount) {
            this.counterpartyAccount = counterpartyAccount;
            return this;
        }

        public Builder escrowAccount(AccountId escrowAccount) {
            this.escrowAccount = escrowAccount;
            return this;
        }

        public Builder originVillageId(UUID originVillageId) {
            this.originVillageId = originVillageId;
            return this;
        }

        public Builder destinationVillageId(UUID destinationVillageId) {
            this.destinationVillageId = destinationVillageId;
            return this;
        }

        public Builder optionalTag(String optionalTag) {
            this.optionalTag = optionalTag;
            return this;
        }

        public Builder fulfilledQtyThisCycle(int fulfilledQtyThisCycle) {
            this.fulfilledQtyThisCycle = fulfilledQtyThisCycle;
            return this;
        }

        public Builder escrowDepositUc(long escrowDepositUc) {
            this.escrowDepositUc = escrowDepositUc;
            return this;
        }

        public Builder penaltyUc(long penaltyUc) {
            this.penaltyUc = penaltyUc;
            return this;
        }

        public Builder cyclesTotal(int cyclesTotal) {
            this.cyclesTotal = cyclesTotal;
            return this;
        }

        public Builder cyclesCompleted(int cyclesCompleted) {
            this.cyclesCompleted = cyclesCompleted;
            return this;
        }

        public Builder createdTick(long createdTick) {
            this.createdTick = createdTick;
            return this;
        }

        public Builder cycleIntervalTicks(long cycleIntervalTicks) {
            this.cycleIntervalTicks = cycleIntervalTicks;
            return this;
        }

        public Builder nextDueTick(long nextDueTick) {
            this.nextDueTick = nextDueTick;
            return this;
        }

        public Builder expiresTick(long expiresTick) {
            this.expiresTick = expiresTick;
            return this;
        }

        public Builder metadata(Map<String, Object> metadata) {
            this.metadata = metadata == null ? Collections.emptyMap() : metadata;
            return this;
        }

        public CommercialContract build() {
            return new CommercialContract(this);
        }
    }
}
