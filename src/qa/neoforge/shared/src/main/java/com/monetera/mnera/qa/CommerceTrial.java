package com.monetera.mnera.qa;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.blockentity.PrimitiveMintMachineBlockEntity;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.menu.MayorNegotiationMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.BeaconMenu;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.MarketDesk;
import com.monetera.mnera.village.MintOrders;
import com.monetera.mnera.village.MunicipalSupply;
import com.monetera.mnera.village.TradeDistrict;
import com.monetera.mnera.village.TradeDistrict.Kind;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.world.MneraWorldManager;
import com.monetera.mnera.world.MoneteraSavedData;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Real-server exercise of the village trading desks. Loaded only as a separate QA mod. */
final class CommerceTrial {
    private final MneraQaChecks checks;
    private FakePlayer merchant;
    private VillageRecord village;
    private Entity mayor;
    private BeaconMenu menu;
    private Map<String,Object> screen;
    private int stage;
    private long balance;
    private UUID companyOwner;
    private long initialFe;
    private long initialWater;
    private int started;
    private BlockPos intake;
    private net.minecraft.world.level.block.entity.BarrelBlockEntity barrel;
    private BlockPos depot;
    private BlockPos toolShop;

    CommerceTrial(MneraQaChecks checks) {
        this.checks = checks;
    }

    private static BlockPos block(BlockPos3i pos) {
        return new BlockPos(pos.x(),pos.y(),pos.z());
    }

    private void hand(ItemStack stack) {
        merchant.setItemInHand(InteractionHand.MAIN_HAND,stack);
    }

    private void stand(BlockPos p) {
        merchant.setPos(p.getX()+1.5,p.getY(),p.getZ()+.5);
    }

    private void open(ServerLevel level, BlockPos pos) throws Exception {
        stand(pos);
        var data = MneraWorldManager.getData(level);
        var state = level.getBlockState(pos);
        var desk = MarketDesk.find(pos,MneraNative.blockId(state),MneraNative.dimensionId(level),data.allVillages());
        if (desk == null) throw new AssertionError("Missing physical desk "+pos+" "+state);
        menu = new BeaconMenu(MneraRegistries.BEACON_MENU.get(),3,level,pos,state.getBlock()).merchant(desk);
        merchant.containerMenu = menu;
        run(level,"open");
    }

    private void run(ServerLevel level, String command) throws Exception {
        if (!menu.stillValid(merchant)) throw new AssertionError("Menu out of reach");
        var call = MneraWorldManager.class.getDeclaredMethod("readBeacon",
                ServerPlayer.class, ServerLevel.class, BlockPos.class, BeaconMenu.class, String.class);
        call.setAccessible(true);
        screen = JsonLite.parseObject((String)call.invoke(null,merchant,level,menu.pos,menu,command));
        if (!JsonLite.getBoolean(screen,"merchant",false)) throw new AssertionError("Unexpected menu "+screen);
    }

    private String token(String label) {
        return JsonLite.asArray(screen.get("lines")).stream().map(JsonLite::asObject)
                .filter(line -> label.equals(line.get("text"))).findFirst()
                .map(line -> JsonLite.requireString(line,"action"))
                .orElseThrow(() -> new AssertionError("Missing "+label+" in "+screen));
    }

    private void click(ServerLevel level, String label) throws Exception {
        run(level,token(label));
    }

    private BlockPos build(ServerLevel level, Kind kind, BlockPos bell) throws Exception {
        var data = MneraWorldManager.getData(level);
        merchant.getInventory().clearContent();
        open(level,bell);
        click(level,"plans");
        for (int i=0; i<TradeDistrict.BLUEPRINTS.indexOf(kind); i++) click(level,"kind");
        var cost = WorkplaceCatalog.requiredMaterials(TradeDistrict.spec(kind),WorkplaceSize.SMALL,village.getBiomeStyle());
        cost.forEach((item,n) -> {
            int left = n;
            while (left>0) {
                var stack = MneraNative.stack(item,1);
                if (stack.isEmpty()) throw new AssertionError("Unknown material "+item);
                int part = Math.min(left,stack.getMaxStackSize());
                stack.setCount(part);
                if (!merchant.getInventory().add(stack)) throw new AssertionError("Cannot supply "+item);
                left -= part;
            }
        });
        click(level,"build");
        checks.check("construction.start."+kind, "building".equals(screen.get("notice")),screen.toString());
        var job = village.getActiveConstructionJob().orElseThrow();
        var tick = MneraWorldManager.class.getDeclaredMethod("tickVillageConstruction",
                ServerLevel.class,MoneteraSavedData.class,VillageRecord.class);
        tick.setAccessible(true);
        for (int i=0; i<10000 && !job.isCompleted() && !job.isBlocked(); i++) tick.invoke(null,level,data,village);
        checks.check("construction.complete."+kind,job.isCompleted(),job.getPlacedCount()+"/"+job.getTotalBlocks());
        var shop = village.district().shops().stream().filter(s -> s.kind==kind).findFirst().orElseThrow();
        open(level,block(shop.pos));
        return block(shop.pos);
    }

    private long cash(ServerLevel level) {
        return MneraWorldManager.getData(level).bank().getActiveBalance(merchant.getUUID());
    }

    boolean step(ServerLevel level, BlockPos bell, BlockPos press, int ticks) throws Exception {
        var data = MneraWorldManager.getData(level);
        if (ticks > 1000) throw new AssertionError("Commerce stage timeout "+stage);
        if (stage==0) {
            merchant = MneraQaPlatform.createFakePlayer(level,UUID.randomUUID(),"Smith");
            MneraQaChecks.survivalPlace(level,merchant,"mnera:primitive_mint_machine",press);
            var mint = (PrimitiveMintMachineBlockEntity)level.getBlockEntity(press);
            checks.check("bank.reject_free_copper",!mint.canPlaceItem(0,new ItemStack(Items.COPPER_INGOT)));
            mint.setItem(0,new ItemStack(Items.COPPER_INGOT));
            mint.setItem(PrimitiveMintMachineBlockEntity.SLOT_FUEL,new ItemStack(Items.COAL));
            mint.setItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT,MneraNative.stack("mnera:coin_1",1));
            for (int i=0;i<200;i++) mint.serverTick(level);
            checks.check("bank.old_machine_inventory",mint.getItem(0).is(Items.COPPER_INGOT)
                    && mint.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT).getCount()==1
                    && !mint.canPlaceItemThroughFace(0,new ItemStack(Items.COPPER_INGOT),net.minecraft.core.Direction.UP),
                    "stored copper and old coin preserved without output");
            mint.removeItem(0,1);
            mint.removeItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT,1);
            for (int i=0;i<100;i++) mint.serverTick(level);
            checks.check("bank.empty_machine",mint.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT).isEmpty(),
                    "empty press remains idle");
            var viewer = com.monetera.mnera.compat.JeiSoftBridge.activeMintRecipes();
            checks.check("bank.viewer",viewer.size()==2 && viewer.stream().allMatch(recipe ->
                    recipe.ingredients().get(0).spec().equals(MintOrders.BLANK)
                    && MintOrders.CASE.equals(recipe.outputItemId(mod -> true))),"only bank blanks and sealed cases");
            level.setBlockAndUpdate(bell,Blocks.BELL.defaultBlockState());
            village = new VillageRecord(UUID.randomUUID(),MneraNative.dimensionId(level),"Trade",
                    new BlockPos3i(bell.getX(),bell.getY(),bell.getZ()),BiomeStyle.PLAINS);
            data.putVillage(village);
            for (int i=0; i<4; i++) {
                var resident = MneraQaPlatform.spawnAdultVillager(level,bell.getX()+i+2.5,bell.getY(),bell.getZ()+.5);
                MneraQaPlatform.setVillagerAiEnabled(resident,false);
            }
            var elect = MneraWorldManager.class.getDeclaredMethod("evaluateVillageMayorAndPop",
                    ServerLevel.class, MoneteraSavedData.class, VillageRecord.class, BlockPos.class, long.class);
            elect.setAccessible(true);
            elect.invoke(null,level,data,village,bell,level.getGameTime());
            mayor = level.getEntity(village.getMayorState().getMayorEntityUuid());
            stand(bell);
            hand(ItemStack.EMPTY);
            merchant.setShiftKeyDown(true);
            checks.check("bank.mayor_commission",MneraQaPlatform.fireVillagerInteract(level,merchant,mayor));
            merchant.setShiftKeyDown(false);
            var blank = merchant.getInventory().getItem(0);
            checks.check("bank.sealed_blank",MintOrders.BLANK.equals(MneraNative.itemId(blank)) && mint.canPlaceItem(0,blank),blank.toString());
            mint.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_0,merchant.getInventory().removeItem(0,1));
            mint.setItem(PrimitiveMintMachineBlockEntity.SLOT_FUEL,new ItemStack(Items.COAL));
            stage++;
        } else if (stage==1) {
            var mint = (PrimitiveMintMachineBlockEntity)level.getBlockEntity(press);
            var result = mint.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT);
            if (result.isEmpty()) return false;
            checks.check("bank.case_not_money",cash(level)==0 && MintOrders.CASE.equals(MneraNative.itemId(result)),result.toString());
            hand(mint.removeItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT,1));
            stand(bell);
            MneraQaPlatform.fireVillagerInteract(level,merchant,mayor);
            checks.check("bank.credit",cash(level)==0 && MintOrders.cost(data.bank(),merchant.getUUID(),100)==0);
            merchant.getInventory().add(new ItemStack(Items.OAK_LOG,32));
            merchant.getInventory().add(new ItemStack(Items.IRON_INGOT,16));
            merchant.getInventory().add(new ItemStack(Items.BREAD,32));
            merchant.containerMenu = new MayorNegotiationMenu(2,merchant.getInventory(),village.getVillageId(),bell,mayor.getUUID());
            MneraWorldManager.startMayorNegotiation(merchant,level,mayor);
            MneraWorldManager.handleActionPayload(merchant,level,new MneraActionPayload(
                    "MAYOR",bell,"SIGN_PARTNERSHIP",JsonLite.toJson(Map.of("villageId",village.getVillageId().toString()))));
            checks.check("bank.signed_without_cash",village.isPartnered() && cash(level)==0
                    && MintOrders.cost(data.bank(),merchant.getUUID(),100)==100,MneraQaPlatform.lastActionBarKey(merchant));
            village.setLevel(7);
            village.setPopulation(16);
            build(level,Kind.ELECTRONICS,bell);
            click(level,"regular");
            checks.check("electronics.reserve",!village.district().orders().isEmpty(),screen.toString());
            hand(MneraNative.stack("chera:mobile_phone",1));
            MneraWorldManager.handleActionPayload(merchant,level,new MneraActionPayload(
                    "BEACON",menu.pos,"PLAN",JsonLite.toJson(Map.of("request",token("sell")))));
            checks.check("electronics.menu_delivery",cash(level)==72 && merchant.getMainHandItem().isEmpty(),"paid="+cash(level));
            build(level,Kind.TAVERN,bell);
            for (String grade : new String[]{"young","aged","reserve"}) {
                long old = cash(level);
                hand(MneraNative.stack("cvera:bottle/wine/aromatic_beer/"+grade,1));
                click(level,"one");
                long expected = grade.equals("young") ? 12 : grade.equals("aged") ? 20 : 32;
                checks.check("tavern."+grade,cash(level)==old+expected && merchant.getMainHandItem().isEmpty(),
                        "received="+(cash(level)-old));
            }
            build(level,Kind.RESTAURANT,bell);
            long old = cash(level);
            hand(new ItemStack(Items.BREAD));
            click(level,"one");
            checks.check("diner.food",cash(level)==old+3,screen.toString());
            toolShop = build(level,Kind.TOOLS,bell);
            village.setPopulation(16);
            click(level,"regular");
            var pick = new ItemStack(Items.STONE_PICKAXE);
            pick.setDamageValue(1);
            hand(pick);
            old = cash(level);
            click(level,"sell");
            checks.check("tools.reject_damage",cash(level)==old && !merchant.getMainHandItem().isEmpty(),screen.toString());
            hand(new ItemStack(Items.STONE_PICKAXE));
            click(level,"sell");
            checks.check("tools.accept_intact",cash(level)==old+4,screen.toString());
            depot = build(level,Kind.DEPOT,bell);
            // Existing barrels and replacement blocks at a previously authorized position stay private.
            for (var direction : new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST}) {
                var candidate = depot.relative(direction);
                if (level.getBlockState(candidate).isAir()) { intake = candidate; break; }
            }
            if (intake==null) throw new AssertionError("Counter inaccessible");
            MneraQaChecks.survivalPlace(level,merchant,"minecraft:barrel",intake);
            checks.check("dispatch.no_implicit_access",!village.district().hasInlet());
            level.setBlockAndUpdate(intake,Blocks.AIR.defaultBlockState());
            open(level,depot);
            click(level,"link");
            MneraQaChecks.survivalPlace(level,merchant,"minecraft:barrel",intake);
            checks.check("dispatch.bound_by_placement",village.district().hasInlet(),screen.toString());
            barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity)level.getBlockEntity(intake);
            barrel.setItem(0,MneraNative.stack("cvera:bottle/wine/aromatic_beer/reserve",1));
            barrel.setItem(1,pick.copy());
            companyOwner = UUID.randomUUID();
            var guild = data.bank().createCompany(companyOwner,"Manager","Commerce QA");
            village.setCompanyAccountId(guild.companyId());
            village.district().nextWeek(village,data.ledgerService(),level.getGameTime(),MneraNative::itemExists);
            var tools = village.district().shops().stream().filter(s->s.kind==Kind.TOOLS).findFirst().orElseThrow();
            checks.check("dispatch.other_seller_order",village.district().contract(
                    village,tools,"minecraft:iron_pickaxe",companyOwner,true,data.ledgerService(),level.getGameTime()));
            barrel.setItem(2,new ItemStack(Items.IRON_PICKAXE));
            barrel.setItem(3,new ItemStack(Items.STONE_PICKAXE));
            open(level,bell);
            click(level,"services");
            click(level,"planSTABLE");
            checks.check("contract.stable",village.district().supply.plan()==MunicipalSupply.Plan.STABLE,screen.toString());
            var station = bell.east();
            level.setBlockAndUpdate(station,MneraQaChecks.block("chera:service_station").defaultBlockState());
            var service = level.getBlockEntity(station);
            int fe = MneraQaPlatform.injectFeIntoBlock(level,station,6000);
            hand(new ItemStack(Items.WATER_BUCKET));
            var exchange = service.getClass().getMethod("exchangeHeldFluid",net.minecraft.world.entity.player.Player.class,
                    InteractionHand.class,Direction.class);
            Object filled = exchange.invoke(service,merchant,InteractionHand.MAIN_HAND,Direction.UP);
            checks.check("contract.station_input",fe>0 && Boolean.TRUE.equals(filled),"FE="+fe+" water="+filled);
            balance = cash(level);
            stage++;
            started = ticks;
        } else if (stage==2 && ticks-started>10) {
            var meter = village.district().supply;
            checks.check("contract.adjacent_service",meter.usedFe()>0 && meter.usedWater()>0,
                    "FE="+meter.usedFe()+" water="+meter.usedWater());
            checks.check("contract.await_weekly_close",balance==cash(level));
            initialFe = meter.requestedFe();
            initialWater = meter.requestedWater();
            level.setBlockAndUpdate(bell.east(),Blocks.AIR.defaultBlockState());
            stage++;
        } else if (stage==3 && ticks-started>52) {
            var meter = village.district().supply;
            checks.check("contract.hub_counts_missing_station",meter.requestedFe()>initialFe
                    && meter.requestedWater()>initialWater && meter.coverage()<90,
                    "coverage="+meter.coverage()+"% need="+meter.requestedFe()+" FE / "+meter.requestedWater()+" mB");
            checks.check("dispatch.no_route_no_debit",!barrel.getItem(2).isEmpty() && cash(level)==balance);
            // Pave an orthogonal route on the flat world's exposed grass around existing buildings.
            var paving = MneraQaChecks.block("minecraft:black_concrete").defaultBlockState();
            for (int x=Math.min(depot.getX(),toolShop.getX())-8; x<=Math.max(depot.getX(),toolShop.getX())+8; x++) {
                for (int z=Math.min(depot.getZ(),toolShop.getZ())-8; z<=Math.max(depot.getZ(),toolShop.getZ())+8; z++) {
                    var ground = new BlockPos(x,bell.getY()-1,z);
                    if (level.hasChunkAt(ground) && level.getBlockState(ground).is(Blocks.GRASS_BLOCK)
                            && level.getBlockState(ground.above()).isAir()) {
                        level.setBlockAndUpdate(ground,paving);
                    }
                }
            }
            stage++;
        } else if (stage==4 && barrel.getItem(3).isEmpty()) {
            checks.check("dispatch.only_eligible",!barrel.getItem(0).isEmpty() && !barrel.getItem(1).isEmpty());
            checks.check("dispatch.await_arrival",village.district().openShipments()==1 && cash(level)==balance);
            stage++;
        } else if (stage==5 && village.district().openShipments()==0) {
            checks.check("dispatch.pay_once",cash(level)==balance+4);
            checks.check("dispatch.no_third_party_debit",barrel.getItem(2).is(Items.IRON_PICKAXE)
                    && data.bank().getActiveBalance(companyOwner)==0);
            level.setBlockAndUpdate(intake,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(intake,Blocks.BARREL.defaultBlockState());
            barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity)level.getBlockEntity(intake);
            barrel.setItem(0,new ItemStack(Items.STONE_PICKAXE));
            started=ticks;
            stage++;
        } else if (stage==6 && ticks-started>50) {
            checks.check("dispatch.replacement_not_authorized",!village.district().hasInlet() && !barrel.getItem(0).isEmpty());
            checks.check("dispatch.no_double_payment",cash(level)==balance+4);
            var meter = village.district().supply;
            for (int i=1; i<=10000; i++) meter.offer(village,level.getGameTime()+i,512,20);
            village.setVillageBalance(0);
            open(level,bell);
            click(level,"services");
            click(level,"planOFF");
            checks.check("contract.stop_in_debt",meter.plan()==MunicipalSupply.Plan.OFF
                    && meter.due()>0 && meter.offer(village,level.getGameTime(),512,20)[0]==0,screen.toString());
            click(level,"planMETERED");
            checks.check("contract.debt_blocks_restart",meter.plan()==MunicipalSupply.Plan.OFF && meter.due()>0);
            return true;
        }
        return false;
    }
}
