package com.monetera.mnera.api.logistics;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.village.BlockPos3i;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ToIntFunction;

/**
 * Immutable request to quote or dispatch a physical/virtual freight shipment between two points
 * or villages via a {@link LogisticsProvider}.
 *
 * @param shipmentId unique shipment request ID (auto-generated UUID string if blank)
 * @param providerId optional preferred provider ID (nullable/blank for auto-selection)
 * @param dimensionId dimension registry key
 * @param originPos origin world coordinate
 * @param destinationPos destination world coordinate
 * @param originVillageId optional origin village UUID (nullable)
 * @param destinationVillageId optional destination village UUID (nullable)
 * @param payerAccount optional payer {@link AccountId} responsible for freight fees (nullable)
 * @param cargo non-empty list of {@link CargoItem} entries to transport
 * @param maxFreightBudgetUc maximum acceptable freight cost in UC ({@code Long.MAX_VALUE} if uncapped)
 * @param createdTick world tick when created
 */
public record ShipmentRequest(
        String shipmentId,
        String providerId,
        String dimensionId,
        BlockPos3i originPos,
        BlockPos3i destinationPos,
        UUID originVillageId,
        UUID destinationVillageId,
        AccountId payerAccount,
        List<CargoItem> cargo,
        long maxFreightBudgetUc,
        long createdTick) {

    public ShipmentRequest {
        shipmentId = (shipmentId == null || shipmentId.isBlank()) ? UUID.randomUUID().toString() : shipmentId.trim();
        providerId = (providerId == null || providerId.isBlank()) ? null : providerId.trim();
        dimensionId = (dimensionId == null || dimensionId.isBlank()) ? "minecraft:overworld" : dimensionId.trim();
        originPos = Objects.requireNonNull(originPos, "originPos must not be null");
        destinationPos = Objects.requireNonNull(destinationPos, "destinationPos must not be null");
        if (cargo == null || cargo.isEmpty()) {
            throw new IllegalArgumentException("cargo must not be empty");
        }
        cargo = List.copyOf(cargo);
        maxFreightBudgetUc = maxFreightBudgetUc <= 0L ? Long.MAX_VALUE : maxFreightBudgetUc;
        createdTick = Math.max(0L, createdTick);
    }

    /**
     * Computes total item count across all cargo entries.
     *
     * @return total item quantity
     */
    public long totalItemCount() {
        long sum = 0L;
        for (CargoItem item : cargo) {
            sum += item.count();
        }
        return sum;
    }

    /**
     * Tests one vehicle load using the registry stack limit for each manifest entry.
     * A missing item returns a limit of zero. Separate rows can carry different components.
     */
    public boolean fitsSingleTrip(int slots, ToIntFunction<String> stackLimit) {
        if (slots <= 0) {
            return false;
        }
        long remaining = slots;
        for (CargoItem item : cargo) {
            int limit = stackLimit.applyAsInt(item.itemId());
            if (limit <= 0) {
                return false;
            }
            remaining -= (item.count() + (long) limit - 1L) / limit;
            if (remaining < 0) {
                return false;
            }
        }
        return true;
    }

    /** Tests the UC budget without debiting an account or touching a station. */
    public boolean withinBudget(long costUc) {
        return costUc > 0 && costUc <= maxFreightBudgetUc;
    }

    /**
     * Computes horizontal block distance between origin and destination.
     *
     * @return horizontal distance in blocks
     */
    public double horizontalDistance() {
        return originPos.horizontalDistance(destinationPos);
    }
}
