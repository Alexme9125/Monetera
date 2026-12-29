#!/usr/bin/env python3
"""Static production JAR auditor for all 5 Monetera (mnera) 4.x targets.

Enforces:
  - Zero Mixin JSON / zero refmap / zero MixinConfigs / zero [[mixins]] / zero /mixin/ classes
  - Zero private reflection against Machinera internals
  - Strict /compat/ bytecode isolation for ALL optional mods (mhera, jei, jade, emi, wthit, top, wikiera)
  - Clean resource/data namespace isolation (allowing data/mhera/tags/* ONLY for #mhera:cable_connectable)
  - Cross-version tag/recipe/loot/pack.mcmeta schema compliance (Forge 1.19.2/1.20.1 plural vs NeoForge 1.21+/26.x singular)
  - Bilingual lang symmetry, placeholder parity, and presence of 4.0.0 Services/Ledger/Logistics keys
  - Presence of JEI, Jade, EMI, WTHIT, and optional Wikiera SPI providers
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
WIKIERA_SPI_SRC = ROOT.parent / "WikiEra/src/common/src/main/java/com/wikiera/core/api/EraRecipeProvider.java"


def _read_mod_version(props_path: Path) -> str:
    for line in props_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line.startswith("mod_version="):
            return line.split("=", 1)[1].strip()
    raise RuntimeError(f"Missing mod_version in {props_path}")


MOD_VER = _read_mod_version(ROOT / "gradle.properties")

BANNED_ADVERTISING_PHRASES = (
    "1000 格",
    "1000格",
    "千格",
    "0-499",
    "500-999",
    "防爆",
    "防破坏",
    "blast-proof",
    "1000-slot",
    "1,000-slot",
    "CL:3x3",
)

OPTIONAL_MOD_BYTECODE_PREFIXES = (
    b"com/machinera/mhera",
    b"com.machinera.mhera",
    b"com/cultivera/cvera",
    b"com.cultivera.cvera",
    b"mezz/jei",
    b"mezz.jei",
    b"snownee/jade",
    b"snownee.jade",
    b"dev/emi/emi",
    b"dev.emi.emi",
    b"mcp/mobius/waila",
    b"mcp.mobius.waila",
    b"mcjty/theoneprobe",
    b"mcjty.theoneprobe",
    b"com/wikiera",
    b"com.wikiera",
)

TARGETS = [
    (
        "neoforge-1.21.1",
        ROOT / f"src/neoforge/1.21.1/build/libs/mnera-neoforge-1.21.1-{MOD_VER}.jar",
        "META-INF/neoforge.mods.toml",
        False,
        False,
    ),
    (
        "neoforge-26.1.2",
        ROOT / f"src/neoforge/26.1.2/build/libs/mnera-neoforge-26.1.2-{MOD_VER}.jar",
        "META-INF/neoforge.mods.toml",
        False,
        True,
    ),
    (
        "neoforge-26.2",
        ROOT / f"src/neoforge/26.2/build/libs/mnera-neoforge-26.2-{MOD_VER}.jar",
        "META-INF/neoforge.mods.toml",
        False,
        True,
    ),
    (
        "forge-1.19.2",
        ROOT / f"src/forge/1.19.2/build/libs/mnera-forge-1.19.2-{MOD_VER}.jar",
        "META-INF/mods.toml",
        True,
        False,
    ),
    (
        "forge-1.20.1",
        ROOT / f"src/forge/1.20.1/build/libs/mnera-forge-1.20.1-{MOD_VER}.jar",
        "META-INF/mods.toml",
        True,
        False,
    ),
]


def _is_allowed_resource_entry(entry: str) -> bool:
    if not entry.startswith(("assets/", "data/")):
        return True
    parts = entry.split("/")
    if len(parts) <= 2:
        return True
    root_dir, ns = parts[0], parts[1]
    if ns in {"mnera", "minecraft", "forge", "c"}:
        return True
    # Explicitly whitelist ONLY data/mhera/tags/... (zero-Mixin #mhera:cable_connectable)
    if root_dir == "data" and ns == "mhera":
        if entry == "data/mhera/" or entry.startswith("data/mhera/tags/"):
            return True
    return False


def audit_jar(name: str, jar_path: Path, mods_toml_path: str, is_forge: bool, is_26x: bool) -> list[str]:
    issues: list[str] = []
    if not jar_path.is_file():
        return [f"[{name}] Missing JAR: {jar_path}"]
    size = jar_path.stat().st_size
    if size < 50_000:
        issues.append(f"[{name}] Suspiciously small JAR ({size} bytes): {jar_path}")

    with zipfile.ZipFile(jar_path, "r") as zf:
        entries = set(zf.namelist())
        class_entries = [e for e in entries if e.endswith(".class")]

        # 1. Check QA leak, preview leak, package root, and resource namespace isolation
        qa_leaks = [e for e in entries if "/qa/" in e or "mnera_qa" in e or "mne_qa" in e]
        if qa_leaks:
            issues.append(f"[{name}] QA leaks in production JAR: {qa_leaks[:5]}")
        unexpected_pkgs = [
            e for e in class_entries
            if not e.startswith("com/monetera/mnera/")
        ]
        if unexpected_pkgs:
            issues.append(f"[{name}] Unexpected package root in production JAR: {unexpected_pkgs[:5]}")
        legacy_ns_leaks = [e for e in entries if not _is_allowed_resource_entry(e)]
        if legacy_ns_leaks:
            issues.append(f"[{name}] Unexpected resource/data namespace in production JAR: {legacy_ns_leaks[:5]}")
        preview_leaks = [e for e in entries if "preview" in e.lower() and e.endswith(".png")]
        if preview_leaks:
            issues.append(f"[{name}] Preview PNG leaked in production JAR: {preview_leaks}")

        # 2. Check LICENSE / COPYING / LICENSE-ASSETS / NOTICE.md / logo.png
        for lic_file in ("LICENSE", "COPYING", "LICENSE-ASSETS", "NOTICE.md", "logo.png"):
            if lic_file not in entries:
                issues.append(f"[{name}] Missing {lic_file} in JAR")

        # 3. Check mods.toml / neoforge.mods.toml (0 [[mixins]], optional deps, mhera >= 4.0.0)
        if mods_toml_path not in entries:
            issues.append(f"[{name}] Missing {mods_toml_path}")
        else:
            toml_text = zf.read(mods_toml_path).decode("utf-8")
            icon_key = "iconFile" if name == "neoforge-26.2" else "logoFile"
            icons = re.findall(r'(?m)^\s*(iconFile|logoFile)\s*=\s*"([^"]*)"', toml_text)
            if icons != [(icon_key, "logo.png")]:
                issues.append(f"[{name}] Expected {icon_key} for logo.png, found {icons}")
            unexpanded = re.findall(r"\$\{[^}]+\}", toml_text)
            if unexpanded:
                issues.append(f"[{name}] Unexpanded template vars in {mods_toml_path}: {unexpanded}")
            if 'modId="mnera"' not in toml_text and 'modId = "mnera"' not in toml_text:
                issues.append(f"[{name}] modId=mnera not found in {mods_toml_path}")
            if 'license="LGPL-3.0-only"' not in toml_text and 'license = "LGPL-3.0-only"' not in toml_text:
                issues.append(f"[{name}] Expected license=\"LGPL-3.0-only\" in {mods_toml_path}")
            if "[[mixins]]" in toml_text:
                issues.append(f"[{name}] Forbidden [[mixins]] section found in {mods_toml_path}")
            # Verify optional mods are NEVER marked mandatory/required
            for opt_mod in ("mhera", "ecera", "trera", "avera", "cpera", "wikiera", "cvera"):
                pattern = re.compile(
                    rf'modId\s*=\s*"{opt_mod}".*?(?:mandatory\s*=\s*true|type\s*=\s*"required")',
                    re.DOTALL,
                )
                for block in toml_text.split("[[dependencies"):
                    if pattern.search(block):
                        issues.append(f"[{name}] Optional mod '{opt_mod}' marked REQUIRED/mandatory in {mods_toml_path}!")
            if 'modId="ecera"' not in toml_text and 'modId = "ecera"' not in toml_text:
                issues.append(f"[{name}] Optional mod 'ecera' missing from {mods_toml_path}")
            if 'modId="cvera"' not in toml_text and 'modId = "cvera"' not in toml_text:
                issues.append(f"[{name}] Optional mod 'cvera' missing from {mods_toml_path}")
            # Verify mhera optional dependency specifies >= 4.0.0
            mhera_dep_blocks = [
                block for block in toml_text.split("[[dependencies")
                if re.search(r'modId\s*=\s*"mhera"', block)
            ]
            if not mhera_dep_blocks:
                issues.append(f"[{name}] Optional mod 'mhera' missing from {mods_toml_path}")
            elif not any(re.search(r"\[4\.0\.0,5\.0\.0\)", blk) for blk in mhera_dep_blocks):
                issues.append(f"[{name}] Optional 'mhera' dependency must require versionRange [4.0.0,5.0.0) in {mods_toml_path}")
            if name == "forge-1.20.1":
                if 'loaderVersion="[47,)"' not in toml_text:
                    issues.append(f"[{name}] Expected loaderVersion=\"[47,)\" in {mods_toml_path}")
                if "[1.20.1,1.20.2)" not in toml_text:
                    issues.append(f"[{name}] Expected Minecraft range [1.20.1,1.20.2) in {mods_toml_path}")
                if "[47.3.0,)" not in toml_text:
                    issues.append(f"[{name}] Expected Forge range [47.3.0,) in {mods_toml_path}")

        if "pack.mcmeta" not in entries:
            issues.append(f"[{name}] Missing pack.mcmeta")
        else:
            pack_meta = json.loads(zf.read("pack.mcmeta").decode("utf-8")).get("pack", {})
            if name == "forge-1.19.2" and pack_meta.get("pack_format") != 9:
                issues.append(f"[{name}] Expected pack_format=9, got {pack_meta.get('pack_format')}")
            elif name == "forge-1.20.1" and pack_meta.get("pack_format") != 15:
                issues.append(f"[{name}] Expected pack_format=15, got {pack_meta.get('pack_format')}")
            elif name == "neoforge-1.21.1" and pack_meta.get("pack_format") != 34:
                issues.append(f"[{name}] Expected pack_format=34, got {pack_meta.get('pack_format')}")

        # 4. ZERO Mixin / ZERO Refmap / ZERO MixinConfigs / ZERO /mixin/ classes hard gate
        mixin_jsons = [e for e in entries if e.endswith(".mixins.json") or e.endswith("refmap.json")]
        if mixin_jsons:
            issues.append(f"[{name}] Forbidden Mixin/Refmap files found in 4.0.0 JAR: {mixin_jsons}")
        mixin_classes = [e for e in class_entries if "/mixin/" in e]
        if mixin_classes:
            issues.append(f"[{name}] Forbidden /mixin/ classes found in 4.0.0 JAR: {mixin_classes}")
        if "META-INF/MANIFEST.MF" in entries:
            manifest = zf.read("META-INF/MANIFEST.MF").decode("utf-8")
            if "MixinConfigs" in manifest:
                issues.append(f"[{name}] Forbidden 'MixinConfigs' entry found in META-INF/MANIFEST.MF")

        # 5. Assets checks (37 textures: 20 block + 11 item + 6 GUI)
        pngs = [e for e in entries if e.startswith("assets/mnera/textures/") and e.endswith(".png")]
        if len(pngs) < 37:
            issues.append(f"[{name}] Expected >=37 textures under assets/mnera/textures/, found {len(pngs)}")
        for req_png in (
            "assets/mnera/textures/block/construction_beacon.png",
            "assets/mnera/textures/block/relocation_beacon.png",
            "assets/mnera/textures/block/primitive_mint_machine_front.png",
            "assets/mnera/textures/block/primitive_mint_machine_front_active.png",
            "assets/mnera/textures/block/primitive_mint_machine_side.png",
            "assets/mnera/textures/block/primitive_mint_machine_top.png",
            "assets/mnera/textures/block/primitive_mint_machine_bottom.png",
            "assets/mnera/textures/gui/primitive_mint_machine.png",
        ):
            if req_png not in entries:
                issues.append(f"[{name}] Missing Primitive Mint texture: {req_png}")

        for lang in ("assets/mnera/lang/en_us.json", "assets/mnera/lang/zh_cn.json"):
            if lang not in entries:
                issues.append(f"[{name}] Missing {lang}")
        if "assets/mnera/lang/en_us.json" in entries and "assets/mnera/lang/zh_cn.json" in entries:
            en = json.loads(zf.read("assets/mnera/lang/en_us.json").decode("utf-8"))
            zh = json.loads(zf.read("assets/mnera/lang/zh_cn.json").decode("utf-8"))
            if set(en.keys()) != set(zh.keys()):
                issues.append(f"[{name}] Lang key mismatch: en={len(en)}, zh={len(zh)}")
            else:
                for key in sorted(en.keys()):
                    en_val = str(en[key])
                    zh_val = str(zh[key])
                    if en_val.count("%s") != zh_val.count("%s"):
                        issues.append(
                            f"[{name}] Placeholder %s mismatch on '{key}': en={en_val.count('%s')}, zh={zh_val.count('%s')}"
                        )
                    for phrase in BANNED_ADVERTISING_PHRASES:
                        if phrase.lower() in en_val.lower():
                            issues.append(f"[{name}] Banned advertising phrase '{phrase}' in en_us['{key}']: {en_val}")
                        if phrase.lower() in zh_val.lower():
                            issues.append(f"[{name}] Banned advertising phrase '{phrase}' in zh_cn['{key}']: {zh_val}")

        models = [e for e in entries if e.startswith("assets/mnera/models/") and e.endswith(".json")]
        blockstates = [e for e in entries if e.startswith("assets/mnera/blockstates/") and e.endswith(".json")]
        loot_dir = "loot_tables" if is_forge else "loot_table"
        parts = ["blockstates", "models/item", "models/block",
                 "era_wiki/entries/en_us", "era_wiki/entries/zh_cn"]
        if is_26x:
            parts.append("items")
        for beacon in ("construction_beacon", "relocation_beacon"):
            paths = [f"assets/mnera/{part}/{beacon}.json" for part in parts]
            paths.append(f"data/mnera/{loot_dir}/blocks/{beacon}.json")
            for path in paths:
                if path not in entries:
                    issues.append(f"[{name}] Missing beacon resource {path}")
        if len(models) < 25:
            issues.append(f"[{name}] Expected >=25 models, found {len(models)}")
        if len(blockstates) < 6:
            issues.append(f"[{name}] Expected >=6 blockstates, found {len(blockstates)}")
        if is_26x:
            items_26 = [e for e in entries if e.startswith("assets/mnera/items/") and e.endswith(".json")]
            if len(items_26) < 16:
                issues.append(f"[{name}] Expected >=16 26.x item definitions under assets/mnera/items/, found {len(items_26)}")
            if "assets/mnera/items/primitive_mint_machine.json" not in entries:
                issues.append(f"[{name}] Missing 26.x item definition assets/mnera/items/primitive_mint_machine.json")

        # 6. Conditional recipe checks
        recipe_dir = "data/mnera/recipes" if is_forge else "data/mnera/recipe"
        for req_recipe in (
            f"{recipe_dir}/primitive_mint_machine.json",
            f"{recipe_dir}/mint_machine_mhera.json",
            f"{recipe_dir}/mint_machine_standalone.json",
            f"{recipe_dir}/atm_machine.json",
            f"{recipe_dir}/comm_terminal.json",
            f"{recipe_dir}/construction_beacon.json",
            f"{recipe_dir}/relocation_beacon.json",
        ):
            if req_recipe not in entries:
                issues.append(f"[{name}] Missing recipe: {req_recipe}")
        for stale_rec in (
            f"{recipe_dir}/mint_machine.json",
            f"{recipe_dir}/mint_machine_ic2.json",
            f"{recipe_dir}/mint_machine_mce.json",
        ):
            if stale_rec in entries:
                issues.append(f"[{name}] Stale recipe still present: {stale_rec}")
        cond_key = "conditions" if is_forge else "neoforge:conditions"
        if f"{recipe_dir}/mint_machine_mhera.json" in entries:
            mhera_rec = json.loads(zf.read(f"{recipe_dir}/mint_machine_mhera.json").decode("utf-8"))
            if cond_key not in mhera_rec:
                issues.append(f"[{name}] mint_machine_mhera.json missing '{cond_key}'")
        if f"{recipe_dir}/mint_machine_standalone.json" in entries:
            std_rec = json.loads(zf.read(f"{recipe_dir}/mint_machine_standalone.json").decode("utf-8"))
            if cond_key not in std_rec:
                issues.append(f"[{name}] mint_machine_standalone.json missing '{cond_key}'")

        # 7. Common tags, #mhera:cable_connectable, and #mnera:hub_chunk_loader_upgrades
        expected_ns = "forge" if is_forge else "c"
        block_tag_dir = "tags/blocks" if is_forge else "tags/block"
        item_tag_dir = "tags/items" if is_forge else "tags/item"
        cable_tag_path = f"data/mhera/{block_tag_dir}/cable_connectable.json"
        chunk_upgrade_tag_path = f"data/mnera/{item_tag_dir}/hub_chunk_loader_upgrades.json"
        req_tags = (
            f"data/{expected_ns}/{block_tag_dir}/relocation_not_supported.json",
            f"data/{expected_ns}/{item_tag_dir}/coins.json",
            cable_tag_path,
            chunk_upgrade_tag_path,
        )
        for req_tag in req_tags:
            if req_tag not in entries:
                issues.append(f"[{name}] Missing required tag: {req_tag}")
        if cable_tag_path in entries:
            cable_tag = json.loads(zf.read(cable_tag_path).decode("utf-8"))
            vals = set(cable_tag.get("values") or [])
            if cable_tag.get("replace") is not False:
                issues.append(f"[{name}] {cable_tag_path} must set replace=false")
            for machine in ("mnera:mint_machine", "mnera:atm_machine"):
                if machine not in vals:
                    issues.append(f"[{name}] {cable_tag_path} missing {machine}")
        if chunk_upgrade_tag_path in entries:
            cl_tag = json.loads(zf.read(chunk_upgrade_tag_path).decode("utf-8"))
            if cl_tag.get("replace") is not False:
                issues.append(f"[{name}] {chunk_upgrade_tag_path} must set replace=false")
            cl_vals = cl_tag.get("values") or []
            has_trera = any(
                (isinstance(v, dict) and v.get("id") == "trera:chunk_loading_upgrade" and v.get("required") is False)
                for v in cl_vals
            )
            if not has_trera:
                issues.append(f"[{name}] {chunk_upgrade_tag_path} missing optional trera:chunk_loading_upgrade")

        if is_forge:
            c_leaks = [e for e in entries if e.startswith("data/c/")]
            if c_leaks:
                issues.append(f"[{name}] Forge JAR contains NeoForge data/c/ tags: {c_leaks[:5]}")
            singular_leaks = [
                e for e in entries
                if e.startswith("data/") and ("/tags/item/" in e or "/tags/block/" in e)
            ]
            if singular_leaks:
                issues.append(f"[{name}] Forge JAR contains 1.21+ singular tag paths: {singular_leaks[:5]}")
        else:
            plural_leaks = [
                e for e in entries
                if e.startswith("data/") and ("/tags/items/" in e or "/tags/blocks/" in e)
            ]
            if plural_leaks:
                issues.append(f"[{name}] NeoForge 1.21+/26.x JAR contains legacy plural tag paths: {plural_leaks[:5]}")
            forge_leaks = [e for e in entries if e.startswith("data/forge/")]
            if forge_leaks:
                issues.append(f"[{name}] NeoForge 1.21+/26.x JAR contains legacy data/forge/ tags: {forge_leaks[:5]}")

        # 8. Verify shaped recipes use common tags cleanly
        banned_recipe_items = {
            "minecraft:iron_ingot", "minecraft:gold_ingot", "minecraft:copper_ingot",
            "minecraft:redstone", "minecraft:glass_pane", "minecraft:chest",
            "minecraft:iron_block", "minecraft:redstone_block", "minecraft:diamond",
            "minecraft:stone_bricks", "ic2:iron_plate", "ic2:circuit", "mhera:iron_plate", "mhera:circuit",
        }
        wrong_ns = "c:" if is_forge else "forge:"
        for rname in ("primitive_mint_machine", "mint_machine_mhera", "mint_machine_standalone", "atm_machine", "comm_terminal"):
            rpath = f"{recipe_dir}/{rname}.json"
            if rpath not in entries:
                continue
            rec_obj = json.loads(zf.read(rpath).decode("utf-8"))
            for sym, ing in (rec_obj.get("key") or {}).items():
                if is_26x:
                    if not isinstance(ing, str):
                        issues.append(f"[{name}] 26.x recipe {rpath} key '{sym}' must be bare string, got {type(ing).__name__}")
                        continue
                    if ing in banned_recipe_items:
                        issues.append(f"[{name}] Recipe {rpath} key '{sym}' still hardcodes {ing}")
                    if ing.startswith("#" + wrong_ns):
                        issues.append(f"[{name}] Recipe {rpath} key '{sym}' uses wrong namespace: {ing}")
                else:
                    if not isinstance(ing, dict):
                        issues.append(f"[{name}] Recipe {rpath} key '{sym}' must be object, got {type(ing).__name__}")
                        continue
                    if ing.get("item") in banned_recipe_items:
                        issues.append(f"[{name}] Recipe {rpath} key '{sym}' still hardcodes {ing.get('item')}")
                    tag_val = ing.get("tag", "")
                    if isinstance(tag_val, str) and tag_val.startswith(wrong_ns):
                        issues.append(f"[{name}] Recipe {rpath} key '{sym}' uses wrong namespace: {tag_val}")

        # 9. Data presets checks (including Advera ecosystem goods)
        required_data = [
            "data/mnera/mint_recipes/default_vanilla.json",
            "data/mnera/mint_recipes/default_mhera.json",
            "data/mnera/goods/vanilla.json",
            "data/mnera/goods/mhera.json",
            "data/mnera/goods/ecera.json",
            "data/mnera/goods/avera.json",
            "data/mnera/goods/trera.json",
            "com/monetera/mnera/core/catalog.json",
            "data/mnera/goods/farmers_delight.json",
            "data/mnera/goods/kaleidoscope_cookery.json",
            "data/mnera/goods/cvera.json",
            "data/mnera/seasons/harvest_seasons.json",
            "data/mnera/levels/village_levels.json",
            "data/mnera/workplaces/vanilla_workplaces.json",
        ]
        for req in required_data:
            if req not in entries:
                issues.append(f"[{name}] Missing datapack preset: {req}")

        if all(path in entries for path in required_data):
            defaults = json.loads(zf.read("com/monetera/mnera/core/catalog.json"))
            presets = [g for path in required_data if path.startswith("data/mnera/goods/")
                       for g in json.loads(zf.read(path))["goods"]]
            if len({g["id"] for g in defaults}) != len(defaults) or sorted(
                    defaults, key=lambda g: g["id"]) != sorted(presets, key=lambda g: g["id"]):
                issues.append(f"[{name}] Java and datapack goods differ or contain duplicate IDs")

        # 10. WTHIT, EMI, JEI, Jade, and optional Wikiera SPI checks
        if "wthit_plugins.json" not in entries:
            issues.append(f"[{name}] Missing wthit_plugins.json")
        else:
            wthit_cfg = json.loads(zf.read("wthit_plugins.json").decode("utf-8"))
            for plugin_id, spec in wthit_cfg.items():
                entrypoints = spec.get("entrypoints", {}) if isinstance(spec, dict) else {}
                for side_key, fqcn in entrypoints.items():
                    cls_path = fqcn.replace(".", "/") + ".class"
                    if cls_path not in entries:
                        issues.append(f"[{name}] WTHIT {side_key} entrypoint class missing from JAR: {cls_path}")

        def has_compat_class(simple_suffixes: tuple[str, ...]) -> bool:
            return any(e.endswith(simple_suffixes) and "/compat/" in e for e in class_entries)

        if not has_compat_class(("/MneraEmiPlugin.class",)):
            issues.append(f"[{name}] Missing EMI plugin class (MneraEmiPlugin) in compat/")
        if not has_compat_class(("/MneraJeiPlugin.class",)):
            issues.append(f"[{name}] Missing JEI plugin class (MneraJeiPlugin) in compat/")
        if not has_compat_class(("/MneraJadePlugin.class",)):
            issues.append(f"[{name}] Missing Jade plugin class (MneraJadePlugin) in compat/")

        wikiera_svc = "META-INF/services/com.wikiera.core.api.EraRecipeProvider"
        if wikiera_svc in entries:
            providers = [
                ln.strip()
                for ln in zf.read(wikiera_svc).decode("utf-8").splitlines()
                if ln.strip() and not ln.strip().startswith("#")
            ]
            if not providers:
                issues.append(f"[{name}] Empty {wikiera_svc}")
            for fqcn in providers:
                cls_path = fqcn.replace(".", "/") + ".class"
                if cls_path not in entries:
                    issues.append(f"[{name}] Wikiera SPI class missing from JAR: {cls_path}")
        elif WIKIERA_SPI_SRC.is_file():
            issues.append(f"[{name}] Sibling WikiEra present but missing {wikiera_svc}")

        # 11. Verify vanilla_workplaces.json covers all 13 vanilla villager professions
        if "data/mnera/workplaces/vanilla_workplaces.json" in entries:
            try:
                wp_data = json.loads(zf.read("data/mnera/workplaces/vanilla_workplaces.json").decode("utf-8"))
                wp_entries = wp_data.get("workplaces", [])
                wp_profs = {str(w.get("professionId", "")).lower() for w in wp_entries if isinstance(w, dict)}
                expected_profs = {
                    "minecraft:farmer",
                    "minecraft:fisherman",
                    "minecraft:shepherd",
                    "minecraft:fletcher",
                    "minecraft:butcher",
                    "minecraft:leatherworker",
                    "minecraft:mason",
                    "minecraft:cartographer",
                    "minecraft:toolsmith",
                    "minecraft:weaponsmith",
                    "minecraft:armorer",
                    "minecraft:cleric",
                    "minecraft:librarian",
                }
                missing_profs = sorted(expected_profs - wp_profs)
                if missing_profs:
                    issues.append(f"[{name}] vanilla_workplaces.json missing professions: {missing_profs}")
            except Exception as exc:
                issues.append(f"[{name}] Failed parsing vanilla_workplaces.json: {exc}")

        # 12. Verify core Aid Construction, 7-biome, HUD, and 4.0.0 Services/Ledger/Logistics keys
        if "assets/mnera/lang/en_us.json" in entries:
            en_keys = set(json.loads(zf.read("assets/mnera/lang/en_us.json").decode("utf-8")).keys())
            for req_key in (
                "biome.mnera.jungle",
                "biome.mnera.swamp",
                "project.mnera.aid_workplace_small",
                "project.mnera.aid_workplace_large",
                "gui.mnera.hub.tab.aid",
                "gui.mnera.atm.btn.services",
                "gui.mnera.terminal.tab.services",
                "gui.mnera.services.empty",
                "hud.mnera.hub.unemployment",
                "hud.mnera.hub.employment_bonus",
                "hud.mnera.hub.aid_active",
                "hud.mnera.mayor.unemployment",
                "status.mnera.aid.started",
                "status.mnera.aid.cancelled",
                "status.mnera.aid.completed",
                "status.mnera.ledger.unbalanced_transfer",
                "status.mnera.logistics.accepted",
                "status.mnera.service.unknown",
                "gui.mnera.order.tooltip.accepts_tag",
            ):
                if req_key not in en_keys:
                    issues.append(f"[{name}] Missing required lang key: {req_key}")

        # 13. Validate ALL JSON files in JAR & ensure zero legacy namespace strings
        legacy_ns_tokens = ('"mne:"', '"mce:"', '"ece:"', '"tre:"', '"' + "tyc" + '2:"')
        for e in entries:
            if e.endswith(".json"):
                text = zf.read(e).decode("utf-8")
                try:
                    json.loads(text)
                except Exception as exc:
                    issues.append(f"[{name}] Invalid JSON {e}: {exc}")
                for tok in legacy_ns_tokens:
                    if tok in text:
                        issues.append(f"[{name}] Legacy namespace token {tok} found in {e}")

        # A valid JSON book can still send a player to a deleted anchor or a free-mint recipe.
        for lang in ("zh_cn", "en_us"):
            prefix = f"assets/mnera/era_wiki/entries/{lang}/"
            pages = {}
            for entry in entries:
                if not entry.startswith(prefix) or not entry.endswith(".json"):
                    continue
                try:
                    pages[entry[len(prefix):-5]] = json.loads(zf.read(entry))
                except ValueError:
                    continue  # Already reported in the JSON audit above.
            for item in ("bank_blank", "mint_case"):
                if f"mnera:{item}" not in pages.get(item, {}).get("item_bindings", []):
                    issues.append(f"[{name}] No bound {lang} article for {item}")
            sections = {page: {part["id"] for part in data.get("sections", [])} for page, data in pages.items()}
            for section in ("shops", "tavern", "depot", "service"):
                if section not in sections.get("cooperation_hub", set()):
                    issues.append(f"[{name}] Missing {lang} hub section {section}")
            for page, data in pages.items():
                source = json.dumps(data, ensure_ascii=False)
                for target, anchor in re.findall(r"§<link;mnera:([a-z0-9_]+)#([a-z0-9_]+);", source):
                    if anchor not in sections.get(target, set()):
                        issues.append(f"[{name}] Broken {lang} link {page} -> {target}#{anchor}")
                if page.startswith("coin_") and '"machine_recipe"' in source:
                    issues.append(f"[{name}] Obsolete {lang} mint output on {page}")

        # 14. Bytecode audit:
        #   a) ZERO legacy package prefixes anywhere in the JAR
        #   b) ZERO privateLookupIn anywhere, ZERO setAccessible reflection in MheraSoftBridge
        #   c) ZERO optional mod API references outside /compat/
        legacy_ia2_slash = b"com/" + b"industrialage"
        legacy_ia2_dot = b"com." + b"industrialage"
        legacy_tyc_slash = b"com/" + b"tycooncraft"
        legacy_tyc_dot = b"com." + b"tycooncraft"
        bad_legacy_refs = []
        bad_opt_refs = []
        bad_priv_reflect = []
        for cls in class_entries:
            raw = zf.read(cls)
            if (
                legacy_ia2_slash in raw
                or legacy_ia2_dot in raw
                or legacy_tyc_slash in raw
                or legacy_tyc_dot in raw
            ):
                bad_legacy_refs.append(cls)
            if b"privateLookupIn" in raw:
                bad_priv_reflect.append(cls)
            if "MheraSoftBridge" in cls and (b"setAccessible" in raw or b"getDeclaredMethod" in raw or b"getDeclaredField" in raw):
                bad_priv_reflect.append(cls)
            if "/compat/" in cls:
                continue
            if any(prefix in raw for prefix in OPTIONAL_MOD_BYTECODE_PREFIXES):
                bad_opt_refs.append(cls)
        if bad_legacy_refs:
            issues.append(f"[{name}] Classes still reference retired package prefixes: {bad_legacy_refs}")
        if bad_priv_reflect:
            issues.append(f"[{name}] Forbidden private reflection found in classes: {bad_priv_reflect}")
        if bad_opt_refs:
            issues.append(f"[{name}] Non-compat classes reference optional mod APIs: {bad_opt_refs}")

        # 15. Check Forge SRG reobfuscation on a known Minecraft call
        if is_forge:
            srg_hits = sum(1 for cls in class_entries if b"m_" in zf.read(cls) and cls.startswith("com/monetera/mnera/forge/"))
            if srg_hits < 5:
                issues.append(f"[{name}] Forge JAR does not appear SRG-reobfuscated (only {srg_hits} classes with m_ symbols)")

        print(
            f"[AUDIT] {name}: {size:,} bytes | {len(class_entries)} classes | "
            f"{len(pngs)} textures | {len(models)} models | {len(blockstates)} blockstates | "
            f"{'OK' if not issues else f'{len(issues)} ISSUES'}"
        )
    return issues


def main() -> int:
    parser = argparse.ArgumentParser(description="Static production JAR auditor for Monetera (mnera) 4.0.0.")
    parser.add_argument(
        "--target",
        action="append",
        choices=[t[0] for t in TARGETS],
        help="Optional subset of targets to audit (default: all 5 targets).",
    )
    args = parser.parse_args()
    selected = set(args.target) if args.target else None

    all_issues: list[str] = []
    audited_count = 0
    for target_args in TARGETS:
        if selected is not None and target_args[0] not in selected:
            continue
        audited_count += 1
        all_issues.extend(audit_jar(*target_args))
    if all_issues:
        print("\nAUDIT FAILED:")
        for item in all_issues:
            print(f"  - {item}")
        return 1
    print(f"\nALL {audited_count} PRODUCTION JARS PASSED STATIC AUDIT!")
    return 0


if __name__ == "__main__":
    sys.exit(main())
