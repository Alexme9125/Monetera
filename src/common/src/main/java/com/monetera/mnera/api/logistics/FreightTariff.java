package com.monetera.mnera.api.logistics;

/** Transitera charges a route once for each actual trip. UC never represents stored FE. */
public final class FreightTariff {
    private FreightTariff() {
    }

    /** Returns the UC quotation for one valid trip, rounded half up without addition overflow. */
    public static long oneWayUc(long ratedFe) {
        if (ratedFe < 0) {
            throw new IllegalArgumentException("Negative trip energy");
        }
        return Math.max(1L, ratedFe / 800L + (ratedFe % 800L >= 400L ? 1L : 0L));
    }

    /** Calculates independent trip prices. Rejects missing routes and unrepresentable totals. */
    public static long totalUc(long... tripFe) {
        if (tripFe.length == 0) {
            throw new IllegalArgumentException("No trips");
        }
        long total = 0;
        for (long fe : tripFe) {
            total = Math.addExact(total, oneWayUc(fe));
        }
        return total;
    }
}
