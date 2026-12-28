package com.monetera.mnera.village;

import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.village.TradeDistrict.Kind;
import com.monetera.mnera.village.TradeDistrict.Shop;
import java.util.Collection;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/** A public freight inlet is one newly placed vanilla barrel with a matching server-side seal. */
public final class DepotInlet {
    private static final String SEAL = "mnera_depot_seal";

    private DepotInlet() {}

    private static BlockPos counter(Shop depot) {
        return new BlockPos(depot.pos.x(),depot.pos.y(),depot.pos.z());
    }

    static boolean eligible(VillageRecord town, BankAccountManager bank, UUID actor) {
        return actor != null && (actor.equals(town.getOwnerPlayerUuid()) || town.getCompanyAccountId() != null
                && bank.getCompany(town.getCompanyAccountId()).map(c -> actor.equals(c.ownerUuid())).orElse(false));
    }

    /** Called only from the platform placement event. Old, locked or unrelated inventories are never scanned. */
    public static boolean placed(ServerLevel level, String dimension, ServerPlayer owner, BlockPos pos,
                                 Collection<VillageRecord> towns, BankAccountManager bank) {
        if (owner.isSpectator() || !level.getBlockState(pos).is(Blocks.BARREL)
                || owner.distanceToSqr(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5)>64
                || !(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return false;
        for (var town : towns) {
            if (!town.getDimensionId().equals(dimension) || town.inTransit() || !town.isHubDeployed()
                    || !town.isPartnered() || !eligible(town,bank,owner.getUUID())) continue;
            for (var shop : town.district().shops()) {
                if (shop.kind != Kind.DEPOT || !owner.getUUID().equals(shop.operator)
                        || shop.bindUntil <= level.getGameTime() || !shop.seal.isEmpty()
                        || !MarketDesk.present(level,shop)) continue;
                for (Direction face : Direction.values()) {
                    if (!counter(shop).relative(face).equals(pos)) continue;
                    if (!barrel.isEmpty() || !TradeItems.value(barrel.getPersistentData(),SEAL).isEmpty()) return false;
                    shop.seal = UUID.randomUUID().toString();
                    shop.side = face.name();
                    shop.bindUntil = 0;
                    shop.dispatchStatus = "await";
                    barrel.getPersistentData().putString(SEAL,shop.seal);
                    barrel.setChanged();
                    owner.sendSystemMessage(Component.translatable("gui.mnera.shop.linked"));
                    return true;
                }
            }
        }
        return false;
    }

    /** One checked batch per depot per automatic fulfillment interval. Goods in transit cannot be sold twice. */
    public static boolean dispatch(ServerLevel level, VillageRecord town, TerrainProbe ground, LedgerService ledger,
                                   MacroEconomyEngine market, BankAccountManager bank) {
        if (!town.isPartnered() || !town.isHubDeployed() || town.inTransit()) return false;
        boolean changed = false;
        for (var depot : town.district().shops()) {
            if (depot.kind != Kind.DEPOT || depot.seal.isEmpty()) continue;
            Direction side;
            try {
                side = Direction.valueOf(depot.side);
            } catch (IllegalArgumentException badSide) {
                depot.unbind();
                changed = true;
                continue;
            }
            BlockPos pos = counter(depot).relative(side);
            if (!level.hasChunkAt(pos) || !MarketDesk.present(level,depot)) continue;
            if (!eligible(town,bank,depot.operator) || !level.getBlockState(pos).is(Blocks.BARREL)
                    || !(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)
                    || !depot.seal.equals(TradeItems.value(barrel.getPersistentData(),SEAL))) {
                depot.unbind();
                changed = true;
                continue;
            }
            if (send(level,town,ground,depot,barrel,ledger,market)) changed = true;
        }
        return changed;
    }

    private static boolean send(ServerLevel level, VillageRecord town, TerrainProbe ground, Shop depot,
                                BarrelBlockEntity barrel, LedgerService ledger, MacroEconomyEngine market) {
        var district = town.district();
        depot.dispatchStatus = "await";
        var orders = district.orders();
        if (orders.isEmpty()) return false;
        for (int slot=0; slot<barrel.getContainerSize(); slot++) {
            var stack = barrel.getItem(slot);
            if (stack.isEmpty() || !TradeItems.clean(stack) || !TradeItems.text(stack,"mnera_work").isEmpty()) continue;
            final int index = slot;
            String id = TradeItems.id(stack);
            for (var order : orders) {
                if (!depot.authorizes(order) || !order.item().equals(id)
                        || order.count()<=district.inFlight(order.id())) continue;
                var target = district.shops().stream().filter(s -> s.key.equals(order.shop())).findFirst().orElse(null);
                if (target == null || !target.kind.catalog().contains(id) || !MarketDesk.present(level,target)) continue;
                var path = TradeDistrict.route(ground,depot.pos,target.pos).orElse(null);
                if (path == null) {
                    depot.dispatchStatus = "road";
                    continue;
                }
                int cost = 100*path.steps();
                boolean motor = depot.fuel >= cost;
                int max = Math.min(depot.limit(),path.capacity(motor,depot.improved));
                if (motor) max = Math.min(max,depot.fuel/cost);
                int qty = district.sell(town,target,order,id,depot.operator,stack.getCount(),max,
                        path.ticks(motor),level.getGameTime(),ledger,market,TradeItems.catalog(),
                        n -> barrel.getItem(index)==stack && stack.getCount()>=n && barrel.removeItem(index,n).getCount()==n);
                if (qty>0) {
                    if (motor) depot.fuel -= cost*qty;
                    depot.dispatchStatus = "shipped";
                    barrel.setChanged();
                    return true;
                }
            }
        }
        return false;
    }
}
