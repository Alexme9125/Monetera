package com.monetera.mnera.village;

import com.monetera.mnera.api.ledger.*;
import com.monetera.mnera.core.JsonLite;
import java.util.*;

/** A village meter. Sleep advances invoices but never simulates missed ticks or production. */
public final class MunicipalSupply {
    public enum Plan { OFF, WORKS, METERED, STABLE }
    private Plan plan = Plan.OFF;
    private long last = Long.MIN_VALUE, demandFe, demandWater, usedFe, usedWater, due, paid;
    private long energy, water;
    private int leftFe, leftWater;
    private UUID supplier;
    private boolean paying;

    public Plan plan() { return plan; }
    public boolean enabled() { return plan != Plan.OFF || due != 0; }
    public long energy() { return energy; }
    public long water() { return water; }
    public long paid() { return paid; }
    public long due() { return due; }
    public long usedFe() { return usedFe; }
    public long usedWater() { return usedWater; }
    /** Only loaded hub ticks enter the denominator, including ticks with no supply station. */
    public long requestedFe() { return demandFe; }
    public long requestedWater() { return demandWater; }
    public int coverage() {
        if (demandFe <= 0 || demandWater <= 0) return 0;
        return (int)Math.min(100,Math.min(usedFe*100/demandFe,usedWater*100/demandWater));
    }
    /** Finalize the old contract first. A short payment must never restart supply or move the debt. */
    public boolean select(Plan next, UUID actor, VillageRecord town, LedgerService ledger, long tick) {
        if (paying || next == null || actor == null) return false;
        if (plan == next && next != Plan.OFF) return true;
        suspend(town, ledger, tick);
        return next == Plan.OFF || change(next, actor);
    }

    public boolean change(Plan next, UUID actor) {
        if (paying || due > 0 || usedFe > 0 || usedWater > 0) return false;
        supplier = actor;
        plan = next;
        last = Long.MIN_VALUE;
        demandFe = demandWater = 0;
        return true;
    }

    /** Called only by a loaded hub. A second supplier shares the same tick's unfilled demand. */
    public long[] offer(VillageRecord v, long tick, long fe, int mb) {
        if (plan == Plan.OFF || supplier == null || v.inTransit() || !v.isHubDeployed() || !v.isPartnered())
            return new long[2];
        boolean self = plan == Plan.WORKS;
        if (last != tick) {
            last = tick;
            int residents = Math.min(40,Math.max(0,v.getPopulation()));
            leftFe = self ? (int)Math.min(512, 2_000_000-energy) : residents*8;
            leftWater = self ? (int)Math.min(20, 64_000-water) : (residents+1)/2;
            if (!self) {
                demandFe += leftFe;
                demandWater += leftWater;
            }
        }
        int accepted = (int)Math.min(Math.max(0,fe),leftFe);
        int volume = Math.min(Math.max(0,mb),leftWater);
        leftFe -= accepted;
        leftWater -= volume;
        if (self) {
            energy += accepted;
            water += volume;
        } else {
            usedFe += accepted;
            usedWater += volume;
        }
        return new long[]{accepted,volume};
    }

    /** Stop accepting supply and preserve unpaid invoices under the previous supplier. */
    void suspend(VillageRecord town, LedgerService ledger, long tick) {
        close(town,ledger,tick);
        plan = Plan.OFF;
        last = Long.MIN_VALUE;
    }

    /** Only complete service units are payable. A week with no delivery earns no bonus. */
    public void close(VillageRecord town, LedgerService ledger, long tick) {
        if (paying || supplier == null || (plan == Plan.OFF && due == 0) || plan == Plan.WORKS) return;
        long work = usedFe / 200_000 + usedWater / 10_000;
        if (plan == Plan.STABLE && coverage() >= 90) work += work/4;
        due += work;
        usedFe = usedWater = demandFe = demandWater = 0;
        paid = Math.min(due,town.getVillageBalance());
        if (paid == 0) return;
        paying = true;
        try {
            var receipt = ledger.executeExact(LedgerTransaction.simpleTransfer(null,
                    AccountId.village(town.getVillageId()),AccountId.personal(supplier),
                    paid,TransactionKind.CONTRACT_SETTLE,tick,"Municipal service"), () -> true);
            if (receipt.success()) {
                due -= paid;
                town.finance().spend(paid);
            } else paid = 0;
        } finally { paying = false; }
    }

    public int bonus(int quantity, boolean factory) {
        if (plan != Plan.WORKS) return 0;
        return (int)Math.min(quantity / 4, factory ? energy/16000 : water/500);
    }
    public void consume(int extra, boolean factory) {
        if (factory) energy -= extra*16000L;
        else water -= extra*500L;
    }

    Map<String,Object> save() {
        return Map.ofEntries(Map.entry("plan",plan.name()),Map.entry("energy",energy),Map.entry("water",water),
                Map.entry("fe",usedFe),Map.entry("mb",usedWater),Map.entry("needFe",demandFe),Map.entry("needMb",demandWater),
                Map.entry("due",due),Map.entry("paid",paid),Map.entry("supplier",supplier == null ? "" : supplier.toString()));
    }
    void load(Map<String,Object> data) {
        if (data == null) return;
        String id = JsonLite.getString(data,"supplier","");
        if (!id.isBlank()) supplier = UUID.fromString(id);
        plan = Plan.valueOf(JsonLite.getString(data,"plan","OFF"));
        energy = Math.min(2_000_000,count(data,"energy"));
        water = Math.min(64_000,count(data,"water"));
        usedFe = count(data,"fe"); usedWater = count(data,"mb");
        demandFe = count(data,"needFe"); demandWater = count(data,"needMb");
        due = count(data,"due"); paid = count(data,"paid");
    }
    private static long count(Map<String,Object> data,String key) {
        return Math.max(0,JsonLite.getLong(data,key,0));
    }
}
