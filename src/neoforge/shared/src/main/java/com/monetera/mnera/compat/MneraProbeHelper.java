package com.monetera.mnera.compat;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.blockentity.AtmMachineBlockEntity;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.blockentity.MintMachineBlockEntity;
import com.monetera.mnera.blockentity.PrimitiveMintMachineBlockEntity;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.CivicProject;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceArchetype;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import com.monetera.mnera.world.MoneteraSavedData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shared server-to-client NBT telemetry helper for NeoForge WTHIT/HUD plugins across
 * 1.21.1, 26.1.2, and 26.2 with zero compile-time dependency on optional HUD mods.
 */
public final class MneraProbeHelper {

    private static final String KEY_KIND = "mnera_kind";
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
            VillageRecord v = hub.resolveVillage(level);
            if (v == null) {
                return;
            }
            MoneteraSavedData data = MneraWorldManager.getData(level);
            long sells = v.getActiveOrders().stream()
                    .filter(o -> o.side() == OrderSide.VILLAGE_SELLS && !o.isCompleted())
                    .count();
            long buys = v.getActiveOrders().stream()
                    .filter(o -> o.side() == OrderSide.VILLAGE_BUYS && !o.isCompleted())
                    .count();
            MacroEconomyEngine econ = data.economy();
            double cpi = econ.computeCpi();
            String stateKey = switch (econ.getInflationState()) {
                case DEFLATION -> "gui.mnera.economy.deflation";
                case STABLE -> "gui.mnera.economy.stable";
                default -> "gui.mnera.economy.inflation";
            };
            tag.putString(KEY_KIND, KIND_HUB);
            tag.putString("mnera_village", v.getVillageName());
            tag.putInt("mnera_level", v.getLevel());
            tag.putInt("mnera_pop", v.getPopulation());
            tag.putLong("mnera_funds", v.getVillageBalance());
            tag.putInt("mnera_sells", (int) sells);
            tag.putInt("mnera_buys", (int) buys);
            tag.putDouble("mnera_cpi", cpi);
            tag.putString("mnera_cpi_state", stateKey);
            tag.putInt("mnera_in_used", v.getStorage().getUsedSlotCount(CooperationHubStorage.Zone.INBOUND));
            tag.putInt("mnera_out_used", v.getStorage().getUsedSlotCount(CooperationHubStorage.Zone.OUTBOUND));
            tag.putBoolean("mnera_chunk_loader", hub.isChunkLoaderActive());

            VillageEmploymentStats es = v.getEmploymentStats();
            MneraConfig cfg = MneraDataLoader.config();
            int unempPct = es.workforceCount() <= 0 ? 0 : (int) Math.round(es.unemploymentRate() * 100.0);
            tag.putInt("mnera_unemp_pct", unempPct);
            tag.putInt("mnera_unemp_cnt", es.unemployedCount());
            tag.putInt("mnera_workforce", es.workforceCount());
            if (es.isLowUnemploymentBonusActive(cfg)) {
                tag.putBoolean("mnera_emp_bonus", true);
                tag.putInt("mnera_qty_pct", (int) Math.round((es.tradeQuantityMultiplier(cfg) - 1.0) * 100.0));
            }
            if (!v.getAidProjects().isEmpty()) {
                AidConstructionProject head = v.getAidProjects().get(0);
                for (AidConstructionProject candidate : v.getAidProjects()) {
                    if (candidate.status() == AidConstructionProject.Status.BUILDING) {
                        head = candidate;
                        break;
                    }
                }
                final AidConstructionProject activeAid = head;
                tag.putBoolean("mnera_aid_active", true);
                String archKey = (activeAid.archetype() != null && activeAid.archetype() != WorkplaceArchetype.GENERIC)
                        ? activeAid.archetype().langKey()
                        : "";
                if (CivicProject.isCivic(activeAid.professionId())) archKey = CivicProject.langKey(activeAid.professionId());
                tag.putString("mnera_aid_arch_key", archKey);
                tag.putString("mnera_aid_fallback", activeAid.displayNameFallback() == null ? "" : activeAid.displayNameFallback());
                tag.putBoolean("mnera_aid_large", activeAid.size() == WorkplaceSize.LARGE);
                tag.putString("mnera_aid_status", v.aidState(activeAid));
                int aidPct = switch (activeAid.status()) {
                    case COLLECTING -> (int) Math.round(activeAid.completionRatio() * 100.0);
                    case BUILDING -> v.getConstructionQueue().stream()
                            .filter(j -> activeAid.plannedJobId().equals(j.getJobId()))
                            .findFirst()
                            .map(j -> (int) Math.round(j.getProgressRatio() * 100.0))
                            .orElse(0);
                    default -> 0;
                };
                tag.putInt("mnera_aid_pct", Math.max(0, Math.min(100, aidPct)));
            }
        } else if (be instanceof PrimitiveMintMachineBlockEntity prim) {
            int burnSec = (prim.burnTimeRemaining() + 19) / 20;
            int pct = prim.maxProgress() > 0
                    ? Math.min(100, (int) Math.round(100.0 * prim.progress() / prim.maxProgress()))
                    : 0;
            tag.putString(KEY_KIND, KIND_PRIMITIVE_MINT);
            tag.putInt("mnera_burn_sec", Math.max(0, burnSec));
            tag.putInt("mnera_progress", pct);
            tag.putBoolean("mnera_blocked_ind", prim.isBlockedByIndustrialTier());
        } else if (be instanceof MintMachineBlockEntity mint) {
            int eu = (int) Math.floor(mint.storedEu());
            int maxEu = (int) mint.maxCapacityEu();
            int pct = mint.maxProgress() > 0
                    ? Math.min(100, (int) Math.round(100.0 * mint.progress() / mint.maxProgress()))
                    : 0;
            tag.putString(KEY_KIND, KIND_MINT);
            tag.putInt("mnera_eu", eu);
            tag.putInt("mnera_max_eu", maxEu);
            tag.putInt("mnera_progress", pct);
            if (MheraSoftBridge.isEuBufferBlockEntity(be)) {
                tag.putBoolean("mnera_hide_eu", true);
            }
        } else if (be instanceof AtmMachineBlockEntity atm) {
            tag.putString(KEY_KIND, KIND_ATM);
            tag.putInt("mnera_eu", (int) Math.floor(atm.storedEu()));
            tag.putInt("mnera_max_eu", (int) atm.maxCapacityEu());
            if (MheraSoftBridge.isEuBufferBlockEntity(be)) {
                tag.putBoolean("mnera_hide_eu", true);
            }
        }

        List<Component> extra = MneraTelemetryProvider.Registry.collectBlockLines(level, be.getBlockPos(), be);
        writeExtraLines(tag, extra);
    }

    /** Reconstructs localized client-side HUD lines from {@link #writeBlockData} NBT. */
    public static List<Component> readBlockLines(CompoundTag tag) {
        if (tag == null) {
            return List.of();
        }
        String kind = MneraNbt.getString(tag, KEY_KIND, "");
        List<Component> lines = new ArrayList<>();
        if (!kind.isEmpty()) {
            switch (kind) {
            case KIND_HUB -> {
                lines.add(Component.translatable("hud.mnera.hub.village", MneraNbt.getString(tag, "mnera_village", "")));
                lines.add(Component.translatable(
                        "hud.mnera.hub.level_pop",
                        MneraNbt.getInt(tag, "mnera_level", 1),
                        MneraNbt.getInt(tag, "mnera_pop", 0)
                ));
                lines.add(Component.translatable("hud.mnera.hub.funds", MneraNbt.getLong(tag, "mnera_funds", 0L)));
                lines.add(Component.translatable(
                        "hud.mnera.hub.orders",
                        MneraNbt.getInt(tag, "mnera_sells", 0),
                        MneraNbt.getInt(tag, "mnera_buys", 0)
                ));
                lines.add(Component.translatable(
                        "hud.mnera.hub.warehouse",
                        MneraNbt.getInt(tag, "mnera_in_used", 0),
                        MneraNbt.getInt(tag, "mnera_out_used", 0)
                ));
                lines.add(Component.translatable(
                        "hud.mnera.hub.cpi",
                        String.format(Locale.ROOT, "%.2f", MneraNbt.getDouble(tag, "mnera_cpi", 1.0)),
                        Component.translatable(MneraNbt.getString(tag, "mnera_cpi_state", "gui.mnera.economy.stable"))
                ));
                lines.add(Component.translatable(
                        "hud.mnera.hub.unemployment",
                        MneraNbt.getInt(tag, "mnera_unemp_pct", 0),
                        MneraNbt.getInt(tag, "mnera_unemp_cnt", 0),
                        MneraNbt.getInt(tag, "mnera_workforce", 0)
                ));
                if (MneraNbt.getBoolean(tag, "mnera_emp_bonus", false)) {
                    lines.add(Component.translatable(
                            "hud.mnera.hub.employment_bonus",
                            MneraNbt.getInt(tag, "mnera_qty_pct", 0)
                    ));
                }
                if (MneraNbt.getBoolean(tag, "mnera_chunk_loader", false)) {
                    lines.add(Component.translatable("gui.mnera.hub.chunk_loader.active"));
                }
                if (MneraNbt.getBoolean(tag, "mnera_aid_active", false)) {
                    lines.add(Component.translatable(
                            "hud.mnera.hub.aid_active",
                            buildAidWorkplaceComponent(tag),
                            buildAidStatusComponent(tag)
                    ));
                }
            }
            case KIND_PRIMITIVE_MINT -> {
                lines.add(Component.translatable("hud.mnera.primitive_mint.scope"));
                lines.add(Component.translatable("hud.mnera.primitive_mint.fuel", MneraNbt.getInt(tag, "mnera_burn_sec", 0)));
                lines.add(Component.translatable("hud.mnera.primitive_mint.progress", MneraNbt.getInt(tag, "mnera_progress", 0)));
                if (MneraNbt.getBoolean(tag, "mnera_blocked_ind", false)) {
                    lines.add(Component.translatable("gui.mnera.primitive_mint.requires_industrial"));
                }
            }
            case KIND_MINT -> {
                if (!MneraNbt.getBoolean(tag, "mnera_hide_eu", false)) {
                    int eu = MneraNbt.getInt(tag, "mnera_eu", 0);
                    int maxEu = MneraNbt.getInt(tag, "mnera_max_eu", 0);
                    lines.add(Component.translatable("hud.mnera.mint.power", eu, maxEu, TriModePowerMath.euToFe(eu)));
                }
                lines.add(Component.translatable("hud.mnera.mint.progress", MneraNbt.getInt(tag, "mnera_progress", 0)));
            }
            case KIND_ATM -> {
                lines.add(Component.translatable("hud.mnera.atm.ready"));
                if (!MneraNbt.getBoolean(tag, "mnera_hide_eu", false)) {
                    lines.add(Component.translatable(
                            "hud.mnera.atm.power",
                            MneraNbt.getInt(tag, "mnera_eu", 0),
                            MneraNbt.getInt(tag, "mnera_max_eu", 0)
                    ));
                }
            }
            default -> {
            }
            }
        }
        readExtraLines(tag, lines);
        return lines;
    }

    /** Serializes Village Mayor telemetry into {@code tag} when {@code entity} is a Mnera Mayor. */
    public static void writeEntityData(CompoundTag tag, ServerLevel level, Entity entity) {
        if (tag == null || level == null || entity == null) {
            return;
        }
        if (MneraNbt.getBoolean(entity.getPersistentData(), MneraConstants.TAG_MAYOR, false)) {
            tag.putString(KEY_KIND, KIND_MAYOR);
            String vidStr = MneraNbt.getString(entity.getPersistentData(), MneraConstants.TAG_MAYOR_VILLAGE_ID, "");
            if (!vidStr.isBlank()) {
                try {
                    UUID vid = UUID.fromString(vidStr);
                    VillageRecord v = MneraWorldManager.getData(level).getVillage(vid).orElse(null);
                    if (v != null) {
                        tag.putBoolean("mnera_has_village", true);
                        tag.putBoolean("mnera_partnered", v.isPartnered());
                        tag.putInt("mnera_level", v.getLevel());
                        tag.putLong("mnera_funds", v.getVillageBalance());
                        VillageEmploymentStats es = v.getEmploymentStats();
                        int unempPct = es.workforceCount() <= 0 ? 0 : (int) Math.round(es.unemploymentRate() * 100.0);
                        tag.putInt("mnera_unemp_pct", unempPct);
                        tag.putInt("mnera_unemp_cnt", es.unemployedCount());
                        tag.putInt("mnera_workforce", es.workforceCount());
                    }
                } catch (IllegalArgumentException ignored) {
                    // Fall through to unpartnered mayor marker
                }
            }
        }
        writeExtraLines(tag, MneraTelemetryProvider.Registry.collectEntityLines(level, entity));
    }

    /** Reconstructs localized client-side HUD lines for a Village Mayor entity or custom telemetry entity. */
    public static List<Component> readEntityLines(CompoundTag tag) {
        if (tag == null) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>(4);
        if (KIND_MAYOR.equals(MneraNbt.getString(tag, KEY_KIND, ""))) {
            if (!MneraNbt.getBoolean(tag, "mnera_has_village", false)) {
                lines.add(Component.translatable("hud.mnera.mayor.unpartnered"));
            } else {
                if (MneraNbt.getBoolean(tag, "mnera_partnered", false)) {
                    lines.add(Component.translatable("hud.mnera.mayor.partnered", MneraNbt.getInt(tag, "mnera_level", 1)));
                    lines.add(Component.translatable("hud.mnera.hub.funds", MneraNbt.getLong(tag, "mnera_funds", 0L)));
                } else {
                    lines.add(Component.translatable("hud.mnera.mayor.unpartnered"));
                }
                lines.add(Component.translatable(
                        "hud.mnera.mayor.unemployment",
                        MneraNbt.getInt(tag, "mnera_unemp_pct", 0),
                        MneraNbt.getInt(tag, "mnera_unemp_cnt", 0),
                        MneraNbt.getInt(tag, "mnera_workforce", 0)
                ));
            }
        }
        readExtraLines(tag, lines);
        return lines;
    }

    private static void writeExtraLines(CompoundTag tag, List<Component> extra) {
        if (extra == null || extra.isEmpty()) {
            return;
        }
        List<String> texts = new ArrayList<>(extra.size());
        for (Component c : extra) {
            if (c != null) {
                texts.add(c.getString());
            }
        }
        if (!texts.isEmpty()) {
            tag.putString("mnera_ext_lines", JsonLite.toJson(texts));
        }
    }

    private static void readExtraLines(CompoundTag tag, List<Component> target) {
        String raw = MneraNbt.getString(tag, "mnera_ext_lines", "");
        if (raw.isBlank()) {
            return;
        }
        try {
            List<Object> arr = JsonLite.asArray(JsonLite.parse(raw));
            if (arr != null) {
                for (Object elem : arr) {
                    if (elem instanceof String s && !s.isBlank()) {
                        target.add(Component.literal(s));
                    }
                }
            }
        } catch (Exception ignored) {
            // Skip malformed extra telemetry
        }
    }

    private static Component buildAidWorkplaceComponent(CompoundTag tag) {
        String archKey = MneraNbt.getString(tag, "mnera_aid_arch_key", "");
        String fallback = MneraNbt.getString(tag, "mnera_aid_fallback", "");
        MutableComponent profComp;
        if (!archKey.isBlank()) {
            profComp = Component.translatable(archKey);
        } else if (!fallback.isBlank()) {
            profComp = Component.literal(fallback);
        } else {
            profComp = Component.translatable(WorkplaceArchetype.GENERIC.langKey());
        }
        boolean large = MneraNbt.getBoolean(tag, "mnera_aid_large", false);
        Component sizeComp = Component.translatable(archKey.startsWith("gui.mnera.aid.")
                ? (large ? "gui.mnera.aid.civic_large" : "gui.mnera.aid.civic_small")
                : (large ? "gui.mnera.aid.size.large" : "gui.mnera.aid.size.small"));
        return profComp.append(" ").append(sizeComp);
    }

    private static Component buildAidStatusComponent(CompoundTag tag) {
        String status = MneraNbt.getString(tag, "mnera_aid_status", "COLLECTING");
        int pct = MneraNbt.getInt(tag, "mnera_aid_pct", 0);
        return switch (status) {
            case "BLOCKED" -> Component.translatable("gui.mnera.aid.status.blocked");
            case "BUILDING" -> Component.translatable("gui.mnera.aid.status.building", pct);
            case "WAITING_SITE" -> Component.translatable("gui.mnera.aid.status.waiting_site");
            case "NO_SITE" -> Component.translatable("gui.mnera.aid.status.no_site");
            default -> Component.translatable("gui.mnera.aid.status.collecting", pct);
        };
    }
}
