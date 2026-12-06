package com.monetera.mnera.network;

import com.monetera.mnera.core.JsonLite;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Open, thread-safe server-side C2S GUI action registry replacing static monolithic {@code switch}
 * routing in {@link com.monetera.mnera.world.MneraWorldManager}.
 *
 * <p>Allows both built-in Monetera screens ({@code ATM}, {@code HUB}, {@code TERMINAL}, {@code MAYOR})
 * and third-party commercial extensions to register exact {@code (screenType, action)} handlers or
 * per-screen fallback dispatchers cleanly.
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

    /** Handler invoked on the server main thread when a matching {@link MneraActionPayload} arrives. */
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
        String key = exactKey(screenType, action);
        EXACT_HANDLERS.put(key, handler);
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
     * Dispatches an incoming {@link MneraActionPayload} to the matching exact handler or screen fallback.
     *
     * @return {@code true} if a handler was found and invoked
     */
    public static boolean dispatch(ServerPlayer player, ServerLevel level, MneraActionPayload payload) {
        if (player == null || level == null || payload == null) {
            return false;
        }
        String screen = normalize(payload.screenType());
        String action = normalize(payload.action());
        if (screen.isEmpty() || action.isEmpty()) {
            return false;
        }
        Map<String, Object> args = Map.of();
        if (payload.payloadJson() != null && !payload.payloadJson().isBlank()) {
            try {
                args = JsonLite.parseObject(payload.payloadJson());
            } catch (Exception ignored) {
                args = Map.of();
            }
        }
        ActionContext ctx = new ActionContext(player, level, screen, payload.blockPos(), action, args);
        ActionHandler exact = EXACT_HANDLERS.get(screen + "|" + action);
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
