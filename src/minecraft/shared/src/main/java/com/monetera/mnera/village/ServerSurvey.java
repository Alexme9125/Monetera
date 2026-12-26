package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Shared physical beacon interactions and bounded, viewer-only projections. */
public final class ServerSurvey {
    private ServerSurvey() {}

    private static void hint(ServerPlayer player, Component text) {
        player.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(text));
    }

    /** Cycles through nearby managed villages only. A rotation never grants construction rights. */
    public static String beacon(
            ServerPlayer player,
            BlockPos pos,
            BeaconMenu menu,
            Collection<VillageRecord> all,
            String dimension,
            Predicate<VillageRecord> manage,
            String action,
            TerrainProbe raw,
            WorkplaceCatalog catalog,
            Predicate<String> exists,
            long tick) {
        var at = new BlockPos3i(pos.getX(), pos.getY(), pos.getZ());
        List<VillageRecord> choices =
                all.stream()
                        .filter(
                                v ->
                                        dimension.equals(v.getDimensionId())
                                                && v.isPartnered()
                                                && v.isHubDeployed()
                                                && v.getHubPos().horizontalDistanceSq(at)
                                                        <= (long) (v.getMaxExpansionRadius() + 24)
                                                                * (v.getMaxExpansionRadius() + 24)
                                                && manage.test(v))
                        .sorted(
                                Comparator.comparingLong(
                                        v -> v.getHubPos().horizontalDistanceSq(at)))
                        .toList();
        if (choices.isEmpty()) {
            hint(player, Component.translatable("gui.mnera.land.no_village"));
            return JsonLite.toJson(Map.of("reason", "no_village"));
        }
        int index = 0;
        long newest = Long.MIN_VALUE;
        for (int i = 0; i < choices.size(); i++) {
            if (menu != null && menu.selected != null) {
                if (choices.get(i).getVillageId().equals(menu.selected)) index = i;
            } else {
                var d = choices.get(i).planning().existing(player.getUUID());
                if (d != null && d.lastAt(at) > newest) {
                    index = i;
                    newest = d.lastAt(at);
                }
            }
        }
        if ("village".equals(action)) index = (index + 1) % choices.size();
        VillageRecord village = choices.get(index);
        if (menu == null || !village.getVillageId().equals(menu.selected)) {
            SurveyDesk.open(
                    village,
                    player.getUUID(),
                    at,
                    "rotate".equals(action),
                    raw,
                    catalog,
                    exists,
                    tick);
        } else if (List.of("probe", "next", "prev", "group", "rotate", "size", "view")
                .contains(action)) {
            SurveyDesk.action(village, player.getUUID(), action, raw, catalog, exists, tick, true);
        }
        if (menu != null) menu.selected = village.getVillageId();
        var data =
                new LinkedHashMap<>(village.planning().snapshot(village, player.getUUID(), true));
        data.put("village", village.getVillageName());
        data.put("villages", choices.size());
        if (menu == null) {
            String reason =
                    JsonLite.getString(
                            data, "reason", JsonLite.getString(data, "state", "changed"));
            hint(player, Component.translatable("gui.mnera.land." + reason));
        }
        return JsonLite.toJson(data);
    }

    /** A single bounded update for the viewer, with no block or inventory changes. */
    public static String project(
            ServerPlayer player,
            ServerLevel level,
            String dimension,
            boolean holding,
            Collection<VillageRecord> villages,
            Predicate<VillageRecord> canManage) {
        var views = new java.util.ArrayList<Map<String, Object>>();
        long now = level.getGameTime();
        for (VillageRecord v : villages) {
            if (!dimension.equals(v.getDimensionId())
                    || !v.isHubDeployed()
                    || !holding && v.planning().existing(player.getUUID()) == null) continue;
            var hub = v.getHubPos();
            if (player.distanceToSqr(hub.x(), hub.y(), hub.z()) > 140 * 140 || !canManage.test(v))
                continue;
            SurveyDesk.project(
                    v,
                    player.getUUID(),
                    now,
                    holding,
                    (box, shape, state, block) -> {
                        var center = box.center();
                        if (views.size() >= 25
                                || player.distanceToSqr(center.x(), center.y(), center.z())
                                        > 100 * 100
                                || !level.hasChunk(center.x() >> 4, center.z() >> 4)) return;
                        int rgb =
                                switch (state) {
                                    case "ready" -> 0x51FF83;
                                    case "reserved" -> 0x42ADFF;
                                    case "adjust" -> 0xFFCA36;
                                    default -> 0xFF4939;
                                };
                        var entry = new LinkedHashMap<String, Object>();
                        entry.put("rgb", rgb);
                        entry.put("x", box.minX());
                        entry.put("y", box.minY());
                        entry.put("z", box.minZ());
                        entry.put("w", box.sizeX());
                        entry.put("h", box.sizeY());
                        entry.put("d", box.sizeZ());
                        if (!shape.isEmpty()
                                && views.stream().noneMatch(item -> item.containsKey("shape")))
                            entry.put("shape", shape);
                        if (block != null && level.hasChunk(block.x() >> 4, block.z() >> 4)) {
                            entry.put("cx", block.x());
                            entry.put("cy", block.y());
                            entry.put("cz", block.z());
                            if (player.pick(10, 0, false) instanceof BlockHitResult hit
                                    && hit.getBlockPos()
                                            .equals(
                                                    new BlockPos(
                                                            block.x(), block.y(), block.z()))) {
                                var reason =
                                        v.planning()
                                                .snapshot(v, player.getUUID(), true)
                                                .get("reason");
                                hint(
                                        player,
                                        Component.translatable("gui.mnera.land." + reason)
                                                .append(" ")
                                                .append(
                                                        level.getBlockState(hit.getBlockPos())
                                                                .getBlock()
                                                                .getName()));
                            }
                        }
                        views.add(entry);
                    });
        }
        return views.isEmpty() ? "" : JsonLite.toJson(Map.of("views", views));
    }
}
