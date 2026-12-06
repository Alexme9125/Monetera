package com.monetera.mnera.forge.network;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.service.CommercialServiceModule;
import com.monetera.mnera.api.service.CommercialServiceRegistry;
import com.monetera.mnera.api.service.ServiceActionRequest;
import com.monetera.mnera.api.service.ServiceActionResult;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.api.service.ServiceViewContext;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Open, thread-safe server-side C2S action registry and {@link CommercialServiceRegistry}
 * dispatcher for Monetera Forge 1.19.2.
 *
 * <p>Mirrors NeoForge's {@code MneraActionRegistry} contract so third-party addons can register
 * exact {@code (screenType, action)} handlers or screen fallbacks, while also providing unified
 * server-side rendering and execution for declarative {@link CommercialServiceModule} apps across
 * ATM, Communication Terminal, and Cooperation Hub screens.
 */
public final class MneraActionRegistry {

    /**
     * Immutable execution context passed to a registered {@link ActionHandler}.
     *
     * @param player acting server player
     * @param level player's current server level
     * @param screenType normalized uppercase screen identifier
     * @param blockPos target block position ({@link BlockPos#ZERO} for handheld screens)
     * @param action normalized uppercase action identifier
     * @param args parsed JSON argument map (never null)
     */
    public record ActionContext(
            ServerPlayer player,
            ServerLevel level,
            String screenType,
            BlockPos blockPos,
            String action,
            Map<String, Object> args
    ) {
    }

    /** Handler invoked on the server main thread when a matching custom action arrives. */
    @FunctionalInterface
    public interface ActionHandler {
        void handle(ActionContext context);
    }

    private static final Map<String, ActionHandler> EXACT_HANDLERS = new ConcurrentHashMap<>();
    private static final Map<String, ActionHandler> SCREEN_FALLBACKS = new ConcurrentHashMap<>();

    private MneraActionRegistry() {
    }

    /**
     * Registers or replaces an exact {@code (screenType, action)} handler. Exact handlers take
     * precedence over screen fallbacks.
     */
    public static void register(String screenType, String action, ActionHandler handler) {
        Objects.requireNonNull(handler, "handler must not be null");
        EXACT_HANDLERS.put(exactKey(screenType, action), handler);
    }

    /**
     * Registers or replaces a screen-level fallback dispatcher invoked when no exact handler matches.
     */
    public static void registerScreenFallback(String screenType, ActionHandler handler) {
        Objects.requireNonNull(handler, "handler must not be null");
        SCREEN_FALLBACKS.put(normalize(screenType), handler);
    }

    /** Unregisters an exact {@code (screenType, action)} handler. */
    public static boolean unregister(String screenType, String action) {
        return EXACT_HANDLERS.remove(exactKey(screenType, action)) != null;
    }

    /**
     * Dispatches an incoming custom C2S action payload to the matching exact handler or screen fallback.
     *
     * @return {@code true} if a handler was found and invoked
     */
    public static boolean dispatch(
            ServerPlayer player,
            ServerLevel level,
            String screenType,
            BlockPos blockPos,
            String action,
            @Nullable String payloadJson
    ) {
        if (player == null || level == null) {
            return false;
        }
        String screen = normalize(screenType);
        String act = normalize(action);
        if (screen.isEmpty() || act.isEmpty()) {
            return false;
        }
        Map<String, Object> args = Map.of();
        if (payloadJson != null && !payloadJson.isBlank()) {
            try {
                Map<String, Object> parsed = JsonLite.parseObject(payloadJson);
                if (parsed != null) {
                    args = Collections.unmodifiableMap(parsed);
                }
            } catch (Exception ignored) {
                args = Map.of();
            }
        }
        ActionContext ctx = new ActionContext(
                player,
                level,
                screen,
                blockPos == null ? BlockPos.ZERO : blockPos,
                act,
                args
        );
        ActionHandler exact = EXACT_HANDLERS.get(screen + "|" + act);
        if (exact != null) {
            exact.handle(ctx);
            return true;
        }
        ActionHandler fallback = SCREEN_FALLBACKS.get(screen);
        if (fallback != null) {
            fallback.handle(ctx);
            return true;
        }
        return false;
    }

    /** Builds a {@link ServiceViewContext} for the acting player on {@code target}. */
    public static ServiceViewContext buildViewContext(
            ServerPlayer player,
            ServiceTarget target,
            @Nullable UUID villageId,
            @Nullable Map<String, String> queryParams
    ) {
        MinecraftServer server = player.getServer();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(server);
        BankAccountManager bank = data.bank();
        bank.getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        AccountId activeAccount = bank.resolveSettlementAccount(player.getUUID()).toAccountId();
        long tick = server != null ? server.overworld().getGameTime() : 0L;
        return new ServiceViewContext(
                target,
                player.getUUID(),
                activeAccount,
                villageId,
                tick,
                queryParams == null ? Map.of() : queryParams
        );
    }

    /**
     * Renders the visible {@link CommercialServiceModule} list and active {@link ServicePanelView}
     * into an {@link S2CServiceSyncPacket}.
     */
    public static S2CServiceSyncPacket buildServiceSync(
            ServerPlayer player,
            ServiceTarget target,
            @Nullable String preferredServiceId,
            @Nullable UUID villageId,
            @Nullable Map<String, String> queryParams,
            Component feedback,
            boolean feedbackIsError
    ) {
        ServiceViewContext ctx = buildViewContext(player, target, villageId, queryParams);
        CommercialServiceRegistry registry = CommercialServiceRegistry.global();
        List<CommercialServiceModule> visible = registry.visibleServicesFor(ctx);

        List<S2CServiceSyncPacket.ServiceBrief> briefs = new ArrayList<>(visible.size());
        CommercialServiceModule selected = null;
        String wanted = preferredServiceId == null ? "" : preferredServiceId.trim().toLowerCase(Locale.ROOT);
        for (CommercialServiceModule mod : visible) {
            briefs.add(new S2CServiceSyncPacket.ServiceBrief(
                    mod.serviceId(),
                    mod.displayNameKey(),
                    mod.iconItemId()
            ));
            if (selected == null && !wanted.isEmpty()
                    && mod.serviceId().trim().toLowerCase(Locale.ROOT).equals(wanted)) {
                selected = mod;
            }
        }
        if (selected == null && !visible.isEmpty()) {
            selected = visible.get(0);
        }

        ServicePanelView view = null;
        String selectedId = "";
        if (selected != null) {
            selectedId = selected.serviceId();
            try {
                view = selected.renderView(ctx);
            } catch (Exception ex) {
                view = null;
                feedback = Component.translatable("status.mnera.service.failed");
                feedbackIsError = true;
            }
        }

        return new S2CServiceSyncPacket(
                target,
                briefs,
                selectedId,
                view,
                feedback == null ? Component.empty() : feedback,
                feedbackIsError
        );
    }

    /**
     * Executes a declarative {@link CommercialServiceModule} button action, handling handheld
     * terminal EU cost (exempt in Creative mode), ledger persistence, and view re-rendering.
     */
    public static S2CServiceSyncPacket executeServiceAction(
            ServerPlayer player,
            ServiceTarget target,
            String serviceId,
            String actionId,
            @Nullable Map<String, String> inputs,
            @Nullable UUID villageId,
            @Nullable ItemStack terminalStack
    ) {
        MinecraftServer server = player.getServer();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(server);
        BankAccountManager bank = data.bank();
        bank.getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        AccountId activeAccount = bank.resolveSettlementAccount(player.getUUID()).toAccountId();
        long tick = server != null ? server.overworld().getGameTime() : 0L;

        CommercialServiceRegistry registry = CommercialServiceRegistry.global();
        Optional<CommercialServiceModule> modOpt = registry.getById(serviceId);
        if (modOpt.isEmpty()) {
            return buildServiceSync(
                    player, target, serviceId, villageId, Map.of(),
                    Component.translatable("status.mnera.service.unknown", serviceId), true
            );
        }
        CommercialServiceModule mod = modOpt.get();

        // Charge handheld Communication Terminal EU (Creative players bypass energy consumption)
        if (target == ServiceTarget.COMM_TERMINAL && terminalStack != null && !terminalStack.isEmpty()) {
            int euCost = Math.max(0, mod.terminalActionCostEu(actionId));
            if (euCost > 0 && !CommTerminalItem.consumeEnergy(terminalStack, player, euCost)) {
                return buildServiceSync(
                        player, target, serviceId, villageId, Map.of(),
                        Component.translatable("status.mnera.terminal.low_power"), true
                );
            }
        }

        Map<String, String> safeInputs = inputs == null ? Map.of() : new LinkedHashMap<>(inputs);
        ServiceActionRequest req = new ServiceActionRequest(
                serviceId,
                actionId,
                target,
                player.getUUID(),
                activeAccount,
                villageId,
                tick,
                safeInputs
        );
        ServiceActionResult result;
        try {
            result = registry.dispatchAction(req);
        } catch (Exception ex) {
            result = ServiceActionResult.fail("status.mnera.service.failed");
        }

        if (result.success()) {
            data.syncMacroAccountTotals();
            data.setDirty();
        }

        Component feedback = formatResultMessage(result);
        return buildServiceSync(
                player,
                target,
                serviceId,
                villageId,
                Map.of(),
                feedback,
                !result.success()
        );
    }

    private static Component formatResultMessage(ServiceActionResult result) {
        if (result == null || result.messageKey().isBlank()) {
            return Component.empty();
        }
        Object[] args = result.messageArgs().toArray();
        return Component.translatable(result.messageKey(), args);
    }

    private static String exactKey(String screenType, String action) {
        String s = normalize(screenType);
        String a = normalize(action);
        if (s.isEmpty() || a.isEmpty()) {
            throw new IllegalArgumentException("screenType and action must not be blank");
        }
        return s + "|" + a;
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }
}
