package com.monetera.mnera.village;

import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.currency.CashTransactions;
import com.monetera.mnera.village.TradeDistrict.Kind;
import com.monetera.mnera.village.TradeDistrict.Shop;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Physical merchant desk. Requests select a row from the server's last quote, never a client price or item. */
public final class MarketDesk {
    private final UUID village;
    private final String counter;
    private final List<Map<String,Object>> lines = new ArrayList<>();
    private final List<String> actions = new ArrayList<>();
    private String page = "main";
    private int row, product, revision;
    private Kind store = Kind.ELECTRONICS;
    private WorkplaceSize size = WorkplaceSize.SMALL;
    private BiomeStyle style;
    private String feedback = "hint";

    private MarketDesk(VillageRecord town, Shop shop) {
        village = town.getVillageId();
        counter = shop == null ? "" : shop.key;
        style = town.getBiomeStyle();
        if (shop != null) page = "trade";
    }

    /** A plain barrel or workbench is never a merchant, even when identical to the original model. */
    public static MarketDesk find(BlockPos pos, String id, String dimension, Collection<VillageRecord> villages) {
        if (!id.equals("mnera:cooperation_hub") && Arrays.stream(Kind.values()).noneMatch(k -> k.station.equals(id))) return null;
        var at = new BlockPos3i(pos.getX(),pos.getY(),pos.getZ());
        for (var v : villages) {
            if (!v.getDimensionId().equals(dimension) || !v.isPartnered() || !v.isHubDeployed() || v.inTransit()) continue;
            if (id.equals("mnera:cooperation_hub") && v.getHubPos().equals(at)) return new MarketDesk(v,null);
            var shop = v.district().counter(at).orElse(null);
            if (shop != null && shop.kind.station.equals(id)) return new MarketDesk(v,shop);
        }
        return null;
    }

    /** The first commission never touches the player's cash or adds a reusable payment token. */
    public static boolean mayor(ServerPlayer player, VillageRecord town, BankAccountManager bank,
                                LedgerService ledger, long tick, Runnable dirty) {
        if (town.isPartnered() || player.isSpectator()) return false;
        var hand = player.getMainHandItem();
        var owner = player.getUUID();
        var account = bank.getOrCreatePersonal(owner, null);
        String key;
        if (MintOrders.CASE.equals(TradeItems.id(hand))) {
            if (!MintOrders.redeem(bank,ledger,owner,town,MintPress.stamp(hand),tick,() -> take(player,hand,1)))
                key = "invalid";
            else key = "credit";
        } else if (!player.isShiftKeyDown()) {
            if (MintOrders.beginner(account)) player.sendSystemMessage(Component.translatable("gui.mnera.shop.intro"));
            else if (MintOrders.cost(bank,owner,100)==0) player.sendSystemMessage(Component.translatable("gui.mnera.shop.credit"));
            return false;
        } else if (!MintOrders.beginner(account)) key = "finished";
        else {
            var prior = MintOrders.active(account);
            if (prior != null && !hand.is(Items.PAPER)) key = "replace";
            else {
                var order = MintOrders.issue(bank,owner,town,MintOrders.Kind.FIRST,prior != null,() -> true);
                if (order == null) key = "invalid";
                else {
                    CashTransactions.give(player,TradeItems.seal(MintOrders.BLANK,order.stamp()));
                    key = "press";
                }
            }
        }
        dirty.run();
        player.sendSystemMessage(Component.translatable("gui.mnera.shop."+key));
        return true;
    }

    private static boolean take(ServerPlayer p, ItemStack hand, int count) {
        if (p.getMainHandItem() != hand || count <= 0 || hand.getCount()<count) return false;
        hand.shrink(count);
        p.getInventory().setChanged();
        return true;
    }

    private static boolean materials(ServerPlayer p, Map<String,Integer> required, boolean commit) {
        Map<String,Integer> left = new LinkedHashMap<>(required);
        var plan = new LinkedHashMap<Integer,Integer>();
        var inv = p.getInventory();
        for (int i=0; i<36; i++) {
            var stack = inv.getItem(i);
            var id = TradeItems.id(stack);
            int n = Math.min(stack.getCount(),left.getOrDefault(id,0));
            if (n < 1 || !TradeItems.clean(stack)) continue;
            plan.put(i,n);
            left.put(id,left.get(id)-n);
        }
        if (left.values().stream().anyMatch(n -> n > 0)) return false;
        if (commit) {
            plan.forEach((i,n) -> inv.removeItem(i,n));
            inv.setChanged();
        }
        return true;
    }

    private void line(String cmd, String label, Object... params) {
        String token = cmd.isEmpty() ? "" : "shop/" + revision + "/" + actions.size();
        actions.add(cmd);
        lines.add(Map.of("action",token,"text",label,"args",Arrays.stream(params).map(String::valueOf).toList()));
    }

    private static String name(String id) {
        var stack = TradeItems.item(id);
        return stack.isEmpty() ? id : "$"+id;
    }

    static boolean present(ServerLevel world, Shop shop) {
        var p = new BlockPos(shop.pos.x(),shop.pos.y(),shop.pos.z());
        return shop.ready && world.hasChunkAt(p) && TradeItems.block(world.getBlockState(p).getBlock()).equals(shop.kind.station);
    }

    private void bank(String action, ServerPlayer p, VillageRecord town, BankAccountManager bank, LedgerService ledger, long now) {
        var owner = p.getUUID();
        var user = bank.getOrCreatePersonal(owner,null);
        var pending = MintOrders.active(user);
        if (action.equals("submit")) {
            var hand = p.getMainHandItem();
            feedback = MintOrders.CASE.equals(TradeItems.id(hand)) && MintOrders.redeem(bank,ledger,owner,town,
                    MintPress.stamp(hand),now,() -> take(p,hand,1)) ? "paid" : "invalid";
        } else if (action.equals("routine") || action.equals("large") || action.equals("reissue") && pending != null) {
            boolean replace = action.equals("reissue");
            var type = replace ? pending.kind() : action.equals("routine") ? MintOrders.Kind.ROUTINE : MintOrders.Kind.DEVELOPMENT;
            var order = MintOrders.issue(bank,owner,town,type,replace,() -> materials(p,
                    Map.of("minecraft:gold_ingot",type.sets,"minecraft:iron_ingot",type.sets),true));
            if (order == null) feedback = "blocked";
            else {
                CashTransactions.give(p,TradeItems.seal(MintOrders.BLANK,order.stamp()));
                feedback = type == MintOrders.Kind.DEVELOPMENT ? "electric" : "press";
            }
        }
        pending = MintOrders.active(user);
        line("","budget",MintOrders.allowance(bank),town.district().projects);
        if (pending == null) {
            line("routine","routine");
            line("large","large");
            line("","cost");
        } else {
            line("","serial",pending.serial().substring(0,8),pending.kind().face,pending.kind().materials+pending.kind().fee);
            line("submit","submit");
            line("reissue","reissue");
        }
        line("main","return");
    }

    private void build(String action, ServerPlayer p, VillageRecord town, long now, TerrainProbe probe) {
        switch (action) {
            case "kind" -> store = TradeDistrict.BLUEPRINTS.get((TradeDistrict.BLUEPRINTS.indexOf(store)+1)%TradeDistrict.BLUEPRINTS.size());
            case "size" -> size = size == WorkplaceSize.SMALL ? WorkplaceSize.LARGE : WorkplaceSize.SMALL;
            case "style" -> style = BiomeStyle.values()[(style.ordinal()+1)%BiomeStyle.values().length];
            default -> {}
        }
        var materials = WorkplaceCatalog.requiredMaterials(TradeDistrict.spec(store),size,style);
        if (action.equals("build")) {
            if (!materials(p,materials,false)) feedback = "missing";
            else feedback = town.district().build(town,store,size,style,probe,now,() -> materials(p,materials,true))
                    ? "building" : "site";
        }
        line("kind","kind","@"+store.name());
        line("size","size","@"+size.name(),TradeDistrict.minimum(store,size));
        line("style","style","@"+style.name());
        if (action.equals("bill")) {
            materials.forEach((id,n) -> p.sendSystemMessage(Component.literal(n+" × ").append(TradeItems.item(id).getHoverName())));
            feedback = "ledger";
        }
        line("bill","bill",materials.size());
        line("build","build");
        line("main","return");
    }

    private void list(String action, VillageRecord v) {
        var shops = v.district().shops();
        if (action.equals("next")) row++;
        if (!shops.isEmpty()) {
            row = Math.floorMod(row,shops.size());
            var s = shops.get(row);
            line("next","next",row+1,shops.size(),"@"+s.kind.name());
            line("","address",s.address(),"@"+(s.ready ? "ready" : "building"));
            line("","counter",name(s.kind.station));
            for (var item : s.kind.catalog()) {
                int qty = v.district().orders().stream().filter(o -> o.shop().equals(s.key) && o.item().equals(item))
                        .mapToInt(TradeDistrict.Order::count).sum();
                if (qty > 0) line("","order",name(item),qty);
            }
        } else line("","empty");
        line("main","return");
    }

    private void contracts(String action, ServerPlayer p, VillageRecord v, LedgerService ledger, long now) {
        var supply = v.district().supply;
        if (action.startsWith("plan/")) {
            var next = MunicipalSupply.Plan.valueOf(action.substring(5));
            boolean changed = supply.select(next,p.getUUID(),v,ledger,now);
            feedback = supply.due() > 0 ? "arrears" : changed ? "ok" : "blocked";
        }
        boolean works = supply.plan()==MunicipalSupply.Plan.WORKS;
        line("","meter","@"+supply.plan().name(),works?supply.energy():supply.usedFe(),works?supply.water():supply.usedWater());
        line("","income",supply.paid(),supply.due(),supply.coverage());
        for (var type : MunicipalSupply.Plan.values()) line("plan/"+type.name(),"plan"+type.name());
        line("main","return");
    }

    private void orders(String action, ServerPlayer p, VillageRecord v, Shop shop, LedgerService ledger,
                             long now, boolean manager) {
        var district = v.district();
        if (action.equals("product")) product = (product+1)%shop.kind.catalog().size();
        String id = shop.kind.catalog().get(product);
        boolean exists = !TradeItems.item(id).isEmpty();
        if (manager && action.equals("regular")) {
            if (shop.goods.contains(id)) {
                shop.goods.remove(id);
                shop.sellers.remove(id);
                feedback = "stopped";
            } else feedback = exists && district.contract(v,shop,id,p.getUUID(),false,ledger,now) ? "reserved" : "blocked";
        }
        if (manager && exists && action.equals("temporary"))
            feedback = district.contract(v,shop,id,p.getUUID(),true,ledger,now) ? "reserved" : "blocked";
        if (action.startsWith("cancel/")) {
            var order = district.orders().stream().filter(o -> o.id().equals(action.substring(7))).findFirst().orElse(null);
            if (order != null && order.shop().equals(shop.key) && order.item().equals(id)
                    && (order.customer().equals(p.getUUID()) || manager && !exists))
                feedback = district.cancel(v,order,ledger,now) ? "refunded" : "busy";
        }
        line("product","product",name(id),TradeDistrict.unit(id));
        line("","quota",district.openVolume(v,id),district.extra(id),shop.goods.size(),shop.large ? 3 : 1);
        if (manager && (exists || shop.goods.contains(id)))
            line("regular",shop.goods.contains(id) ? "stop" : "regular");
        if (manager && exists && district.extra(id)>0) line("temporary","temporary");
        if (!exists) line("","noitem");
        for (var order : district.orders()) {
            if (order.shop().equals(shop.key) && order.item().equals(id)
                    && (order.customer().equals(p.getUUID()) || manager && !exists))
                line("cancel/"+order.id(),"cancel", order.count(), district.inFlight(order.id()));
        }
        line("sell","sell");
    }

    private void counter(String action, ServerPlayer p, ServerLevel level, VillageRecord v, Shop s,
                         LedgerService ledger, MacroEconomyEngine market, TerrainProbe ground, boolean manager, boolean eligible) {
        long now = level.getGameTime();
        var d = v.district();
        if (action.equals("sell") || action.equals("one")) {
            var hand = p.getMainHandItem();
            String item = TradeItems.id(hand);
            int available = action.equals("one") ? 1 : hand.getCount();
            int done = 0;
            if (TradeItems.clean(hand) && TradeItems.text(hand,"mnera_work").isEmpty()) {
                for (var target : d.shops()) {
                    if (s.kind != Kind.DEPOT && target != s || !target.ready) continue;
                    boolean spot = TradeDistrict.spotPrice(target.kind,item,TradeItems.catalog()) > 0;
                    var contract = d.orders().stream().filter(o -> o.shop().equals(target.key) && o.item().equals(item)
                            && o.customer().equals(p.getUUID()) && o.count()>d.inFlight(o.id())).findFirst().orElse(null);
                    if (!spot && contract == null) continue;
                    int ticks = 0, limit = s.limit(), energy = 0;
                    if (s.kind == Kind.DEPOT) {
                        if (!present(level,target)) { feedback = "road"; continue; }
                        var route = TradeDistrict.route(ground, s.pos,target.pos).orElse(null);
                        if (route == null) { feedback = "road"; continue; }
                        int cost = 100 * route.steps() * Math.min(available,limit);
                        boolean motor = s.fuel >= cost;
                        limit = Math.min(limit,route.capacity(motor,s.improved));
                        ticks = route.ticks(motor);
                        if (motor) energy = 100 * route.steps();
                    }
                    int amount = d.sell(v,target,contract,item,p.getUUID(),available,limit,ticks,now,ledger,market,TradeItems.catalog(),
                            n -> take(p,hand,n));
                    s.fuel -= amount*energy;
                    available -= amount;
                    done += amount;
                    if (available == 0) break;
                }
            }
            if (done>0) {
                p.sendSystemMessage(Component.translatable("gui.mnera.shop."+(s.kind==Kind.DEPOT?"shipment":"receipt"),done));
                feedback = s.kind==Kind.DEPOT ? "shipped" : "paid";
            } else if (hand.getDamageValue() != 0) feedback = "damaged";
            else if (!feedback.equals("road")) feedback = "reject";
        }
        if (!s.kind.catalog().isEmpty()) {
            orders(action,p,v,s,ledger,now,manager);
            return;
        }
        if (s.kind == Kind.TAVERN || s.kind == Kind.RESTAURANT) {
            line("",s.kind == Kind.TAVERN ? "tavern" : "restaurant");
            line("",s.kind == Kind.TAVERN ? "prices" : "foods");
            line("","quote",p.getMainHandItem().getHoverName().getString(),
                    TradeDistrict.spotPrice(s.kind,TradeItems.id(p.getMainHandItem()),TradeItems.catalog()));
            line("one","one");
            line("sell","sell");
            return;
        }
        if (manager && !s.improved && action.equals("install")) {
            if (materials(p,Map.of(s.kind.upgrade(),1),true)) {
                s.improved = true;
                feedback = "installed";
            } else feedback = "missing";
        }
        if (!s.improved && manager) line("install","install",name(s.kind.upgrade()));
        if (s.kind == Kind.DEPOT) {
            if (action.equals("fuel")) {
                var hand = p.getMainHandItem();
                int amount = switch(TradeItems.id(hand)) {
                    case "chera:diesel_bucket" -> 192000;
                    case "chera:biodiesel_bucket" -> 144000;
                    case "chera:synthetic_diesel_bucket" -> 168000;
                    case "chera:premium_fuel_bucket" -> 256000;
                    default -> 0;
                };
                if (amount>0 && s.fuel <= 4000000-amount && take(p,hand,1)) {
                    s.fuel+=amount;
                    CashTransactions.give(p,new ItemStack(Items.BUCKET));
                    feedback = "ok";
                } else {
                    int power = TradeItems.charge(p,4000000-s.fuel);
                    s.fuel+=power;
                    feedback = power>0 ? "ok":"missing";
                }
            }
            line("","traffic",s.fuel,d.openShipments(),s.improved?2:1);
            line("fuel","fuel");
            line("sell","dispatch");
            if (manager) {
                if (eligible && action.equals("link") && s.seal.isEmpty() && (s.bindUntil <= now || p.getUUID().equals(s.operator))) {
                    s.unbind();
                    s.operator = p.getUUID();
                    s.bindUntil = now + 1200;
                    feedback = "placeBarrel";
                } else if (action.equals("unlink")) {
                    s.unbind();
                    feedback = "removed";
                }
                if (!s.seal.isEmpty()) {
                    line("unlink","unlink","@"+s.side);
                    line("",s.dispatchStatus);
                } else if (s.bindUntil > now) {
                    line("unlink","abort");
                    line("","placeBarrel");
                } else if (eligible) line("link","link");
            }
            line("open","reload");
        } else if (s.kind == Kind.OFFICE) {
            if (s.improved) {
                if (action.equals("market")) product = 1 - product;
                var marketType = product == 0 ? Kind.ELECTRONICS : Kind.TOOLS;
                line("market","kind","@"+marketType.name());
                for (String id : marketType.catalog()) line("","forecast",name(id),d.demand(v,id));
            }
            else line("","preview");
        } else if (s.kind == Kind.FACTORY) {
            if (s.improved && manager && action.equals("priority")) d.product = (d.product+1)%TradeDistrict.PRODUCTS.size();
            line("","factory");
            if (s.improved && manager) line("priority","priority",d.product == 0 ? "@random" : name(TradeDistrict.PRODUCTS.get(d.product)));
        }
    }

    /** Re-check the live block, ownership and village on every response. */
    public String run(ServerPlayer p, ServerLevel level, Collection<VillageRecord> villages,
                      Predicate<VillageRecord> manage, TerrainProbe ground, BankAccountManager manager,
                      LedgerService ledger, MacroEconomyEngine market, String command, Runnable dirty) {
        var v = villages.stream().filter(t -> t.getVillageId().equals(village)).findFirst().orElse(null);
        if (v == null || !v.isPartnered() || !v.isHubDeployed() || v.inTransit() || p.isSpectator()) return "{}";
        var shop = v.district().shops().stream().filter(s -> s.key.equals(counter)).findFirst().orElse(null);
        boolean canManage = manage.test(v);
        if (counter.isEmpty() ? !canManage : shop == null || !present(level,shop)) return "{}";
        manager.getOrCreatePersonal(p.getUUID(),null);
        String action = "open";
        for (int i=0; i<actions.size(); ++i) {
            if (command.equals("shop/"+revision+"/"+i)) action = actions.get(i);
        }
        revision++;
        if (Set.of("main","bank","plans","listings","services").contains(action) && counter.isEmpty()) page = action;
        lines.clear();
        actions.clear();
        feedback = counter.isEmpty() ? "hint" : "hand";
        switch (page) {
            case "bank" -> bank(action,p,v,manager,ledger,level.getGameTime());
            case "plans" -> build(action,p,v,level.getGameTime(),ground);
            case "listings" -> list(action,v);
            case "services" -> contracts(action,p,v,ledger,level.getGameTime());
            case "trade" -> counter(action,p,level,v,shop,ledger,market,ground,canManage,DepotInlet.eligible(v,manager,p.getUUID()));
            default -> {
                line("bank","bank");
                line("plans","plans");
                line("listings","listings",v.district().shops().size(),v.district().orders().size());
                line("services","services");
                line("","visit");
            }
        }
        dirty.run();
        return JsonLite.toJson(Map.of("merchant",true,"money",v.getVillageBalance(),"town",v.getVillageName(),
                "notice",feedback,"lines",lines));
    }
}
