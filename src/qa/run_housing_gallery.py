#!/usr/bin/env python3
"""Build regular and compact housing and both sizes of workshop per style on a fresh flat test server."""
import argparse
import json
import shutil
import time

from run_client_server_live import LiveJointSession, ROOT, pick_free_port, scan_log_for_errors

STYLES = ["plains", "desert", "savanna", "taiga", "snowy", "jungle", "swamp"]


def run(mc, photos, cottages):
    build = ROOT / "src/neoforge" / mc / "build"
    launch = json.loads((build / "client-server-live/launch.json").read_text())
    launch["server"]["jvmArgs"].append("-Dmnera.qa.natural=true")
    if cottages:
        launch["server"]["jvmArgs"].append("-Dmnera.qa.cottages=true")
    path = build / "run" / ("housing-photos" if photos else "housing-checks")
    session = LiveJointSession(mc, "standalone", "zh_cn", launch, path, pick_free_port())
    report = {}
    try:
        session.prepare_dirs()
        session.server = session._spawn("server")
        session._wait_for_server(180)
        session.server_cmd("time set 3500")
        session.server_cmd("weather clear 99999")
        if photos:
            session.client = session._spawn("client")
            session.wait_until("client", lambda s: not s.get("overlay", True), timeout=120)
            session.act("connect")
            session.wait_until("joined", lambda s: s.get("world") and not s.get("screen"), timeout=90)
            session.act("clear_hud")
            session.act("hide_gui", value=True)
        for style in STYLES:
            row = session.server_live_action("street_" + style.upper())
            if "error" in row or len(row) != (3 if cottages else 9):
                raise AssertionError(row)
            print(style, row, flush=True)
            report[style] = row
            (path / "report.json").write_text(json.dumps(report, indent=2))
            if photos:
                session.server_cmd("time set 3500")
                for key in row:
                    view = session.server_live_action("view_" + key)
                    if "error" in view:
                        raise AssertionError(view)
                    time.sleep(1.6 if key.endswith("0") else .75)
                    photo = session.wait_screenshot(f"house_{key}.png")
                    shutil.copy2(photo, path / photo.name)
    finally:
        print("Shutdown", session.stop())
    scan_log_for_errors(path / "server.log", "server")
    if photos:
        scan_log_for_errors(path / "client.log", "client")
    print("Checked", sum(map(len, report.values())), "buildings in", path)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mc", choices=["1.21.1", "26.1.2", "26.2"], default="26.1.2")
    parser.add_argument("--photos", action="store_true")
    parser.add_argument("--cottages", action="store_true")
    args = parser.parse_args()
    run(args.mc, args.photos, args.cottages)
