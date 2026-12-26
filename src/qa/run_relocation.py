#!/usr/bin/env python3
"""Exercise a survival relocation on a fresh dedicated server via the physical post and its GUI."""
import argparse
import json
import shutil
import time

from run_client_server_live import LiveJointSession, ROOT, pick_free_port, scan_log_for_errors


def run(mc, lang, keep, restart):
    build = ROOT / "src/neoforge" / mc / "build"
    launch = json.loads((build / "client-server-live/launch.json").read_text())
    launch["server"]["jvmArgs"].append("-Dmnera.qa.natural=true")
    path = build / "run" / ("relocation-" + lang)
    session = LiveJointSession(mc, "standalone", lang, launch, path, pick_free_port(), 4)
    report = {}

    def command(action):
        value = session.server_live_action("move_" + action)
        print(action, value, flush=True)
        if "error" in value:
            raise AssertionError(value)
        report[action] = value
        return value

    def shot(name):
        shutil.copy2(session.wait_screenshot("move_" + name + ".png"), path / ("move_" + name + ".png"))

    def click(key):
        session.act("click_trade_panel", control=key, row=0)
        time.sleep(.55)

    def state(reason):
        deadline = time.monotonic() + 8
        while time.monotonic() < deadline:
            data = session.act("relocation").get("move", {})
            if data.get("reason") == reason:
                print(reason, data, flush=True)
                report[reason] = data
                return data
            time.sleep(.2)
        shot("failure")
        raise AssertionError((reason, data))

    def place(site):
        time.sleep(1.1)
        session.act("right_click_block", x=site["x"], y=site["y"]-1, z=0, face="up")
        time.sleep(.55)
        shot("post" if site["x"] == 2 else "target")
        session.act("right_click_block", x=site["x"], y=site["y"], z=0, face="south")
        session.wait_until("beacon", lambda s: s.get("screen") == "BeaconScreen", timeout=9)
        time.sleep(.7)

    try:
        session.start()
        session.wait_until("client", lambda s: not s.get("overlay", True), timeout=120)
        session.act("connect")
        session.wait_until("joined", lambda s: s.get("world") and not s.get("screen"), timeout=90)
        session.act("clear_hud")
        session.server_cmd("time set 3500")
        session.server_cmd("weather clear 99999")
        source = command("setup")
        place(source)
        state("level")
        command("level")
        click("probe")
        state("funds")
        command("fund")
        click("probe")
        state("materials")
        shot("short")
        command("materials")
        click("probe")
        quote = state("ready")
        assert (quote["buildings"], quote["people"], quote["fee"]) == (5, 5, 475)
        assert quote["homes"] == 4
        assert (quote["demolish"], quote["preserve"]) == (3, 2), quote
        assert quote["recovered"] == [16, 48, 32, 8, 4], quote
        assert quote["store"] == [12, 96, 64, 16, 11] and quote["bag"] == [20, 0, 0, 0, 0]
        shot("quote")
        click("sites")
        shot("sites")
        click("keep")
        opted = state("materials")
        assert opted["demolish"] == 2 and opted["preserve"] == 3
        click("revert")
        assert state("ready")["recovered"] == quote["recovered"]
        click("bill")
        click("review")
        command("changed")
        click("commit")
        state("changed")
        untouched = command("undo")
        assert untouched["balance"] == 2000 and untouched["oldHub"] and untouched["oldResidents"] == 5
        click("probe")
        state("ready")
        click("review")
        command("claim")
        click("commit")
        stale = state("changed")
        assert stale["demolish"] == 2
        assert command("unclaim")["balance"] == 2000
        click("probe")
        state("ready")
        click("review")
        command("decline")
        click("commit")
        state("funds")
        rejected = command("rejected")
        assert rejected["balance"] == 2000 and rejected["oldHub"] and rejected["oldResidents"] == 5
        click("probe")
        assert state("ready")["store"] == quote["store"]
        click("review")
        shot("review")
        before = command("before")
        assert before["balance"] == 2000 and before["oldHub"] and before["oldResidents"] == 5
        click("commit")
        packed = command("packed")
        if not packed["inTransit"]:
            print("Departure refused", session.act("relocation").get("move", {}))
        assert packed["inTransit"] and not packed["oldHub"] and not packed["oldResidents"]
        assert packed["balance"] == 1525
        if restart:
            assert session.stop() == (0, 0)
            for role in ("server", "client"):
                previous = path / f"{role}.log"
                scan_log_for_errors(previous, role)
                previous.rename(path / f"{role}-before.log")
            for filename in ("qa-input.txt", "qa-output.json"):
                scratch = session.client_dir / filename
                if scratch.exists():
                    scratch.rename(session.client_dir / ("before-" + filename))
            session.server = session._spawn("server")
            session._wait_for_server(180)
            session.client = session._spawn("client")
            session.wait_until("restarted", lambda s: not s.get("overlay", True), timeout=120)
            session.act("connect")
            session.wait_until("rejoined", lambda s: s.get("world") and not s.get("screen"), timeout=90)
        target = command("reload")
        if restart:
            assert target["restarted"]
        session.act("clear_hud")
        place(target)
        state("floor")
        assert command("clear")["inTransit"]
        click("probe")
        preview = state("ready")
        assert len(preview["lots"]) == 5 and preview["local"] == "plains" and preview["old"] == "taiga"
        shot("layout")
        click("review")
        command("obstruct")
        click("commit")
        state("changed")
        blocked = command("unblock")
        assert blocked["inTransit"] and blocked["oldResidents"] == 0 and blocked["balance"] == 1525
        click("probe")
        state("ready")
        click("theme")
        assert state("ready")["original"]
        if not keep:
            click("theme")
            assert not state("ready")["original"]
        click("review")
        click("commit")
        final = command("done")
        assert final["balance"] == 1525 and final["population"] == 5 and final["buildings"] == 5
        assert final["style"] == ("taiga" if keep else "plains")
        session.act("hide_gui", value=True)
        time.sleep(1.3)
        shot("settled")
    finally:
        print("Shutdown", session.stop())
        (path / "report.json").write_text(json.dumps(report, indent=2))
    scan_log_for_errors(path / "server.log", "server")
    scan_log_for_errors(path / "client.log", "client")
    print("Relocation QA passed", path)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mc", choices=["1.21.1", "26.1.2", "26.2"], default="26.1.2")
    parser.add_argument("--lang", choices=["zh_cn", "en_us"], default="zh_cn")
    parser.add_argument("--keep", action="store_true")
    parser.add_argument("--restart", action="store_true", help="Stop and reopen the world while in transit")
    args = parser.parse_args()
    run(args.mc, args.lang, args.keep, args.restart)
