package com.monetera.mnera.qa;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.SlotStack;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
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
        } finally {
            data.removeVillage(village.getVillageId());
            data.syncMacroAccountTotals();
        }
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
