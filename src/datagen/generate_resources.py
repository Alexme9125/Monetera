#!/usr/bin/env python3
"""Version-aware resource, model, recipe, loot table, tag, and datapack preset generator
for Monetera (mnera).

Supports five targets with exact Minecraft/loader JSON schemas:
  - forge-1.19.2
  - forge-1.20.1
  - neoforge-1.21.1
  - neoforge-26.1.2
  - neoforge-26.2

Usage:
  python3 src/datagen/generate_resources.py --target <target> --output <dir>
"""

from __future__ import annotations

import argparse
from contextlib import contextmanager
import json
import os
from pathlib import Path
import tempfile

TARGETS = ("forge-1.19.2", "forge-1.20.1", "neoforge-1.21.1", "neoforge-26.1.2", "neoforge-26.2")
MOD_ID = "mnera"
MARKER_NAME = ".mnera-generated-output"

BLOCK_ITEMS = ("primitive_mint_machine", "mint_machine", "atm_machine", "cooperation_hub", "construction_beacon", "relocation_beacon")
MINEABLE_BLOCKS = ("primitive_mint_machine", "mint_machine", "atm_machine", "construction_beacon", "relocation_beacon")
COIN_ITEMS = (
    "coin_1",
    "coin_5",
    "coin_10",
    "coin_20",
    "coin_50",
    "coin_100",
    "coin_200",
    "coin_500",
    "coin_1000",
)
SPRITE_ITEMS = COIN_ITEMS + ("comm_terminal",)
ALL_ITEMS = BLOCK_ITEMS + SPRITE_ITEMS

# Unified Forge 1.19.2 <-> NeoForge 1.21+/26.x common tag rename table (aligned with CommonTagAliases.java)
# Format: canonical_key -> (forge_1_19_2_path, neoforge_1_21_plus_path)
COMMON_TAG_RENAMES: dict[str, tuple[str, str]] = {
    "stone": ("stone", "stones"),
    "stones": ("stone", "stones"),
    "cobblestone": ("cobblestone", "cobblestones"),
    "cobblestones": ("cobblestone", "cobblestones"),
    "obsidian": ("obsidian", "obsidians"),
    "obsidians": ("obsidian", "obsidians"),
    "glass": ("glass", "glass_blocks"),
    "glass_blocks": ("glass", "glass_blocks"),
    "sand": ("sand", "sands"),
    "sands": ("sand", "sands"),
    "gravel": ("gravel", "gravels"),
    "gravels": ("gravel", "gravels"),
    "slimeballs": ("slimeballs", "slime_balls"),
    "slime_balls": ("slimeballs", "slime_balls"),
    "leather": ("leather", "leathers"),
    "leathers": ("leather", "leathers"),
    "string": ("string", "strings"),
    "strings": ("string", "strings"),
    "gunpowder": ("gunpowder", "gunpowders"),
    "gunpowders": ("gunpowder", "gunpowders"),
    "netherrack": ("netherrack", "netherracks"),
    "netherracks": ("netherrack", "netherracks"),
    "shears": ("shears", "tools/shear"),
    "tools/shear": ("shears", "tools/shear"),
    "tools/wrench": ("tools/wrench", "tools/wrench"),
    "wrenches": ("tools/wrench", "tools/wrench"),
    "bread": ("bread", "foods/bread"),
    "foods/bread": ("bread", "foods/bread"),
}


def resolve_common_tag(path: str, forge: bool) -> str:
    """Resolves a bare common tag path to '#forge:<path>' (1.19.2) or '#c:<path>' (1.21+)."""
    clean = path.lstrip("#")
    if clean in COMMON_TAG_RENAMES:
        forge_path, neo_path = COMMON_TAG_RENAMES[clean]
        mapped = forge_path if forge else neo_path
    else:
        mapped = clean
    return f"#{'forge' if forge else 'c'}:{mapped}"


# Unconditional 100%-Vanilla crafting recipes (work with ZERO optional mods installed!)
# Format: recipe_name -> (result_item_name, pattern, key_map, count)
# Prefix '#common:<path>' resolves to '#forge:<path>' on Forge 1.19.2 and '#c:<path>' on NeoForge 1.21+.
SHAPED_RECIPES: dict[str, tuple[str, list[str], dict[str, str], int]] = {
    "primitive_mint_machine": (
        "primitive_mint_machine",
        ["ICI", "PFP", "SSS"],
        {
            "I": "#common:ingots/iron",
            "C": "#common:ingots/copper",
            "P": "minecraft:piston",
            "F": "minecraft:furnace",
            "S": "#minecraft:stone_bricks",
        },
        1,
    ),
    "atm_machine": (
        "atm_machine",
        ["IGI", "ECE", "IRI"],
        {
            "I": "#common:ingots/iron",
            "G": "#common:glass_panes",
            "E": "#common:ingots/gold",
            "C": "#common:chests/wooden",
            "R": "#common:dusts/redstone",
        },
        1,
    ),
    "relocation_beacon": (
        "relocation_beacon",
        [" G ", "EBE", "III"],
        {"G": "minecraft:compass", "E": "minecraft:emerald",
         "B": "mnera:construction_beacon", "I": "#common:ingots/iron"},
        1,
    ),
    "construction_beacon": (
        "construction_beacon",
        [" G ", "CRC", "III"],
        {"G": "#common:glass_panes", "C": "#common:ingots/copper",
         "R": "#common:dusts/redstone", "I": "#common:ingots/iron"},
        1,
    ),
    "comm_terminal": (
        "comm_terminal",
        ["  C", "IGI", "RAR"],
        {
            "C": "#common:ingots/copper",
            "I": "#common:ingots/iron",
            "G": "#common:glass_panes",
            "R": "#common:dusts/redstone",
            "A": "#common:ingots/gold",
        },
        1,
    ),
}

# Conditional Industrial Minting Machine recipes (Machinera industrial vs standalone redstone upgrade)
# Format: recipe_name -> (result_item_name, condition_mode, pattern, key_map, count)
CONDITIONAL_SHAPED_RECIPES: dict[str, tuple[str, str, list[str], dict[str, str], int]] = {
    "mint_machine_mhera": (
        "mint_machine",
        "mhera_loaded",
        ["PEP", "CMC", "PBP"],
        {
            "P": "#common:plates/iron",
            "E": "mhera:electric_motor",
            "C": "#common:circuits/basic",
            "M": "mnera:primitive_mint_machine",
            "B": "mhera:machine",
        },
        1,
    ),
    "mint_machine_standalone": (
        "mint_machine",
        "mhera_not_loaded",
        ["IDI", "RMR", "GBG"],
        {
            "I": "#common:storage_blocks/iron",
            "D": "#common:gems/diamond",
            "R": "#common:storage_blocks/redstone",
            "M": "mnera:primitive_mint_machine",
            "G": "#common:ingots/gold",
            "B": "minecraft:piston",
        },
        1,
    ),
}


# =============================================================================
# Built-in Datapack JSON Presets (aligned with MintRecipeRegistry, GoodsCatalog,
# VillageLevelTable, and WorkplaceCatalog in src/common)
# =============================================================================

def _mint_recipe(
    rid: str,
    ingredients: list[tuple[str, int]],
    denom: str,
    out_count: int,
    energy_fe: int,
    ticks: int,
    required_mod: str | None = None,
    primitive_allowed: bool = False,
) -> dict:
    ing_list = []
    for spec, count in ingredients:
        if spec.startswith("#"):
            ing_list.append({"tag": spec, "count": count})
        else:
            ing_list.append({"item": spec, "count": count})
    entry = {
        "id": rid,
        "ingredients": ing_list,
        "outputDenomination": denom,
        "outputCount": out_count,
        "fe_cost": energy_fe,
        "durationTicks": ticks,
        "primitive_allowed": primitive_allowed,
    }
    if required_mod is not None:
        entry["requiredModId"] = required_mod
    return entry


MINT_RECIPES_VANILLA = {
    "_comment": "Built-in standalone Vanilla & common-tag minting recipes for Monetera (primitive_allowed=true only for pure-Vanilla 1x-100x).",
    "replace": False,
    "recipes": [
        _mint_recipe("mnera:mint_copper_1", [("#ingots/copper", 1)], "X1", 2, 1200, 60, primitive_allowed=True),
        _mint_recipe("mnera:mint_iron_5", [("#ingots/iron", 1)], "X5", 1, 1600, 80, primitive_allowed=True),
        _mint_recipe("mnera:mint_iron_pair_10", [("#ingots/iron", 1), ("#ingots/iron", 1)], "X10", 1, 2400, 100, primitive_allowed=True),
        _mint_recipe("mnera:mint_gold_20", [("#ingots/gold", 1)], "X20", 1, 3200, 100, primitive_allowed=True),
        _mint_recipe("mnera:mint_gold_iron_50", [("#ingots/gold", 1), ("#ingots/iron", 1)], "X50", 1, 4800, 120, primitive_allowed=True),
        _mint_recipe("mnera:mint_gold_emerald_100", [("#ingots/gold", 2), ("#gems/emerald", 1)], "X100", 1, 7200, 140, primitive_allowed=True),
        _mint_recipe("mnera:mint_diamond_gold_200", [("#gems/diamond", 1), ("#ingots/gold", 2)], "X200", 1, 10000, 160, primitive_allowed=False),
        _mint_recipe("mnera:mint_netherite_scrap_gold_500", [("minecraft:netherite_scrap", 1), ("#ingots/gold", 2)], "X500", 1, 16000, 200, primitive_allowed=False),
        _mint_recipe("mnera:mint_netherite_ingot_500", [("#ingots/netherite", 1)], "X500", 2, 16000, 200, primitive_allowed=False),
        _mint_recipe("mnera:mint_netherite_diamond_1000", [("#ingots/netherite", 1), ("#gems/diamond", 1)], "X1000", 1, 24000, 240, primitive_allowed=False),
    ],
}

MINT_RECIPES_MHERA = {
    "_comment": "Built-in Machinera (mhera) & modded common-tag minting recipes (Industrial Minting Machine only: primitive_allowed=false).",
    "replace": False,
    "recipes": [
        _mint_recipe("mnera:mint_tin_1", [("#ingots/tin", 1)], "X1", 2, 1200, 60, primitive_allowed=False),
        _mint_recipe("mnera:mint_copper_tin_5", [("#ingots/copper", 1), ("#ingots/tin", 1)], "X5", 2, 2000, 80, primitive_allowed=False),
        _mint_recipe("mnera:mint_bronze_10", [("#ingots/bronze", 1)], "X10", 1, 2400, 100, primitive_allowed=False),
        _mint_recipe("mnera:mint_silver_20", [("#ingots/silver", 1)], "X20", 1, 3200, 100, primitive_allowed=False),
        _mint_recipe("mnera:mint_steel_20", [("#ingots/steel", 1)], "X20", 1, 3200, 100, primitive_allowed=False),
        _mint_recipe("mnera:mint_refined_iron_20", [("mhera:refined_iron_ingot", 1)], "X20", 1, 3200, 100, "mhera", primitive_allowed=False),
        _mint_recipe("mnera:mint_gold_steel_50", [("#ingots/gold", 1), ("#ingots/steel", 1)], "X50", 1, 4800, 120, primitive_allowed=False),
        _mint_recipe("mnera:mint_gold_silver_50", [("#ingots/gold", 1), ("#ingots/silver", 1)], "X50", 1, 4800, 120, primitive_allowed=False),
        _mint_recipe("mnera:mint_gold_refined_iron_50", [("#ingots/gold", 1), ("mhera:refined_iron_ingot", 1)], "X50", 1, 4800, 120, "mhera", primitive_allowed=False),
        _mint_recipe("mnera:mint_alloy_gold_100", [("mhera:alloy", 1), ("#ingots/gold", 1)], "X100", 1, 7200, 140, "mhera", primitive_allowed=False),
        _mint_recipe("mnera:mint_mixed_metal_gold_100", [("mhera:mixed_metal_ingot", 1), ("#ingots/gold", 1)], "X100", 1, 7200, 140, "mhera", primitive_allowed=False),
        _mint_recipe("mnera:mint_alloy_diamond_200", [("mhera:alloy", 2), ("#gems/diamond", 1)], "X200", 1, 10000, 160, "mhera", primitive_allowed=False),
        _mint_recipe("mnera:mint_iridium_alloy_1000", [("#ingots/iridium", 1), ("mhera:alloy", 1)], "X1000", 1, 24000, 240, "mhera", primitive_allowed=False),
        _mint_recipe("mnera:mint_iridium_ore_alloy_1000", [("mhera:iridium_ore", 1), ("mhera:alloy", 1)], "X1000", 1, 24000, 240, "mhera", primitive_allowed=False),
    ],
}


def _good(
    gid: str,
    item_id: str,
    category: str,
    base_price: int,
    min_level: int,
    max_level: int,
    sellable: bool,
    buyable: bool,
    min_qty: int,
    max_qty: int,
    tier: str = "TIER_0",
    seasons: list[str] | None = None,
    biomes: list[str] | None = None,
    biome_exclusive: bool = False,
    demand_biomes: list[str] | None = None,
    demand_seasons: list[str] | None = None,
    optional_tag: str | None = None,
    required_mod: str | None = None,
    enchantment: str | None = None,
    long_term: bool = False,
    weekly_limit: int | None = None,
    when_loaded: dict | None = None,
    interchangeable: bool = True,
) -> dict:
    entry: dict = {
        "id": gid,
        "itemId": item_id,
    }
    if optional_tag:
        entry["optionalTag"] = optional_tag
    if not interchangeable:
        entry["interchangeable"] = False
    if required_mod:
        entry["requiredModId"] = required_mod
    entry.update(
        {
            "category": category,
            "basePrice": base_price,
            "minLevel": min_level,
            "maxLevel": max_level,
            "industrialTierRequired": tier,
        }
    )
    if seasons:
        entry["harvestSeasons"] = seasons
    if biomes:
        entry["biomeAffinities"] = biomes
    if biome_exclusive:
        entry["biomeExclusive"] = True
    if demand_biomes:
        entry["demandBiomes"] = demand_biomes
    if demand_seasons:
        entry["demandSeasons"] = demand_seasons
    entry.update(
        {
            "isSellableByVillage": sellable,
            "isBuyableByVillage": buyable,
            "baseMinQty": min_qty,
            "baseMaxQty": max_qty,
        }
    )
    if long_term:
        entry["longTerm"] = True
    if weekly_limit is not None:
        entry["weeklyLimit"] = weekly_limit
    if when_loaded:
        entry["whenModLoaded"] = when_loaded
    if enchantment:
        entry["optionalEnchantmentSpec"] = enchantment
    return entry


ALL_SEASONS = ["SPRING", "SUMMER", "AUTUMN", "WINTER"]

GOODS_VANILLA = {
    "_comment": "Built-in Vanilla Minecraft village trade goods (Lv 1-10) for Monetera.",
    "replace": False,
    "goods": [
        # Lv 1-5 Rural textiles, animal products, monster drops & biome staples
        _good("mnera:white_wool", "minecraft:white_wool", "TEXTILE", 3, 1, 5, True, False, 8, 24, biomes=["plains", "snowy"], when_loaded={"ecera": {"weeklyLimit": 32}}),
        _good("mnera:white_carpet", "minecraft:white_carpet", "TEXTILE", 3, 1, 4, True, False, 8, 20, biomes=["plains", "snowy"], long_term=True),
        _good("mnera:string", "minecraft:string", "TEXTILE", 2, 1, 4, True, False, 10, 28, biomes=["plains", "taiga"], long_term=True),
        _good("mnera:leather", "minecraft:leather", "TEXTILE", 5, 1, 5, True, False, 6, 18, biomes=["plains", "savanna", "taiga"], long_term=True),
        _good("mnera:feather", "minecraft:feather", "TEXTILE", 2, 1, 4, True, False, 12, 32, biomes=["plains"], long_term=True),
        _good("mnera:rabbit_hide", "minecraft:rabbit_hide", "TEXTILE", 4, 1, 4, True, False, 6, 16, biomes=["desert", "snowy"], long_term=True),
        _good("mnera:rotten_flesh", "minecraft:rotten_flesh", "MONSTER_DROP", 1, 1, 4, True, False, 16, 40, long_term=True),
        _good("mnera:bone", "minecraft:bone", "MONSTER_DROP", 3, 1, 5, True, False, 8, 24, long_term=True),
        _good("mnera:spider_eye", "minecraft:spider_eye", "MONSTER_DROP", 4, 1, 5, True, False, 6, 18, long_term=True),
        _good("mnera:gunpowder", "minecraft:gunpowder", "MONSTER_DROP", 7, 1, 6, True, False, 6, 16, long_term=True),
        _good("mnera:slime_ball", "minecraft:slime_ball", "MONSTER_DROP", 9, 2, 6, True, False, 4, 14, biomes=["swamp"], biome_exclusive=True),
        _good("mnera:stick", "minecraft:stick", "FORESTRY", 1, 1, 3, True, False, 16, 48, biomes=["plains", "taiga", "savanna", "jungle", "swamp"], long_term=True),
        _good("mnera:oak_log", "minecraft:oak_log", "FORESTRY", 3, 1, 5, True, False, 8, 24, biomes=["plains", "swamp"], biome_exclusive=True),
        _good("mnera:spruce_log", "minecraft:spruce_log", "FORESTRY", 3, 1, 5, True, False, 8, 24, biomes=["taiga", "snowy"], biome_exclusive=True),
        _good("mnera:acacia_log", "minecraft:acacia_log", "FORESTRY", 3, 1, 5, True, False, 8, 24, biomes=["savanna"], biome_exclusive=True),
        _good("mnera:jungle_log", "minecraft:jungle_log", "FORESTRY", 3, 1, 5, True, False, 8, 24, biomes=["jungle"], biome_exclusive=True),
        _good("mnera:clay_ball", "minecraft:clay_ball", "BUILDING", 3, 1, 5, True, False, 12, 32, biomes=["swamp"], long_term=True),
        _good("mnera:lily_pad", "minecraft:lily_pad", "AGRICULTURE", 4, 1, 5, True, False, 6, 18, biomes=["swamp"], biome_exclusive=True),
        _good("mnera:honey_bottle", "minecraft:honey_bottle", "AGRICULTURE", 6, 1, 5, True, False, 4, 12, biomes=["plains"], long_term=True),
        _good("mnera:beef", "minecraft:beef", "FOOD_BASIC", 4, 1, 5, True, False, 8, 20, biomes=["plains"]),
        _good("mnera:mutton", "minecraft:mutton", "FOOD_BASIC", 4, 1, 5, True, False, 8, 20, biomes=["snowy", "plains"]),
        _good("mnera:sand", "minecraft:sand", "BUILDING", 2, 1, 5, True, False, 16, 48, biomes=["desert"], biome_exclusive=True),
        _good("mnera:sandstone", "minecraft:sandstone", "BUILDING", 4, 1, 5, True, False, 12, 32, biomes=["desert"], biome_exclusive=True),
        _good("mnera:cactus", "minecraft:cactus", "AGRICULTURE", 3, 1, 5, True, False, 8, 24, biomes=["desert"], biome_exclusive=True),
        _good("mnera:snow_block", "minecraft:snow_block", "BUILDING", 2, 1, 5, True, False, 16, 48, biomes=["snowy"], biome_exclusive=True),
        _good("mnera:packed_ice", "minecraft:packed_ice", "BUILDING", 8, 2, 6, True, False, 8, 24, biomes=["snowy"], biome_exclusive=True),
        _good("mnera:saddle", "minecraft:saddle", "TEXTILE", 28, 2, 6, True, False, 1, 3, biomes=["plains", "savanna"]),
        # Additional year-round staples for standalone villages.
        _good("mnera:gravel", "minecraft:gravel", "MINING", 1, 1, 6, False, True, 20, 48, long_term=True),
        _good("mnera:dirt", "minecraft:dirt", "BUILDING", 1, 1, 6, False, True, 24, 48, long_term=True),
        _good("mnera:stone_bricks", "minecraft:stone_bricks", "BUILDING", 2, 1, 6, False, True, 16, 32, long_term=True),
        _good("mnera:ladder", "minecraft:ladder", "BUILDING", 2, 1, 6, False, True, 8, 24, long_term=True),
        _good("mnera:ink_sac", "minecraft:ink_sac", "TEXTILE", 3, 1, 5, True, False, 8, 20, long_term=True),
        _good("mnera:egg", "minecraft:egg", "FOOD_BASIC", 2, 1, 5, True, False, 8, 24, long_term=True),
        # Seasonal Vanilla Crops
        _good("mnera:wheat", "minecraft:wheat", "AGRICULTURE", 3, 1, 6, True, False, 12, 32, seasons=["SPRING", "SUMMER", "AUTUMN"], biomes=["plains"], optional_tag="#crops/wheat"),
        _good("mnera:carrot", "minecraft:carrot", "AGRICULTURE", 3, 1, 6, True, False, 12, 32, seasons=["SPRING", "SUMMER", "AUTUMN"], biomes=["plains"], optional_tag="#crops/carrot"),
        _good("mnera:potato", "minecraft:potato", "AGRICULTURE", 3, 1, 6, True, False, 12, 32, seasons=["SPRING", "SUMMER", "AUTUMN"], biomes=["taiga", "plains"], optional_tag="#crops/potato"),
        _good("mnera:beetroot", "minecraft:beetroot", "AGRICULTURE", 3, 1, 5, True, False, 10, 28, seasons=["SPRING", "AUTUMN", "WINTER"], biomes=["snowy"], optional_tag="#crops/beetroot"),
        _good("mnera:pumpkin", "minecraft:pumpkin", "AGRICULTURE", 5, 1, 6, True, False, 6, 18, seasons=["AUTUMN"], biomes=["plains", "taiga"], optional_tag="#crops/pumpkin"),
        _good("mnera:melon_slice", "minecraft:melon_slice", "AGRICULTURE", 2, 1, 6, True, False, 12, 36, seasons=["SUMMER"], biomes=["savanna", "jungle"], optional_tag="#crops/melon"),
        _good("mnera:sweet_berries", "minecraft:sweet_berries", "AGRICULTURE", 3, 1, 5, True, False, 10, 28, seasons=["SPRING", "SUMMER", "AUTUMN"], biomes=["taiga", "snowy"], biome_exclusive=True),
        _good("mnera:apple", "minecraft:apple", "AGRICULTURE", 5, 1, 6, True, False, 6, 18, seasons=["AUTUMN"], biomes=["plains"]),
        _good("mnera:sugar_cane", "minecraft:sugar_cane", "AGRICULTURE", 3, 2, 6, True, False, 12, 32, seasons=["SUMMER"], biomes=["jungle", "swamp"]),
        _good("mnera:cocoa_beans", "minecraft:cocoa_beans", "AGRICULTURE", 5, 2, 6, True, False, 8, 24, seasons=["SUMMER"], biomes=["jungle"], biome_exclusive=True),
        _good("mnera:bamboo", "minecraft:bamboo", "AGRICULTURE", 2, 2, 6, True, False, 16, 48, seasons=["SUMMER"], biomes=["jungle"], biome_exclusive=True),
        _good("mnera:brown_mushroom", "minecraft:brown_mushroom", "AGRICULTURE", 4, 1, 6, True, False, 8, 20, seasons=ALL_SEASONS, biomes=["taiga", "swamp"]),
        _good("mnera:red_mushroom", "minecraft:red_mushroom", "AGRICULTURE", 4, 1, 6, True, False, 8, 20, seasons=ALL_SEASONS, biomes=["taiga", "swamp"]),
        _good("mnera:kelp", "minecraft:kelp", "AGRICULTURE", 2, 1, 5, True, False, 16, 40, seasons=ALL_SEASONS),
        _good("mnera:glow_berries", "minecraft:glow_berries", "AGRICULTURE", 5, 2, 6, True, False, 8, 20, seasons=ALL_SEASONS),
        # Lv 7-10 Metropolis staple crop demand
        _good("mnera:metro_wheat_demand", "minecraft:wheat", "AGRICULTURE", 4, 7, 10, False, True, 16, 40, seasons=["SPRING", "SUMMER", "AUTUMN"], demand_biomes=["desert", "snowy"], optional_tag="#crops/wheat"),
        _good("mnera:metro_carrot_demand", "minecraft:carrot", "AGRICULTURE", 4, 7, 10, False, True, 16, 40, seasons=["SPRING", "SUMMER", "AUTUMN"], demand_biomes=["desert", "snowy"], optional_tag="#crops/carrot"),
        _good("mnera:metro_potato_demand", "minecraft:potato", "AGRICULTURE", 4, 7, 10, False, True, 16, 40, seasons=["SPRING", "SUMMER", "AUTUMN"], demand_biomes=["desert", "snowy"], optional_tag="#crops/potato"),
        # Lv 1-6 Rural & developing mining, metal, fuel, timber (desert), and basic supplies buys
        _good("mnera:coal", "minecraft:coal", "MINING", 4, 1, 6, False, True, 12, 32, demand_biomes=["snowy", "plains", "jungle", "swamp"], demand_seasons=["WINTER"], long_term=True),
        _good("mnera:charcoal", "minecraft:charcoal", "MINING", 4, 1, 4, False, True, 12, 32, demand_biomes=["desert", "snowy"], demand_seasons=["WINTER"], long_term=True),
        _good("mnera:copper_ingot", "minecraft:copper_ingot", "METAL", 5, 1, 6, False, True, 8, 24, demand_biomes=["plains", "taiga", "savanna"], optional_tag="#ingots/copper", long_term=True),
        _good("mnera:iron_ingot", "minecraft:iron_ingot", "METAL", 9, 1, 6, False, True, 6, 20, demand_biomes=["plains", "savanna", "jungle", "swamp", "taiga"], optional_tag="#ingots/iron", long_term=True),
        _good("mnera:cobblestone", "minecraft:cobblestone", "MINING", 1, 1, 4, False, True, 32, 64, demand_biomes=["desert", "swamp"], optional_tag="#cobblestones", long_term=True),
        _good("mnera:stone", "minecraft:stone", "MINING", 2, 1, 6, False, True, 24, 64, demand_biomes=["desert", "plains", "savanna", "jungle", "swamp"], optional_tag="#stones", long_term=True),
        _good("mnera:flint", "minecraft:flint", "MINING", 3, 1, 4, False, True, 10, 24, demand_biomes=["taiga", "snowy"], long_term=True),
        _good("mnera:torch", "minecraft:torch", "BUILDING", 2, 1, 4, False, True, 16, 48, demand_biomes=["snowy", "savanna", "jungle", "swamp"], demand_seasons=["WINTER"], long_term=True),
        _good("mnera:oak_log_demand", "minecraft:oak_log", "FORESTRY", 4, 1, 5, False, True, 12, 32, biome_exclusive=True, demand_biomes=["desert"], demand_seasons=["WINTER"], optional_tag="#minecraft:logs"),
        # Lv 4-7 Developing town sells & buys
        _good("mnera:paper", "minecraft:paper", "TEXTILE", 4, 4, 7, True, False, 12, 32),
        _good("mnera:book", "minecraft:book", "TEXTILE", 12, 4, 7, True, False, 4, 12),
        _good("mnera:glass", "minecraft:glass", "BUILDING", 4, 4, 7, True, False, 12, 32, biomes=["desert"]),
        _good("mnera:brick", "minecraft:brick", "BUILDING", 5, 4, 7, True, False, 12, 32),
        _good("mnera:terracotta", "minecraft:terracotta", "BUILDING", 5, 4, 7, True, False, 12, 32, biomes=["desert", "savanna"]),
        _good("mnera:red_dye", "minecraft:red_dye", "TEXTILE", 4, 4, 6, True, False, 8, 24, biomes=["savanna"]),
        _good("mnera:book_unbreaking_1", "minecraft:enchanted_book", "ENCHANTED_BOOK", 90, 4, 6, True, False, 1, 2, tier="TIER_1", biomes=["snowy"], enchantment="minecraft:unbreaking:1"),
        _good("mnera:book_efficiency_2", "minecraft:enchanted_book", "ENCHANTED_BOOK", 110, 4, 6, True, False, 1, 2, tier="TIER_1", biomes=["snowy"], enchantment="minecraft:efficiency:2"),
        _good("mnera:book_protection_2", "minecraft:enchanted_book", "ENCHANTED_BOOK", 110, 4, 6, True, False, 1, 2, tier="TIER_1", biomes=["snowy"], enchantment="minecraft:protection:2"),
        _good("mnera:gold_ingot", "minecraft:gold_ingot", "METAL", 22, 4, 8, False, True, 4, 14, tier="TIER_1", demand_biomes=["desert", "savanna"], optional_tag="#ingots/gold"),
        _good("mnera:redstone", "minecraft:redstone", "INDUSTRIAL", 6, 4, 8, False, True, 12, 32, tier="TIER_1", demand_biomes=["taiga", "plains"], optional_tag="#dusts/redstone"),
        _good("mnera:lapis_lazuli", "minecraft:lapis_lazuli", "MINING", 7, 4, 8, False, True, 8, 24, tier="TIER_1", demand_biomes=["desert", "snowy"], optional_tag="#gems/lapis"),
        _good("mnera:quartz", "minecraft:quartz", "MINING", 10, 5, 8, False, True, 8, 24, tier="TIER_2", demand_biomes=["plains", "desert"], optional_tag="#gems/quartz"),
        _good("mnera:piston", "minecraft:piston", "INDUSTRIAL", 24, 4, 7, False, True, 2, 8, tier="TIER_1", demand_biomes=["taiga", "jungle"]),
        _good("mnera:repeater", "minecraft:repeater", "INDUSTRIAL", 20, 4, 7, False, True, 3, 10, tier="TIER_1", demand_biomes=["taiga", "plains"]),
        _good("mnera:bread", "minecraft:bread", "FOOD_BASIC", 7, 2, 6, False, True, 8, 24, demand_biomes=["desert", "snowy", "taiga", "savanna", "swamp"], demand_seasons=["WINTER"], optional_tag="#foods/bread"),
        _good("mnera:baked_potato", "minecraft:baked_potato", "FOOD_BASIC", 7, 3, 6, False, True, 8, 24, demand_biomes=["desert", "snowy", "taiga"], demand_seasons=["WINTER"]),
        _good("mnera:cooked_porkchop", "minecraft:cooked_porkchop", "FOOD_BASIC", 11, 4, 7, False, True, 6, 18, demand_biomes=["desert", "snowy", "taiga", "savanna", "swamp"], demand_seasons=["WINTER"], optional_tag="#foods/cooked_pork"),
        # Lv 7-10 Metropolis fine cuisine, industrial buys, rare books & endgame sells
        _good("mnera:golden_carrot", "minecraft:golden_carrot", "FOOD_FINE", 26, 7, 10, False, True, 6, 18, tier="TIER_1", demand_biomes=["desert", "snowy"], weekly_limit=96, when_loaded={"avera": {"basePrice": 12}}),
        _good("mnera:cooked_beef", "minecraft:cooked_beef", "FOOD_FINE", 14, 7, 10, False, True, 8, 24, tier="TIER_0", demand_biomes=["desert", "snowy", "taiga", "savanna", "swamp"], demand_seasons=["WINTER"], optional_tag="#foods/cooked_beef"),
        _good("mnera:pumpkin_pie", "minecraft:pumpkin_pie", "FOOD_FINE", 18, 7, 10, False, True, 6, 16, tier="TIER_1", demand_biomes=["plains", "taiga", "snowy"], demand_seasons=["AUTUMN", "WINTER"]),
        _good("mnera:cake", "minecraft:cake", "FOOD_FINE", 32, 7, 10, False, True, 2, 6, tier="TIER_1", demand_biomes=["plains", "desert"]),
        _good("mnera:rabbit_stew", "minecraft:rabbit_stew", "FOOD_FINE", 28, 7, 10, False, True, 3, 10, tier="TIER_1", demand_biomes=["snowy", "taiga", "swamp"], demand_seasons=["WINTER"]),
        _good("mnera:glowstone_dust", "minecraft:glowstone_dust", "INDUSTRIAL", 14, 7, 10, False, True, 8, 24, tier="TIER_2", demand_biomes=["snowy", "swamp", "jungle"], demand_seasons=["WINTER"], optional_tag="#dusts/glowstone"),
        _good("mnera:blaze_powder", "minecraft:blaze_powder", "INDUSTRIAL", 24, 7, 10, False, True, 4, 14, tier="TIER_2", demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"]),
        _good("mnera:obsidian", "minecraft:obsidian", "INDUSTRIAL", 18, 7, 10, False, True, 6, 18, tier="TIER_2", demand_biomes=["desert", "savanna"], optional_tag="#obsidians"),
        _good("mnera:diamond", "minecraft:diamond", "METAL", 140, 7, 10, False, True, 1, 4, tier="TIER_2", demand_biomes=["plains", "desert", "snowy"], optional_tag="#gems/diamond"),
        _good("mnera:book_mending", "minecraft:enchanted_book", "ENCHANTED_BOOK", 480, 7, 10, True, False, 1, 2, tier="TIER_3", biomes=["snowy"], enchantment="minecraft:mending:1"),
        _good("mnera:book_efficiency_5", "minecraft:enchanted_book", "ENCHANTED_BOOK", 420, 7, 10, True, False, 1, 2, tier="TIER_3", biomes=["snowy"], enchantment="minecraft:efficiency:5"),
        _good("mnera:book_fortune_3", "minecraft:enchanted_book", "ENCHANTED_BOOK", 450, 7, 10, True, False, 1, 2, tier="TIER_3", biomes=["snowy"], enchantment="minecraft:fortune:3"),
        _good("mnera:book_unbreaking_3", "minecraft:enchanted_book", "ENCHANTED_BOOK", 360, 7, 10, True, False, 1, 2, tier="TIER_2", biomes=["snowy"], enchantment="minecraft:unbreaking:3"),
        _good("mnera:book_sharpness_5", "minecraft:enchanted_book", "ENCHANTED_BOOK", 430, 7, 10, True, False, 1, 2, tier="TIER_3", enchantment="minecraft:sharpness:5"),
        _good("mnera:book_protection_4", "minecraft:enchanted_book", "ENCHANTED_BOOK", 410, 7, 10, True, False, 1, 2, tier="TIER_3", enchantment="minecraft:protection:4"),
        _good("mnera:name_tag", "minecraft:name_tag", "RARE_ALLOY", 85, 7, 10, True, False, 1, 4, tier="TIER_1"),
        _good("mnera:amethyst_shard", "minecraft:amethyst_shard", "RARE_ALLOY", 24, 7, 10, True, False, 6, 18, tier="TIER_1"),
        _good("mnera:prismarine_crystals", "minecraft:prismarine_crystals", "RARE_ALLOY", 30, 7, 10, True, False, 6, 16, tier="TIER_2"),
        _good("mnera:echo_shard", "minecraft:echo_shard", "RARE_ALLOY", 320, 8, 10, True, False, 1, 3, tier="TIER_3", weekly_limit=4),
        _good("mnera:heart_of_the_sea", "minecraft:heart_of_the_sea", "RARE_ALLOY", 650, 8, 10, True, False, 1, 2, tier="TIER_3"),
        _good("mnera:totem_of_undying", "minecraft:totem_of_undying", "ENDGAME", 850, 9, 10, True, False, 1, 1, tier="TIER_4"),
        _good("mnera:netherite_scrap", "minecraft:netherite_scrap", "RARE_ALLOY", 550, 9, 10, True, False, 1, 2, tier="TIER_4", weekly_limit=6),
        _good("mnera:ancient_debris", "minecraft:ancient_debris", "ENDGAME", 950, 10, 10, True, False, 1, 2, tier="TIER_5", weekly_limit=2),
        _good("mnera:netherite_upgrade_template", "minecraft:netherite_upgrade_smithing_template", "ENDGAME", 1100, 10, 10, True, False, 1, 1, tier="TIER_5"),
    ],
}

GOODS_MHERA = {
    "_comment": "Built-in Machinera (mhera) trade goods — auto-filtered when mhera is absent.",
    "replace": False,
    "goods": [
        _good("mnera:mhera_sticky_resin", "mhera:resin", "FORESTRY", 6, 1, 5, True, False, 6, 20, seasons=["SPRING", "SUMMER", "AUTUMN"], biomes=["plains", "taiga"], required_mod="mhera"),
        _good("mnera:mhera_rubber", "mhera:rubber", "INDUSTRIAL", 5, 3, 6, True, False, 6, 18, tier="TIER_1", required_mod="mhera"),
        _good("mnera:mhera_terra_wart", "mhera:terra_wart", "AGRICULTURE", 45, 6, 9, True, False, 3, 10, tier="TIER_2", seasons=ALL_SEASONS, required_mod="mhera"),
        _good("mnera:mhera_tin_ingot", "mhera:tin_ingot", "METAL", 6, 1, 5, False, True, 8, 24, optional_tag="#ingots/tin", required_mod="mhera", long_term=True),
        _good("mnera:mhera_lead_ingot", "mhera:lead_ingot", "METAL", 7, 1, 5, False, True, 8, 24, optional_tag="#ingots/lead", required_mod="mhera", long_term=True),
        _good("mnera:mhera_bronze_ingot", "mhera:bronze_ingot", "METAL", 14, 4, 9, False, True, 6, 18, tier="TIER_1", optional_tag="#ingots/bronze", required_mod="mhera"),
        _good("mnera:mhera_silver_ingot", "mhera:silver_ingot", "METAL", 20, 4, 8, False, True, 4, 14, tier="TIER_1", optional_tag="#ingots/silver", required_mod="mhera"),
        _good("mnera:mhera_steel_ingot", "mhera:steel_ingot", "RARE_ALLOY", 26, 5, 10, False, True, 4, 14, tier="TIER_2", optional_tag="#ingots/steel", required_mod="mhera"),
        _good("mnera:mhera_circuit", "mhera:circuit", "INDUSTRIAL", 56, 4, 7, False, True, 2, 8, tier="TIER_1", optional_tag="#circuits/basic", required_mod="mhera", weekly_limit=32),
        _good("mnera:mhera_advanced_circuit", "mhera:advanced_circuit", "INDUSTRIAL", 128, 6, 9, False, True, 1, 5, tier="TIER_2", optional_tag="#circuits/advanced", required_mod="mhera", weekly_limit=16),
        _good("mnera:mhera_copper_cable", "mhera:copper_cable", "INDUSTRIAL", 3, 4, 6, False, True, 12, 32, tier="TIER_1", optional_tag="#cables/copper", required_mod="mhera", weekly_limit=128),
        _good("mnera:mhera_re_battery", "mhera:re_battery", "INDUSTRIAL", 28, 4, 7, False, True, 2, 6, tier="TIER_1", required_mod="mhera"),
        _good("mnera:mhera_energy_crystal", "mhera:energy_crystal", "INDUSTRIAL", 640, 7, 10, False, True, 1, 3, tier="TIER_3", required_mod="mhera", weekly_limit=4),
        _good("mnera:mhera_alloy", "mhera:alloy", "RARE_ALLOY", 120, 7, 10, True, False, 2, 6, tier="TIER_3", required_mod="mhera"),
        _good("mnera:mhera_carbon_plate", "mhera:carbon_plate", "RARE_ALLOY", 95, 7, 10, True, False, 2, 6, tier="TIER_3", required_mod="mhera"),
        _good("mnera:mhera_scrap_box", "mhera:scrap_box", "INDUSTRIAL", 42, 5, 9, True, True, 4, 12, tier="TIER_2", required_mod="mhera", weekly_limit=24),
        _good("mnera:mhera_reactor_coolant_cell", "mhera:reactor_coolant_cell", "INDUSTRIAL", 68, 7, 9, False, True, 2, 6, tier="TIER_3", required_mod="mhera", weekly_limit=8),
        _good("mnera:mhera_mox_fuel_rod", "mhera:mox_fuel_rod", "RARE_ALLOY", 1200, 9, 10, False, True, 1, 3, tier="TIER_4", required_mod="mhera", weekly_limit=1),
        _good("mnera:mhera_uu_matter_cell", "mhera:uu_matter_cell", "ENDGAME", 620, 9, 10, True, True, 1, 3, tier="TIER_4", required_mod="mhera", weekly_limit=1),
        _good("mnera:mhera_iridium_shard", "mhera:iridium_shard", "ENDGAME", 160, 10, 10, True, False, 1, 3, tier="TIER_5", required_mod="mhera", weekly_limit=12),
        _good("mnera:mhera_mineral_salt", "mhera:mineral_salt", "INDUSTRIAL", 6, 1, 5, True, False, 8, 24, tier="TIER_0", required_mod="mhera", weekly_limit=96, biomes=["desert", "swamp"]),
        _good("mnera:mhera_sulfur_dust", "mhera:sulfur_dust", "INDUSTRIAL", 9, 3, 7, True, False, 6, 18, tier="TIER_1", required_mod="mhera", weekly_limit=64, biomes=["desert", "plains"]),
        _good("mnera:mhera_coke", "mhera:coke", "INDUSTRIAL", 8, 3, 6, False, True, 10, 28, tier="TIER_1", required_mod="mhera", weekly_limit=96, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"]),
        _good("mnera:mhera_cf_powder", "mhera:cf_powder", "BUILDING", 12, 3, 6, False, True, 8, 24, tier="TIER_1", required_mod="mhera", weekly_limit=96),
        _good("mnera:mhera_filled_tin_can", "mhera:filled_tin_can", "FOOD_BASIC", 6, 4, 7, False, True, 8, 20, tier="TIER_1", required_mod="mhera", weekly_limit=96, demand_biomes=["desert", "snowy"], demand_seasons=["WINTER"]),
        _good("mnera:mhera_single_use_battery", "mhera:single_use_battery", "INDUSTRIAL", 5, 3, 6, True, False, 8, 24, tier="TIER_1", required_mod="mhera", weekly_limit=64),
        _good("mnera:mhera_creosote_cell", "mhera:creosote_cell", "INDUSTRIAL", 20, 3, 7, False, True, 4, 12, tier="TIER_1", required_mod="mhera", weekly_limit=48),
        _good("mnera:mhera_fertilizer_slurry_cell", "mhera:fertilizer_slurry_cell", "INDUSTRIAL", 24, 4, 7, False, True, 4, 12, tier="TIER_1", required_mod="mhera", weekly_limit=48, demand_biomes=["plains"], demand_seasons=["SPRING"]),
        _good("mnera:mhera_organic_herbicide_cell", "mhera:organic_herbicide_cell", "INDUSTRIAL", 42, 4, 7, False, True, 3, 10, tier="TIER_1", required_mod="mhera", weekly_limit=32, demand_biomes=["plains", "savanna"], demand_seasons=["SPRING"]),
        _good("mnera:mhera_coolant_cell", "mhera:coolant_cell", "INDUSTRIAL", 36, 4, 8, False, True, 4, 12, tier="TIER_1", required_mod="mhera", weekly_limit=48),
        _good("mnera:mhera_biogas_cell", "mhera:biogas_cell", "INDUSTRIAL", 26, 4, 8, False, True, 4, 14, tier="TIER_1", required_mod="mhera", weekly_limit=48, demand_biomes=["snowy"], demand_seasons=["WINTER"]),
        _good("mnera:mhera_hydrogen_cell", "mhera:hydrogen_cell", "INDUSTRIAL", 30, 5, 9, False, True, 3, 10, tier="TIER_2", required_mod="mhera", weekly_limit=48),
        _good("mnera:mhera_sodium_hydroxide_cell", "mhera:sodium_hydroxide_cell", "INDUSTRIAL", 38, 5, 9, False, True, 3, 10, tier="TIER_2", required_mod="mhera", weekly_limit=32),
        _good("mnera:mhera_chlorine_cell", "mhera:chlorine_cell", "INDUSTRIAL", 42, 5, 9, False, True, 3, 10, tier="TIER_2", required_mod="mhera", weekly_limit=32),
        _good("mnera:mhera_heavy_water_cell", "mhera:heavy_water_cell", "RARE_ALLOY", 95, 7, 10, False, True, 2, 6, tier="TIER_3", required_mod="mhera", weekly_limit=12),
        _good("mnera:mhera_electric_motor", "mhera:electric_motor", "INDUSTRIAL", 86, 4, 7, False, True, 3, 10, tier="TIER_1", required_mod="mhera", weekly_limit=24),
        _good("mnera:mhera_reinforced_stone", "mhera:reinforced_stone", "BUILDING", 20, 5, 8, False, True, 8, 24, tier="TIER_2", required_mod="mhera", weekly_limit=96),
        _good("mnera:mhera_reinforced_glass", "mhera:reinforced_glass", "BUILDING", 42, 5, 8, False, True, 6, 18, tier="TIER_2", required_mod="mhera", weekly_limit=64),
        _good("mnera:mhera_glass_fibre_cable", "mhera:glass_fibre_cable", "INDUSTRIAL", 42, 7, 10, False, True, 4, 12, tier="TIER_3", required_mod="mhera", weekly_limit=64),
        _good("mnera:mhera_overclocker_upgrade", "mhera:overclocker_upgrade", "INDUSTRIAL", 108, 6, 9, False, True, 2, 6, tier="TIER_2", required_mod="mhera", weekly_limit=12),
        _good("mnera:mhera_iodine_tablet", "mhera:iodine_tablet", "RARE_ALLOY", 32, 7, 10, True, False, 2, 8, tier="TIER_3", required_mod="mhera", weekly_limit=16),
        _good("mnera:mhera_uranium_ingot", "mhera:uranium_ingot", "RARE_ALLOY", 110, 7, 10, False, True, 2, 6, tier="TIER_3", required_mod="mhera", weekly_limit=8, optional_tag="#ingots/uranium"),
        _good("mnera:mhera_small_uranium_235", "mhera:small_uranium_235", "RARE_ALLOY", 65, 8, 10, True, False, 1, 4, tier="TIER_3", required_mod="mhera", weekly_limit=4),
        _good("mnera:mhera_uranium", "mhera:uranium", "RARE_ALLOY", 900, 8, 10, False, True, 1, 4, tier="TIER_3", required_mod="mhera", weekly_limit=2),
        _good("mnera:mhera_uranium_fuel_rod", "mhera:uranium_fuel_rod", "RARE_ALLOY", 960, 8, 10, True, False, 1, 2, tier="TIER_3", required_mod="mhera", weekly_limit=2),
        _good("mnera:mhera_thick_neutron_reflector", "mhera:thick_neutron_reflector", "RARE_ALLOY", 220, 8, 10, True, False, 1, 2, tier="TIER_3", required_mod="mhera", weekly_limit=2),
        _good("mnera:mhera_carbon_rotor", "mhera:carbon_rotor", "RARE_ALLOY", 1400, 7, 10, True, False, 1, 2, tier="TIER_3", required_mod="mhera", weekly_limit=1),
        _good("mnera:mhera_lapotron_crystal", "mhera:lapotron_crystal", "RARE_ALLOY", 960, 9, 10, False, True, 1, 2, tier="TIER_4", required_mod="mhera", weekly_limit=2),
        _good("mnera:mhera_rtg_pellet", "mhera:rtg_pellet", "ENDGAME", 960, 9, 10, False, True, 1, 2, tier="TIER_4", required_mod="mhera", weekly_limit=1),
    ],
}

GOODS_ECERA = {
    "_comment": "Built-in Ecolera (ecera) clean-energy, gas & photonic trade goods — auto-filtered when ecera is absent.",
    "replace": False,
    "goods": [
        _good("mnera:ecera_culture_medium_cell", "ecera:culture_medium_cell", "INDUSTRIAL", 18, 3, 7, False, True, 4, 12, tier="TIER_1", required_mod="ecera"),
        _good("mnera:ecera_water_gas_cell", "ecera:water_gas_cell", "INDUSTRIAL", 24, 4, 8, False, True, 4, 14, tier="TIER_1", required_mod="ecera"),
        _good("mnera:ecera_methane_ice_cluster", "ecera:methane_ice_cluster", "MINING", 28, 4, 8, True, False, 4, 12, tier="TIER_1", biomes=["snowy"], required_mod="ecera"),
        _good("mnera:ecera_natural_gas_cell", "ecera:natural_gas_cell", "INDUSTRIAL", 64, 5, 9, False, True, 3, 10, tier="TIER_2", required_mod="ecera"),
        _good("mnera:ecera_sunnarium", "ecera:sunnarium", "RARE_ALLOY", 320, 8, 10, False, True, 1, 3, tier="TIER_3", required_mod="ecera", weekly_limit=6),
        _good("mnera:ecera_sunnarium_alloy", "ecera:sunnarium_alloy", "RARE_ALLOY", 1300, 9, 10, False, True, 1, 2, tier="TIER_4", required_mod="ecera", weekly_limit=3),
        _good("mnera:ecera_mt_core", "ecera:mt_core", "ENDGAME", 1100, 9, 10, True, True, 1, 2, tier="TIER_4", required_mod="ecera", weekly_limit=2),
        _good("mnera:ecera_iridium_ingot", "ecera:iridium_ingot", "ENDGAME", 1150, 10, 10, True, True, 1, 2, tier="TIER_5", optional_tag="#ingots/iridium", required_mod="ecera", weekly_limit=2),
        _good("mnera:ecera_pv_power_upgrade", "ecera:pv_power_upgrade", "INDUSTRIAL", 420, 5, 8, False, True, 2, 6, tier="TIER_2", required_mod="ecera", weekly_limit=6, demand_biomes=["desert", "savanna"]),
        _good("mnera:ecera_irradiant_glass_pane", "ecera:irradiant_glass_pane", "INDUSTRIAL", 96, 7, 9, False, True, 4, 12, tier="TIER_3", required_mod="ecera", weekly_limit=24),
        _good("mnera:ecera_sunnarium_part", "ecera:sunnarium_part", "INDUSTRIAL", 72, 7, 9, True, False, 1, 3, tier="TIER_3", required_mod="ecera", weekly_limit=3, biomes=["desert", "savanna"]),
        _good("mnera:ecera_megastructure_component", "ecera:megastructure_component", "INDUSTRIAL", 380, 7, 10, False, True, 3, 10, tier="TIER_3", required_mod="ecera", weekly_limit=8),
        _good("mnera:ecera_irradiant_uranium", "ecera:irradiant_uranium", "INDUSTRIAL", 230, 9, 10, False, True, 2, 6, tier="TIER_4", required_mod="ecera", weekly_limit=6),
        _good("mnera:ecera_irradiant_uranium_rod", "ecera:irradiant_uranium_rod", "INDUSTRIAL", 360, 9, 10, True, False, 1, 2, tier="TIER_4", required_mod="ecera", weekly_limit=2),
        _good("mnera:ecera_enriched_sunnarium", "ecera:enriched_sunnarium", "RARE_ALLOY", 2200, 9, 10, False, True, 1, 2, tier="TIER_4", required_mod="ecera", weekly_limit=2),
        _good("mnera:ecera_irradiant_reinforced_plate", "ecera:irradiant_reinforced_plate", "ENDGAME", 2500, 10, 10, False, True, 1, 2, tier="TIER_5", required_mod="ecera", weekly_limit=1),
        _good("mnera:ecera_enriched_sunnarium_alloy", "ecera:enriched_sunnarium_alloy", "ENDGAME", 7600, 10, 10, False, True, 1, 2, tier="TIER_5", required_mod="ecera", weekly_limit=1),
        _good("mnera:ecera_quantum_core", "ecera:quantum_core", "ENDGAME", 34000, 10, 10, True, True, 1, 1, tier="TIER_5", required_mod="ecera", weekly_limit=1),
    ],
}

GOODS_TRERA = {
    "_comment": "Transitera logistics equipment and components.",
    "replace": False,
    "goods": [
        _good("mnera:trera_rf_chip_1", "trera:rf_chip_1", "INDUSTRIAL", 220, 4, 7, False, True, 1, 3, tier="TIER_1", required_mod="trera", weekly_limit=6),
        _good("mnera:trera_rf_chip_2", "trera:rf_chip_2", "INDUSTRIAL", 460, 6, 9, False, True, 1, 2, tier="TIER_2", required_mod="trera", weekly_limit=3),
        _good("mnera:trera_rf_chip_3", "trera:rf_chip_3", "INDUSTRIAL", 2000, 9, 10, False, True, 1, 1, tier="TIER_4", required_mod="trera", weekly_limit=1),
        _good("mnera:trera_electric_cargo_boat", "trera:electric_cargo_boat", "INDUSTRIAL", 720, 5, 8, False, True, 1, 2, tier="TIER_1", required_mod="trera", weekly_limit=2, demand_biomes=["plains", "swamp", "jungle"]),
        _good("mnera:trera_transport_drone", "trera:transport_drone", "INDUSTRIAL", 700, 6, 9, False, True, 1, 2, tier="TIER_2", required_mod="trera", weekly_limit=2, demand_biomes=["desert", "snowy", "taiga", "savanna"]),
        _good("mnera:trera_heavy_transport_drone", "trera:heavy_transport_drone", "INDUSTRIAL", 3000, 8, 10, False, True, 1, 1, tier="TIER_3", required_mod="trera", weekly_limit=1, demand_biomes=["desert", "snowy", "taiga", "savanna"]),
        _good("mnera:trera_chunk_loading_upgrade", "trera:chunk_loading_upgrade", "INDUSTRIAL", 1100, 8, 10, True, False, 1, 1, tier="TIER_3", required_mod="trera", weekly_limit=1),
    ],
}

GOODS_AVERA = {
    "_comment": "Advera supplies and optional rematch seals.",
    "replace": False,
    "goods": [
        _good("mnera:avera_inorganic_mana_cell", "avera:inorganic_mana_cell", "INDUSTRIAL", 18, 5, 8, False, True, 4, 14, tier="TIER_2", required_mod="avera", weekly_limit=48),
        _good("mnera:avera_organic_mana_cell", "avera:organic_mana_cell", "INDUSTRIAL", 20, 5, 8, False, True, 4, 14, tier="TIER_2", required_mod="avera", weekly_limit=48, demand_biomes=["swamp", "jungle", "taiga"]),
        _good("mnera:avera_unstable_mana_cell", "avera:unstable_mana_cell", "INDUSTRIAL", 28, 6, 9, False, True, 3, 10, tier="TIER_2", required_mod="avera", weekly_limit=32),
        _good("mnera:avera_healing_hot_spring_cell", "avera:healing_hot_spring_cell", "INDUSTRIAL", 216, 7, 10, True, True, 3, 10, tier="TIER_3", required_mod="avera", weekly_limit=12, demand_biomes=["snowy", "taiga", "swamp"], demand_seasons=["WINTER"], when_loaded={"aether": {"basePrice": 48}}),
        _good("mnera:avera_unstable_mana_bomb", "avera:unstable_mana_bomb", "INDUSTRIAL", 18, 5, 9, True, False, 4, 12, tier="TIER_2", required_mod="avera", weekly_limit=12),
        _good("mnera:avera_healing_spring_bomb", "avera:healing_spring_bomb", "INDUSTRIAL", 24, 7, 10, True, False, 4, 10, tier="TIER_3", required_mod="avera", weekly_limit=10),
        _good("mnera:avera_divine_crystal_dust", "avera:divine_crystal_dust", "RARE_ALLOY", 190, 7, 9, True, False, 2, 6, tier="TIER_3", required_mod="avera", weekly_limit=6, when_loaded={"aether": {"basePrice": 8, "minLevel": 5, "industrialTierRequired": "TIER_2", "isSellableByVillage": False, "isBuyableByVillage": True, "baseMinQty": 6, "baseMaxQty": 16, "weeklyLimit": 16}}),
        _good("mnera:avera_mana_coolant_cell_60k", "avera:mana_coolant_cell_60k", "INDUSTRIAL", 320, 8, 10, True, False, 1, 1, tier="TIER_3", required_mod="avera", weekly_limit=1),
        _good("mnera:avera_tf_naga_seal", "avera:tf_naga_seal", "ENDGAME", 220, 7, 10, False, True, 1, 2, tier="TIER_2", required_mod="twilightforest", weekly_limit=2),
        _good("mnera:avera_tf_lich_seal", "avera:tf_lich_seal", "ENDGAME", 290, 7, 10, False, True, 1, 2, tier="TIER_2", required_mod="twilightforest", weekly_limit=2),
        _good("mnera:avera_tf_minoshroom_seal", "avera:tf_minoshroom_seal", "ENDGAME", 250, 7, 10, False, True, 1, 2, tier="TIER_2", required_mod="twilightforest", weekly_limit=2),
        _good("mnera:avera_tf_hydra_seal", "avera:tf_hydra_seal", "ENDGAME", 540, 8, 10, False, True, 1, 2, tier="TIER_3", required_mod="twilightforest", weekly_limit=1),
        _good("mnera:avera_tf_knight_phantom_seal", "avera:tf_knight_phantom_seal", "ENDGAME", 380, 8, 10, False, True, 1, 2, tier="TIER_3", required_mod="twilightforest", weekly_limit=1),
        _good("mnera:avera_tf_ur_ghast_seal", "avera:tf_ur_ghast_seal", "ENDGAME", 520, 8, 10, False, True, 1, 2, tier="TIER_3", required_mod="twilightforest", weekly_limit=1),
        _good("mnera:avera_tf_alpha_yeti_seal", "avera:tf_alpha_yeti_seal", "ENDGAME", 500, 9, 10, False, True, 1, 2, tier="TIER_4", required_mod="twilightforest", weekly_limit=1),
        _good("mnera:avera_tf_snow_queen_seal", "avera:tf_snow_queen_seal", "ENDGAME", 960, 9, 10, False, True, 1, 2, tier="TIER_4", required_mod="twilightforest", weekly_limit=1),
        _good("mnera:avera_aether_slider_seal", "avera:aether_slider_seal", "ENDGAME", 280, 7, 10, False, True, 1, 1, tier="TIER_2", required_mod="aether", weekly_limit=1),
        _good("mnera:avera_aether_valkyrie_queen_seal", "avera:aether_valkyrie_queen_seal", "ENDGAME", 480, 8, 10, False, True, 1, 1, tier="TIER_3", required_mod="aether", weekly_limit=1),
        _good("mnera:avera_aether_sun_spirit_seal", "avera:aether_sun_spirit_seal", "ENDGAME", 980, 9, 10, False, True, 1, 1, tier="TIER_4", required_mod="aether", weekly_limit=1),
    ],
}

GOODS_FARMERS_DELIGHT = {
    "_comment": "Built-in Farmer's Delight crops & Lv 7-10 fine meals — auto-filtered when farmersdelight is absent.",
    "replace": False,
    "goods": [
        _good("mnera:fd_onion", "farmersdelight:onion", "AGRICULTURE", 4, 1, 6, True, False, 10, 28, seasons=["SPRING", "AUTUMN"], biomes=["plains"], optional_tag="#crops/onion", required_mod="farmersdelight"),
        _good("mnera:fd_cabbage", "farmersdelight:cabbage", "AGRICULTURE", 5, 1, 6, True, False, 8, 24, seasons=["SPRING", "AUTUMN", "WINTER"], biomes=["plains", "snowy"], optional_tag="#crops/cabbage", required_mod="farmersdelight"),
        _good("mnera:fd_cabbage_leaf", "farmersdelight:cabbage_leaf", "AGRICULTURE", 3, 1, 6, True, False, 12, 32, seasons=["SPRING", "AUTUMN", "WINTER"], biomes=["plains", "snowy"], required_mod="farmersdelight"),
        _good("mnera:fd_tomato", "farmersdelight:tomato", "AGRICULTURE", 4, 1, 6, True, False, 10, 28, seasons=["SUMMER", "AUTUMN"], biomes=["savanna", "plains"], optional_tag="#crops/tomato", required_mod="farmersdelight"),
        _good("mnera:fd_rice", "farmersdelight:rice", "AGRICULTURE", 4, 2, 6, True, False, 10, 28, seasons=["SUMMER", "AUTUMN"], optional_tag="#crops/rice", required_mod="farmersdelight"),
        _good("mnera:fd_rice_panicle", "farmersdelight:rice_panicle", "AGRICULTURE", 4, 2, 6, True, False, 10, 28, seasons=["SUMMER", "AUTUMN"], required_mod="farmersdelight"),
        _good("mnera:fd_beef_stew", "farmersdelight:beef_stew", "FOOD_FINE", 34, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="farmersdelight"),
        _good("mnera:fd_chicken_soup", "farmersdelight:chicken_soup", "FOOD_FINE", 32, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="farmersdelight"),
        _good("mnera:fd_vegetable_soup", "farmersdelight:vegetable_soup", "FOOD_FINE", 28, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="farmersdelight"),
        _good("mnera:fd_fried_rice", "farmersdelight:fried_rice", "FOOD_FINE", 30, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, required_mod="farmersdelight"),
        _good("mnera:fd_pasta_with_meatballs", "farmersdelight:pasta_with_meatballs", "FOOD_FINE", 38, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, required_mod="farmersdelight"),
        _good("mnera:fd_roast_chicken", "farmersdelight:roast_chicken", "FOOD_FINE", 44, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="farmersdelight"),
        _good("mnera:fd_honey_glazed_ham", "farmersdelight:honey_glazed_ham", "FOOD_FINE", 46, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="farmersdelight"),
        _good("mnera:fd_shepherds_pie", "farmersdelight:shepherds_pie", "FOOD_FINE", 42, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="farmersdelight"),
        _good("mnera:fd_stuffed_pumpkin", "farmersdelight:stuffed_pumpkin", "FOOD_FINE", 45, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="farmersdelight"),
    ],
}

GOODS_KALEIDOSCOPE_COOKERY = {
    "_comment": "Built-in Kaleidoscope Cookery crops & Lv 7-10 gourmet meals — auto-filtered when kaleidoscope_cookery is absent.",
    "replace": False,
    "goods": [
        _good("mnera:kc_lettuce", "kaleidoscope_cookery:lettuce", "AGRICULTURE", 4, 1, 6, True, False, 10, 28, seasons=["SPRING", "AUTUMN"], biomes=["plains"], optional_tag="#crops/lettuce", required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_tomato", "kaleidoscope_cookery:tomato", "AGRICULTURE", 4, 1, 6, True, False, 10, 28, seasons=["SUMMER", "AUTUMN"], biomes=["savanna"], optional_tag="#crops/tomato", required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_chili", "kaleidoscope_cookery:chili", "AGRICULTURE", 5, 2, 6, True, False, 8, 24, seasons=["SUMMER", "AUTUMN"], biomes=["savanna"], optional_tag="#crops/chili", required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_red_chili", "kaleidoscope_cookery:red_chili", "AGRICULTURE", 5, 2, 6, True, False, 8, 24, seasons=["SUMMER", "AUTUMN"], biomes=["savanna"], required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_green_chili", "kaleidoscope_cookery:green_chili", "AGRICULTURE", 5, 2, 6, True, False, 8, 24, seasons=["SUMMER", "AUTUMN"], biomes=["savanna"], required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_rice", "kaleidoscope_cookery:rice", "AGRICULTURE", 4, 2, 6, True, False, 10, 28, seasons=["SUMMER", "AUTUMN"], optional_tag="#crops/rice", required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_wild_rice", "kaleidoscope_cookery:wild_rice", "AGRICULTURE", 5, 2, 6, True, False, 8, 24, seasons=["SUMMER", "AUTUMN"], required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_tea_leaf", "kaleidoscope_cookery:tea_leaf", "AGRICULTURE", 7, 3, 7, True, False, 8, 20, seasons=["SPRING", "SUMMER"], required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_cooked_rice", "kaleidoscope_cookery:cooked_rice", "FOOD_FINE", 24, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_egg_fried_rice", "kaleidoscope_cookery:egg_fried_rice", "FOOD_FINE", 32, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_braised_beef", "kaleidoscope_cookery:braised_beef", "FOOD_FINE", 44, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_sweet_and_sour_ender_pearls", "kaleidoscope_cookery:sweet_and_sour_ender_pearls", "FOOD_FINE", 58, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_dongpo_pork", "kaleidoscope_cookery:dongpo_pork", "FOOD_FINE", 48, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_fondant_pie", "kaleidoscope_cookery:fondant_pie", "FOOD_FINE", 42, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_spicy_chicken", "kaleidoscope_cookery:spicy_chicken", "FOOD_FINE", 38, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, demand_biomes=["snowy", "taiga"], demand_seasons=["WINTER"], required_mod="kaleidoscope_cookery"),
        _good("mnera:kc_tomato_scrambled_eggs", "kaleidoscope_cookery:tomato_scrambled_eggs", "FOOD_FINE", 30, 7, 10, False, True, 3, 10, tier="TIER_1", seasons=ALL_SEASONS, required_mod="kaleidoscope_cookery"),
    ],
}

def _cultivera_product(
    path: str, price: int, first: int, last: int, quantity: tuple[int, int], limit: int,
    biomes: list[str], season: str | None, *, category: str = "FOOD_BASIC",
    tier: str = "TIER_1", long_term: bool = False,
) -> dict:
    # The packaging, ingredient namespace and wine grade are part of the item ID.
    return _good(
        "mnera:cvera_" + path.replace("/", "_"), "cvera:" + path, category, price,
        first, last, False, True, *quantity, tier=tier, required_mod="cvera",
        demand_biomes=biomes, demand_seasons=[season] if season else None,
        long_term=long_term, weekly_limit=limit, interchangeable=False,
    )


CVERA_HARVEST = {
    "cvera:corn": ["SUMMER", "AUTUMN"],
    "cvera:sorghum": ["SUMMER", "AUTUMN"],
    "cvera:grape": ["AUTUMN"],
    "cvera:hops": ["SUMMER", "AUTUMN"],
    "cvera:flax": ["SPRING", "SUMMER"],
}

GOODS_CVERA = {
    "_comment": "Cultivera crops, textiles and packaged foods. No kitchen add-on required.",
    "goods": [
        # Infer crop tags only after the actual item is found. An explicit tag would
        # activate a substitute even on servers without Cultivera.
        _good("mnera:cvera_corn", "cvera:corn", "AGRICULTURE", 3, 1, 6, True, False, 2, 6,
              seasons=CVERA_HARVEST["cvera:corn"], biomes=["plains"], required_mod="cvera", weekly_limit=24),
        _good("mnera:cvera_sorghum", "cvera:sorghum", "AGRICULTURE", 3, 1, 6, True, False, 2, 6,
              seasons=CVERA_HARVEST["cvera:sorghum"], biomes=["savanna"], required_mod="cvera", weekly_limit=24),
        _good("mnera:cvera_grape", "cvera:grape", "AGRICULTURE", 5, 2, 6, True, False, 1, 4,
              seasons=CVERA_HARVEST["cvera:grape"], biomes=["plains", "taiga"], required_mod="cvera", weekly_limit=16),
        _good("mnera:cvera_hops", "cvera:hops", "AGRICULTURE", 4, 2, 6, True, False, 1, 3,
              seasons=CVERA_HARVEST["cvera:hops"], biomes=["swamp"], required_mod="cvera", weekly_limit=12),
        _good("mnera:cvera_flax", "cvera:flax", "AGRICULTURE", 2, 1, 6, True, False, 2, 6,
              seasons=CVERA_HARVEST["cvera:flax"], biomes=["plains"], required_mod="cvera", weekly_limit=24),
        *[
            _good(f"mnera:cvera_{grain}_demand", f"cvera:{grain}", "AGRICULTURE", 4, 7, 10,
                  False, True, 1, 2, seasons=CVERA_HARVEST[f"cvera:{grain}"],
                  demand_biomes=["desert", "snowy"], required_mod="cvera", weekly_limit=16)
            for grain in ("corn", "sorghum")
        ],
        _cultivera_product("flax_fiber", 1, 1, 6, (4, 8), 32, ["taiga", "snowy"], None,
                           category="TEXTILE", tier="TIER_0", long_term=True),
        _cultivera_product("roasted_corn", 6, 2, 6, (2, 4), 16, ["desert", "savanna"], "WINTER", tier="TIER_0"),
        _cultivera_product("sorghum_flatbread", 8, 4, 7, (1, 3), 12, ["desert", "taiga"], "WINTER"),
        _cultivera_product("bowl/corn_porridge", 7, 4, 6, (1, 3), 12, ["snowy", "taiga"], "WINTER"),
        _cultivera_product("bowl/sorghum_porridge", 7, 4, 6, (1, 3), 12, ["snowy", "taiga"], "WINTER"),
        _cultivera_product("bottle/juice/cvera/grape", 16, 5, 8, (1, 3), 8, ["desert", "savanna"], "SUMMER"),
        _cultivera_product("bottle/sauce/minecraft/apple", 10, 5, 7, (1, 3), 8, ["plains", "taiga"], "WINTER"),
        _cultivera_product("can/cvera/roasted_corn", 10, 5, 8, (1, 3), 12, ["desert", "snowy"], "WINTER"),
        _cultivera_product("can/minecraft/cooked_beef", 18, 7, 10, (1, 3), 8, ["snowy", "taiga"], "WINTER",
                           category="FOOD_FINE"),
        _cultivera_product("bottle/wine/wheat_beer/young", 9, 5, 7, (1, 2), 6, ["plains", "savanna"], "SUMMER"),
        _cultivera_product("bottle/wine/red_wine/aged", 13, 8, 10, (1, 2), 4, ["plains", "taiga"], "AUTUMN",
                           category="FOOD_FINE"),
    ],
}

HARVEST_SEASONS = {
    "_comment": "Canonical crop harvest seasons for Serene Seasons / Ecliptic Seasons arbitrage (DESIGN.md Section 8.3).",
    "seasons": {
        # Vanilla
        "minecraft:wheat": ["SPRING", "SUMMER", "AUTUMN"],
        "minecraft:carrot": ["SPRING", "SUMMER", "AUTUMN"],
        "minecraft:potato": ["SPRING", "SUMMER", "AUTUMN"],
        "minecraft:beetroot": ["SPRING", "AUTUMN", "WINTER"],
        "minecraft:pumpkin": ["AUTUMN"],
        "minecraft:melon_slice": ["SUMMER"],
        "minecraft:sweet_berries": ["SPRING", "SUMMER", "AUTUMN"],
        "minecraft:apple": ["AUTUMN"],
        "minecraft:sugar_cane": ["SUMMER"],
        "minecraft:cocoa_beans": ["SUMMER"],
        "minecraft:bamboo": ["SUMMER"],
        "minecraft:brown_mushroom": ALL_SEASONS,
        "minecraft:red_mushroom": ALL_SEASONS,
        "minecraft:kelp": ALL_SEASONS,
        "minecraft:glow_berries": ALL_SEASONS,
        # Machinera (mhera)
        "mhera:resin": ["SPRING", "SUMMER", "AUTUMN"],
        "mhera:terra_wart": ALL_SEASONS,
        # Farmer's Delight
        "farmersdelight:onion": ["SPRING", "AUTUMN"],
        "farmersdelight:cabbage": ["SPRING", "AUTUMN", "WINTER"],
        "farmersdelight:cabbage_leaf": ["SPRING", "AUTUMN", "WINTER"],
        "farmersdelight:tomato": ["SUMMER", "AUTUMN"],
        "farmersdelight:rice": ["SUMMER", "AUTUMN"],
        "farmersdelight:rice_panicle": ["SUMMER", "AUTUMN"],
        # Kaleidoscope Cookery
        "kaleidoscope_cookery:lettuce": ["SPRING", "AUTUMN"],
        "kaleidoscope_cookery:tomato": ["SUMMER", "AUTUMN"],
        "kaleidoscope_cookery:chili": ["SUMMER", "AUTUMN"],
        "kaleidoscope_cookery:red_chili": ["SUMMER", "AUTUMN"],
        "kaleidoscope_cookery:green_chili": ["SUMMER", "AUTUMN"],
        "kaleidoscope_cookery:rice": ["SUMMER", "AUTUMN"],
        "kaleidoscope_cookery:wild_rice": ["SUMMER", "AUTUMN"],
        "kaleidoscope_cookery:tea_leaf": ["SPRING", "SUMMER"],
        **CVERA_HARVEST,
    },
}

VILLAGE_LEVELS = {
    "_comment": "Canonical Lv 1-10 Village Progression Table (DESIGN.md Section 6.1 & VillageLevelTable.DEFAULT).",
    "levels": [
        {"level": 1, "minPopulation": 2, "minTradeVolume": 0, "minVillageBalance": 0, "upgradeCostSink": 0, "sellOrderCount": 3, "buyOrderCount": 2, "qtyScale": 1.0, "maxPopulationCap": 8, "expansionRadiusMax": 24},
        {"level": 2, "minPopulation": 4, "minTradeVolume": 400, "minVillageBalance": 150, "upgradeCostSink": 100, "sellOrderCount": 4, "buyOrderCount": 3, "qtyScale": 1.3, "maxPopulationCap": 12, "expansionRadiusMax": 30},
        {"level": 3, "minPopulation": 6, "minTradeVolume": 1200, "minVillageBalance": 400, "upgradeCostSink": 250, "sellOrderCount": 4, "buyOrderCount": 4, "qtyScale": 1.6, "maxPopulationCap": 16, "expansionRadiusMax": 36},
        {"level": 4, "minPopulation": 9, "minTradeVolume": 3000, "minVillageBalance": 900, "upgradeCostSink": 550, "sellOrderCount": 5, "buyOrderCount": 4, "qtyScale": 2.0, "maxPopulationCap": 20, "expansionRadiusMax": 42},
        {"level": 5, "minPopulation": 12, "minTradeVolume": 7000, "minVillageBalance": 1800, "upgradeCostSink": 1100, "sellOrderCount": 6, "buyOrderCount": 5, "qtyScale": 2.5, "maxPopulationCap": 24, "expansionRadiusMax": 48},
        {"level": 6, "minPopulation": 16, "minTradeVolume": 15000, "minVillageBalance": 3500, "upgradeCostSink": 2000, "sellOrderCount": 6, "buyOrderCount": 6, "qtyScale": 3.2, "maxPopulationCap": 28, "expansionRadiusMax": 54},
        {"level": 7, "minPopulation": 20, "minTradeVolume": 32000, "minVillageBalance": 7000, "upgradeCostSink": 4000, "sellOrderCount": 7, "buyOrderCount": 6, "qtyScale": 4.0, "maxPopulationCap": 32, "expansionRadiusMax": 60},
        {"level": 8, "minPopulation": 25, "minTradeVolume": 65000, "minVillageBalance": 14000, "upgradeCostSink": 7500, "sellOrderCount": 8, "buyOrderCount": 7, "qtyScale": 5.0, "maxPopulationCap": 36, "expansionRadiusMax": 64},
        {"level": 9, "minPopulation": 30, "minTradeVolume": 130000, "minVillageBalance": 28000, "upgradeCostSink": 15000, "sellOrderCount": 9, "buyOrderCount": 8, "qtyScale": 6.5, "maxPopulationCap": 40, "expansionRadiusMax": 68},
        {"level": 10, "minPopulation": 36, "minTradeVolume": 250000, "minVillageBalance": 55000, "upgradeCostSink": 30000, "sellOrderCount": 10, "buyOrderCount": 9, "qtyScale": 8.0, "maxPopulationCap": 40, "expansionRadiusMax": 72},
    ],
}


def _workplace(
    profession_id: str,
    workstation_block_id: str,
    archetype: str,
    base_cost_small_uc: int,
    trade_categories: list[str],
    large_cost_multiplier: float = 2.2,
    min_level_small: int = 1,
    min_level_large: int = 3,
    enabled: bool = True,
) -> dict:
    return {
        "professionId": profession_id,
        "workstationBlockId": workstation_block_id,
        "archetype": archetype,
        "baseCostSmallUc": base_cost_small_uc,
        "largeCostMultiplier": large_cost_multiplier,
        "minVillageLevelSmall": min_level_small,
        "minVillageLevelLarge": min_level_large,
        "tradeCategories": trade_categories,
        "enabled": enabled,
    }


WORKPLACES_VANILLA = {
    "_comment": "Built-in Vanilla Minecraft villager workplace specs (13 professions) for Monetera Aid Construction.",
    "replace": False,
    "workplaces": [
        _workplace("minecraft:farmer", "minecraft:composter", "FARMER", 250, ["AGRICULTURE", "FOOD_BASIC"]),
        _workplace("minecraft:fisherman", "minecraft:barrel", "FISHERMAN", 260, ["FOOD_BASIC", "AGRICULTURE"]),
        _workplace("minecraft:shepherd", "minecraft:loom", "SHEPHERD", 280, ["TEXTILE"]),
        _workplace("minecraft:fletcher", "minecraft:fletching_table", "FLETCHER", 280, ["FORESTRY", "MONSTER_DROP"]),
        _workplace("minecraft:butcher", "minecraft:smoker", "BUTCHER", 320, ["FOOD_BASIC", "FOOD_FINE"]),
        _workplace("minecraft:leatherworker", "minecraft:cauldron", "LEATHERWORKER", 320, ["TEXTILE"]),
        _workplace("minecraft:mason", "minecraft:stonecutter", "MASON", 360, ["BUILDING", "MINING"]),
        _workplace("minecraft:cartographer", "minecraft:cartography_table", "CARTOGRAPHER", 400, ["BUILDING", "FORESTRY"]),
        _workplace("minecraft:toolsmith", "minecraft:smithing_table", "TOOLSMITH", 450, ["METAL", "MINING", "INDUSTRIAL"]),
        _workplace("minecraft:weaponsmith", "minecraft:grindstone", "WEAPONSMITH", 480, ["METAL", "RARE_ALLOY", "MONSTER_DROP"]),
        _workplace("minecraft:armorer", "minecraft:blast_furnace", "ARMORER", 520, ["METAL", "RARE_ALLOY", "INDUSTRIAL"]),
        _workplace("minecraft:cleric", "minecraft:brewing_stand", "CLERIC", 550, ["MONSTER_DROP", "ENDGAME"]),
        _workplace("minecraft:librarian", "minecraft:lectern", "LIBRARIAN", 600, ["ENCHANTED_BOOK"]),
    ],
}


# =============================================================================
# Atomic File Locking & Publishing
# =============================================================================

@contextmanager
def lock_file(path: Path):
    with path.open("a+b") as handle:
        if os.name == "nt":
            import msvcrt
            if not path.stat().st_size:
                handle.write(b"0")
                handle.flush()
            handle.seek(0)
            msvcrt.locking(handle.fileno(), msvcrt.LK_LOCK, 1)
            try:
                yield
            finally:
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
        else:
            import fcntl
            fcntl.flock(handle, fcntl.LOCK_EX)
            try:
                yield
            finally:
                fcntl.flock(handle, fcntl.LOCK_UN)


def publish(staged: Path, destination: Path):
    """Atomically commit generated resource files and prune stale files from prior runs."""
    names = {
        path.relative_to(staged).as_posix()
        for path in staged.rglob("*")
        if path.is_file() and path.suffix in (".json", ".mcmeta")
    }
    marker = destination / MARKER_NAME
    with lock_file(destination.parent / ("." + destination.name + ".lock")):
        if destination.exists() and not destination.is_dir():
            raise SystemExit("Resource output must be a directory")
        destination.mkdir(parents=True, exist_ok=True)
        if marker.is_file():
            previous = set(marker.read_text(encoding="utf-8").splitlines()[1:])
        elif any(destination.iterdir()):
            if not (destination.name == "mnera-resources" and destination.parent.name == "generated"):
                raise SystemExit(f"Choose an empty directory for the generated pack: {destination}")
            previous = set()
        else:
            previous = set()
        for name in sorted(names):
            target = destination / name
            target.parent.mkdir(parents=True, exist_ok=True)
            os.replace(staged / name, target)
        for name in previous - names:
            rel = Path(name)
            if not rel.is_absolute() and ".." not in rel.parts and rel.suffix in (".json", ".mcmeta"):
                (destination / rel).unlink(missing_ok=True)
        ready = staged / MARKER_NAME
        ready.write_text("MNERA generated resources\n" + "\n".join(sorted(names)) + "\n", encoding="utf-8")
        os.replace(ready, marker)


# =============================================================================
# Target-Aware Generation
# =============================================================================

def generate_advancements(target: str, write) -> int:
    """Emit the native commerce tree. Separate criteria retain progress between visits."""
    forge = target.startswith("forge-")
    directory = "advancements" if forge else "advancement"
    background = ("minecraft:gui/advancements/backgrounds/adventure" if target.startswith("neoforge-26.")
                  else "minecraft:textures/gui/advancements/backgrounds/adventure.png")
    emitted = set()

    def inventory(*items):
        predicate = {"items": [f"{MOD_ID}:{item}" for item in items]}
        return {"trigger": "minecraft:inventory_changed", "conditions": {"items": [predicate]}}

    def placed(block):
        block_id = f"{MOD_ID}:{block}"
        conditions = ({"block": block_id} if target == "forge-1.19.2" else
                      {"location": [{"condition": "minecraft:block_state_property", "block": block_id}]})
        return {"trigger": "minecraft:placed_block", "conditions": conditions}

    def add(name, parent, icon, frame="task", **criteria):
        if name in emitted or (parent is not None and parent not in emitted):
            raise ValueError(f"Invalid advancement or parent: {name} -> {parent}")
        emitted.add(name)
        key = f"advancements.{MOD_ID}.commerce.{name}"
        display = {
            "icon": {"item" if forge else "id": f"{MOD_ID}:{icon}"},
            "title": {"translate": key + ".title"},
            "description": {"translate": key + ".description"},
            "frame": frame, "show_toast": parent is not None,
            "announce_to_chat": frame == "challenge", "hidden": False,
        }
        if not criteria:
            criteria = {"acquired": inventory(icon)}
        data = {"display": display, "criteria": criteria, "requirements": [[c] for c in criteria]}
        if parent:
            data["parent"] = f"{MOD_ID}:commerce/{parent}"
            data["rewards"] = {"experience": {"task": 5, "goal": 15, "challenge": 35}[frame]}
        else:
            display["background"] = background
        write(f"{directory}/commerce/{name}", data)

    # The coin tag also accepts the optional one-UC coin when Machinera is present.
    coin = {"tag": "mnera:coins"} if forge else {"items": "#mnera:coins"}
    action = {"trigger": "minecraft:impossible"}
    add("root", None, "primitive_mint_machine", equipment=inventory(*BLOCK_ITEMS, "comm_terminal"))
    add("mint", "root", "primitive_mint_machine", machine=placed("primitive_mint_machine"))
    add("cash", "mint", "coin_5",
        coin={"trigger": "minecraft:inventory_changed", "conditions": {"items": [coin]}})
    add("industrial", "mint", "mint_machine", "goal", machine=placed("mint_machine"))
    add("atm", "root", "atm_machine", atm=placed("atm_machine"))
    add("deposit", "atm", "coin_10", deposited=action)
    add("company", "deposit", "coin_500", "goal", created=action)
    add("partnership", "cash", "cooperation_hub", "goal", signed=action)
    add("trade", "partnership", "coin_100", "goal", bought=action, sold=action)
    add("basket", "trade", "coin_200", "goal", settled=action)
    add("upgrade", "trade", "coin_1000", "challenge", upgraded=action)
    add("terminal", "atm", "comm_terminal")
    add("remote", "terminal", "coin_50", "goal", settled=action)
    return len(emitted)


def generate(target: str, destination: Path) -> int:
    forge = target in ("forge-1.19.2", "forge-1.20.1")
    newest = target in ("neoforge-26.1.2", "neoforge-26.2")

    destination = destination.resolve()
    if destination == Path("/") or len(destination.parts) < 3:
        raise SystemExit("Choose a dedicated resource output directory")
    destination.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix=".mnera-pack-", dir=destination.parent) as tmp_dir:
        out = Path(tmp_dir)

        def write_json(rel_path: str, value: dict):
            file_path = out / rel_path
            file_path.parent.mkdir(parents=True, exist_ok=True)
            file_path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

        def asset(path: str, value: dict):
            write_json(f"assets/{MOD_ID}/{path}.json", value)

        def data(path: str, value: dict):
            write_json(f"data/{MOD_ID}/{path}.json", value)

        def mod(name: str) -> str:
            return f"{MOD_ID}:{name}"

        generate_advancements(target, data)

        def item_definition(name: str):
            if newest:
                asset(
                    f"items/{name}",
                    {"model": {"type": "minecraft:model", "model": mod(f"item/{name}")}},
                )

        # ---------------------------------------------------------------------
        # 1. Blockstates & Block Models
        # ---------------------------------------------------------------------
        rotations = {"north": 0, "east": 90, "south": 180, "west": 270}

        # 1a. Primitive Minting Machine & Electric Industrial Minting Machine:
        #     4 horizontal facings x active=false/true
        for machine_name in ("primitive_mint_machine", "mint_machine"):
            machine_variants = {}
            for active in (False, True):
                model_name = f"{machine_name}_active" if active else machine_name
                front_tex = f"block/{machine_name}_front_active" if active else f"block/{machine_name}_front"
                asset(
                    f"models/block/{model_name}",
                    {
                        "parent": "minecraft:block/cube",
                        "textures": {
                            "north": mod(front_tex),
                            "south": mod(f"block/{machine_name}_side"),
                            "east": mod(f"block/{machine_name}_side"),
                            "west": mod(f"block/{machine_name}_side"),
                            "up": mod(f"block/{machine_name}_top"),
                            "down": mod(f"block/{machine_name}_bottom"),
                            "particle": mod(f"block/{machine_name}_side"),
                        },
                    },
                )
                for facing, deg in rotations.items():
                    entry: dict = {"model": mod(f"block/{model_name}")}
                    if deg:
                        entry["y"] = deg
                    machine_variants[f"active={str(active).lower()},facing={facing}"] = entry
            asset(f"blockstates/{machine_name}", {"variants": machine_variants})

        # 1b. Industrial ATM: 4 horizontal facings
        asset(
            "models/block/atm_machine",
            {
                "parent": "minecraft:block/cube",
                "textures": {
                    "north": mod("block/atm_machine_front"),
                    "south": mod("block/atm_machine_side"),
                    "east": mod("block/atm_machine_side"),
                    "west": mod("block/atm_machine_side"),
                    "up": mod("block/atm_machine_top"),
                    "down": mod("block/atm_machine_bottom"),
                    "particle": mod("block/atm_machine_side"),
                },
            },
        )
        atm_variants = {}
        for facing, deg in rotations.items():
            entry = {"model": mod("block/atm_machine")}
            if deg:
                entry["y"] = deg
            atm_variants[f"facing={facing}"] = entry
        asset("blockstates/atm_machine", {"variants": atm_variants})

        # 1c. Village Cooperation Hub: unconditional multipart (works cleanly with or without extra properties)
        asset(
            "models/block/cooperation_hub",
            {
                "parent": "minecraft:block/cube",
                "textures": {
                    "north": mod("block/cooperation_hub_front"),
                    "south": mod("block/cooperation_hub_front"),
                    "east": mod("block/cooperation_hub_side"),
                    "west": mod("block/cooperation_hub_side"),
                    "up": mod("block/cooperation_hub_top"),
                    "down": mod("block/cooperation_hub_bottom"),
                    "particle": mod("block/cooperation_hub_front"),
                },
            },
        )
        asset(
            "blockstates/cooperation_hub",
            {
                "multipart": [
                    {"apply": {"model": mod("block/cooperation_hub")}},
                ]
            },
        )

        # ---------------------------------------------------------------------
        # Raised steel feet, warning tape, an inset lens and two side rails.
        def post_part(low, high, uv):
            return {"from": low, "to": high, "faces": {
                side: {"texture": "#post", "uv": uv} for side in ("north","east","south","west","up","down")
            }}

        asset("blockstates/construction_beacon", {"variants":{"":{"model":mod("block/construction_beacon")}}})
        asset("models/block/construction_beacon", {
            "parent": "minecraft:block/block",
            "textures": {"post":mod("block/construction_beacon"),"particle":mod("block/construction_beacon")},
            "elements": [
                post_part([1,0,1],[15,2,15],[0,0,16,3]),
                post_part([2,2,2],[14,4,14],[0,3,16,6]),
                post_part([4,4,4],[12,8,12],[0,6,8,10]),
                post_part([3,8,3],[13,9,13],[0,1,16,3]),
                post_part([5,9,5],[11,14,11],[0,10,6,16]),
                post_part([4,14,4],[12,15,12],[0,0,16,3]),
                post_part([6,15,6],[10,16,10],[1,11,5,15]),
                *[post_part([x,9,z],[x+1,14,z+1],[8,6,10,10]) for x in (4,11) for z in (4,11)]
            ]
        })

        # A pair of amber guide rails, a compass lens and a broad transit case.
        asset("blockstates/relocation_beacon", {"variants":{"":{"model":mod("block/relocation_beacon")}}})
        asset("models/block/relocation_beacon", {
            "parent":"minecraft:block/block",
            "textures":{"post":mod("block/relocation_beacon"),"particle":mod("block/relocation_beacon")},
            "elements":[
                post_part([1,0,1],[15,2,15],[0,0,16,3]),
                post_part([2,2,2],[14,4,14],[0,3,16,6]),
                post_part([3,4,3],[13,10,13],[0,6,10,12]),
                post_part([4,10,4],[12,11,12],[0,0,16,3]),
                post_part([5,11,5],[11,15,11],[10,6,16,12]),
                post_part([4,15,4],[12,16,12],[2,12,14,16]),
                *[post_part([x,4,z],[x+1,14,z+1],[0,12,2,16]) for x in (3,12) for z in (3,12)]
            ]
        })

        # 2. Item Models & 26.x Client Item Definitions
        # ---------------------------------------------------------------------
        for block_name in BLOCK_ITEMS:
            asset(f"models/item/{block_name}", {"parent": mod(f"block/{block_name}")})
            item_definition(block_name)

        for coin_name in COIN_ITEMS:
            asset(
                f"models/item/{coin_name}",
                {
                    "parent": "minecraft:item/generated",
                    "textures": {"layer0": mod(f"item/{coin_name}")},
                },
            )
            item_definition(coin_name)

        for part, texture in (("bank_blank", "coin_1"), ("mint_case", "coin_100")):
            asset(f"models/item/{part}", {
                "parent": "minecraft:item/generated",
                "textures": {"layer0": "minecraft:item/paper" if part == "bank_blank" else "minecraft:item/book", "layer1": mod("item/" + texture)},
            })
            item_definition(part)

        # Communication Terminal + Empty variant model
        comm_model: dict = {
            "parent": "minecraft:item/generated",
            "textures": {"layer0": mod("item/comm_terminal")},
        }
        if not newest:
            # 1.19.2 & 1.21.1 support legacy item model property overrides
            comm_model["overrides"] = [
                {"predicate": {mod("empty"): 1.0}, "model": mod("item/comm_terminal_empty")},
            ]
        asset("models/item/comm_terminal", comm_model)
        asset(
            "models/item/comm_terminal_empty",
            {
                "parent": "minecraft:item/generated",
                "textures": {"layer0": mod("item/comm_terminal_empty")},
            },
        )
        if newest:
            asset(
                "items/comm_terminal",
                {
                    "model": {
                        "type": "minecraft:condition",
                        "property": "minecraft:custom_model_data",
                        "index": 0,
                        "on_true": {"type": "minecraft:model", "model": mod("item/comm_terminal")},
                        "on_false": {"type": "minecraft:model", "model": mod("item/comm_terminal_empty")},
                    }
                },
            )
        else:
            item_definition("comm_terminal")

        # ---------------------------------------------------------------------
        # 3. Standalone & Conditional Crafting Recipes (Version-Specific Schema)
        # ---------------------------------------------------------------------
        recipe_dir = "recipes/" if forge else "recipe/"

        def format_ingredient(item_id: str):
            resolved = (
                resolve_common_tag(item_id[len("#common:"):], forge)
                if item_id.startswith("#common:")
                else item_id
            )
            if newest:
                # MC 1.21.2+ / 26.x: bare string item/tag identifier
                return resolved
            if resolved.startswith("#"):
                return {"tag": resolved[1:]}
            return {"item": resolved}

        def format_result(item_name: str, count: int) -> dict:
            return {("item" if forge else "id"): mod(item_name), "count": count}

        def build_conditions(condition_mode: str) -> tuple[str, list[dict]]:
            cond_key = "conditions" if forge else "neoforge:conditions"
            ns = "forge" if forge else "neoforge"
            mhera_loaded = {"type": f"{ns}:mod_loaded", "modid": "mhera"}
            if condition_mode == "mhera_loaded":
                return cond_key, [mhera_loaded]
            if condition_mode == "mhera_not_loaded":
                return cond_key, [{"type": f"{ns}:not", "value": mhera_loaded}]
            raise ValueError(f"Unknown condition_mode: {condition_mode}")

        for recipe_name, (result_name, pattern, keys, count) in SHAPED_RECIPES.items():
            data(
                recipe_dir + recipe_name,
                {
                    "type": "minecraft:crafting_shaped",
                    "pattern": pattern,
                    "key": {k: format_ingredient(v) for k, v in keys.items()},
                    "result": format_result(result_name, count),
                },
            )

        for recipe_name, (result_name, cond_mode, pattern, keys, count) in CONDITIONAL_SHAPED_RECIPES.items():
            cond_key, cond_list = build_conditions(cond_mode)
            data(
                recipe_dir + recipe_name,
                {
                    cond_key: cond_list,
                    "type": "minecraft:crafting_shaped",
                    "pattern": pattern,
                    "key": {k: format_ingredient(v) for k, v in keys.items()},
                    "result": format_result(result_name, count),
                },
            )

        # ---------------------------------------------------------------------
        # 4. Block Loot Tables & Tags (Version-Specific Directories)
        # ---------------------------------------------------------------------
        loot_dir = "loot_tables/blocks/" if forge else "loot_table/blocks/"
        block_tag_dir = "tags/blocks/" if forge else "tags/block/"
        item_tag_dir = "tags/items/" if forge else "tags/item/"

        for block_name in MINEABLE_BLOCKS:
            data(
                loot_dir + block_name,
                {
                    "type": "minecraft:block",
                    "pools": [
                        {
                            "rolls": 1,
                            "conditions": [{"condition": "minecraft:survives_explosion"}],
                            "entries": [{"type": "minecraft:item", "name": mod(block_name)}],
                        }
                    ],
                },
            )

        # Cooperation Hub is blast-proof / anti-grief protected: drops nothing on invalid break
        data(
            loot_dir + "cooperation_hub",
            {
                "type": "minecraft:block",
                "pools": [],
            },
        )

        write_json(
            f"data/minecraft/{block_tag_dir}mineable/pickaxe.json",
            {"replace": False, "values": [mod(b) for b in MINEABLE_BLOCKS]},
        )

        # Protect Cooperation Hub against Wither and Ender Dragon block destruction across all MC versions
        for boss_tag in ("wither_immune", "dragon_immune"):
            write_json(
                f"data/minecraft/{block_tag_dir}{boss_tag}.json",
                {"replace": False, "values": [mod("cooperation_hub")]},
            )

        # Optional village POI tag entry (safe whether custom POI or vanilla meeting POI is used)
        write_json(
            "data/minecraft/tags/point_of_interest_type/village.json",
            {
                "replace": False,
                "values": [{"id": mod("cooperation_hub"), "required": False}],
            },
        )

        # Convenience item tag grouping all 9 Monetera coins + optional Machinera coin
        coin_tag_values = [mod(c) for c in COIN_ITEMS] + [{"id": "mhera:coin", "required": False}]
        write_json(
            f"data/{MOD_ID}/{item_tag_dir}coins.json",
            {"replace": False, "values": coin_tag_values},
        )

        # Open Cooperation Hub chunk-loading upgrade tag (defaults to optional Transitera upgrade)
        write_json(
            f"data/{MOD_ID}/{item_tag_dir}hub_chunk_loader_upgrades.json",
            {
                "replace": False,
                "values": [{"id": "trera:chunk_loading_upgrade", "required": False}],
            },
        )

        # Zero-Mixin Machinera 3.0.0 cable connectivity tag (block/ on NF 1.21+, blocks/ on Forge 1.19.2)
        write_json(
            f"data/mhera/{block_tag_dir}cable_connectable.json",
            {
                "replace": False,
                "values": [mod("mint_machine"), mod("atm_machine")],
            },
        )

        # Common cross-mod tags: forge:* on Forge 1.19.2, c:* on NeoForge 1.21.1 / 26.x
        common_ns = "forge" if forge else "c"
        write_json(
            f"data/{common_ns}/{block_tag_dir}relocation_not_supported.json",
            {"replace": False, "values": [mod(b) for b in BLOCK_ITEMS]},
        )
        write_json(
            f"data/{common_ns}/{item_tag_dir}coins.json",
            {"replace": False, "values": coin_tag_values},
        )

        # ---------------------------------------------------------------------
        # 5. Built-in Datapack JSON Presets (data/mnera/...)
        # ---------------------------------------------------------------------
        data("mint_recipes/default_vanilla", MINT_RECIPES_VANILLA)
        data("mint_recipes/default_mhera", MINT_RECIPES_MHERA)

        data("goods/vanilla", GOODS_VANILLA)
        data("goods/mhera", GOODS_MHERA)
        data("goods/ecera", GOODS_ECERA)
        data("goods/avera", GOODS_AVERA)
        data("goods/trera", GOODS_TRERA)
        data("goods/farmers_delight", GOODS_FARMERS_DELIGHT)
        data("goods/kaleidoscope_cookery", GOODS_KALEIDOSCOPE_COOKERY)
        data("goods/cvera", GOODS_CVERA)

        data("seasons/harvest_seasons", HARVEST_SEASONS)
        data("levels/village_levels", VILLAGE_LEVELS)
        data("workplaces/vanilla_workplaces", WORKPLACES_VANILLA)

        # ---------------------------------------------------------------------
        # 6. Platform pack.mcmeta (Forge 1.19.2 / 1.20.1 & NeoForge 1.21.1 / 26.x)
        # ---------------------------------------------------------------------
        if target == "forge-1.19.2":
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "pack_format": 9,
                        "forge:resource_pack_format": 9,
                        "forge:data_pack_format": 10,
                        "description": "Monetera resources for Minecraft 1.19.2",
                    }
                },
            )
        elif target == "forge-1.20.1":
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "pack_format": 15,
                        "description": "Monetera resources for Minecraft 1.20.1",
                    }
                },
            )
        elif target == "neoforge-1.21.1":
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "pack_format": 34,
                        "description": "Monetera resources for Minecraft 1.21.1",
                    }
                },
            )
        else:
            mc_ver = target.replace("neoforge-", "")
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "min_format": 84,
                        "max_format": 999,
                        "description": f"Monetera resources for Minecraft {mc_ver}",
                    }
                },
            )

        count = sum(1 for p in out.rglob("*") if p.is_file() and p.suffix in (".json", ".mcmeta"))
        publish(out, destination)
        print(f"{target}: generated {count} files in {destination}")
        return count


def main():
    parser = argparse.ArgumentParser(description="Generate Monetera (mnera) version-specific resources and datapack presets.")
    target = parser.add_mutually_exclusive_group(required=True)
    target.add_argument("--target", choices=TARGETS)
    target.add_argument("--catalog", action="store_true", help="Write the common Java default catalog")
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if args.catalog:
        groups = [GOODS_VANILLA, GOODS_MHERA, GOODS_ECERA, GOODS_TRERA,
                  GOODS_AVERA, GOODS_FARMERS_DELIGHT, GOODS_KALEIDOSCOPE_COOKERY, GOODS_CVERA]
        goods = [good for group in groups for good in group["goods"]]
        if len({g["id"] for g in goods}) != len(goods):
            raise ValueError("Duplicate trade good ID")
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(goods, ensure_ascii=False), encoding="utf-8")
    else:
        generate(args.target, args.output)


if __name__ == "__main__":
    main()
