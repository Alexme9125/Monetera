package com.monetera.mnera.village;

import com.monetera.mnera.api.commerce.ProjectTypeRegistry;
import com.monetera.mnera.api.commerce.WorkplaceArchetypeRegistry;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Checks live platform registrations before charging for aid or moving expansion materials. */
public record VillageResources(Predicate<String> itemPresent, Predicate<String> blockPresent) {
    /** Missing themes remain on file and cannot consume resources under their fallback style. */
    public boolean supports(VillageRecord village) {
        var style = village.style().orElse(null);
        if (style == null) return false;
        var p = style.palette();
        if (p.equals(style.legacyFallback().palette())) return true;
        return List.of(p.log(), p.planks(), p.strippedLog(), p.slab(), p.stairs(), p.baseStone(), p.accentStone(),
                p.wallBlock(), p.roofStairs(), p.roofSlab(), p.door(), p.glassPane(), p.fence(), p.fenceGate(),
                p.roadPrimary(), p.roadBorder(), p.lampPost(), p.lampLight(), p.bed(), p.cropBlock(), p.farmland(),
                p.floorBlock(), p.waterPierLog(), p.helipadBlock()).stream().allMatch(blockPresent);
    }

    /** A missing supplier, material or layout pauses both manual and automatic deliveries. */
    public boolean supports(VillageRecord village, ExpansionDesire desire) {
        if (!supports(village) || !desire.available()
                || !desire.requiredMaterials().keySet().stream().allMatch(itemPresent)) return false;
        var spec = ProjectTypeRegistry.global().getById(desire.projectTypeId()).orElse(null);
        if (spec == null) return false;
        if (spec.blueprintProvider() == null) return true;
        try {
            var layout = VillageArchitectureCatalog.getRegisteredBlueprint(village, spec);
            return !layout.placements().isEmpty() && layout.placements().stream()
                    .map(p -> blockId(p.blockStateSpec())).distinct().allMatch(blockPresent);
        } catch (RuntimeException | LinkageError invalidLayout) {
            return false;
        }
    }

    /** Checks delayed work after reload without rerunning the original material callback. */
    public boolean supports(VillageRecord village, AidConstructionProject aid) {
        return supports(village) && WorkplaceArchetypeRegistry.global().getById(aid.archetypeId()).isPresent()
                && blockPresent.test(aid.workstationBlockId())
                && aid.requiredMaterials().keySet().stream().allMatch(itemPresent);
    }

    /** Computes the material bill once, before any player funds, power or reservations change. */
    public Optional<AidConstructionProject> prepareAid(VillageRecord village, Supplier<AidConstructionProject> factory) {
        try {
            return Optional.of(factory.get()).filter(aid -> supports(village, aid));
        } catch (RuntimeException | LinkageError invalidMaterials) {
            return Optional.empty();
        }
    }

    /** Invalid addon callbacks cannot stop a village tick or shadow ordinary construction. */
    public Optional<ExpansionDesire> propose(ExpansionPlanner planner, VillageRecord village,
            boolean water, String desireId) {
        if (!supports(village)) return Optional.empty();
        var project = planner.selectNextProject(village, water);
        try {
            var desire = ExpansionDesire.createRegistered(desireId, project, village, false);
            if (supports(village, desire)) return Optional.of(desire);
        } catch (RuntimeException | LinkageError invalidMaterials) {
            // Only an additional project may be skipped. Never reinterpret an existing saved order.
        }
        var fallback = planner.selectNextProjectType(village, water);
        if (project.id().equals(VillageIds.key(null, fallback))) return Optional.empty();
        var desire = ExpansionDesire.createRegistered(desireId,
                ProjectTypeRegistry.ProjectTypeSpec.fromLegacy(fallback), village, false);
        return supports(village, desire) ? Optional.of(desire) : Optional.empty();
    }

    private static String blockId(String spec) {
        int bracket = spec.indexOf('[');
        return bracket < 0 ? spec : spec.substring(0, bracket);
    }
}
