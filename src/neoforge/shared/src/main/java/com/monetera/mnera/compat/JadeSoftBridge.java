package com.monetera.mnera.compat;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.blockentity.AtmMachineBlockEntity;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.blockentity.MintMachineBlockEntity;
import com.monetera.mnera.blockentity.PrimitiveMintMachineBlockEntity;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import com.monetera.mnera.world.MoneteraSavedData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;

/**
 * Shared HUD tooltip builder for Jade ({@code jade}) and The One Probe ({@code theoneprobe})
 * with zero hard compile-time dependency on either mod.
 */
public final class JadeSoftBridge {

    private JadeSoftBridge() {
    }

    /** Returns {@code true} if Jade is installed at runtime. */
    public static boolean isJadeLoaded() {
        try {
            return ModList.get() != null && ModList.get().isLoaded("jade");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Builds localized HUD lines for any Mnera machine or Cooperation Hub at {@code pos}. */
    public static List<Component> buildBlockHudLines(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) {
            return List.of();
        }
        BlockEntity be = level.getBlockEntity(pos);
        List<Component> lines = new ArrayList<>();
        if (be instanceof CooperationHubBlockEntity hub) {
            VillageRecord v = hub.resolveVillage(level);
            if (v != null) {
                MoneteraSavedData data = MneraWorldManager.getData(level);
                long sells = v.getActiveOrders().stream()
                        .filter(o -> o.side() == OrderSide.VILLAGE_SELLS && !o.isCompleted()).count();
                long buys = v.getActiveOrders().stream()
                        .filter(o -> o.side() == OrderSide.VILLAGE_BUYS && !o.isCompleted()).count();
                double cpi = data.economy().computeCpi();
                String stateKey = "gui.mnera.economy." + data.economy().getInflationState().name().toLowerCase(Locale.ROOT);
                lines.add(Component.translatable("hud.mnera.hub.village", v.getVillageName()));
                lines.add(Component.translatable("hud.mnera.hub.level_pop", v.getLevel(), v.getPopulation()));
                lines.add(Component.translatable("hud.mnera.hub.funds", v.getVillageBalance()));
                lines.add(Component.translatable("hud.mnera.hub.orders", sells, buys));
                lines.add(Component.translatable(
                        "hud.mnera.hub.cpi",
                        String.format("%.2f", cpi),
                        Component.translatable(stateKey)
                ));
                VillageEmploymentStats es = v.getEmploymentStats();
                MneraConfig cfg = MneraDataLoader.config();
                int unempPct = (int) Math.round(es.unemploymentRate() * 100.0);
                lines.add(Component.translatable(
                        "hud.mnera.hub.unemployment",
                        unempPct,
                        es.unemployedCount(),
                        es.workforceCount()
                ));
                if (es.isLowUnemploymentBonusActive(cfg)) {
                    int qtyPct = (int) Math.round((es.tradeQuantityMultiplier(cfg) - 1.0) * 100.0);
                    lines.add(Component.translatable("hud.mnera.hub.employment_bonus", qtyPct));
                }
                if (!v.getAidProjects().isEmpty()) {
                    AidConstructionProject head = v.getAidProjects().get(0);
                    lines.add(Component.translatable(
                            "hud.mnera.hub.aid_active",
                            MneraWorldManager.workplaceDisplayComponent(head),
                            MneraWorldManager.aidStatusComponent(v, head)
                    ));
                }
            }
        } else if (be instanceof PrimitiveMintMachineBlockEntity prim) {
            int burnSec = (prim.burnTimeRemaining() + 19) / 20;
            int pct = prim.maxProgress() > 0
                    ? Math.min(100, (int) Math.round(100.0 * prim.progress() / prim.maxProgress()))
                    : 0;
            lines.add(Component.translatable("hud.mnera.primitive_mint.scope"));
            lines.add(Component.translatable("hud.mnera.primitive_mint.fuel", burnSec));
            lines.add(Component.translatable("hud.mnera.primitive_mint.progress", pct));
            if (prim.isBlockedByIndustrialTier()) {
                lines.add(Component.translatable("gui.mnera.primitive_mint.requires_industrial"));
            }
        } else if (be instanceof MintMachineBlockEntity mint) {
            if (!MheraSoftBridge.isEuBufferBlockEntity(be)) {
                int eu = (int) Math.floor(mint.storedEu());
                int maxEu = (int) mint.maxCapacityEu();
                lines.add(Component.translatable("hud.mnera.mint.power", eu, maxEu, TriModePowerMath.euToFe(eu)));
            }
            int pct = mint.maxProgress() > 0
                    ? Math.min(100, (int) Math.round(100.0 * mint.progress() / mint.maxProgress()))
                    : 0;
            lines.add(Component.translatable("hud.mnera.mint.progress", pct));
        } else if (be instanceof AtmMachineBlockEntity atm) {
            lines.add(Component.translatable("hud.mnera.atm.ready"));
            if (!MheraSoftBridge.isEuBufferBlockEntity(be)) {
                int eu = (int) Math.floor(atm.storedEu());
                int maxEu = (int) atm.maxCapacityEu();
                lines.add(Component.translatable("hud.mnera.atm.power", eu, maxEu));
            }
        }
        lines.addAll(MneraTelemetryProvider.Registry.collectBlockLines(level, pos, be));
        return lines;
    }

    /** Builds localized HUD lines for Village Mayor entities and custom {@link MneraTelemetryProvider}s. */
    public static List<Component> buildEntityHudLines(ServerLevel level, Entity entity) {
        if (level == null || entity == null) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>();
        if (MneraNbt.getBoolean(entity.getPersistentData(), MneraConstants.TAG_MAYOR, false)) {
            String vidStr = MneraNbt.getString(entity.getPersistentData(), MneraConstants.TAG_MAYOR_VILLAGE_ID, "");
            boolean matchedVillage = false;
            if (!vidStr.isBlank()) {
                try {
                    UUID vid = UUID.fromString(vidStr);
                    VillageRecord v = MneraWorldManager.getData(level).getVillage(vid).orElse(null);
                    if (v != null) {
                        matchedVillage = true;
                        if (v.isPartnered()) {
                            lines.add(Component.translatable("hud.mnera.mayor.partnered", v.getLevel()));
                        } else {
                            lines.add(Component.translatable("hud.mnera.mayor.unpartnered"));
                        }
                        VillageEmploymentStats es = v.getEmploymentStats();
                        int unempPct = (int) Math.round(es.unemploymentRate() * 100.0);
                        lines.add(Component.translatable(
                                "hud.mnera.mayor.unemployment",
                                unempPct,
                                es.unemployedCount(),
                                es.workforceCount()
                        ));
                    }
                } catch (IllegalArgumentException ignored) {
                    // Fall through
                }
            }
            if (!matchedVillage) {
                lines.add(Component.translatable("hud.mnera.mayor.unpartnered"));
            }
        }
        lines.addAll(MneraTelemetryProvider.Registry.collectEntityLines(level, entity));
        return lines;
    }
}
