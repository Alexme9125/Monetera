package com.monetera.mnera.village;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Commissioned public works and buildings, distinct from the list of villager professions. */
public enum CivicProject {
    LIGHTING("lighting", "minecraft:lantern", "Street lighting", 120),
    ROAD_REPAIR("road_repair", "minecraft:gravel", "Road repairs", 160),
    GRADING("grading", "minecraft:dirt", "Ground leveling", 180),
    HOUSE_EXTENSION("house_extension", "minecraft:oak_planks", "House extension", 300),
    TOWNHOUSE("townhouse", "minecraft:bricks", "Townhouse", 2400, 3, 5, 3, 5),
    VILLA("villa", "minecraft:quartz_pillar", "Villa", 4000, 4, 6, 4, 6),
    FACTORY("factory", "minecraft:blast_furnace", "Factory", 6000, 5, 7, 3, 5),
    OFFICE("office", "minecraft:cartography_table", "Office building", 8000, 6, 8, 4, 6),
    ASPHALT("asphalt", "minecraft:black_concrete", "Asphalt resurfacing", 600, 2, 4, 12, 32),
    ROAD_WIDENING("road_widening", "minecraft:stone_bricks", "Road widening", 500, 2, 4, 8, 20),
    STREETLIGHTS("streetlights", "minecraft:sea_lantern", "Street lamps", 800, 2, 4, 2, 4);

    private static final CivicProject[] TYPES = values();
    private final WorkplaceSpec offer;
    private final String translationKey;
    private final String jobPrefix;

    private final int smallUnits;
    private final int largeUnits;

    CivicProject(String name, String icon, String fallback, long price) {
        this(name, icon, fallback, price, 1, 3, 0, 0);
    }

    CivicProject(String name, String icon, String fallback, long price, int smallLevel, int largeLevel,
            int smallUnits, int largeUnits) {
        this.smallUnits = smallUnits;
        this.largeUnits = largeUnits;
        offer = new WorkplaceSpec("mnera:" + name, icon, WorkplaceArchetype.GENERIC, price,
                WorkplaceCatalog.DEFAULT_LARGE_COST_MULTIPLIER, smallLevel, largeLevel, List.of(), true, false, fallback);
        translationKey = "gui.mnera.aid." + name;
        jobPrefix = "civic_" + name + "_";
    }

    /** Returns the aid menu entry. Its block is an icon, never a villager workstation. */
    public WorkplaceSpec offer() {
        return offer;
    }

    /** Identifies a public work by the stable identifier stored on the aid order. */
    public static boolean isCivic(String id) {
        return fromId(id) != null;
    }

    /** Returns a translation key, or the empty string for ordinary professions. */
    public static String langKey(String id) {
        CivicProject type = fromId(id);
        return type == null ? "" : type.translationKey;
    }

    /** Resolves a saved project or menu option, returning null for an ordinary workplace. */
    public static CivicProject fromId(String id) {
        for (CivicProject type : TYPES) {
            if (type.offer.professionId().equals(id)) return type;
        }
        return null;
    }

    /** Full buildings follow normal foundation, doorway and access checks. */
    public boolean isBuilding() {
        return this == TOWNHOUSE || this == VILLA || this == FACTORY || this == OFFICE;
    }

    /** Only detached infrastructure releases its construction footprint when work finishes. */
    public static boolean releaseSiteOnCompletion(String id) {
        CivicProject project = fromId(id);
        return project != null && !project.isBuilding() && project != HOUSE_EXTENSION;
    }

    /** Number of beds, workstations, pavement cells or lamp posts for the selected size. */
    public int units(WorkplaceSize size) {
        return size == WorkplaceSize.LARGE ? largeUnits : smallUnits;
    }

    /** Short aid summary displayed next to the live quote on both interfaces. */
    public String benefitKey() {
        return switch (this) {
            case TOWNHOUSE, VILLA -> "gui.mnera.aid.beds";
            case FACTORY, OFFICE -> "gui.mnera.aid.workstations";
            case ASPHALT, ROAD_WIDENING -> "gui.mnera.aid.paving";
            case STREETLIGHTS -> "gui.mnera.aid.lamps";
            default -> "";
        };
    }

    String jobId(String requestedId) {
        return jobPrefix + requestedId;
    }

    static CivicProject fromJob(ConstructionJob job) {
        if (!job.getJobId().startsWith("civic_")) return null;
        for (CivicProject type : TYPES) {
            if (job.getJobId().startsWith(type.jobPrefix)) return type;
        }
        return null;
    }

    Map<String, Integer> materials(WorkplaceSize size, BiomeStyle style) {
        return materials(size, style, style.palette());
    }

    Map<String, Integer> materials(WorkplaceSize size, BiomeStyle style, BiomePalette palette) {
        boolean large = size == WorkplaceSize.LARGE;
        Map<String, Integer> bill = new LinkedHashMap<>();
        int count = units(size);
        switch (this) {
            case TOWNHOUSE, VILLA, FACTORY, OFFICE -> {
                for (BlockPlacement placement : DistrictArchitecture.blueprint(this, size, style, palette).placements()) {
                    String state = placement.blockStateSpec();
                    if (state.contains("half=upper") || state.contains("part=head")) continue;
                    int bracket = state.indexOf('[');
                    bill.merge(bracket < 0 ? state : state.substring(0, bracket), 1, Integer::sum);
                }
            }
            case ASPHALT -> bill.put("minecraft:black_concrete", count);
            case ROAD_WIDENING -> bill.put("minecraft:stone_bricks", count);
            case STREETLIGHTS -> {
                bill.put("minecraft:polished_andesite", count);
                bill.put("minecraft:polished_blackstone_brick_wall", count * 2);
                bill.put("minecraft:sea_lantern", count);
                bill.put("minecraft:polished_blackstone_brick_slab", count);
            }
            case LIGHTING -> {
                bill.put(palette.lampPost(), large ? 6 : 2);
                bill.put(palette.lampLight(), large ? 3 : 1);
            }
            case ROAD_REPAIR -> {
                bill.put("minecraft:gravel", large ? 10 : 4);
                bill.put("minecraft:dirt", large ? 10 : 4);
            }
            case GRADING -> bill.put("minecraft:dirt", large ? 16 : 6);
            case HOUSE_EXTENSION -> {
                bill.put(palette.log(), 5);
                bill.put(palette.roofSlab(), large ? 15 : 6);
                bill.merge(palette.slab(), large ? 3 : 1, Integer::sum);
                bill.put(palette.lampLight(), 1);
            }
        }
        return Collections.unmodifiableMap(bill);
    }
}
