package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.function.ToIntFunction;

/**
 * One village's renewable production order. A paid batch owns its item, size and clock until the
 * last unit reaches outbound storage. Editing the next order never changes an existing batch.
 */
public final class VillageIndustry {
    private static final long DAY = SupplyCycleClock.TICKS_PER_DAY;
    private static final int MANUFACTURING_LEVEL = 7;

    private record Product(String item, int perWorker) {}

    private record Pool(List<Product> staples, List<Product> improved, List<Product> specialty) {
        private List<Product> draw(int level, Random random) {
            int roll = random.nextInt(100);
            if (roll < 3 * (level - 4)) return specialty;
            if (roll < 6 * (level - 1)) return improved;
            return staples;
        }
    }

    private static final List<String> ORIGINS = List.of("mining", "agriculture", "crafts");
    private static final Map<String, Pool> GOODS = Map.of(
            "mining", new Pool(
                    List.of(new Product("minecraft:cobblestone", 8), new Product("minecraft:gravel", 8),
                            new Product("minecraft:stone", 4)),
                    List.of(new Product("minecraft:coal", 4), new Product("minecraft:flint", 4),
                            new Product("minecraft:raw_copper", 4)),
                    List.of(new Product("minecraft:raw_iron", 2), new Product("minecraft:redstone", 4),
                            new Product("minecraft:lapis_lazuli", 4))),
            "agriculture", new Pool(
                    List.of(new Product("minecraft:wheat", 4), new Product("minecraft:carrot", 4),
                            new Product("minecraft:potato", 4), new Product("minecraft:beetroot", 4)),
                    List.of(new Product("minecraft:pumpkin", 4), new Product("minecraft:sugar_cane", 4),
                            new Product("minecraft:sweet_berries", 4)),
                    List.of(new Product("minecraft:apple", 4), new Product("minecraft:cocoa_beans", 4),
                            new Product("minecraft:honey_bottle", 2))),
            "crafts", new Pool(
                    List.of(new Product("minecraft:string", 4), new Product("minecraft:stick", 8),
                            new Product("minecraft:torch", 4)),
                    List.of(new Product("minecraft:white_carpet", 4), new Product("minecraft:ladder", 5),
                            new Product("minecraft:paper", 4)),
                    List.of(new Product("minecraft:leather", 3), new Product("minecraft:glass", 4),
                            new Product("minecraft:white_wool", 4))),
            "manufacturing", new Pool(
                    List.of(new Product("mhera:fluid_cell", 1), new Product("mhera:copper_cable", 4),
                            new Product("mhera:tin_plate", 3)),
                    List.of(new Product("mhera:fluid_cell", 1), new Product("mhera:iron_plate", 2),
                            new Product("mhera:copper_plate", 3)),
                    List.of(new Product("mhera:bronze_plate", 1), new Product("mhera:insulated_copper_cable", 2))));
    private static final Pool VANILLA_FACTORY = new Pool(
            List.of(new Product("minecraft:glass", 4), new Product("minecraft:copper_ingot", 3)),
            List.of(new Product("minecraft:redstone", 4), new Product("minecraft:iron_ingot", 2)),
            List.of(new Product("minecraft:bucket", 1)));

    private final UUID villageId;
    private String original;
    private boolean manufacturing;
    private int workers;
    private int localWorkforce = -1;
    private String revision = UUID.randomUUID().toString();
    private String status = "idle";
    private boolean charging;

    // Kept separate from the next order so paid goods survive stop, relocation and ownership changes.
    private record Batch(boolean factory, int workers, long start, String item, int quantity, int delivered) {}
    private Batch batch;

    /** Draws a permanent native industry for a new or migrated village without consuming world RNG. */
    public VillageIndustry(UUID villageId) {
        this.villageId = villageId;
        original = ORIGINS.get(Math.floorMod(villageId.hashCode(), ORIGINS.size()));
    }

    /** Unique server quote token, invalidated on configuration, renewal, completion and load. */
    public String revision() { return revision; }

    /** Whether another day of work has been requested. A stopped order can still owe paid goods. */
    public boolean hired() { return workers > 0; }

    /** Requested headcount for the next batch. */
    public int workers() { return workers; }

    /** Daily UC per person, shown to the payer before authorizing an order. */
    public static long wage(boolean manufacturing) { return manufacturing ? 10L : 5L; }

    /** Estimates the next charge given the signed terms and currently available workers. */
    public long estimatedDailyCost(VillageRecord village) {
        if (!village.isHubDeployed() || !village.canGenerateOrders()) return 0L;
        return Math.min(workers, available(village)) * wage(manufacturing);
    }

    /** Counts working-age residents, excluding the mayor who holds public office. */
    public static int capacity(VillageRecord village) {
        VillageEmploymentStats stats = village.getEmploymentStats();
        return Math.max(0, stats.workforceCount() - (stats.mayorCountedEmployed() ? 1 : 0));
    }

    /** Records a fresh count excluding villagers claimed by a nearer village. */
    public void updateWorkforce(int count) { localWorkforce = Math.max(0, count); }

    /** Maximum employable headcount after both resident and overlapping-radius checks. */
    public int available(VillageRecord village) {
        int total = capacity(village);
        return localWorkforce < 0 ? total : Math.min(total, localWorkforce);
    }

    /** Resolves overlapping scan volumes by distance, then UUID, independent of iteration order. */
    public static boolean belongsTo(VillageRecord village, Collection<VillageRecord> villages, BlockPos3i resident) {
        if (!covers(village, resident)) return false;
        long distance = village.getHubPos().distanceSq(resident);
        for (VillageRecord other : villages) {
            if (other == village || !village.getDimensionId().equals(other.getDimensionId())
                    || !covers(other, resident)) continue;
            long alt = other.getHubPos().distanceSq(resident);
            if (alt < distance || (alt == distance && other.getVillageId().compareTo(village.getVillageId()) < 0)) {
                return false;
            }
        }
        return true;
    }

    private static boolean covers(VillageRecord village, BlockPos3i resident) {
        if (!village.isPartnered() || !village.isHubDeployed()) return false;
        BlockPos3i hub = village.getHubPos();
        int radius = village.effectiveVillagerScanRadius();
        return Math.abs(hub.x() - resident.x()) <= radius && Math.abs(hub.y() - resident.y()) <= radius
                && Math.abs(hub.z() - resident.z()) <= radius;
    }

    /** Disables renewal without forfeiting prepaid output or resetting the village trait. */
    public void stop() {
        workers = 0;
        if (batch == null) status = "idle";
        revision = UUID.randomUUID().toString();
    }

    /**
     * Called after server permission and revision checks. A fresh hire must successfully pay for
     * its entire first day. With an outstanding batch, edits only set the next day's instruction.
     * A stack limit of zero means that the item is unavailable in this server's registry.
     */
    public String configure(VillageRecord village, int count, boolean factory, long dayTime,
                            ToIntFunction<String> stackLimit, LongPredicate pay) {
        return configureWithPayroll(village, count, factory, dayTime, stackLimit,
                amount -> pay.test(amount) ? "ok" : "funds");
    }

    String configureWithPayroll(VillageRecord village, int count, boolean factory, long dayTime,
                                ToIntFunction<String> stackLimit, LongFunction<String> pay) {
        if (charging || !villageId.equals(village.getVillageId()) || !village.isPartnered()
                || !village.isHubDeployed()) return "unavailable";
        if (factory && village.getLevel() < MANUFACTURING_LEVEL) return "locked";
        if (count < 0 || count > available(village)) return "workforce";
        if (count > 0 && !village.canGenerateOrders()) return "unavailable";
        if (count > 0 && batch == null) {
            String result = begin(village, count, factory, Math.max(0, dayTime), stackLimit, pay);
            if (!"working".equals(result)) return result;
            status = result;
        }
        workers = count;
        manufacturing = factory;
        if (batch == null) status = "idle";
        revision = UUID.randomUUID().toString();
        return "ok";
    }

    /** Stable specialty shown before the partnership is signed, also when the village runs a factory. */
    public String originalTrait() { return original; }

    private String trait(boolean factory) { return factory ? "manufacturing" : original; }

    private Product choose(Pool pool, int level, Random random, ToIntFunction<String> stackLimit) {
        List<Product> options = pool.draw(level, random);
        int start = random.nextInt(options.size());
        for (int i = 0; i < options.size(); i++) {
            Product product = options.get((start + i) % options.size());
            if (stackLimit.applyAsInt(product.item()) > 0) return product;
        }
        return null;
    }

    private String begin(VillageRecord village, int count, boolean factory, long now,
                         ToIntFunction<String> stackLimit, LongFunction<String> pay) {
        if (count == 0) return "workforce";
        int level = village.getLevel();
        Random random = new Random(villageId.getMostSignificantBits() ^ villageId.getLeastSignificantBits()
                ^ (now / DAY) * 0x9e3779b97f4a7c15L);
        Product product = choose(GOODS.get(trait(factory)), level, random, stackLimit);
        if (factory && village.district().improved(TradeDistrict.Kind.FACTORY)) {
            String target = TradeDistrict.PRODUCTS.get(village.district().product);
            if (!target.isEmpty() && stackLimit.applyAsInt(target) > 0)
                product = GOODS.get("manufacturing").staples().stream()
                        .filter(p -> target.equals(p.item())).findFirst().orElse(product);
        }
        if (factory && product == null) product = choose(VANILLA_FACTORY, level, random, stackLimit);
        if (product == null) return "unavailable";
        long quantity = (long) count * product.perWorker();
        int bonus = village.district().supply.bonus((int)Math.min(Integer.MAX_VALUE, quantity), factory);
        quantity += bonus;
        int limit = stackLimit.applyAsInt(product.item());
        if (quantity > Integer.MAX_VALUE || !village.getStorage().canFitInOutbound(
                product.item(), (int) quantity, PayrollDelivery.marker(villageId), limit)) return "full";
        charging = true;
        try {
            String payment = pay.apply(count * wage(factory));
            if (!"ok".equals(payment)) return payment;
            village.district().supply.consume(bonus, factory);
            village.finance().payroll(product.item(), count * wage(factory));
            batch = new Batch(factory, count, now, product.item(), (int) quantity, 0);
            return "working";
        } finally {
            charging = false;
        }
    }

    /**
     * Releases only the earned portion of a paid lot. Unavailable items or a full warehouse leave
     * the remainder payable in goods. A jump over multiple days never bills skipped shifts.
     * Returns true whenever the caller should mark the village data dirty.
     */
    public boolean tick(VillageRecord village, long dayTime, ToIntFunction<String> stackLimit, LongPredicate pay) {
        return tickWithPayroll(village, dayTime, stackLimit, amount -> pay.test(amount) ? "ok" : "funds");
    }

    boolean tickWithPayroll(VillageRecord village, long dayTime, ToIntFunction<String> stackLimit,
                            LongFunction<String> pay) {
        if (charging || !villageId.equals(village.getVillageId())) return false;
        long now = Math.max(0, dayTime);
        if (!village.isPartnered() && hired()) {
            stop();
            return true;
        }
        if (!village.isPartnered() || !village.isHubDeployed()) return false;
        if (batch != null) return deliver(village.getStorage(), now, stackLimit);
        if (!hired()) return false;
        String previous = status;
        if (!village.canGenerateOrders() || (manufacturing && village.getLevel() < MANUFACTURING_LEVEL)) {
            status = "unavailable";
        } else {
            status = begin(village, Math.min(workers, available(village)), manufacturing, now, stackLimit, pay);
            if (batch != null) revision = UUID.randomUUID().toString();
        }
        return batch != null || !previous.equals(status);
    }

    private boolean deliver(CooperationHubStorage storage, long now, ToIntFunction<String> stackLimit) {
        Batch current = batch;
        long start = Math.min(current.start(), now);
        long elapsed = Math.min(DAY, now - start);
        int earned = (int) ((long) current.quantity() * elapsed / DAY);
        int owed = Math.max(0, earned - current.delivered());
        int delivered = current.delivered();
        String previous = status;
        if (owed > 0) {
            int limit = stackLimit.applyAsInt(current.item());
            if (limit <= 0) {
                status = "unavailable";
            } else {
                int missing = storage.depositToOutbound(current.item(), owed, PayrollDelivery.marker(villageId), limit, false);
                delivered += owed - missing;
                status = missing == 0 ? "working" : "full";
            }
        }
        if (delivered == current.quantity()) {
            // The next scan may authorize a fresh shift. Never charge inside a catch-up delivery.
            batch = null;
            status = "produced";
            revision = UUID.randomUUID().toString();
            return true;
        }
        if (start == current.start() && delivered == current.delivered()) return !status.equals(previous);
        batch = new Batch(current.factory(), current.workers(), start, current.item(), current.quantity(), delivered);
        return true;
    }

    /** Server-owned UI state. The live batch may differ from the selected renewal terms. */
    public Map<String, Object> snapshot(VillageRecord village, long dayTime) {
        int cap = available(village);
        int active = Math.min(workers, cap);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("revision", revision);
        view.put("original", original);
        view.put("trait", trait(manufacturing));
        view.put("manufacturing", manufacturing);
        view.put("workers", workers);
        view.put("capacity", cap);
        view.put("active", batch == null ? active : batch.workers());
        view.put("wage", wage(manufacturing));
        view.put("dailyCost", estimatedDailyCost(village));
        view.put("status", status);
        view.put("paid", batch != null);
        view.put("batchTrait", batch == null ? "" : trait(batch.factory()));
        view.put("batchWorkers", batch == null ? 0 : batch.workers());
        view.put("batchCost", batch == null ? 0L : batch.workers() * wage(batch.factory()));
        view.put("remaining", batch == null ? 0L : Math.max(0L, DAY - Math.max(0L, Math.max(0L, dayTime) - batch.start())));
        view.put("item", batch == null ? "" : batch.item());
        view.put("quantity", batch == null ? 0 : batch.quantity());
        view.put("delivered", batch == null ? 0 : batch.delivered());
        view.put("pending", batch == null ? 0 : batch.quantity() - batch.delivered());
        return view;
    }

    /** Compact persistent state. Workforce is resampled when the village is loaded. */
    public Map<String, Object> save() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("original", original);
        data.put("manufacturing", manufacturing);
        data.put("workers", workers);
        data.put("status", status);
        if (batch != null) {
            data.put("batch", Map.of("factory", batch.factory(), "workers", batch.workers(), "start", batch.start(),
                    "item", batch.item(), "quantity", batch.quantity(), "delivered", batch.delivered()));
        }
        return data;
    }

    /** Loads an existing order without billing it again. Legacy villages have no order. */
    public void restore(String json) {
        stop();
        localWorkforce = -1;
        batch = null;
        status = "idle";
        manufacturing = false;
        if (json == null || json.isBlank()) return;
        Map<String, Object> data = JsonLite.parseObject(json);
        String origin = JsonLite.getString(data, "original", original);
        if (ORIGINS.contains(origin)) original = origin;
        manufacturing = JsonLite.getBoolean(data, "manufacturing", false);
        Map<String, Object> raw = JsonLite.asObject(data.get("batch"));
        if (raw != null) {
            int staff = JsonLite.getInt(raw, "workers", 0);
            String item = JsonLite.getString(raw, "item", "");
            int quantity = JsonLite.getInt(raw, "quantity", 0);
            int delivered = JsonLite.getInt(raw, "delivered", -1);
            if (staff <= 0 || item.isBlank() || delivered < 0 || delivered >= quantity) return;
            batch = new Batch(JsonLite.getBoolean(raw, "factory", false), staff,
                    Math.max(0L, JsonLite.getLong(raw, "start", 0L)), item, quantity, delivered);
        }
        workers = Math.max(0, JsonLite.getInt(data, "workers", 0));
        status = JsonLite.getString(data, "status", batch == null ? "idle" : "working");
    }
}
