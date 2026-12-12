package com.monetera.mnera.forge.compat;

import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.forge.block.AtmMachineBlockEntity;
import com.monetera.mnera.forge.block.CooperationHubBlockEntity;
import com.monetera.mnera.forge.block.MintMachineBlockEntity;
import com.monetera.mnera.forge.block.PrimitiveMintMachineBlockEntity;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraVillagerHelpers;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceArchetype;
import com.monetera.mnera.village.WorkplaceSize;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shared server-to-client NBT telemetry helper for Forge 1.19.2 WTHIT/HUD plugins with zero
 * compile-time dependency on optional HUD mods.
 */
public final class MneraProbeHelper {

    private static final String KEY_KIND = "mnera_kind";
    private static final String KEY_SKIP_EU = "mnera_skip_eu";
    private static final String KEY_EXT_LINES = "mnera_ext_lines";
    private static final String KIND_HUB = "hub";
    private static final String KIND_PRIMITIVE_MINT = "primitive_mint";
    private static final String KIND_MINT = "mint";
    private static final String KIND_ATM = "atm";
    private static final String KIND_MAYOR = "mayor";

    private MneraProbeHelper() {
    }

    /** Serializes live server-side telemetry for any Mnera machine or Cooperation Hub into {@code tag}. */
    public static void writeBlockData(CompoundTag tag, ServerLevel level, BlockEntity be) {
        if (tag == null || level == null || be == null) {
            return;
        }
        if (be instanceof CooperationHubBlockEntity hub) {
            UUID vid = hub.resolveVillageId();
            if (vid == null) {
                return;
            }
            MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
            Optional<VillageRecord> vOpt = data.getVillage(vid);
            if (vOpt.isEmpty()) {
                return;
            }
            VillageRecord v = vOpt.get();
            long sellCount = v.getActiveOrders().stream()
                    .filter(o -> o.side() == OrderSide.VILLAGE_SELLS && !o.isCompleted())
                    .count();
            long buyCount = v.getActiveOrders().stream()
                    .filter(o -> o.side() == OrderSide.VILLAGE_BUYS && !o.isCompleted())
                    .count();
            MacroEconomyEngine econ = data.economy();
            String regimeKey = switch (econ.getInflationState()) {
                case DEFLATION -> "gui.mnera.economy.deflation";
                case STABLE -> "gui.mnera.economy.stable";
                default -> "gui.mnera.economy.inflation";
            };
            tag.putString(KEY_KIND, KIND_HUB);
            tag.putString("mnera_village", v.getVillageName());
            tag.putInt("mnera_level", v.getLevel());
            tag.putInt("mnera_pop", v.getPopulation());
            tag.putLong("mnera_funds", v.getVillageBalance());
            tag.putInt("mnera_sells", (int) sellCount);
            tag.putInt("mnera_buys", (int) buyCount);
            tag.putDouble("mnera_cpi", econ.computeCpi());
            tag.putString("mnera_cpi_state", regimeKey);
            tag.putInt("mnera_in_used", v.getStorage().getUsedSlotCount(CooperationHubStorage.Zone.INBOUND));
            tag.putInt("mnera_out_used", v.getStorage().getUsedSlotCount(CooperationHubStorage.Zone.OUTBOUND));
            tag.putBoolean("mnera_chunk_loader", v.isChunkLoaderInstalled());

            MneraConfig cfg = MneraRuntimeData.config();
            VillageEmploymentStats emp = v.getEmploymentStats();
            int unempPct = emp.workforceCount() <= 0 ? 0 : (int) Math.round(emp.unemploymentRate() * 100.0);
            tag.putInt("mnera_unemp_pct", unempPct);
            tag.putInt("mnera_unemp_cnt", emp.unemployedCount());
            tag.putInt("mnera_workforce", emp.workforceCount());
            if (emp.isLowUnemploymentBonusActive(cfg)) {
                tag.putBoolean("mnera_emp_bonus", true);
                tag.putInt("mnera_qty_pct", (int) Math.round((emp.tradeQuantityMultiplier(cfg) - 1.0) * 100.0));
            }
            if (!v.getAidProjects().isEmpty()) {
                AidConstructionProject headAid = v.getAidProjects().get(0);
                for (AidConstructionProject candidate : v.getAidProjects()) {
                    if (candidate.status() == AidConstructionProject.Status.BUILDING) {
                        headAid = candidate;
                        break;
                    }
                }
                int progPct = MoneteraForgeWorldManager.resolveAidProgressPct(v, headAid);
                tag.putBoolean("mnera_aid_active", true);
                tag.putString("mnera_aid_prof", headAid.professionId() == null ? "" : headAid.professionId());
                tag.putString("mnera_aid_arch", headAid.archetype() == null ? "" : headAid.archetype().name());
                tag.putString("mnera_aid_fallback", headAid.displayNameFallback() == null ? "" : headAid.displayNameFallback());
                tag.putBoolean("mnera_aid_large", headAid.size() == WorkplaceSize.LARGE);
                tag.putString("mnera_aid_status", v.aidState(headAid));
                tag.putInt("mnera_aid_pct", progPct);
            }
        } else if (be instanceof PrimitiveMintMachineBlockEntity prim) {
            tag.putString(KEY_KIND, KIND_PRIMITIVE_MINT);
            tag.putInt("mnera_burn_sec", Math.max(0, prim.getBurnTicksRemaining() / 20));
            tag.putInt("mnera_progress", prim.getProgressPercent());
            tag.putBoolean("mnera_blocked_ind", prim.isBlockedByIndustrialTier());
        } else if (be instanceof MintMachineBlockEntity mint) {
            tag.putString(KEY_KIND, KIND_MINT);
            boolean skipEu = MheraBridge.isLoaded() && MheraBridge.isEuBuffer(be);
            tag.putBoolean(KEY_SKIP_EU, skipEu);
            tag.putInt("mnera_eu", (int) Math.round(mint.getStoredEu()));
            tag.putInt("mnera_max_eu", mint.getMaxCapacityEu());
            tag.putInt("mnera_progress", mint.getProgressPercent());
        } else if (be instanceof AtmMachineBlockEntity atm) {
            tag.putString(KEY_KIND, KIND_ATM);
            boolean skipEu = MheraBridge.isLoaded() && MheraBridge.isEuBuffer(be);
            tag.putBoolean(KEY_SKIP_EU, skipEu);
            tag.putInt("mnera_eu", (int) Math.round(atm.getStoredEu()));
            tag.putInt("mnera_max_eu", TriModePowerMath.ATM_BASE_CAPACITY_EU);
        }

        // Dynamic MneraTelemetryProvider & external addon HUD lines
        List<Component> dynamicLines = new ArrayList<>();
        if (be instanceof MneraTelemetryProvider provider) {
            provider.writeMneraTelemetryNbt(level, tag);
        }
        MneraTelemetryProvider.Registry.collectBlockTelemetry(level, be, dynamicLines);
        writeDynamicLines(tag, dynamicLines);
    }

    /** Reconstructs localized client-side HUD lines from {@link #writeBlockData} NBT. */
    public static List<Component> readBlockLines(CompoundTag tag) {
        if (tag == null) {
            return List.of();
        }
        String kind = tag.getString(KEY_KIND);
        List<Component> lines = new ArrayList<>();
        if (!kind.isEmpty()) {
            switch (kind) {
            case KIND_HUB -> {
                lines.add(Component.translatable("hud.mnera.hub.village", tag.getString("mnera_village")));
                lines.add(Component.translatable("hud.mnera.hub.level_pop", tag.getInt("mnera_level"), tag.getInt("mnera_pop")));
                lines.add(Component.translatable("hud.mnera.hub.funds", tag.getLong("mnera_funds")));
                lines.add(Component.translatable("hud.mnera.hub.orders", tag.getInt("mnera_sells"), tag.getInt("mnera_buys")));
                lines.add(Component.translatable("hud.mnera.hub.warehouse", tag.getInt("mnera_in_used"), tag.getInt("mnera_out_used")));
                String stateKey = tag.getString("mnera_cpi_state");
                if (stateKey.isEmpty()) {
                    stateKey = "gui.mnera.economy.stable";
                }
                lines.add(Component.translatable(
                        "hud.mnera.hub.cpi",
                        String.format(Locale.ROOT, "%.2f", tag.getDouble("mnera_cpi")),
                        Component.translatable(stateKey)
                ));
                lines.add(Component.translatable(
                        "hud.mnera.hub.unemployment",
                        tag.getInt("mnera_unemp_pct"),
                        tag.getInt("mnera_unemp_cnt"),
                        tag.getInt("mnera_workforce")
                ));
                if (tag.getBoolean("mnera_emp_bonus")) {
                    lines.add(Component.translatable(
                            "hud.mnera.hub.employment_bonus",
                            tag.getInt("mnera_qty_pct")
                    ));
                }
                if (tag.getBoolean("mnera_chunk_loader")) {
                    lines.add(Component.translatable("gui.mnera.hub.chunk_loader.active"));
                }
                if (tag.getBoolean("mnera_aid_active")) {
                    WorkplaceArchetype arch = parseArchetype(tag.getString("mnera_aid_arch"));
                    WorkplaceSize size = tag.getBoolean("mnera_aid_large") ? WorkplaceSize.LARGE : WorkplaceSize.SMALL;
                    Component wpName = MneraVillagerHelpers.workplaceDisplayComponent(
                            tag.getString("mnera_aid_prof"),
                            arch,
                            tag.getString("mnera_aid_fallback"),
                            size
                    );
                    AidConstructionProject.Status st = parseAidStatus(tag.getString("mnera_aid_status"));
                    Component statusComp = "BLOCKED".equals(tag.getString("mnera_aid_status"))
                            ? Component.translatable("gui.mnera.aid.status.blocked")
                            : MneraVillagerHelpers.aidStatusComponent(st, tag.getInt("mnera_aid_pct"));
                    lines.add(Component.translatable("hud.mnera.hub.aid_active", wpName, statusComp));
                }
            }
            case KIND_PRIMITIVE_MINT -> {
                lines.add(Component.translatable("hud.mnera.primitive_mint.scope"));
                lines.add(Component.translatable("hud.mnera.primitive_mint.fuel", tag.getInt("mnera_burn_sec")));
                lines.add(Component.translatable("hud.mnera.primitive_mint.progress", tag.getInt("mnera_progress")));
                if (tag.getBoolean("mnera_blocked_ind")) {
                    lines.add(Component.translatable("gui.mnera.primitive_mint.requires_industrial"));
                }
            }
            case KIND_MINT -> {
                if (!tag.getBoolean(KEY_SKIP_EU)) {
                    int eu = tag.getInt("mnera_eu");
                    int maxEu = tag.getInt("mnera_max_eu");
                    lines.add(Component.translatable("hud.mnera.mint.power", eu, maxEu, (long) eu * TriModePowerMath.EU_TO_FE_RATIO));
                }
                lines.add(Component.translatable("hud.mnera.mint.progress", tag.getInt("mnera_progress")));
            }
            case KIND_ATM -> {
                lines.add(Component.translatable("hud.mnera.atm.ready"));
                if (!tag.getBoolean(KEY_SKIP_EU)) {
                    lines.add(Component.translatable("hud.mnera.atm.power", tag.getInt("mnera_eu"), tag.getInt("mnera_max_eu")));
                }
            }
            default -> {
            }
            }
        }
        readDynamicLines(tag, lines);
        return lines;
    }

    /** Serializes Village Mayor and external addon entity telemetry into {@code tag}. */
    public static void writeEntityData(CompoundTag tag, ServerLevel level, Entity entity) {
        if (tag == null || level == null || entity == null) {
            return;
        }
        if (entity instanceof Villager villager) {
            CompoundTag pdata = villager.getPersistentData();
            if (pdata.getBoolean(MoneteraForgeWorldManager.TAG_MAYOR)) {
                tag.putString(KEY_KIND, KIND_MAYOR);
                if (pdata.contains(MoneteraForgeWorldManager.TAG_VILLAGE_ID)) {
                    try {
                        UUID vid = UUID.fromString(pdata.getString(MoneteraForgeWorldManager.TAG_VILLAGE_ID));
                        MoneteraForgeSavedData.get(level).getVillage(vid).ifPresent(v -> {
                            tag.putBoolean("mnera_has_village", true);
                            tag.putBoolean("mnera_partnered", v.isPartnered());
                            tag.putInt("mnera_level", v.getLevel());
                            tag.putLong("mnera_funds", v.getVillageBalance());
                            VillageEmploymentStats emp = v.getEmploymentStats();
                            int unempPct = emp.workforceCount() <= 0 ? 0 : (int) Math.round(emp.unemploymentRate() * 100.0);
                            tag.putInt("mnera_unemp_pct", unempPct);
                            tag.putInt("mnera_unemp_cnt", emp.unemployedCount());
                            tag.putInt("mnera_workforce", emp.workforceCount());
                        });
                    } catch (IllegalArgumentException ignored) {
                        // Ignore malformed UUID
                    }
                }
            }
        }
        List<Component> dynamicLines = new ArrayList<>();
        MneraTelemetryProvider.Registry.collectEntityTelemetry(level, entity, dynamicLines);
        writeDynamicLines(tag, dynamicLines);
    }

    /** Reconstructs localized client-side HUD lines for a Village Mayor or addon entity. */
    public static List<Component> readEntityLines(CompoundTag tag) {
        if (tag == null) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>(4);
        if (KIND_MAYOR.equals(tag.getString(KEY_KIND))) {
            if (!tag.getBoolean("mnera_has_village")) {
                lines.add(Component.translatable("hud.mnera.mayor.unpartnered"));
            } else {
                if (tag.getBoolean("mnera_partnered")) {
                    lines.add(Component.translatable("hud.mnera.mayor.partnered", tag.getInt("mnera_level")));
                    lines.add(Component.translatable("hud.mnera.hub.funds", tag.getLong("mnera_funds")));
                } else {
                    lines.add(Component.translatable("hud.mnera.mayor.unpartnered"));
                }
                lines.add(Component.translatable(
                        "hud.mnera.mayor.unemployment",
                        tag.getInt("mnera_unemp_pct"),
                        tag.getInt("mnera_unemp_cnt"),
                        tag.getInt("mnera_workforce")
                ));
            }
        }
        readDynamicLines(tag, lines);
        return lines;
    }

    private static void writeDynamicLines(CompoundTag tag, List<Component> dynamicLines) {
        if (dynamicLines.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        for (Component c : dynamicLines) {
            if (c != null) {
                list.add(StringTag.valueOf(Component.Serializer.toJson(c)));
            }
        }
        if (!list.isEmpty()) {
            tag.put(KEY_EXT_LINES, list);
        }
    }

    private static void readDynamicLines(CompoundTag tag, List<Component> out) {
        if (!tag.contains(KEY_EXT_LINES, Tag.TAG_LIST)) {
            return;
        }
        ListTag list = tag.getList(KEY_EXT_LINES, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            try {
                Component parsed = Component.Serializer.fromJson(list.getString(i));
                if (parsed != null) {
                    out.add(parsed);
                }
            } catch (Exception ignored) {
                // Ignore malformed serialized component
            }
        }
    }

    private static WorkplaceArchetype parseArchetype(String raw) {
        if (raw == null || raw.isBlank()) {
            return WorkplaceArchetype.GENERIC;
        }
        try {
            return WorkplaceArchetype.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return WorkplaceArchetype.GENERIC;
        }
    }

    private static AidConstructionProject.Status parseAidStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return AidConstructionProject.Status.COLLECTING;
        }
        try {
            return AidConstructionProject.Status.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return AidConstructionProject.Status.COLLECTING;
        }
    }
}
