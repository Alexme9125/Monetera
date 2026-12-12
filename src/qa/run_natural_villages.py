#!/usr/bin/env python3
"""Run paid aid on generated Minecraft villages. Requires prepareClientServerPlay for this version."""
import argparse
import json
from pathlib import Path
import re
import shutil
import time

from run_client_server_live import LiveJointSession, ROOT, pick_free_port, read_text, scan_log_for_errors

PROJECTS = ["TOWNHOUSE", "VILLA", "FACTORY", "OFFICE", "ASPHALT", "ROAD_WIDENING", "STREETLIGHTS"]


class NaturalSession(LiveJointSession):
    def prepare_dirs(self):
        super().prepare_dirs()
        props = self.server_dir / "server.properties"
        lines = [line for line in props.read_text().splitlines()
                 if not line.startswith(("level-type=", "level-seed=", "generator-settings=", "generate-structures="))]
        props.write_text("\n".join([*lines, "level-type=minecraft:normal", f"level-seed={self.seed}",
                                    "generate-structures=true", "max-tick-time=120000", ""]))

    def locate(self, biome):
        log = self.run_dir / "server.log"
        start = len(read_text(log))
        self.server_cmd(f"locate structure minecraft:village_{biome}")
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline:
            output = read_text(log)[start:]
            match = re.search(r"\[(-?\d+),\s*(?:~|-?\d+),\s*(-?\d+)\]", output)
            if match:
                return tuple(map(int, match.groups()))
            if "Could not find" in output:
                return None
            time.sleep(.2)
        raise TimeoutError(output[-500:])

    def command(self, action):
        path = self.server_dir / "server-state.json"
        start = path.stat().st_mtime_ns if path.exists() else 0
        self.server_cmd(f"mneralive {action}")
        deadline = time.monotonic() + 120
        while time.monotonic() < deadline:
            if path.exists() and path.stat().st_mtime_ns > start:
                result = json.loads(path.read_text())
                if "error" in result:
                    raise AssertionError(f"{action} {result}")
                return result
            time.sleep(.12)
        raise TimeoutError(read_text(self.run_dir / "server.log")[-600:])


def run(args):
    build = ROOT / "src/neoforge" / args.mc / "build"
    manifest = json.loads((build / "client-server-live/launch.json").read_text())
    manifest["server"]["jvmArgs"].append("-Dmnera.qa.natural=true")
    if args.obstruct:
        manifest["server"]["jvmArgs"].append("-Dmnera.qa.obstruct=true")
    run_dir = build / "run" / f"natural-qa-{args.seed}-{'live' if args.photos else 'server'}"
    if args.obstruct:
        run_dir = run_dir.with_name(run_dir.name + "-obstruct")
    session = NaturalSession(args.mc, "standalone", "zh_cn", manifest, run_dir, pick_free_port())
    session.seed = args.seed
    report = {"mc": args.mc, "seed": args.seed, "villages": {}}
    path = run_dir / "survey.json"

    def save():
        path.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n")

    try:
        session.prepare_dirs()
        session.server = session._spawn("server")
        session._wait_for_server(180)
        session.server_cmd("time set 3000")
        session.server_cmd("weather clear 99999")
        if args.photos:
            session.client = session._spawn("client")
            session.wait_until("client", lambda s: not s.get("overlay", True), timeout=120.0)
            session.act("connect")
            session.wait_until("joined", lambda s: s.get("world") and not s.get("screen"), timeout=90.0)
            session.act("clear_hud")
            session.act("hide_gui", value=True)
        for i, biome in enumerate(args.villages):
            session.server_cmd("time set 3000")
            pos = session.locate(biome)
            print("Located", biome, pos, flush=True)
            if not pos:
                continue
            record = {"location": pos, "orders": {}}
            report["villages"][biome] = record
            info = session.command(f"visit_{pos[0]}_{pos[1]}")
            record.update(info)
            save()
            if info.get("noBell"):
                continue
            time.sleep(1.5)
            survey = session.command("survey")
            record.update(survey)
            print("Survey", info, survey, flush=True)
            if survey["population"] < 2:
                continue
            for project in PROJECTS:
                for size in (["LARGE", "SMALL"] if i % 2 == 0 else ["SMALL"]):
                    key = f"{project}_{size}"
                    result = session.command("build_" + key)
                    print(key, result, flush=True)
                    record["orders"][key] = result
                    save()
                    if result["status"] != "complete":
                        continue
                    if args.photos:
                        session.server_cmd("time set " + ("16000" if project == "STREETLIGHTS" else "3000"))
                        session.command("view_" + project)
                        session.act("clear_hud")
                        time.sleep(3.5 if project == "TOWNHOUSE" else 2.1)
                        photo = session.wait_screenshot(f"{biome}-{key}.png")
                        shutil.copyfile(photo, run_dir / photo.name)
                    break
            time.sleep(.8)
            record["audit"] = session.command("audit")
            print("Audit", record["audit"], flush=True)
            save()
        done = {key.rsplit("_", 1)[0] for entry in report["villages"].values()
                for key, result in entry["orders"].items() if result["status"] == "complete"}
        if missing := set(PROJECTS) - done:
            raise AssertionError(f"No site exercised for {sorted(missing)}")
    finally:
        print("Shutdown", session.stop(), flush=True)
    scan_log_for_errors(run_dir / "server.log", "server")
    if args.photos:
        scan_log_for_errors(run_dir / "client.log", "client")
    report["status"] = "passed"
    save()
    print("Natural village QA passed", path, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mc", choices=["1.21.1", "26.1.2", "26.2"], default="26.1.2")
    parser.add_argument("--seed", type=int, default=20261212)
    parser.add_argument("--photos", action="store_true")
    parser.add_argument("--obstruct", action="store_true", help="Place a chest at the townhouse site after payment")
    parser.add_argument("--villages", nargs="+", choices=["plains", "savanna", "desert", "taiga", "snowy"],
                        default=["plains", "savanna", "desert"])
    run(parser.parse_args())
