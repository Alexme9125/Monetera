package com.monetera.mnera.item;

import com.monetera.mnera.MneraRegistries;

import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.menu.CommTerminalMenu;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Commerce Communication Terminal ({@code mnera:comm_terminal}):
 * rechargeable electric handheld (80,000 FE) that binds up to 16 villages
 * and provides remote banking, trade, CPI analytics, and upgrade/expansion control across
 * unloaded chunks.
 */
public final class CommTerminalItem extends CommTerminalItemBase {
    // Carried on the stack so ItemAccess exchanges roll the budget back with the FE balance.
    private static final String INPUT_TICK = "mnera_input_tick";
    private static final String INPUT_USED = "mnera_input_fe";
    private static final long SESSION = java.util.concurrent.ThreadLocalRandom.current().nextLong();


    private static final String KEY_BOUND_LIST = "bound_villages";
    private static final String KEY_UUID = "id";
    private static final String KEY_NAME = "name";
    private static final String KEY_SELECTED = "selected_village";

    public CommTerminalItem(Properties properties) {
        super(properties.stacksTo(1), List.of());
    }

    /** Returns stored energy in canonical FE ({@code 0..80000}). */
    public static int getEnergyFe(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        long raw = stack.getOrDefault(MneraRegistries.FE.get(), 0L);
        return (int) Math.max(0L, Math.min(raw, TriModePowerMath.TERMINAL_MAX_CAPACITY_FE));
    }

    /** Writes stored energy in canonical FE (clamped to {@code 0..80000}). */
    public static void setEnergyFe(ItemStack stack, int energyFe) {
        int clamped = Mth.clamp(energyFe, 0, TriModePowerMath.TERMINAL_MAX_CAPACITY_FE);
        stack.set(MneraRegistries.FE.get(), (long) clamped);
        MneraNative.syncTerminalChargeVisual(stack, clamped > 0);
    }

    /** Charges this terminal by up to {@code offeredFe} FE, returning the accepted FE amount. */
    public static int chargeFe(ItemStack stack, int offeredFe) {
        return receiveFe(stack, offeredFe, false);
    }

    /** Shares this stack's tick limit between machine charging and the platform capability. */
    public static int receiveFe(ItemStack stack, int offeredFe, boolean simulate) {
        if (stack == null || stack.getCount() != 1 || !(stack.getItem() instanceof CommTerminalItem) || offeredFe <= 0) {
            return 0;
        }
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null && !simulate) {
            return 0;
        }
        long now = server == null ? 0L : SESSION + server.getTickCount();
        int stored = getEnergyFe(stack);
        int rate = TriModePowerMath.TERMINAL_CHARGE_RATE_FE_PER_TICK;
        CompoundTag tag = MneraNbt.copyStackTag(stack);
        int used = MneraNbt.getLong(tag, INPUT_TICK, Long.MIN_VALUE) == now
                ? Math.max(0, MneraNbt.getInt(tag, INPUT_USED, 0)) : 0;
        int accepted = (int) Math.min(offeredFe, Math.min(Math.max(0, rate - used), TriModePowerMath.TERMINAL_MAX_CAPACITY_FE - stored));
        if (accepted > 0 && !simulate) {
            setEnergyFe(stack, stored + accepted);
            MneraNbt.updateStackTag(stack, data -> {
                data.putLong(INPUT_TICK, now);
                data.putInt(INPUT_USED, used + accepted);
            });
        }
        return accepted;
    }

    /** Consumes {@code action}'s FE cost if sufficient energy is present (free in Creative mode). */
    public static boolean consumeActionFe(ItemStack stack, Player player, TriModePowerMath.TerminalAction action) {
        if (player != null && player.isCreative()) {
            return true;
        }
        int current = getEnergyFe(stack);
        long remaining = TriModePowerMath.consumeTerminalAction(current, action);
        if (remaining < 0L) {
            return false;
        }
        setEnergyFe(stack, (int) remaining);
        return true;
    }

    /** Consumes an explicit FE cost (e.g. from a {@link com.monetera.mnera.api.service.CommercialServiceModule}). */
    public static boolean consumeCustomFe(ItemStack stack, Player player, int costFe) {
        if (costFe <= 0 || (player != null && player.isCreative())) {
            return true;
        }
        int current = getEnergyFe(stack);
        if (current < costFe) {
            return false;
        }
        setEnergyFe(stack, current - costFe);
        return true;
    }

    /** Returns an ordered map of {@code villageId -> cachedVillageName} bound to this terminal. */
    public static Map<UUID, String> getBoundVillages(ItemStack stack) {
        Map<UUID, String> map = new LinkedHashMap<>();
        CompoundTag tag = MneraNbt.copyStackTag(stack);
        for (CompoundTag entry : MneraNbt.getCompoundList(tag, KEY_BOUND_LIST)) {
            String rawId = MneraNbt.getString(entry, KEY_UUID, "");
            String name = MneraNbt.getString(entry, KEY_NAME, "");
            try {
                if (!rawId.isBlank()) {
                    map.put(UUID.fromString(rawId), name);
                }
            } catch (IllegalArgumentException ignored) {
                // Skip invalid entry
            }
        }
        return map;
    }

    /** Returns ordered list of bound village UUIDs. */
    public static List<UUID> getBoundVillageIds(ItemStack stack) {
        return new ArrayList<>(getBoundVillages(stack).keySet());
    }

    /** Saves the bound village map back onto the item stack. */
    private static void saveBoundVillages(ItemStack stack, Map<UUID, String> villages) {
        MneraNbt.updateStackTag(stack, tag -> {
            ListTag list = new ListTag();
            for (Map.Entry<UUID, String> e : villages.entrySet()) {
                CompoundTag item = new CompoundTag();
                item.putString(KEY_UUID, e.getKey().toString());
                item.putString(KEY_NAME, e.getValue() == null ? "" : e.getValue());
                list.add(item);
            }
            tag.put(KEY_BOUND_LIST, list);
        });
    }

    /**
     * Binds or unbinds {@code villageId} on this terminal.
     *
     * @return {@code 1} if bound, {@code -1} if unbound, {@code 0} if max limit reached
     */
    public static int toggleBindVillage(ItemStack stack, UUID villageId, String villageName) {
        if (stack == null || stack.isEmpty() || villageId == null) {
            return 0;
        }
        Map<UUID, String> bound = getBoundVillages(stack);
        if (bound.containsKey(villageId)) {
            bound.remove(villageId);
            saveBoundVillages(stack, bound);
            return -1;
        }
        int max = MneraDataLoader.config().terminalMaxBoundVillages();
        if (bound.size() >= max) {
            return 0;
        }
        bound.put(villageId, villageName == null ? "" : villageName);
        saveBoundVillages(stack, bound);
        setSelectedVillage(stack, villageId);
        return 1;
    }

    /** Explicitly removes {@code villageId} from this terminal's bound list. */
    public static boolean unbindVillage(ItemStack stack, UUID villageId) {
        Map<UUID, String> bound = getBoundVillages(stack);
        if (bound.remove(villageId) != null) {
            saveBoundVillages(stack, bound);
            return true;
        }
        return false;
    }

    /** Updates cached village display names on this terminal. */
    public static void refreshBoundVillageName(ItemStack stack, UUID villageId, String villageName) {
        Map<UUID, String> bound = getBoundVillages(stack);
        if (bound.containsKey(villageId)) {
            bound.put(villageId, villageName == null ? "" : villageName);
            saveBoundVillages(stack, bound);
        }
    }

    /** Returns the currently selected village UUID, or the first bound village if unset. */
    public static UUID getSelectedVillage(ItemStack stack) {
        CompoundTag tag = MneraNbt.copyStackTag(stack);
        String raw = MneraNbt.getString(tag, KEY_SELECTED, "");
        Map<UUID, String> bound = getBoundVillages(stack);
        if (!raw.isBlank()) {
            try {
                UUID id = UUID.fromString(raw);
                if (bound.containsKey(id)) {
                    return id;
                }
            } catch (IllegalArgumentException ignored) {
                // Fall through
            }
        }
        return bound.isEmpty() ? null : bound.keySet().iterator().next();
    }

    /** Stores the active selected village UUID on the terminal stack. */
    public static void setSelectedVillage(ItemStack stack, UUID villageId) {
        MneraNbt.updateStackTag(stack, tag -> {
            if (villageId == null) {
                tag.remove(KEY_SELECTED);
            } else {
                tag.putString(KEY_SELECTED, villageId.toString());
            }
        });
    }

    /**
     * Intercepts Sneak+Right-Click on a {@link CooperationHubBlockEntity} before block/item
     * fallback dispatch so binding works even with items in both hands and never falls through
     * to opening an unbound terminal or double-toggling the hub.
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player != null && player.isShiftKeyDown()
                && level.getBlockEntity(context.getClickedPos()) instanceof CooperationHubBlockEntity hub) {
            if (MneraNative.isClientSide(level)) {
                return InteractionResult.SUCCESS;
            }
            if (level instanceof ServerLevel serverLevel) {
                bindTerminalToHub(serverLevel, player, stack, hub);
            }
            return InteractionResult.CONSUME;
        }
        return super.onItemUseFirst(stack, context);
    }

    /** Toggles binding between {@code stack} and {@code hub}'s village, sending localized feedback. */
    public static void bindTerminalToHub(
            ServerLevel serverLevel,
            Player player,
            ItemStack stack,
            CooperationHubBlockEntity hub
    ) {
        VillageRecord village = hub.resolveVillage(serverLevel);
        if (village == null) {
            return;
        }
        if (player instanceof ServerPlayer sp
                && !MneraWorldManager.canAccessVillage(sp, MneraWorldManager.getData(serverLevel), village)) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.hub.not_owner").withStyle(ChatFormatting.RED)
            );
            return;
        }
        int result = toggleBindVillage(stack, village.getVillageId(), village.getVillageName());
        if (result > 0) {
            int count = getBoundVillages(stack).size();
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.terminal.bound", village.getVillageName(), count)
                            .withStyle(ChatFormatting.GREEN)
            );
        } else if (result < 0) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.terminal.unbound", village.getVillageName())
                            .withStyle(ChatFormatting.YELLOW)
            );
        } else {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.terminal.max_bound")
                            .withStyle(ChatFormatting.RED)
            );
        }
    }

    @Override
    protected boolean handleUseTerminal(Level level, Player player, InteractionHand hand, ItemStack stack) {
        if (MneraNative.isClientSide(level)) {
            return true;
        }
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
            return false;
        }
        if (!consumeActionFe(stack, player, TriModePowerMath.TerminalAction.OPEN_REMOTE_UI)) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.terminal.low_power").withStyle(ChatFormatting.RED)
            );
            return true;
        }
        boolean offhand = hand == InteractionHand.OFF_HAND;
        serverPlayer.openMenu(
                new SimpleMenuProvider(
                        (syncId, inv, p) -> new CommTerminalMenu(syncId, inv, offhand),
                        Component.translatable("container.mnera.comm_terminal")
                ),
                buf -> buf.writeBoolean(offhand)
        );
        MneraWorldManager.sendTerminalSync(serverPlayer, serverLevel, stack);
        return true;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int fe = getEnergyFe(stack);
        return Math.round(13.0F * fe / (float) TriModePowerMath.TERMINAL_MAX_CAPACITY_FE);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float ratio = getEnergyFe(stack) / (float) TriModePowerMath.TERMINAL_MAX_CAPACITY_FE;
        if (ratio <= 0.15F) {
            return 0xE03B3B;
        }
        if (ratio <= 0.50F) {
            return 0xE6B422;
        }
        return 0x3BD16F;
    }

    @Override
    protected void addDynamicTooltips(ItemStack stack, Consumer<Component> adder) {
        int fe = getEnergyFe(stack);
        int maxFe = TriModePowerMath.TERMINAL_MAX_CAPACITY_FE;
        adder.accept(Component.translatable("tooltip.mnera.comm_terminal.energy", fe, maxFe)
                .withStyle(fe > 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
        int boundCount = getBoundVillages(stack).size();
        adder.accept(Component.translatable("tooltip.mnera.comm_terminal.bound", boundCount)
                .withStyle(ChatFormatting.YELLOW));
        if (fe < TriModePowerMath.TERMINAL_COST_OPEN_FE) {
            adder.accept(Component.translatable("tooltip.mnera.comm_terminal.low_power")
                    .withStyle(ChatFormatting.RED));
        }
    }
}
