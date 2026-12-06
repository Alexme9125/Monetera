package com.monetera.mnera.api.ledger;

import com.monetera.mnera.village.VillageRecord;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java adapter bridging {@code mnera:village} treasury balances into {@link LedgerService}
 * so multi-leg settlements involving villages maintain atomic solvency and global {@code M} conservation.
 */
public interface VillageAccountAdapter {

    /**
     * Returns whether a village with {@code villageId} exists.
     *
     * @param villageId village UUID
     * @return {@code true} if present
     */
    boolean exists(UUID villageId);

    /**
     * Returns the current balance of {@code villageId} in UC (or {@code 0L} if absent).
     *
     * @param villageId village UUID
     * @return village balance in UC
     */
    long getBalance(UUID villageId);

    /**
     * Applies a signed balance delta to {@code villageId} after solvency and overflow checks have passed.
     *
     * @param villageId village UUID
     * @param deltaUc signed delta in UC
     * @return {@code true} if applied
     */
    boolean adjustBalance(UUID villageId, long deltaUc);

    /**
     * Computes combined balance across all managed villages (optional helper for conservation audits).
     *
     * @return total village treasury balances in UC
     */
    default long totalVillageBalance() {
        return 0L;
    }

    /**
     * Creates a {@link VillageAccountAdapter} backed by a live map of {@link VillageRecord}s.
     *
     * @param villages map of village UUID to record
     * @return adapter instance
     */
    static VillageAccountAdapter fromMap(Map<UUID, VillageRecord> villages) {
        Objects.requireNonNull(villages, "villages must not be null");
        return new VillageAccountAdapter() {
            @Override
            public boolean exists(UUID villageId) {
                return villageId != null && villages.containsKey(villageId);
            }

            @Override
            public long getBalance(UUID villageId) {
                if (villageId == null) {
                    return 0L;
                }
                VillageRecord rec = villages.get(villageId);
                return rec == null ? 0L : rec.getVillageBalance();
            }

            @Override
            public boolean adjustBalance(UUID villageId, long deltaUc) {
                if (villageId == null) {
                    return false;
                }
                VillageRecord rec = villages.get(villageId);
                if (rec == null) {
                    return false;
                }
                long next = rec.getVillageBalance() + deltaUc;
                if (next < 0L) {
                    return false;
                }
                rec.setVillageBalance(next);
                return true;
            }

            @Override
            public long totalVillageBalance() {
                long sum = 0L;
                for (VillageRecord rec : villages.values()) {
                    long bal = rec.getVillageBalance();
                    sum = Long.MAX_VALUE - sum < bal ? Long.MAX_VALUE : sum + bal;
                }
                return sum;
            }
        };
    }
}
