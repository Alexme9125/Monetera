package com.monetera.mnera.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.MacroMarketEvent;
import com.monetera.mnera.compat.SeasonSoftBridge;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.ExpansionPlanner;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import com.monetera.mnera.world.MoneteraSavedData;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Administrative &amp; diagnostic {@code /mnera} command suite for inspecting CPI, season, villages,
 * bank balances, macro market events, reloading configs, funding accounts, refreshing orders, and
 * testing collision-safe expansion. Extensible via {@link MneraCommandRegistry}.
 */
public final class MneraCommands {

    private static final int VILLAGE_SEARCH_RADIUS = 128;

    private MneraCommands() {
    }

    /** Subscribes command registration on the NeoForge game bus. */
    public static void install(IEventBus gameBus) {
        gameBus.addListener(RegisterCommandsEvent.class, event -> register(event.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("mnera")
                .then(Commands.literal("status").executes(ctx -> cmdStatus(ctx.getSource())))
                .then(Commands.literal("season").executes(ctx -> cmdSeason(ctx.getSource())))
                .then(Commands.literal("cpi").executes(ctx -> cmdCpi(ctx.getSource())))
                .then(Commands.literal("villages").executes(ctx -> cmdVillages(ctx.getSource())))
                .then(Commands.literal("bank")
                        .then(Commands.literal("balance")
                                .executes(ctx -> cmdBankBalance(ctx.getSource())))
                        .then(Commands.literal("give")
                                .requires(MneraNative::hasOpPermission)
                                .then(Commands.argument("amount", LongArgumentType.longArg(1L, 1_000_000_000L))
                                        .executes(ctx -> cmdBankGive(
                                                ctx.getSource(),
                                                LongArgumentType.getLong(ctx, "amount")
                                        ))))
                        .then(Commands.literal("add")
                                .requires(MneraNative::hasOpPermission)
                                .then(Commands.argument("amount", LongArgumentType.longArg(1L, 1_000_000_000L))
                                        .executes(ctx -> cmdBankGive(
                                                ctx.getSource(),
                                                LongArgumentType.getLong(ctx, "amount")
                                        )))))
                .then(Commands.literal("market")
                        .then(Commands.literal("events")
                                .executes(ctx -> cmdMarketEventsList(ctx.getSource()))
                                .then(Commands.literal("list")
                                        .executes(ctx -> cmdMarketEventsList(ctx.getSource())))
                                .then(Commands.literal("trigger")
                                        .requires(MneraNative::hasOpPermission)
                                        .then(Commands.argument("eventId", StringArgumentType.greedyString())
                                                .suggests((ctx, builder) -> {
                                                    for (MacroMarketEvent ev : MacroEventRegistry.global().allTemplates()) {
                                                        builder.suggest(ev.eventId());
                                                    }
                                                    return builder.buildFuture();
                                                })
                                                .executes(ctx -> cmdMarketEventTrigger(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "eventId")
                                                ))))
                                .then(Commands.literal("dismiss")
                                        .requires(MneraNative::hasOpPermission)
                                        .then(Commands.argument("eventId", StringArgumentType.greedyString())
                                                .suggests((ctx, builder) -> {
                                                    for (MacroMarketEvent ev : MacroEventRegistry.global().activeEvents()) {
                                                        builder.suggest(ev.eventId());
                                                    }
                                                    return builder.buildFuture();
                                                })
                                                .executes(ctx -> cmdMarketEventDismiss(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "eventId")
                                                ))))))
                .then(Commands.literal("mint")
                        .requires(MneraNative::hasOpPermission)
                        .then(Commands.argument("amount", LongArgumentType.longArg(1L, 1_000_000L))
                                .executes(ctx -> cmdMint(
                                        ctx.getSource(),
                                        LongArgumentType.getLong(ctx, "amount")
                                ))))
                .then(Commands.literal("expand")
                        .requires(MneraNative::hasOpPermission)
                        .executes(ctx -> cmdExpand(ctx.getSource(), null))
                        .then(Commands.argument("projectType", StringArgumentType.word())
                                .executes(ctx -> cmdExpand(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "projectType")
                                ))))
                .then(Commands.literal("aid")
                        .requires(MneraNative::hasOpPermission)
                        .then(Commands.argument("professionAndSize", StringArgumentType.greedyString())
                                .suggests((ctx, builder) -> {
                                    for (WorkplaceSpec spec : MneraDataLoader.workplaceCatalog()
                                            .getAvailableAidProjects(MneraNative::blockExists)) {
                                        builder.suggest(spec.professionId());
                                    }
                                    return builder.buildFuture();
                                })
                                .executes(ctx -> cmdAid(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "professionAndSize")
                                ))))
                .then(Commands.literal("levelup")
                        .requires(MneraNative::hasOpPermission)
                        .executes(ctx -> cmdLevelUp(ctx.getSource())))
                .then(Commands.literal("refresh")
                        .requires(MneraNative::hasOpPermission)
                        .executes(ctx -> cmdRefresh(ctx.getSource())))
                .then(Commands.literal("restore_hub")
                        .requires(MneraNative::hasOpPermission)
                        .executes(ctx -> cmdRestoreHub(ctx.getSource())))
                .then(Commands.literal("goods")
                        .requires(MneraNative::hasOpPermission)
                        .then(Commands.literal("inspect")
                                .then(Commands.argument("item", StringArgumentType.greedyString())
                                        .executes(ctx -> inspectGoods(ctx.getSource(), StringArgumentType.getString(ctx, "item")))))
                        .then(Commands.literal("audit")
                                .executes(ctx -> auditGoods(ctx.getSource(), 1))
                                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(ctx -> auditGoods(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page"))))))
                .then(Commands.literal("reload")
                        .requires(MneraNative::hasOpPermission)
                        .executes(ctx -> cmdReload(ctx.getSource())));

        MneraCommandRegistry.applyAll(root);
        dispatcher.register(root);
    }

    private static int cmdStatus(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        MoneteraSavedData data = MneraWorldManager.getData(level);
        MacroEconomyEngine econ = data.economy();
        Season season = SeasonSoftBridge.currentSeason(level);
        long partnered = data.allVillages().stream().filter(VillageRecord::isPartnered).count();
        int activeEvents = MacroEventRegistry.global().activeEventsAt(level.getGameTime()).size();

        src.sendSuccess(() -> Component.literal(String.format(
                "[Monetera] CPI: %.2f (%s) | M: %d UC | Q: %.0f | Season: %s | Events: %d | Villages: %d (%d partnered)",
                econ.computeCpi(),
                econ.getInflationState().name(),
                econ.totalMoneySupply(),
                econ.rollingGoodsCirculation(),
                season.name(),
                activeEvents,
                data.allVillages().size(),
                partnered
        )).withStyle(ChatFormatting.GOLD), false);

        BlockPos pos = BlockPos.containing(src.getPosition());
        MneraWorldManager.findNearestVillage(level, pos, VILLAGE_SEARCH_RADIUS).ifPresent(v -> {
            VillageEmploymentStats es = v.getEmploymentStats();
            MneraConfig cfg = MneraDataLoader.config();
            int unempPct = (int) Math.round(es.unemploymentRate() * 100.0);
            String bonusTag = es.isLowUnemploymentBonusActive(cfg)
                    ? String.format(" [Bonus +%d%% qty]",
                            Math.round((es.tradeQuantityMultiplier(cfg) - 1.0) * 100.0))
                    : "";
            src.sendSuccess(() -> Component.literal(String.format(
                    "  Nearest: %s (Lv.%d, Pop=%d, Unemp=%d%% [%d/%d]%s, Aid=%d/%d, Funds=%d UC, Orders=%d, Partnered=%s)",
                    v.getVillageName(),
                    v.getLevel(),
                    v.getPopulation(),
                    unempPct,
                    es.unemployedCount(),
                    es.workforceCount(),
                    bonusTag,
                    v.getAidProjects().size(),
                    cfg.maxQueuedAidProjects(),
                    v.getVillageBalance(),
                    v.getActiveOrders().size(),
                    v.isPartnered()
            )).withStyle(ChatFormatting.AQUA), false);
        });
        return 1;
    }

    private static int cmdVillages(CommandSourceStack src) {
        MoneteraSavedData data = MneraWorldManager.getData(src.getLevel());
        Collection<VillageRecord> all = data.allVillages();
        if (all.isEmpty()) {
            src.sendSuccess(() -> Component.literal("[Monetera] No tracked villages yet.")
                    .withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        src.sendSuccess(() -> Component.literal("[Monetera] Tracked Villages (" + all.size() + "):")
                .withStyle(ChatFormatting.GOLD), false);
        for (VillageRecord v : all) {
            src.sendSuccess(() -> Component.literal(String.format(
                    "  - %s | Lv.%d | Pop=%d | Funds=%d UC | Orders=%d | Partnered=%s | Pos=(%d,%d,%d) [%s]",
                    v.getVillageName(),
                    v.getLevel(),
                    v.getPopulation(),
                    v.getVillageBalance(),
                    v.getActiveOrders().size(),
                    v.isPartnered(),
                    v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z(),
                    v.getDimensionId()
            )).withStyle(v.isPartnered() ? ChatFormatting.GREEN : ChatFormatting.GRAY), false);
        }
        return all.size();
    }

    private static int cmdSeason(CommandSourceStack src) {
        Season season = SeasonSoftBridge.currentSeason(src.getLevel());
        src.sendSuccess(() -> Component.literal("[Monetera] Active Season: " + season.name())
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int cmdCpi(CommandSourceStack src) {
        MoneteraSavedData data = MneraWorldManager.getData(src.getLevel());
        MacroEconomyEngine econ = data.economy();
        src.sendSuccess(() -> Component.literal(String.format(
                "[Monetera] CPI=%.3f | State=%s | MoneySupply=%d UC | Circulation=%.1f | Samples=%d",
                econ.computeCpi(),
                econ.getInflationState().name(),
                econ.totalMoneySupply(),
                econ.rollingGoodsCirculation(),
                econ.history().size()
        )).withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int cmdBankBalance(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) {
            src.sendFailure(Component.literal("Player context required."));
            return 0;
        }
        MoneteraSavedData data = MneraWorldManager.getData(src.getLevel());
        BankAccountManager bank = data.bank();
        BankAccountManager.PersonalAccount personal = bank.getOrCreatePersonal(
                player.getUUID(), player.getName().getString()
        );
        BankAccountManager.AccountRef activeRef = bank.resolveSettlementAccount(player.getUUID());
        long activeBal = bank.getBalance(activeRef);
        src.sendSuccess(() -> Component.literal(String.format(
                "[Monetera] Personal: %d UC | Active (%s): %d UC",
                personal.balance(),
                activeRef.toAccountId().canonicalString(),
                activeBal
        )).withStyle(ChatFormatting.AQUA), false);
        List<BankAccountManager.CompanyAccount> companies = bank.getCompaniesForPlayer(player.getUUID());
        for (BankAccountManager.CompanyAccount co : companies) {
            src.sendSuccess(() -> Component.literal(String.format(
                    "  Company '%s' (%s): %d UC (%d members)",
                    co.name(), co.companyId(), co.balance(), co.memberUuids().size()
            )).withStyle(ChatFormatting.GOLD), false);
        }
        return 1;
    }

    private static int cmdBankGive(CommandSourceStack src, long amount) {
        ServerPlayer player = src.getPlayer();
        if (player == null) {
            src.sendFailure(Component.literal("Player context required."));
            return 0;
        }
        ServerLevel level = src.getLevel();
        MoneteraSavedData data = MneraWorldManager.getData(level);
        BankAccountManager bank = data.bank();
        bank.getOrCreatePersonal(player.getUUID(), player.getName().getString());
        BankAccountManager.AccountRef ref = bank.resolveSettlementAccount(player.getUUID());
        LedgerReceipt receipt = data.ledgerService().execute(LedgerTransaction.issuance(
                null,
                ref.toAccountId(),
                amount,
                TransactionKind.DEPOSIT,
                level.getGameTime(),
                "/mnera bank give"
        ));
        if (!receipt.success()) {
            src.sendFailure(Component.literal("[Monetera] Bank grant rejected: " + receipt.errorKey()));
            return 0;
        }
        data.syncMacroAccountTotals();
        data.setDirty();
        src.sendSuccess(() -> Component.literal(
                "[Monetera] Credited " + amount + " UC to active bank account (balance=" + bank.getBalance(ref) + " UC)."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int cmdMarketEventsList(CommandSourceStack src) {
        long tick = src.getLevel().getGameTime();
        List<MacroMarketEvent> active = MacroEventRegistry.global().activeEventsAt(tick);
        List<MacroMarketEvent> templates = MacroEventRegistry.global().allTemplates();
        src.sendSuccess(() -> Component.literal(
                "[Monetera] Active Market Events (" + active.size() + ") | Pool Templates (" + templates.size() + "):"
        ).withStyle(ChatFormatting.GOLD), false);
        for (MacroMarketEvent ev : active) {
            String rem = ev.durationTicks() <= 0L ? "indefinite" : (Math.max(0L, ev.endTick() - tick) + "t left");
            src.sendSuccess(() -> Component.literal(String.format(
                    "  [ACTIVE] %s (%s) | buy=%.2fx sell=%.2fx | %s",
                    ev.eventId(), ev.scopeType().name(), ev.buyPriceMultiplier(), ev.sellPriceMultiplier(), rem
            )).withStyle(ChatFormatting.YELLOW), false);
        }
        for (MacroMarketEvent tpl : templates) {
            src.sendSuccess(() -> Component.literal(String.format(
                    "  [POOL] %s (%s) | buy=%.2fx sell=%.2fx | duration=%dt",
                    tpl.eventId(), tpl.scopeType().name(), tpl.buyPriceMultiplier(), tpl.sellPriceMultiplier(), tpl.durationTicks()
            )).withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    private static int cmdMarketEventTrigger(CommandSourceStack src, String eventId) {
        ServerLevel level = src.getLevel();
        String norm = eventId == null ? "" : eventId.trim();
        Optional<MacroMarketEvent> activated = MacroEventRegistry.global().triggerFromPool(norm, level.getGameTime());
        if (activated.isEmpty()) {
            src.sendFailure(Component.literal("[Monetera] Unknown market event template: " + norm));
            return 0;
        }
        MneraWorldManager.markDirty(level);
        MneraWorldManager.broadcastCatalogSync(src.getServer());
        MacroMarketEvent ev = activated.get();
        src.sendSuccess(() -> Component.literal(String.format(
                "[Monetera] Triggered market event '%s' (buy=%.2fx, sell=%.2fx, duration=%dt).",
                ev.eventId(), ev.buyPriceMultiplier(), ev.sellPriceMultiplier(), ev.durationTicks()
        )).withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    private static int cmdMarketEventDismiss(CommandSourceStack src, String eventId) {
        ServerLevel level = src.getLevel();
        String norm = eventId == null ? "" : eventId.trim();
        if (!MacroEventRegistry.global().dismissEvent(norm)) {
            src.sendFailure(Component.literal("[Monetera] No active market event matching: " + norm));
            return 0;
        }
        MneraWorldManager.markDirty(level);
        MneraWorldManager.broadcastCatalogSync(src.getServer());
        src.sendSuccess(() -> Component.literal("[Monetera] Dismissed market event '" + norm + "'.")
                .withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int cmdMint(CommandSourceStack src, long amount) {
        ServerPlayer player = src.getPlayer();
        if (player == null) {
            src.sendFailure(Component.literal("Player context required."));
            return 0;
        }
        ServerLevel level = src.getLevel();
        MoneteraSavedData data = MneraWorldManager.getData(level);
        for (Map.Entry<String, Integer> e : LegalTenderRegistry.global()
                .decomposeToItemIds(amount, MneraNative::isModLoaded).entrySet()) {
            int rem = e.getValue();
            String itemId = e.getKey();
            while (rem > 0) {
                int batch = Math.min(64, rem);
                ItemStack stack = MneraNative.stack(itemId, batch);
                rem -= batch;
                if (!stack.isEmpty() && !player.getInventory().add(stack)) {
                    player.drop(stack, false);
                }
            }
        }
        data.economy().recordMinting(amount);
        data.syncMacroAccountTotals();
        data.setDirty();
        src.sendSuccess(() -> Component.literal("[Monetera] Minted " + amount + " UC into inventory.")
                .withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    private static int cmdExpand(CommandSourceStack src, String projectTypeArg) {
        ServerLevel level = src.getLevel();
        BlockPos pos = BlockPos.containing(src.getPosition());
        Optional<VillageRecord> nearest = MneraWorldManager.findNearestVillage(level, pos, VILLAGE_SEARCH_RADIUS);
        if (nearest.isEmpty()) {
            src.sendFailure(Component.literal("No Monetera village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        ProjectType explicit = null;
        if (projectTypeArg != null && !projectTypeArg.isBlank()) {
            try {
                explicit = ProjectType.valueOf(projectTypeArg.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                src.sendFailure(Component.literal("Unknown project type: " + projectTypeArg));
                return 0;
            }
        }
        ExpansionPlanner.PlanResult res = MneraWorldManager.forcePlanAndBuild(level, nearest.get(), explicit);
        if (!res.success()) {
            src.sendFailure(Component.literal("Expansion planning failed: " + res.failureReason()));
            return 0;
        }
        src.sendSuccess(() -> Component.literal(
                "[Monetera] Launched collision-safe expansion for " + nearest.get().getVillageName()
                        + " (" + res.job().getPlacements().size() + " blocks)."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int cmdLevelUp(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        BlockPos pos = BlockPos.containing(src.getPosition());
        Optional<VillageRecord> nearest = MneraWorldManager.findNearestVillage(level, pos, VILLAGE_SEARCH_RADIUS);
        if (nearest.isEmpty()) {
            src.sendFailure(Component.literal("No Monetera village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        VillageRecord v = nearest.get();
        int maxLv = MneraDataLoader.levelTable().maxLevel();
        if (v.getLevel() >= maxLv) {
            src.sendFailure(Component.literal(v.getVillageName() + " is already Lv." + maxLv + "."));
            return 0;
        }
        MoneteraSavedData data = MneraWorldManager.getData(level);
        v.setLevel(v.getLevel() + 1, MneraDataLoader.levelTable());
        MneraWorldManager.refreshVillageOrders(level, data, v, MneraNative.dayTime(level));
        data.setDirty();
        src.sendSuccess(() -> Component.literal(
                "[Monetera] Elevated " + v.getVillageName() + " to Lv." + v.getLevel()
        ).withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    private static int cmdRefresh(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        BlockPos pos = BlockPos.containing(src.getPosition());
        Optional<VillageRecord> nearest = MneraWorldManager.findNearestVillage(level, pos, VILLAGE_SEARCH_RADIUS);
        if (nearest.isEmpty()) {
            src.sendFailure(Component.literal("No Monetera village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        MoneteraSavedData data = MneraWorldManager.getData(level);
        MneraWorldManager.refreshVillageOrders(level, data, nearest.get(), MneraNative.dayTime(level));
        src.sendSuccess(() -> Component.literal(
                "[Monetera] Refreshed trade orders for " + nearest.get().getVillageName()
                        + " (" + nearest.get().getActiveOrders().size() + " active orders)."
        ).withStyle(ChatFormatting.AQUA), true);
        return 1;
    }

    private static int cmdRestoreHub(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        BlockPos pos = BlockPos.containing(src.getPosition());
        Optional<VillageRecord> nearest = MneraWorldManager.findNearestVillage(level, pos, VILLAGE_SEARCH_RADIUS);
        if (nearest.isEmpty()) {
            src.sendFailure(Component.literal("No Monetera village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        VillageRecord v = nearest.get();
        if (!v.isPartnered()) {
            src.sendFailure(Component.literal(v.getVillageName() + " is not currently partnered."));
            return 0;
        }
        BlockPos hubPos = MneraWorldManager.restoreHubBlock(level, v);
        src.sendSuccess(() -> Component.translatable(
                "status.mnera.hub.restored",
                v.getVillageName(),
                hubPos.getX() + "," + hubPos.getY() + "," + hubPos.getZ()
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int cmdAid(CommandSourceStack src, String rawArgs) {
        ServerLevel level = src.getLevel();
        BlockPos pos = BlockPos.containing(src.getPosition());
        Optional<VillageRecord> nearest = MneraWorldManager.findNearestVillage(level, pos, VILLAGE_SEARCH_RADIUS);
        if (nearest.isEmpty()) {
            src.sendFailure(Component.literal("No Monetera village within " + VILLAGE_SEARCH_RADIUS + " blocks."));
            return 0;
        }
        String trimmed = rawArgs == null ? "" : rawArgs.trim();
        if (trimmed.isEmpty()) {
            src.sendFailure(Component.literal("Usage: /mnera aid <profession> [small|large]"));
            return 0;
        }
        String[] parts = trimmed.split("\\s+");
        String profArg = parts[0].replace("\"", "").replace("'", "");
        WorkplaceSize size = parts.length >= 2
                ? WorkplaceSize.fromNameOrDefault(parts[1], WorkplaceSize.SMALL)
                : WorkplaceSize.SMALL;
        ServerPlayer player = src.getPlayer();
        UUID actorUuid = player == null ? null : player.getUUID();
        Optional<Component> err = MneraWorldManager.forceStartAid(level, nearest.get(), profArg, size, actorUuid);
        if (err.isPresent()) {
            src.sendFailure(err.get());
            return 0;
        }
        VillageRecord v = nearest.get();
        src.sendSuccess(() -> Component.literal(
                "[Monetera] Queued " + size.id() + " aid construction (" + profArg + ") for "
                        + v.getVillageName() + " (queue=" + v.getAidProjects().size() + ")."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int cmdReload(CommandSourceStack src) {
        MneraDataLoader.reloadExternalConfigsOnly();
        src.sendSuccess(() -> Component.literal(
                "[Monetera] Reloaded config/mnera/*.json while preserving datapack layers ("
                        + MneraDataLoader.mintRecipes().allRecipes().size() + " mint recipes, "
                        + MneraDataLoader.goodsCatalog().allGoods().size() + " catalog goods, "
                        + LegalTenderRegistry.global().allTenders().size() + " legal tenders, "
                        + MneraDataLoader.levelTable().maxLevel() + " levels, "
                        + MneraDataLoader.workplaceCatalog().getAvailableWorkplaces(MneraNative::blockExists).size()
                        + " workplaces)."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int auditGoods(CommandSourceStack src, int page) {
        for (String line : MneraDataLoader.diagnostics().auditPage(page)) {
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    private static int inspectGoods(CommandSourceStack src, String query) {
        ServerLevel level = src.getLevel();
        MoneteraSavedData data = MneraWorldManager.getData(level);
        VillageRecord v = MneraWorldManager.findNearestVillage(level,
                BlockPos.containing(src.getPosition()), VILLAGE_SEARCH_RADIUS).orElse(null);
        boolean partnered = v != null && v.isPartnered();
        var rows = MneraDataLoader.diagnostics().inspect(query, v,
                partnered ? MneraWorldManager.resolveVillageIndustrialTier(data, v) : IndustrialTier.TIER_0,
                partnered ? MneraWorldManager.resolveVillageUnlockedMilestones(data, v) : java.util.Set.of(),
                SeasonSoftBridge.currentSeason(level), data.economy(), MneraDataLoader.config(), level.getGameTime());
        for (String line : rows) {
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }
}
