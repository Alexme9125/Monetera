#!/usr/bin/env python3
"""Exercise item tags, datapacks, config overrides and diagnostics on a fresh local server.
NeoForge requires :prepareClientServerPlay from neoforge-init.gradle. Forge uses an isolated runServer.
"""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
import time

from run_client_server_live import LiveJointSession, ROOT, pick_free_port, read_text

MC = ("1.19.2", "1.20.1", "1.21.1", "26.1.2", "26.2")


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def fixture(server, mc):
    pack = server / "world/datapacks/test_goods"
    desc = {"description": "Monetera cross-loader trade integration"}
    if mc.startswith("26."):
        desc.update(min_format=84, max_format=999)
    else:
        desc["pack_format"] = {"1.19.2": 10, "1.20.1": 15, "1.21.1": 48}[mc]
    write(pack / "pack.mcmeta", {"pack": desc})
    tags = "tags/items" if mc in MC[:2] else "tags/item"
    for tag, items in {
        "c/ingots/mneratest": ["minecraft:echo_shard"],
        "forge/ingots/mneratest": ["minecraft:prismarine_crystals"],
        "example/tiles": ["minecraft:purpur_block", "minecraft:purpur_pillar", "minecraft:end_stone_bricks"],
    }.items():
        ns, name = tag.split("/", 1)
        write(pack / "data" / ns / tags / (name + ".json"), {"values": items})
    root = pack / "data/example/mnera"
    write(root / "goods/shop.json", {"goods": [
        {"id": "example:offer", "item": "minecraft:echo_shard", "price": 7, "direction": "buy"},
        {"id": "example:missing", "item": "absent:unobtainable", "requiredModId": "absent", "price": 2, "direction": "sell"},
        {"id": "example:sale", "item": "minecraft:prismarine_crystals", "price": 1, "direction": "sell"}
    ]})
    write(root / "tag_goods/tiles.json", {"rules": [
        {"id": "example:tiles", "tag": "#example:tiles", "price": 3, "direction": "buy",
         "longTerm": True, "weeklyLimit": 17, "excludeItems": ["minecraft:end_stone_bricks"]}
    ]})
    config = server / "config/mnera/custom_goods.json"
    write(config, {"goods": [
        {"id": "example:offer", "item": "minecraft:echo_shard", "price": 11, "direction": "buy"}
    ]})
    return config, root


def run(mc, shops=False):
    forge = mc in MC[:2]
    build = ROOT / "src" / ("forge" if forge else "neoforge") / mc / "build"
    build.mkdir(exist_ok=True)
    run_dir = Path(tempfile.mkdtemp(prefix="goods-", dir=build)) / "run"
    manifest = {} if forge else json.loads((build / "client-server-live/launch.json").read_text())
    session = LiveJointSession(mc, "standalone", "zh_cn", manifest, run_dir, pick_free_port())
    server = session.server_dir
    log = run_dir / "server.log"
    print(mc, log, flush=True)
    if forge:
        server.mkdir(parents=True)
        (server / "eula.txt").write_text("eula=true\n")
        (server / "mnera-goods-test").touch()
        if shops:
            import shutil
            (server / "mnera-commerce-test").touch()
            mods = server / "mods"
            mods.mkdir()
            for name, mod in [("Machinera","mhera"), ("Chemiera","chera"), ("Transitera","trera"), ("Cultivera","cvera")]:
                source = ROOT.parent / name / "src/forge" / mc / "build/devlibs"
                jar = source / f"{mod}-forge-{mc}-4.1.0.jar"
                shutil.copy2(jar,mods / jar.name)
        (server / "server.properties").write_text("server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\n"
                                                  "view-distance=4\nsimulation-distance=4\nlevel-type=minecraft:flat\n"
                                                  'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},'
                                                  '{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],'
                                                  '"biome":"minecraft:plains"}\n')
    else:
        # Load the production jar alone so no companion QA world overrides our fixture.
        spec = manifest["server"]
        spec["jvmArgs"] = [a for a in spec["jvmArgs"] if not a.startswith("-Dfml.modFolders=mnera_qa")]
        import os
        spec["classpath"] = os.pathsep.join(p for p in spec["classpath"].split(os.pathsep)
                                             if not p.replace("\\", "/").endswith("/qa"))
        session.prepare_dirs()
    config, root = fixture(server, mc)
    report = {}

    def expect(command, *texts):
        start = len(read_text(log))
        session.server_cmd(command)
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            out = read_text(log)[start:]
            if all(s in out for s in texts):
                report.setdefault(command, []).append(list(texts))
                return
            if session.server.poll() is not None:
                break
            time.sleep(.12)
        raise AssertionError((command, texts, out[-1800:]))

    try:
        if forge:
            with log.open("wb") as fh:
                session.server = subprocess.Popen(
                    [str(ROOT / "gradlew"), "--offline", "--console=plain", "-I", "src/qa/forge-goods-init.gradle",
                     f":forge:{mc}:runServer", f"-Pmnera.runDir={server.relative_to(build.parent)}"],
                    cwd=ROOT, stdin=subprocess.PIPE, stdout=fh, stderr=subprocess.STDOUT,
                    encoding="utf-8", start_new_session=True)
        else:
            session.server = session._spawn("server")
        session._wait_for_server(180)
        expect("mnera goods inspect example:offer", "example:mnera/goods/shop.json", "custom_goods.json",
               "基价 11 UC", "ingots/mneratest", "minecraft:prismarine_crystals")
        expect("mnera goods inspect #example:tiles", "example:mnera/tag_goods/tiles.json", "每周上限 17", "成员通用")
        expect("mnera goods inspect minecraft:end_stone_bricks", "已排除此物品")
        expect("mnera goods inspect example:missing", "缺少模组 absent")
        expect("mnera goods audit", "数值提示", "example:sale", "example:offer")
        write(config, {"goods": []})
        expect("mnera reload", "Reloaded")
        expect("mnera goods inspect example:offer", "基价 7 UC", "example:mnera/goods/shop.json")
        write(root / "goods/shop.json", {"goods": [
            {"id": "example:offer", "item": "minecraft:echo_shard", "price": 9, "direction": "buy"}
        ]})
        expect("reload", "数值提示")
        expect("mnera goods inspect example:offer", "基价 9 UC", "minecraft:prismarine_crystals")
    finally:
        status = session.stop()
    assert status == (0, 0), status
    if forge:
        assert "MNERA_GOODS_DELIVERIES_OK" in read_text(log)
        assert "MNERA_COMMISSION_CHECKS_OK" in read_text(log)
        if shops:
            assert "MNERA_STORE_CHECKS_OK" in read_text(log)
    write(run_dir / "result.json", {"mc": mc, "status": "passed", "commands": report})
    print(f"{mc} goods checks passed", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mc", required=True, choices=MC)
    parser.add_argument("--shops", action="store_true", help="Include sibling Forge development jars and exercise shop contracts.")
    args = parser.parse_args()
    if args.shops and args.mc not in MC[:2]:
        parser.error("Use run_commerce.py for NeoForge")
    run(args.mc,args.shops)
