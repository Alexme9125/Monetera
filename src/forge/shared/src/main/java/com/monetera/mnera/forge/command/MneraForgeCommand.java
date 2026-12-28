package com.monetera.mnera.forge.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.monetera.mnera.api.commerce.ProjectTypeRegistry;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.MacroMarketEvent;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.currency.CashTransactions;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.compat.SeasonSoftBridge;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.network.S2CCatalogSyncPacket;
import com.monetera.mnera.forge.util.ForgeCompat;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Administrative &amp; diagnostic {@code /mnera} command suite for players, modpack authors,
 * dedicated server consoles, and QA — aligned with NeoForge and extensible via
 * {@link MneraCommandRegistry}.
 */
public final class MneraForgeCommand {

    private static final int VILLAGE_SEARCH_RADIUS = 128;
    private static final Random EVENT_RNG = new Random();

    private MneraForgeCommand() {
    }

    /** Registers the {@code /mnera} command tree and any addon subcommands. */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("mnera")
                .then(Commands.literal("status").executes(ctx -> showStatus(ctx.getSource())))
                .then(Commands.literal("season").executes(ctx -> showSeason(ctx.getSource())))
                .then(Commands.literal("cpi").executes(ctx -> showCpi(ctx.getSource())))
                .then(Commands.literal("villages").executes(ctx -> listVillages(ctx.getSource())))
                .then(Commands.literal("goods")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("inspect")
                                .then(Commands.argument("item", StringArgumentType.greedyString())
                                        .executes(ctx -> inspectGoods(ctx.getSource(), StringArgumentType.getString(ctx, "item")))))
                        .then(Commands.literal("audit")
                                .executes(ctx -> auditGoods(ctx.getSource(), 1))
                                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(ctx -> auditGoods(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page"))))))
                .then(Commands.literal("reload")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> reloadExternal(ctx.getSource())))
                .then(Commands.literal("mint")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("amount", LongArgumentType.longArg(1L, 1_000_000L))
                                .executes(ctx -> mintCoins(
                                        ctx.getSource(), null, LongArgumentType.getLong(ctx, "amount")
                                )))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("amount", LongArgumentType.longArg(1L, 1_000_000L))
                                        .executes(ctx -> mintCoins(
                                                ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                LongArgumentType.getLong(ctx, "amount")
                                        )))))
                .then(Commands.literal("bank")
                        .then(Commands.literal("balance")
                                .executes(ctx -> showBalance(ctx.getSource(), null))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .requires(src -> src.hasPermission(2))
                                        .executes(ctx -> showBalance(
                                                ctx.getSource(), EntityArgument.getPlayer(ctx, "player")
                                        ))))
                        .then(buildBankCreditBranch("give"))
                        .then(buildBankCreditBranch("add")))
                .then(Commands.literal("market")
                        .then(Commands.literal("events")
                                .executes(ctx -> listMarketEvents(ctx.getSource()))
                                .then(Commands.literal("list")
                                        .executes(ctx -> listMarketEvents(ctx.getSource())))
                                .then(Commands.literal("trigger")
                                        .requires(src -> src.hasPermission(2))
                                        .then(Commands.argument("eventId", StringArgumentType.greedyString())
                                                .suggests((ctx, builder) -> {
                                                    builder.suggest("random");
                                                    for (MacroMarketEvent ev : MacroEventRegistry.global().allTemplates()) {
                                                        builder.suggest(ev.eventId());
                                                    }
                                                    return builder.buildFuture();
                                                })
                                                .executes(ctx -> triggerMarketEvent(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "eventId")
                                                ))))
                                .then(Commands.literal("dismiss")
                                        .requires(src -> src.hasPermission(2))
                                        .then(Commands.argument("eventId", StringArgumentType.greedyString())
                                                .suggests((ctx, builder) -> {
                                                    for (MacroMarketEvent ev : MoneteraForgeSavedData.get(ctx.getSource().getServer()).economy().macroEventRegistry().activeEvents()) {
                                                        builder.suggest(ev.eventId());
                                                    }
                                                    return builder.buildFuture();
                                                })
                                                .executes(ctx -> dismissMarketEvent(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "eventId")
                                                ))))))
                .then(Commands.literal("levelup")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> forceLevelUp(ctx.getSource())))
                .then(Commands.literal("refresh")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> forceRefresh(ctx.getSource())))
                .then(Commands.literal("restore_hub")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> restoreHub(ctx.getSource())))
                .then(Commands.literal("expand")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> forceExpand(ctx.getSource(), null))
                        .then(Commands.argument("project", StringArgumentType.greedyString())
                                .executes(ctx -> forceExpand(
                                        ctx.getSource(), StringArgumentType.getString(ctx, "project")
                                ))))
                .then(Commands.literal("aid")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("professionAndSize", StringArgumentType.greedyString())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        MneraRuntimeData.workplaceCatalog()
                                                .getAvailableAidProjects(MneraIds::blockExists)
                                                .stream()
                                                .map(WorkplaceSpec::professionId),
                                        builder
                                ))
                                .executes(ctx -> forceAid(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "professionAndSize")
                                ))));

        MneraCommandRegistry.applyAll(root);
        dispatcher.register(root);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildBankCreditBranch(String literalName) {
        return Commands.literal(literalName)
                .requires(src -> src.hasPermission(2))
                .then(Commands.argument("amount", LongArgumentType.longArg(1L, 1_000_000_000L))
                        .executes(ctx -> creditBank(
                                ctx.getSource(), null, LongArgumentType.getLong(ctx, "amount"), literalName
                        )))
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", LongArgumentType.longArg(1L, 1_000_000_000L))
                                .executes(ctx -> creditBank(
                                        ctx.getSource(),
                                        EntityArgument.getPlayer(ctx, "player"),
                                        LongArgumentType.getLong(ctx, "amount"),
                                        literalName
                                ))));
    }

    private static BlockPos resolveSourcePos(CommandSourceStack src) {
        Vec3 pos = src.getPosition();
        return new BlockPos(Mth.floor(pos.x), Mth.floor(pos.y), Mth.floor(pos.z));
    }

    private static int showStatus(CommandSourceStack src) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        data.syncMacroAccountTotals();
        MacroEconomyEngine econ = data.economy();
        MneraConfig cfg = MneraRuntimeData.config();
        ServerLevel level = src.getLevel();
        Season season = SeasonSoftBridge.currentSeason(level);
        int partnered = 0;
        int totalAidQueued = 0;
        int bonusVillages = 0;
        for (VillageRecord v : data.allVillages()) {
            if (v.isPartnered()) {
                partnered++;
                totalAidQueued += v.getAidProjects().size();
                if (v.getEmploymentStats().isLowUnemploymentBonusActive(cfg)) {
                    bonusVillages++;
                }
            }
        }
        int workplaces = MneraRuntimeData.workplaceCatalog().getAvailableWorkplaces(MneraIds::blockExists).size();
        int activeEvents = econ.macroEventRegistry().activeEventsAt(src.getServer().overworld().getGameTime()).size();
        ForgeCompat.sendSuccess(src, Component.literal(String.format(
                Locale.ROOT,
                "[MNERA] Machinera=%s Transitera=%s Season=%s | CPI=%.2f (%s) M=%d Q=%.0f Events=%d | Villages=%d (%d partnered, %d bonus, %d aid) | LegacyMintValuations=%d Goods=%d Workplaces=%d",
                MheraBridge.isLoaded(),
                TreraSoftBridge.isLoaded(),
                season.name(),
                econ.computeCpi(),
                econ.getInflationState().name(),
                econ.totalMoneySupply(),
                econ.rollingGoodsCirculation(),
                activeEvents,
                data.allVillages().size(),
                partnered,
                bonusVillages,
                totalAidQueued,
                MneraRuntimeData.mintRecipes().allRecipes().size(),
                MneraRuntimeData.goodsCatalog().allGoods().size(),
                workplaces
        )), false);

        Optional<VillageRecord> nearest = data.findNearestVillage(
                level.dimension().location().toString(), resolveSourcePos(src), VILLAGE_SEARCH_RADIUS
        );
        if (nearest.isPresent()) {
            VillageRecord v = nearest.get();
            VillageEmploymentStats emp = v.getEmploymentStats();
            int unempPct = emp.workforceCount() <= 0 ? 0 : (int) Math.round(emp.unemploymentRate() * 100.0);
            boolean bonus = emp.isLowUnemploymentBonusActive(cfg);
            ForgeCompat.sendSuccess(src, Component.literal(String.format(
                    Locale.ROOT,
                    "[MNERA] Nearest Village %s (Lv.%d): Unemp=%d%% (%d/%d) Bonus=%s (Qty %.2fx, Gather %.2fx) AidQueue=%d/%d",
                    v.getVillageName(),
                    v.getLevel(),
                    unempPct,
                    emp.unemployedCount(),
                    emp.workforceCount(),
                    bonus ? "ACTIVE" : "OFF",
                    emp.tradeQuantityMultiplier(cfg),
                    emp.gatherSpeedMultiplier(cfg),
                    v.getAidProjects().size(),
                    cfg.maxQueuedAidProjects()
            )), false);
        }
        return 1;
    }

    private static int showSeason(CommandSourceStack src) {
        Season s = SeasonSoftBridge.currentSeason(src.getLevel());
        ForgeCompat.sendSuccess(src, Component.translatable("gui.mnera.economy.season",
                Component.translatable("season.mnera." + s.key())), false);
        return 1;
    }

    private static int showCpi(CommandSourceStack src) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        data.syncMacroAccountTotals();
        MacroEconomyEngine econ = data.economy();
        ForgeCompat.sendSuccess(src, Component.literal(String.format(
                Locale.ROOT,
                "[MNERA] CPI=%.3f (%s) | MoneySupply=%d UC (MintedNet=%d, Banks=%d, Villages=%d) | Circulation Q=%.1f | History=%d pts",
                econ.computeCpi(),
                econ.getInflationState().name(),
                econ.totalMoneySupply(),
                econ.totalMintedNet(),
                econ.playerAndGuildBankTotal(),
                econ.villageBankTotal(),
                econ.rollingGoodsCirculation(),
                econ.history().size()
        )), false);
        return 1;
    }

    private static int listVillages(CommandSourceStack src) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        if (data.allVillages().isEmpty()) {
            ForgeCompat.sendSuccess(src, Component.literal("[MNERA] No tracked villages yet."), false);
            return 1;
        }
        MneraConfig cfg = MneraRuntimeData.config();
        for (VillageRecord v : data.allVillages()) {
            VillageEmploymentStats emp = v.getEmploymentStats();
            int unempPct = emp.workforceCount() <= 0 ? 0 : (int) Math.round(emp.unemploymentRate() * 100.0);
            ForgeCompat.sendSuccess(src, Component.literal(String.format(
                    Locale.ROOT,
                    "- %s [%s] Lv.%d Pop=%d Unemp=%d%%(%d/%d)%s Funds=%d UC Partnered=%s Hub=(%d,%d,%d) Orders=%d Jobs=%d Aid=%d",
                    v.getVillageName(),
                    v.getBiomeStyle().id(),
                    v.getLevel(),
                    v.getPopulation(),
                    unempPct,
                    emp.unemployedCount(),
                    emp.workforceCount(),
                    emp.isLowUnemploymentBonusActive(cfg) ? "[BONUS]" : "",
                    v.getVillageBalance(),
                    v.isPartnered(),
                    v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z(),
                    v.getActiveOrders().size(),
                    v.getConstructionQueue().size(),
                    v.getAidProjects().size()
            )), false);
        }
        return data.allVillages().size();
    }

    private static int reloadExternal(CommandSourceStack src) {
        MneraRuntimeData.reloadExternalConfigOnly();
        ForgeCompat.sendSuccess(src, Component.literal(String.format(
                Locale.ROOT,
                "[MNERA] Reloaded config/mnera/*.json (%d legacy mint valuation entries (bank blanks only), %d goods, %d workplaces).",
                MneraRuntimeData.mintRecipes().allRecipes().size(),
                MneraRuntimeData.goodsCatalog().allGoods().size(),
                MneraRuntimeData.workplaceCatalog().getAvailableWorkplaces(MneraIds::blockExists).size()
        )), true);
        return 1;
    }

    private static int mintCoins(CommandSourceStack src, ServerPlayer explicitTarget, long amount) {
        ServerPlayer target = explicitTarget;
        if (target == null) {
            if (src.getEntity() instanceof ServerPlayer sp) {
                target = sp;
            } else {
                src.sendFailure(Component.literal("[MNERA] Target player required from console: /mnera mint <player> <amount>"));
                return 0;
            }
        }
        var payout = MneraIds.CASH.payout(amount);
        if (payout.isEmpty()) {
            src.sendFailure(Component.translatable("status.mnera.atm.invalid_amount"));
            return 0;
        }
        CashTransactions.give(target, payout);
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        data.economy().recordMinting(amount);
        data.syncMacroAccountTotals();
        data.setDirty();
        ForgeCompat.sendSuccess(src, Component.literal(
                "[MNERA] Minted " + amount + " UC for " + target.getGameProfile().getName()
                        + " (CPI now " + String.format(Locale.ROOT, "%.2f", data.economy().computeCpi()) + ")"
        ), true);
        return 1;
    }

    private static int showBalance(CommandSourceStack src, ServerPlayer explicitTarget) {
        ServerPlayer target = explicitTarget;
        if (target == null) {
            if (src.getEntity() instanceof ServerPlayer sp) {
                target = sp;
            } else {
                src.sendFailure(Component.literal("[MNERA] Target player required from console: /mnera bank balance <player>"));
                return 0;
            }
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        data.bank().getOrCreatePersonal(target.getUUID(), target.getGameProfile().getName());
        long bal = data.bank().getActiveBalance(target.getUUID());
        ForgeCompat.sendSuccess(src, Component.translatable("gui.mnera.atm.balance", bal), false);
        return 1;
    }

    private static int creditBank(CommandSourceStack src, ServerPlayer explicitTarget, long amount, String verb) {
        ServerPlayer target = explicitTarget;
        if (target == null) {
            if (src.getEntity() instanceof ServerPlayer sp) {
                target = sp;
            } else {
                src.sendFailure(Component.literal("[MNERA] Target player required from console: /mnera bank " + verb + " <player> <amount>"));
                return 0;
            }
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        data.bank().getOrCreatePersonal(target.getUUID(), target.getGameProfile().getName());
        BankAccountManager.AccountRef ref = data.bank().resolveSettlementAccount(target.getUUID());
        data.bank().creditAccount(
                ref,
                amount,
                BankAccountManager.TransactionType.SYSTEM_ADJUST,
                src.getServer().overworld().getGameTime(),
                "Admin",
                "/mnera bank " + verb
        );
        data.syncMacroAccountTotals();
        data.setDirty();
        ForgeCompat.sendSuccess(src, Component.literal(
                "[MNERA] Credited " + amount + " UC to " + target.getGameProfile().getName()
                        + ". New balance: " + data.bank().getBalance(ref) + " UC"
        ), true);
        return 1;
    }

    private static int listMarketEvents(CommandSourceStack src) {
        long gameTime = src.getServer().overworld().getGameTime();
        MacroEventRegistry registry = MoneteraForgeSavedData.get(src.getServer()).economy().macroEventRegistry();
        registry.pruneExpired(gameTime);
        List<MacroMarketEvent> active = registry.activeEventsAt(gameTime);
        List<MacroMarketEvent> templates = registry.allTemplates();
        ForgeCompat.sendSuccess(src, Component.literal(
                "[MNERA] Market Events: " + active.size() + " active, " + templates.size() + " templates"
        ), false);
        for (MacroMarketEvent ev : active) {
            long remTicks = ev.durationTicks() > 0L ? Math.max(0L, ev.endTick() - gameTime) : -1L;
            String dur = remTicks < 0L ? "permanent" : (remTicks / 24000L) + "d " + ((remTicks % 24000L) / 1000L) + "h";
            ForgeCompat.sendSuccess(src, Component.literal(String.format(
                    Locale.ROOT,
                    "  [ACTIVE] %s (buy=%.2fx sell=%.2fx qty=%.2fx, rem=%s)",
                    ev.eventId(),
                    ev.buyPriceMultiplier(),
                    ev.sellPriceMultiplier(),
                    ev.quantityMultiplier(),
                    dur
            )), false);
        }
        if (active.isEmpty() && !templates.isEmpty()) {
            StringBuilder ids = new StringBuilder();
            for (MacroMarketEvent tpl : templates) {
                if (ids.length() > 0) {
                    ids.append(", ");
                }
                ids.append(tpl.eventId());
            }
            ForgeCompat.sendSuccess(src, Component.literal("  Templates: " + ids), false);
        }
        return active.size();
    }

    private static int triggerMarketEvent(CommandSourceStack src, String rawId) {
        String id = rawId == null ? "" : rawId.trim().replace("\"", "").replace("'", "");
        long gameTime = src.getServer().overworld().getGameTime();
        MacroEventRegistry registry = MoneteraForgeSavedData.get(src.getServer()).economy().macroEventRegistry();
        Optional<MacroMarketEvent> activated = "random".equalsIgnoreCase(id)
                ? registry.triggerRandomFromPool(gameTime, EVENT_RNG)
                : registry.triggerFromPool(id, gameTime);
        if (activated.isEmpty()) {
            src.sendFailure(Component.literal("[MNERA] Unknown or empty market event template: " + id));
            return 0;
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        data.setDirty();
        S2CCatalogSyncPacket.broadcastToAll(src.getServer());
        MacroMarketEvent ev = activated.get();
        ForgeCompat.sendSuccess(src, Component.literal(String.format(
                Locale.ROOT,
                "[MNERA] Activated market event '%s' (buy=%.2fx, sell=%.2fx, qty=%.2fx).",
                ev.eventId(), ev.buyPriceMultiplier(), ev.sellPriceMultiplier(), ev.quantityMultiplier()
        )), true);
        return 1;
    }

    private static int dismissMarketEvent(CommandSourceStack src, String rawId) {
        String id = rawId == null ? "" : rawId.trim().replace("\"", "").replace("'", "");
        boolean removed = MoneteraForgeSavedData.get(src.getServer()).economy().macroEventRegistry().dismissEvent(id);
        if (!removed) {
            src.sendFailure(Component.literal("[MNERA] No active market event with ID: " + id));
            return 0;
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        data.setDirty();
        S2CCatalogSyncPacket.broadcastToAll(src.getServer());
        ForgeCompat.sendSuccess(src, Component.literal("[MNERA] Dismissed active market event '" + id + "'."), true);
        return 1;
    }

    private static int forceLevelUp(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        Optional<VillageRecord> vOpt = data.findNearestVillage(
                level.dimension().location().toString(), resolveSourcePos(src), VILLAGE_SEARCH_RADIUS
        );
        if (vOpt.isEmpty()) {
            src.sendFailure(Component.literal("[MNERA] No tracked village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        VillageRecord v = vOpt.get();
        int maxLv = MneraRuntimeData.levelTable().maxLevel();
        if (v.getLevel() >= maxLv) {
            src.sendFailure(Component.literal("[MNERA] " + v.getVillageName() + " is already Lv." + maxLv + "."));
            return 0;
        }
        int next = Math.min(maxLv, v.getLevel() + 1);
        v.setLevel(next);
        MoneteraForgeWorldManager.refreshVillageOrders(level, data, v, src.getServer().overworld().getGameTime());
        data.syncMacroAccountTotals();
        data.setDirty();
        ForgeCompat.sendSuccess(src, Component.literal("[MNERA] Upgraded " + v.getVillageName() + " to Lv." + next), true);
        return 1;
    }

    private static int forceRefresh(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        Optional<VillageRecord> vOpt = data.findNearestVillage(
                level.dimension().location().toString(), resolveSourcePos(src), VILLAGE_SEARCH_RADIUS
        );
        if (vOpt.isEmpty()) {
            src.sendFailure(Component.literal("[MNERA] No tracked village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        VillageRecord v = vOpt.get();
        MoneteraForgeWorldManager.refreshVillageOrders(level, data, v, src.getServer().overworld().getGameTime());
        data.setDirty();
        ForgeCompat.sendSuccess(src, Component.literal(
                "[MNERA] Refreshed trade orders for " + v.getVillageName()
                        + " (" + v.getActiveOrders().size() + " active orders)."
        ), true);
        return 1;
    }

    private static int restoreHub(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        Optional<VillageRecord> vOpt = data.findNearestVillage(
                level.dimension().location().toString(), resolveSourcePos(src), VILLAGE_SEARCH_RADIUS
        );
        if (vOpt.isEmpty()) {
            src.sendFailure(Component.literal("[MNERA] No tracked village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        VillageRecord v = vOpt.get();
        if (!v.isPartnered()) {
            src.sendFailure(Component.literal("[MNERA] " + v.getVillageName() + " is not currently partnered."));
            return 0;
        }
        BlockPos hubPos = MoneteraForgeWorldManager.restoreHubBlock(level, v);
        ForgeCompat.sendSuccess(src, Component.translatable(
                "status.mnera.hub.restored",
                v.getVillageName(),
                hubPos.getX() + "," + hubPos.getY() + "," + hubPos.getZ()
        ), true);
        return 1;
    }

    private static int forceExpand(CommandSourceStack src, String projectArg) {
        ServerLevel level = src.getLevel();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        Optional<VillageRecord> vOpt = data.findNearestVillage(
                level.dimension().location().toString(), resolveSourcePos(src), VILLAGE_SEARCH_RADIUS
        );
        if (vOpt.isEmpty()) {
            src.sendFailure(Component.literal("[MNERA] No tracked village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        String type = null;
        if (projectArg != null && !projectArg.isBlank()) {
            var registered = ProjectTypeRegistry.global().getById(projectArg);
            if (registered.isEmpty()) {
                src.sendFailure(Component.literal("[MNERA] Unknown project type: " + projectArg));
                return 0;
            }
            type = registered.get().id();
        }
        var res = MoneteraForgeWorldManager.forcePlanRegisteredExpansion(level, data, vOpt.get(), type);
        if (res.success()) {
            ForgeCompat.sendSuccess(src, res.toComponent(), true);
            return 1;
        }
        src.sendFailure(res.toComponent());
        return 0;
    }

    private static int forceAid(CommandSourceStack src, String rawArgs) {
        ServerLevel level = src.getLevel();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        Optional<VillageRecord> vOpt = data.findNearestVillage(
                level.dimension().location().toString(), resolveSourcePos(src), VILLAGE_SEARCH_RADIUS
        );
        if (vOpt.isEmpty()) {
            src.sendFailure(Component.literal("[MNERA] No tracked village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        String trimmed = rawArgs == null ? "" : rawArgs.trim();
        if (trimmed.isEmpty()) {
            src.sendFailure(Component.literal("Usage: /mnera aid <profession> [small|large]"));
            return 0;
        }
        String[] parts = trimmed.split("\\s+");
        String profArg = parts[0].replace("\"", "").replace("'", "");
        if (!profArg.contains(":")) {
            profArg = "minecraft:" + profArg;
        }
        WorkplaceSize size = parts.length >= 2
                ? WorkplaceSize.fromNameOrDefault(parts[1], WorkplaceSize.SMALL)
                : WorkplaceSize.SMALL;
        var res = MoneteraForgeWorldManager.forcePlanAid(level, data, vOpt.get(), profArg, size);
        if (res.success()) {
            ForgeCompat.sendSuccess(src, res.toComponent(), true);
            return 1;
        }
        src.sendFailure(res.toComponent());
        return 0;
    }

    private static int auditGoods(CommandSourceStack src, int page) {
        for (String line : MneraRuntimeData.diagnostics().auditPage(page)) {
            ForgeCompat.sendSuccess(src, Component.literal(line), false);
        }
        return 1;
    }

    private static int inspectGoods(CommandSourceStack src, String query) {
        ServerLevel level = src.getLevel();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(src.getServer());
        VillageRecord v = data.findNearestVillage(level.dimension().location().toString(),
                resolveSourcePos(src), VILLAGE_SEARCH_RADIUS).orElse(null);
        boolean partnered = v != null && v.isPartnered();
        var rows = MneraRuntimeData.diagnostics().inspect(query, v,
                partnered ? data.resolveVillageOwnerTier(v) : IndustrialTier.TIER_0,
                partnered ? data.resolveVillageOwnerMilestones(v) : java.util.Set.of(),
                SeasonSoftBridge.currentSeason(level), data.economy(), MneraRuntimeData.config(), level.getGameTime());
        for (String line : rows) {
            ForgeCompat.sendSuccess(src, Component.literal(line), false);
        }
        return 1;
    }
}
