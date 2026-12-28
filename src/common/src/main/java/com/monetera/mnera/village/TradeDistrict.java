package com.monetera.mnera.village;

import com.monetera.mnera.api.ledger.*;
import com.monetera.mnera.core.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Persistent shops, prepaid orders and deliveries. All mutations run on the server thread. */
public final class TradeDistrict {
    public enum Kind {
        ELECTRONICS("cartographer", "cartography_table"), TAVERN("fisherman", "barrel"),
        DEPOT("toolsmith", "smithing_table"), RESTAURANT("butcher", "smoker"),
        TOOLS("weaponsmith","grindstone"), OFFICE("librarian", "lectern"),
        FACTORY("armorer", "blast_furnace");
        final String profession;
        public final String station;
        Kind(String profession, String station) {
            this.profession = "minecraft:" + profession;
            this.station = "minecraft:" + station;
        }
        public List<String> catalog() {
            return switch (this) {
                case ELECTRONICS -> GOODS;
                case TOOLS -> IMPLEMENTS;
                default -> List.of();
            };
        }
        public String upgrade() {
            return switch (this) {
                case OFFICE -> "chera:laptop";
                case FACTORY -> "chera:workshop_controller";
                case DEPOT -> "chera:power_cabinet";
                default -> "";
            };
        }
    }

    public static final List<String> GOODS = List.of("chera:mobile_phone", "chera:laptop", "chera:graphics_card");
    /** Unused mining tools from the village industrial milestones, priced without a resale listing. */
    public static final List<String> IMPLEMENTS = List.of("minecraft:stone_pickaxe","minecraft:iron_pickaxe","minecraft:diamond_pickaxe");
    public static final List<Kind> BLUEPRINTS = List.of(Kind.ELECTRONICS,Kind.TAVERN,Kind.DEPOT,Kind.RESTAURANT,Kind.TOOLS);
    public static final List<String> PRODUCTS = List.of("", "mhera:tin_plate", "mhera:copper_cable", "mhera:fluid_cell");
    public static final class Shop {
        public final String key;
        public final Kind kind;
        public final boolean large;
        public BlockPos3i pos;
        final Map<String,UUID> sellers = new HashMap<>();
        final Set<String> goods = new LinkedHashSet<>();
        boolean ready, improved;
        int fuel;
        String seal = "";
        String side = "";
        String dispatchStatus = "await";
        UUID operator;
        long bindUntil;
        boolean authorizes(Order order) {
            return kind == Kind.DEPOT && !seal.isBlank() && order.customer().equals(operator);
        }

        void unbind() {
            operator = null;
            seal = side = "";
            bindUntil = 0;
        }
        Shop(String key, Kind kind, boolean large, BlockPos3i pos) {
            this.key = key;
            this.kind = kind;
            this.large = large;
            this.pos = pos;
        }
        public int limit() { return large ? 16 : 4; }
        public String address() { return pos.x() + ", " + pos.y() + ", " + pos.z(); }
    }

    public record Order(String id, String shop, String item, UUID customer, int count, int price, boolean extra) {
        Order withCount(int next) { return new Order(id, shop, item, customer, next, price, extra); }
    }

    public record Delivery(String order, String item, UUID recipient, int count, int price, long due) {}
    private final List<Shop> shops = new ArrayList<>();
    private final List<Order> orders = new ArrayList<>();
    private final List<Delivery> transit = new ArrayList<>();
    private final Map<String, Integer> sold = new HashMap<>();
    private final Map<String, Integer> specials = new HashMap<>();
    private final Set<String> milestones = new HashSet<>();
    public final MunicipalSupply supply = new MunicipalSupply();
    int projects;
    int product;
    private int week;
    private boolean settling;

    public List<Shop> shops() { return List.copyOf(shops); }
    public List<Order> orders() { return List.copyOf(orders); }
    public Optional<Shop> counter(BlockPos3i pos) {
        return shops.stream().filter(s -> s.ready && s.pos.equals(pos)).findFirst();
    }
    public boolean improved(Kind type) {
        return shops.stream().anyMatch(s -> s.kind == type && s.ready && s.improved);
    }
    public void milestone(String key) {
        if (milestones.add(key)) projects++;
    }

    /** Only real completion releases a building's demand. Replaying a completion has no effect. */
    void complete(ConstructionJob job) {
        Shop shop = shops.stream().filter(s -> s.key.equals(job.getJobId())).findFirst().orElse(null);
        CivicProject civic = CivicProject.fromJob(job);
        if (shop == null && (civic == CivicProject.OFFICE || civic == CivicProject.FACTORY)) {
            var kind = civic == CivicProject.OFFICE ? Kind.OFFICE : Kind.FACTORY;
            var stations = job.getSpawnMarkers().stream().filter(s -> s.kind() == SpawnMarker.MarkerKind.WORKSTATION).toList();
            if (stations.isEmpty() || shops.size() >= 64) return;
            shop = new Shop(job.getJobId(), kind, stations.size() > (kind == Kind.OFFICE ? 4 : 3), stations.get(0).pos());
            shops.add(shop);
        }
        if (shop == null || shop.ready) return;
        shop.ready = true;
        milestone(shop.kind.name() + (shop.large ? "_large" : "_small"));
        if (shop.kind == Kind.FACTORY) specials.merge(IMPLEMENTS.get(1),shop.large ? 3 : 2,Integer::sum);
        if (shop.kind == Kind.OFFICE) specials.merge(GOODS.get(1), shop.large ? 6 : 4, Integer::sum);
        if (shop.kind == Kind.FACTORY) specials.merge(GOODS.get(2), shop.large ? 5 : 3, Integer::sum);
    }

    public static WorkplaceSpec spec(Kind kind) {
        return WorkplaceCatalog.createDefault().getByProfessionId(kind.profession).orElseThrow();
    }

    /** Construction consumes the quoted materials only after the planner accepts the entire footprint. */
    public boolean build(VillageRecord town, Kind kind, WorkplaceSize size, BiomeStyle style, TerrainProbe ground,
                         long now, BooleanSupplier supplyMaterials) {
        if (shops.size() >= 64 || !town.isPartnered() || !town.isHubDeployed() || town.inTransit()
                || town.getConstructionQueue().size() >= 3 || !town.canGenerateOrders()
                || !BLUEPRINTS.contains(kind) || town.getLevel() < minimum(kind, size)) return false;
        var planner = new ExpansionPlanner();
        String key = "store_" + UUID.randomUUID();
        var plan = planner.planBlueprint(town, WorkplaceArchitectureCatalog.getBlueprint(spec(kind),size,style),
                ground, key, true);
        if (!plan.success() || plan.job() == null || plan.reservedZone() == null) return false;
        var counter = plan.job().getSpawnMarkers().stream().filter(p -> p.kind() == SpawnMarker.MarkerKind.WORKSTATION).findFirst();
        if (counter.isEmpty() || !supplyMaterials.getAsBoolean()) return false;
        planner.commitPlanWithPriority(town, plan, now, true);
        shops.add(new Shop(key, kind, size == WorkplaceSize.LARGE, counter.get().pos()));
        return true;
    }

    public static int minimum(Kind kind, WorkplaceSize size) {
        return (kind == Kind.DEPOT ? 5 : 1) + (size == WorkplaceSize.LARGE ? 2 : 0);
    }

    /** Cultivera registers a distinct bottle item per drink and grade. Flavor and barrel tags do not set quality. */
    public static int bottlePrice(String id) {
        if ("minecraft:honey_bottle".equals(id)) return 4;
        if (id == null || !id.matches("cvera:bottle/wine/[a-z0-9_]+/(young|aged|reserve)")) return 0;
        return id.endsWith("/reserve") ? 32 : id.endsWith("/aged") ? 20 : 12;
    }

    /** Restaurants accept only exact, buyable food listings from the live server catalog. */
    public static int spotPrice(Kind kind, String item, GoodsCatalog foods) {
        if (kind == Kind.TAVERN) return bottlePrice(item);
        if (kind != Kind.RESTAURANT || foods == null || bottlePrice(item) != 0) return 0;
        return foods.findOrderGood(null,item,true)
                .filter(g -> g.isBuyableByVillage() && g.itemId().equals(item))
                .filter(g -> g.category() == GoodsCategory.FOOD_BASIC || g.category() == GoodsCategory.FOOD_FINE)
                .map(g -> (int)Math.min(10000,Math.max(1,g.basePrice()/2))).orElse(0);
    }

    public int demand(VillageRecord v, String id) {
        int scale = switch (Math.max(GOODS.indexOf(id),IMPLEMENTS.indexOf(id))) { case 0 -> 4; case 1 -> 8; default -> 12; };
        return Math.max(1, (Math.min(40, v.getPopulation()) + v.getEmploymentStats().employedCount()) / scale);
    }

    public int openVolume(VillageRecord town, String item) {
        return Math.max(0, demand(town,item) - sold.getOrDefault(item,0)
                - orders.stream().filter(o -> o.item.equals(item) && !o.extra).mapToInt(Order::count).sum());
    }

    public int extra(String item) { return specials.getOrDefault(item, 0); }

    public static int unit(String item) { return switch (GOODS.indexOf(item)) {
        case 0 -> 72; case 1 -> 144; case 2 -> 180;
        default -> switch (IMPLEMENTS.indexOf(item)) { case 0 -> 4; case 1 -> 30; case 2 -> 150; default -> 0; };
    }; }

    public int inFlight(String key) {
        return transit.stream().filter(delivery -> delivery.order.equals(key)).mapToInt(Delivery::count).sum();
    }

    static AccountId escrow(VillageRecord town) {
        return AccountId.of(AccountId.SCOPE_ESCROW, "stores_" + town.getVillageId());
    }

    public boolean contract(VillageRecord town, Shop shop, String item, UUID seller, boolean temporary,
                            LedgerService ledger, long now) {
        if (!shops.contains(shop) || !shop.ready || !shop.kind.catalog().contains(item)
                || settling || !town.isPartnered() || !town.isHubDeployed() || town.inTransit()) return false;
        if (!temporary && !shop.goods.contains(item) && shop.goods.size() >= (shop.large ? 3 : 1)) return false;
        int price = unit(item);
        int left = temporary ? extra(item) : openVolume(town,item);
        var same = orders.stream().filter(o -> o.item.equals(item) && o.shop.equals(shop.key) && o.extra == temporary).findFirst();
        if (same.isPresent() && !same.get().customer.equals(seller)) return false;
        int count = (int) Math.min(Math.min(left,shop.limit()), town.getVillageBalance()/price);
        if (count <= 0) return false;
        long cost = (long) price * count;
        settling = true;
        try {
            if (!ledger.executeExact(LedgerTransaction.simpleTransfer(null, AccountId.village(town.getVillageId()),
                    escrow(town), cost, TransactionKind.ESCROW_LOCK, now, "Store order"), () -> true).success()) return false;
            if (temporary) specials.put(item, left - count);
            else {
                shop.goods.add(item);
                shop.sellers.put(item,seller);
            }
            if (same.isPresent()) {
                var old = same.get();
                orders.set(orders.indexOf(old), old.withCount(old.count + count));
            } else orders.add(new Order(UUID.randomUUID().toString(), shop.key, item, seller, count, price, temporary));
            return true;
        } finally { settling = false; }
    }

    /** A cancellation can never recall dispatched goods or spend the funds backing them. */
    public boolean cancel(VillageRecord town, Order order, LedgerService ledger, long tick) {
        if (settling || !orders.contains(order) || inFlight(order.id) != 0) return false;
        settling = true;
        try {
            if (!ledger.executeExact(LedgerTransaction.simpleTransfer(null, escrow(town), AccountId.village(town.getVillageId()),
                    (long) order.count * order.price, TransactionKind.ESCROW_RELEASE, tick, "Order cancelled"), () -> true).success()) return false;
            orders.remove(order);
            if (order.extra) specials.merge(order.item,order.count,Integer::sum);
            return true;
        } finally { settling = false; }
    }

    /** End automatic intake and refund only goods which have not left the depot. */
    public void endPartnership(VillageRecord town, LedgerService ledger, long tick) {
        if (town.isPartnered() || settling) return;
        for (var shop : shops) {
            shop.goods.clear();
            shop.sellers.clear();
            shop.unbind();
        }
        shops.removeIf(shop -> !shop.ready);
        for (var order : List.copyOf(orders)) {
            int riding = inFlight(order.id);
            if (riding == 0) {
                cancel(town,order,ledger,tick);
            } else if (riding < order.count) {
                var refund = LedgerTransaction.simpleTransfer(null,escrow(town),AccountId.village(town.getVillageId()),
                        (long)(order.count-riding)*order.price,TransactionKind.ESCROW_RELEASE,tick,"Store closing");
                if (ledger.executeExact(refund,() -> true).success()) {
                    orders.set(orders.indexOf(order),order.withCount(riding));
                }
            }
        }
        supply.suspend(town,ledger,tick);
    }

    /** Reattach desks to the matching rebuilt workshop, without copying barrel authorizations. */
    void moved(VillagePlanning oldPlan, VillageRelocation move, VillageRelocation.Layout layout) {
        var originals = move.buildings().stream()
                .sorted(Comparator.comparingInt(VillageRelocation.Building::units).reversed()).toList();
        for (var shop : shops) {
            shop.unbind();
            var plot = oldPlan.built().stream().filter(p -> p.box().contains(shop.pos)).findFirst().orElse(null);
            if (plot == null) continue;
            var center = plot.box().center();
            for (int i=0; i<originals.size(); ++i) {
                var old = originals.get(i);
                if (old.x()!=center.x() || old.z()!=center.z()) continue;
                var job = layout.jobs().get(i);
                job.getSpawnMarkers().stream().filter(marker -> marker.kind()==SpawnMarker.MarkerKind.WORKSTATION
                        && marker.hint().equals(shop.kind.profession)).findFirst().ifPresent(m -> shop.pos=m.pos());
                break;
            }
        }
    }

    public void nextWeek(VillageRecord town, LedgerService ledger, long tick) {
        nextWeek(town,ledger,tick,id -> true);
    }

    /** Missing optional products keep their cancellable backorders without creating new liabilities. */
    public void nextWeek(VillageRecord town, LedgerService ledger, long tick, java.util.function.Predicate<String> available) {
        week++;
        sold.clear();
        if (!town.isPartnered() || !town.isHubDeployed() || town.inTransit()) return;
        for (Kind type : List.of(Kind.ELECTRONICS,Kind.TOOLS)) {
            if (shops.stream().noneMatch(s -> s.ready && s.kind == type)) continue;
            var line = type.catalog();
            String item = line.get(Math.floorMod(week,line.size()));
            if (available.test(item) && orders.stream().noneMatch(o -> o.extra && o.item.equals(item))) specials.merge(item,1,Math::max);
            if (town.getLevel() >= 7 && town.industry().workers() > 0 && available.test(line.get(2))) specials.merge(line.get(2),1,Math::max);
        }
        UUID owner = town.getOwnerPlayerUuid();
        if (owner == null) return;
        for (int i = 0; i < shops.size(); i++) {
            var s = shops.get((i + Math.floorMod(week, shops.size())) % shops.size());
            for (var id : s.goods) if (available.test(id))
                contract(town,s,id,s.sellers.getOrDefault(id,owner),false,ledger,tick);
        }
    }

    /** Dispatch reserves the actual shipment once. The delivery clock survives unloading. */
    public int sell(VillageRecord town, Shop shop, Order order, String item, UUID seller, int available,
                    int capacity, int travel, long now, LedgerService ledger, MacroEconomyEngine market,
                    GoodsCatalog catalog, java.util.function.IntPredicate take) {
        if (settling || available < 1 || capacity < 1 || travel < 0 || !shop.ready || !shops.contains(shop)
                || !town.isPartnered() || town.inTransit() || !town.isHubDeployed()) return 0;
        boolean spot = order == null;
        int price = spot ? spotPrice(shop.kind,item,catalog) : order.price;
        if (price <= 0 || !spot && (!orders.contains(order) || !order.item.equals(item)
                || !order.customer.equals(seller) || !order.shop.equals(shop.key))) return 0;
        int count = Math.min(Math.min(capacity,shop.limit()), available);
        count = (int) Math.min(count,spot ? town.getVillageBalance()/price : order.count - inFlight(order.id));
        if (count <= 0) return 0;
        var packet = new Delivery(spot ? "" : order.id, item, seller, count, price, now + travel);
        int amount = count;
        if (travel > 0) {
            if (transit.size() >= 64) return 0;
            if (spot) {
                settling = true;
                try {
                    if (!ledger.executeExact(LedgerTransaction.simpleTransfer(null, AccountId.village(town.getVillageId()),
                            escrow(town), (long) amount * price, TransactionKind.ESCROW_LOCK, now, "On-route bottles"),
                            () -> take.test(amount)).success()) return 0;
                } finally { settling = false; }
            } else if (!take.test(amount)) return 0;
            transit.add(packet);
            return amount;
        }
        return settle(town, packet, ledger, market, now, false, () -> take.test(amount)) ? count : 0;
    }

    public boolean arrivals(VillageRecord town, LedgerService ledger, MacroEconomyEngine market, long now) {
        if (settling || transit.isEmpty()) return false;
        boolean changed = false;
        for (var delivery : List.copyOf(transit)) {
            if (delivery.due <= now && settle(town,delivery,ledger,market,now,true,() -> true)) {
                transit.remove(delivery);
                changed = true;
            }
        }
        return changed;
    }

    private boolean settle(VillageRecord town, Delivery p, LedgerService ledger, MacroEconomyEngine market,
                           long now, boolean dispatched, BooleanSupplier take) {
        var order = orders.stream().filter(o -> o.id.equals(p.order)).findFirst().orElse(null);
        if (!p.order.isEmpty() && (order == null || order.count < p.count || !order.customer.equals(p.recipient))) return false;
        long value = (long)p.price * p.count;
        var from = dispatched || order != null ? escrow(town) : AccountId.village(town.getVillageId());
        settling = true;
        try {
            if (!ledger.executeExact(LedgerTransaction.simpleTransfer(null, from, AccountId.personal(p.recipient),
                    value, TransactionKind.CONTRACT_SETTLE, now, p.item), take).success()) return false;
            if (order != null) {
                if (!order.extra) sold.merge(order.item,p.count,Integer::sum);
                if (order.count == p.count) orders.remove(order);
                else orders.set(orders.indexOf(order),order.withCount(order.count - p.count));
            }
            town.finance().spend(value);
            town.addTradeVolume(value);
            market.recordTrade(p.item,p.count,p.price,true,value);
            return true;
        } finally { settling = false; }
    }


    /** A short, loaded, contiguous road, counted once before dispatch. */
    public record Route(int steps, int paved) {
        public int capacity(boolean motor, boolean improved) {
            return (motor ? 8 : 2) * (steps <= 2 * paved ? 2 : 1) * (improved ? 2 : 1);
        }
        public int ticks(boolean motor) { return 40 + (steps * 2 - paved) * (motor ? 2 : 6); }
    }

    public static Optional<Route> route(TerrainProbe terrain, BlockPos3i start, BlockPos3i target) {
        record Step(BlockPos3i pos, int length, int paved) {}
        var queue = new ArrayDeque<Step>();
        Set<BlockPos3i> seen = new HashSet<>();
        // A workshop's counter can sit up to nine blocks behind its roadside entrance.
        for (int x = -9; x <= 9; x++) for (int z = -9; z <= 9; z++) {
            if (Math.abs(x) + Math.abs(z) > 9) continue;
            var p = road(terrain, start.x() + x, start.z() + z, start.y(), 4);
            if (p != null && seen.add(p)) queue.add(new Step(p, 1, 0));
        }
        while (!queue.isEmpty() && seen.size() <= 4096) {
            var step = queue.remove();
            var p = step.pos;
            boolean paved = !terrain.isPathSurface(p.x(),p.y(),p.z());
            int count = step.paved + (paved ? 1 : 0);
            int distance = Math.abs(p.x() - target.x()) + Math.abs(p.z() - target.z());
            if (distance <= 9 && Math.abs(p.y()-target.y()) <= 4) return Optional.of(new Route(step.length,count));
            for (var face : Facing2D.values()) {
                var next = road(terrain,p.x()+face.stepX(),p.z()+face.stepZ(),p.y(),1);
                if (next != null && seen.add(next)) queue.add(new Step(next,step.length+1,count));
            }
        }
        return Optional.empty();
    }

    private static BlockPos3i road(TerrainProbe terrain, int x, int z, int anchor, int range) {
        if (!terrain.isLoaded(x,anchor,z)) return null;
        int y = terrain.getSurfaceY(x,z);
        if (Math.abs((long) y-anchor)>range || !terrain.isLoaded(x,y,z) || !terrain.hasHeadroom(x,y,z)) return null;
        String id = terrain.blockId(x,y,z);
        return terrain.isRoadSurface(x,y,z) || switch(id) {
            case "minecraft:dirt_path", "minecraft:black_concrete", "minecraft:stone_bricks", "chera:asphalt" -> true;
            default -> false;
        } ? new BlockPos3i(x,y,z) : null;
    }

    public boolean hasInlet() {
        return shops.stream().anyMatch(s -> s.ready && s.kind == Kind.DEPOT && !s.seal.isBlank());
    }

    public int openShipments() { return transit.size(); }
    public boolean active() { return !shops.isEmpty() || !orders.isEmpty() || !transit.isEmpty() || supply.enabled(); }

    /** The merchant manifest is independent of the rotating warehouse order table. */
    public Map<String,Object> save() {
        var rows = new ArrayList<Map<String,Object>>();
        for (var s : shops) {
            var row = new LinkedHashMap<String,Object>(Map.of("id",s.key,"kind",s.kind.name(),"large",s.large,
                    "x",s.pos.x(),"y",s.pos.y(),"z",s.pos.z(),"goods",List.copyOf(s.goods),"ready",s.ready,
                    "device",s.improved,"fuel",s.fuel));
            var renewals = new TreeMap<String,String>();
            s.sellers.forEach((item,id) -> renewals.put(item,id.toString()));
            row.put("renewals",renewals);
            if (!s.seal.isEmpty() && s.operator != null) {
                row.put("seal",s.seal);
                row.put("side",s.side);
                row.put("operator",s.operator.toString());
            }
            rows.add(row);
        }
        var backlog = new ArrayList<Map<String,Object>>();
        for (var o : orders) backlog.add(Map.of("id",o.id,"shop",o.shop,"item",o.item,
                "seller",o.customer.toString(),"count",o.count,"price",o.price,"extra",o.extra));
        var traffic = new ArrayList<Map<String,Object>>();
        for (var p : transit) traffic.add(Map.of("id",p.order,"item",p.item,"seller",p.recipient.toString(),
                "count",p.count,"price",p.price,"due",p.due));
        return Map.of("shops", rows, "orders", backlog, "transit", traffic, "sold",new TreeMap<>(sold),
                "extra",new TreeMap<>(specials),"week",week,"projects",projects,"milestones",List.copyOf(milestones),
                "service", supply.save(),"product",product);
    }

    static TradeDistrict load(Map<String,Object> data) {
        TradeDistrict out = new TradeDistrict();
        if (data == null) return out;
        out.week = JsonLite.getInt(data,"week",0);
        out.projects = Math.max(0,JsonLite.getInt(data,"projects",0));
        out.product = Math.floorMod(JsonLite.getInt(data,"product",0),PRODUCTS.size());
        out.supply.load(JsonLite.asObject(data.get("service")));
        out.milestones.addAll(JsonLite.getStringList(data,"milestones"));
        for (var type : BLUEPRINTS) for (String item : type.catalog()) {
            out.sold.put(item, Math.max(0,JsonLite.getInt(JsonLite.asObject(data.get("sold")),item,0)));
            out.specials.put(item, Math.max(0,JsonLite.getInt(JsonLite.asObject(data.get("extra")),item,0)));
        }
        for (var row : rows(data,"shops")) {
            var s = new Shop(JsonLite.requireString(row,"id"),Kind.valueOf(JsonLite.requireString(row,"kind")),
                    JsonLite.getBoolean(row,"large",false),new BlockPos3i(JsonLite.getInt(row,"x",0),
                    JsonLite.getInt(row,"y",0),JsonLite.getInt(row,"z",0)));
            s.ready = JsonLite.getBoolean(row,"ready",false);
            s.improved = JsonLite.getBoolean(row,"device",false);
            s.fuel = Math.max(0,JsonLite.getInt(row,"fuel",0));
            if (s.kind == Kind.DEPOT && row.containsKey("operator")) {
                s.operator = UUID.fromString(JsonLite.requireString(row,"operator"));
                s.seal = JsonLite.getString(row,"seal","");
                s.side = JsonLite.getString(row,"side","");
            }
            s.goods.addAll(JsonLite.getStringList(row,"goods"));
            s.goods.retainAll(s.kind.catalog());
            var renewals = JsonLite.asObject(row.get("renewals"));
            if (renewals != null) for (String id : s.goods) {
                String who = JsonLite.getString(renewals,id,"");
                if (!who.isBlank()) s.sellers.put(id,UUID.fromString(who));
            }
            out.shops.add(s);
        }
        for (var row : rows(data,"orders")) {
            out.orders.add(new Order(JsonLite.requireString(row,"id"),JsonLite.requireString(row,"shop"),
                    JsonLite.requireString(row,"item"),UUID.fromString(JsonLite.requireString(row,"seller")),
                    positive(row,"count"),positive(row,"price"),JsonLite.getBoolean(row,"extra",false)));
        }
        for (var row : rows(data,"transit")) {
            out.transit.add(new Delivery(JsonLite.getString(row,"id",""),JsonLite.requireString(row,"item"),
                    UUID.fromString(JsonLite.requireString(row,"seller")),positive(row,"count"),
                    positive(row,"price"),JsonLite.getLong(row,"due",0)));
        }
        return out;
    }

    private static List<Map<String,Object>> rows(Map<String,Object> data,String key) {
        var rows = JsonLite.asArray(data.get(key));
        return rows == null ? List.of() : rows.stream().map(JsonLite::asObject).filter(Objects::nonNull).toList();
    }
    private static int positive(Map<String,Object> row,String key) {
        int n = JsonLite.getInt(row,key,0);
        if (n <= 0) throw new IllegalArgumentException("Invalid commercial amount");
        return n;
    }
}
