package com.monetera.mnera.qa;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.api.market.MacroMarketEvent;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.block.AtmMachineBlockEntity;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.ExpansionDesire;
import com.monetera.mnera.village.Facing2D;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.SlotStack;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;
import com.monetera.mnera.village.WorldBlockPlacement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;

/** Forge server-only delivery assertions, callable without the full QA suite. */
public final class ForgeGoodsCheck {
    private ForgeGoodsCheck() {}

    /** Exercises a temporary village in a disposable QA world after the registry has bound item tags. */
    public static void run(MinecraftServer server) {
        var level = server.overworld();
        UUID owner = UUID.randomUUID();
        FakePlayer player = FakePlayerFactory.get(level, new GameProfile(owner, "MneraTradeQA"));
        var data = MoneteraForgeSavedData.get(server);
        data.bank().getOrCreatePersonal(owner, "MneraTradeQA");
        data.bank().creditAccount(BankAccountManager.AccountRef.personal(owner), 100L,
                BankAccountManager.TransactionType.SYSTEM_ADJUST, level.getGameTime(), "QA", "Trade fixture");
        VillageRecord village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Trade QA",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        village.establishPartnership(owner, null, 100L);
        village.setHubDeployed(true);
        data.putVillage(village);
        try {
            run(data, village, player);
            checkCash(data, player, level);
            checkSavedData();
        } finally {
            data.removeVillage(village.getVillageId());
            data.syncMacroAccountTotals();
        }
    }

    private static void checkCash(MoneteraForgeSavedData data, FakePlayer player, net.minecraft.server.level.ServerLevel level) {
        var bank = data.bank();
        var owner = player.getUUID();
        var inventory = player.getInventory();
        inventory.clearContent();
        var atm = new AtmMachineBlockEntity(BlockPos.ZERO, MneraForgeRegistries.ATM_MACHINE_BLOCK.get().defaultBlockState());
        int in = AtmMachineBlockEntity.SLOT_DEPOSIT;
        int out = AtmMachineBlockEntity.SLOT_WITHDRAW;
        var tenders = LegalTenderRegistry.global();
        long before = bank.getActiveBalance(owner);
        try {
            tenders.register(LegalTenderSpec.of("qa:gift", "minecraft:cookie", 111, true, false));
            var gift = new ItemStack(Items.COOKIE, 2);
            check("atm.rejected_slot", !atm.canPlaceItem(in, gift), "non-depositable");
            atm.setItem(in, gift);
            inventory.setItem(0, gift.copy());
            atm.handleDepositSlot(player);
            atm.handleDepositAll(player);
            check("atm.rejected_commit", bank.getActiveBalance(owner) == before && gift.getCount() == 2
                    && inventory.getItem(0).getCount() == 2, "one and all");
            atm.setItem(in, ItemStack.EMPTY);
            inventory.clearContent();
            tenders.unregister("qa:gift");

            tenders.mergeFromJson("{\"tenderId\":\"mnera:coin_1\",\"disabled\":true}", false);
            atm.handleWithdrawAmount(player, 7);
            atm.handleWithdrawDenom(player, CurrencyDenomination.X1, 1);
            check("atm.reject_partial", bank.getActiveBalance(owner) == before && atm.getItem(out).isEmpty()
                    && inventory.isEmpty(), "7 UC without ones");
            inventory.setItem(0, new ItemStack(MneraForgeRegistries.COIN_100.get()));
            check("atm.reject_partial_change", !MneraIds.CASH.collect(player, null, 0, 93)
                    && inventory.getItem(0).getCount() == 1, "100 - 93");
            tenders.clearReloadableLayers();
            check("atm.exact_change", MneraIds.CASH.collect(player, null, 0, 93)
                    && MneraIds.CASH.availableCash(player, null, 0) == 7, "100 - 93");
            atm.handleDepositAll(player);
            check("atm.deposit_change", bank.getActiveBalance(owner) == before + 7 && inventory.isEmpty(), "7 UC");

            tenders.register(LegalTenderSpec.of("qa:absent", "minecraft:absent_item_for_qa", 125, true, true));
            var plan = MneraIds.CASH.payout(125);
            check("atm.missing_item", plan.stream().mapToLong(MneraIds::coinStackValue).sum() == 125, plan.toString());
            tenders.register(LegalTenderSpec.of("qa:egg", "minecraft:egg", 2, true, true));
            var eggs = MneraIds.CASH.payout(tenders.getById("qa:egg").orElseThrow(), 33);
            check("atm.physical_stack_limit", eggs.size() == 3 && eggs.get(0).getCount() == 16
                    && eggs.get(2).getCount() == 1, eggs.toString());
            check("atm.default_maximum", MneraIds.CASH.payout(CurrencyDenomination.MAX_SINGLE_WITHDRAWAL_UC)
                    .size() == 64, "4,096,000 UC");
            var coin = MneraForgeRegistries.COIN_1.get();
            atm.setItem(out, new ItemStack(Items.STONE, 64));
            for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.STONE, 64));
            inventory.setItem(0, new ItemStack(coin, 63));
            player.setPos(0.5, 65.0, 0.5);
            atm.handleWithdrawDenom(player, CurrencyDenomination.X1, 4);
            var drops = level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(4),
                    entity -> entity.getItem().is(coin));
            int dropped = drops.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
            check("atm.partial_inventory", bank.getActiveBalance(owner) == before + 3
                    && inventory.getItem(0).getCount() == 64 && dropped == 3,
                    "slot=" + inventory.getItem(0) + " dropped=" + dropped);
            drops.forEach(ItemEntity::discard);
        } finally {
            inventory.clearContent();
            tenders.unregister("qa:gift");
            tenders.unregister("qa:absent");
            tenders.unregister("qa:egg");
            tenders.clearReloadableLayers();
        }
    }

    private static void checkSavedData() {
        var world = new MoneteraForgeSavedData();
        var village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "QA",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        village.setBiomeStyleId("qa:cherry");
        village.setActiveExpansion(new ExpansionDesire("exp", ProjectType.CROP_FARM, Map.of(),
                Map.of(), 17, false, false, "qa:orchard"));
        village.enqueueConstruction(new ConstructionJob("job", ProjectType.CROP_FARM, BiomeStyle.PLAINS,
                Facing2D.NORTH, village.getHubPos(), Aabb3i.of(0, 64, 0, 1, 65, 1),
                List.of(new WorldBlockPlacement(village.getHubPos(), "minecraft:stone")), List.of())
                .withRegistryIds("qa:grove", "qa:cherry"));
        var spec = WorkplaceSpec.fromDataMap(Map.of("professionId", "qa:farmer", "archetype", "qa:garden",
                "workstationBlockId", "minecraft:composter"));
        village.addAidProject(AidConstructionProject.create("aid", spec, WorkplaceSize.SMALL,
                BiomeStyle.PLAINS, 10, 100, null, null, null, false));
        world.putVillage(village);
        world.economy().macroEventRegistry().triggerEvent(MacroMarketEvent.builder("qa:scarcity")
                .cpiMultiplier(1.2).durationTicks(5000).build());
        var saved = world.save(new CompoundTag());
        var fresh = new MoneteraForgeSavedData();
        var loaded = MoneteraForgeSavedData.load(saved);
        var restored = loaded.getVillage(village.getVillageId()).orElseThrow();
        var job = restored.getActiveConstructionJob().orElseThrow();
        check("world.addon_keys", restored.getBiomeStyleId().equals("qa:cherry")
                && restored.getActiveExpansion().projectTypeId().equals("qa:orchard")
                && restored.getAidProjects().get(0).archetypeId().equals("qa:garden")
                && job.getProjectTypeId().equals("qa:grove") && job.getBiomeStyleId().equals("qa:cherry")
                && !job.definitionsAvailable(), "NBT retains missing IDs");
        check("world.market_isolation", fresh.economy().macroEventRegistry().activeEvents().isEmpty()
                && loaded.economy().macroEventRegistry().cpiMultiplierAt(1) == 1.2, "save, fresh, restore");
    }

    private static void check(String name, boolean passed, String detail) {
        if (!passed) throw new AssertionError(name + " failed (" + detail + ")");
        LogUtils.getLogger().info("Monetera {} passed ({})", name, detail);
    }

    static void run(MoneteraForgeSavedData data, VillageRecord village, FakePlayer playerA) {
        UUID villageId = village.getVillageId();
        var orders = List.copyOf(village.getActiveOrders());
        var storage = village.getStorage();
        var previous = storage.copy();
        var inventory = playerA.getInventory();
        List<ItemStack> saved = new ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) saved.add(inventory.getItem(i).copy());
        try {
            inventory.clearContent();
            for (int i = 0; i < CooperationHubStorage.INBOUND_END_EXCLUSIVE; i++) storage.setSlotRaw(i, null);
            String oak = "minecraft:oak_log", birch = "minecraft:birch_log", spruce = "minecraft:spruce_log";
            var goods = MneraRuntimeData.goodsCatalog();
            var good = goods.findOrderGood("mnera:oak_log_demand", oak, true).orElseThrow();
            check("trade.tags.bound_registry", MneraIds.itemTradeTags(birch).contains("minecraft:logs")
                    && MneraIds.itemTradeTags("mnera:missing_qa_item").isEmpty()
                    && "#minecraft:logs".equals(goods.deliveryTagLabel(good.id(), oak, "", true)), good.id());
            village.setActiveOrders(List.of(new VillageTradeOrder("qa_logs", OrderSide.VILLAGE_BUYS, oak,
                    good.id(), "", 12, 0, 3L, 0L, 168000L, false, false)));
            long bank = data.bank().getActiveBalance(playerA.getUUID());
            long balance = village.getVillageBalance();
            var economy = data.economy();
            double units = economy.rollingGoodsCirculation();
            double oakFlow = economy.getNetSupplyFlow(oak);
            double birchFlow = economy.getNetSupplyFlow(birch);
            double spruceFlow = economy.getNetSupplyFlow(spruce);
            long oaks = village.finance().held(oak), birches = village.finance().held(birch);
            long spruces = village.finance().held(spruce);
            storage.insertExternal(spruce, 2, "");
            inventory.setItem(0, new ItemStack(Items.BIRCH_LOG, 3));
            inventory.setItem(1, new ItemStack(Items.OAK_PLANKS, 4));
            inventory.setItem(2, new ItemStack(Items.OAK_LOG));
            var result = MoneteraForgeWorldManager.executeBuyOrder(playerA, villageId, "qa_logs", 6, true, true, null);
            check("trade.tags.mixed_legacy", result.success()
                    && village.findOrder("qa_logs").orElseThrow().fulfilledQty() == 6
                    && inventory.getItem(0).isEmpty() && inventory.getItem(2).isEmpty()
                    && inventory.getItem(1).getCount() == 4 && storage.countInInbound(spruce) == 0
                    && village.finance().held(oak) == oaks + 1 && village.finance().held(birch) == birches + 3
                    && village.finance().held(spruce) == spruces + 2 && village.getVillageBalance() == balance - 18
                    && data.bank().getActiveBalance(playerA.getUUID()) == bank + 18, result.translationKey());
            check("trade.tags.actual_flow", economy.rollingGoodsCirculation() == units + 6 * good.basePrice()
                    && economy.getNetSupplyFlow(oak) == oakFlow + 1.0 / 32
                    && economy.getNetSupplyFlow(birch) == birchFlow + 3.0 / 32
                    && economy.getNetSupplyFlow(spruce) == spruceFlow + 2.0 / 32, "base=" + good.basePrice());
            storage.setSlotRaw(498, new SlotStack(birch, 1, "{invalid"));
            var refused = MoneteraForgeWorldManager.executeBuyOrder(playerA, villageId, "qa_logs", 1, true, true, null);
            check("trade.tags.reject_other_and_invalid", !refused.success() && inventory.getItem(1).getCount() == 4
                    && storage.getSlot(498).isPresent() && village.getVillageBalance() == balance - 18,
                    refused.translationKey());

            village.addOrder(new VillageTradeOrder("qa_box", OrderSide.VILLAGE_BUYS, "minecraft:shulker_box",
                    "", "", 1, 0, 1L, 0L, 168000L, false, false));
            SlotStack packed = new SlotStack("minecraft:shulker_box", 1,
                    "{BlockEntityTag:{Items:[{Slot:0b,id:\"minecraft:emerald\",Count:1b}]}}");
            storage.setSlotRaw(497, packed);
            var box = MoneteraForgeWorldManager.executeBuyOrder(playerA, villageId, "qa_box", 1, true, true, null);
            check("trade.tags.protect_filled_box", !box.success() && packed.equals(storage.getSlot(497).orElse(null))
                    && village.getVillageBalance() == balance - 18, box.translationKey());
            village.addOrder(new VillageTradeOrder("qa_tool", OrderSide.VILLAGE_BUYS, "minecraft:iron_pickaxe",
                    "", "", 1, 0, 1L, 0L, 168000L, false, false));
            ItemStack tool = new ItemStack(Items.IRON_PICKAXE);
            tool.setDamageValue(3);
            inventory.setItem(3, tool);
            var damaged = MoneteraForgeWorldManager.executeBuyOrder(playerA, villageId, "qa_tool", 1, true, true, null);
            check("trade.tags.protect_worn_tool", !damaged.success() && inventory.getItem(3).getDamageValue() == 3
                    && village.getVillageBalance() == balance - 18, damaged.translationKey());
        } finally {
            village.setActiveOrders(orders);
            for (int i = 0; i < CooperationHubStorage.INBOUND_END_EXCLUSIVE; i++) storage.setSlotRaw(i, previous.getSlot(i).orElse(null));
            for (int i = 0; i < saved.size(); i++) inventory.setItem(i, saved.get(i));
        }
    }
}
