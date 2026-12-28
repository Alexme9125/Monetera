#!/usr/bin/env python3
"""Exercise production Monetera, Chemiera and Cultivera jars on an isolated NeoForge server.

Run :neoforge:<mc>:prepareClientServerPlay with -I src/qa/neoforge-init.gradle first.
"""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import tempfile

from run_client_server_live import LiveJointSession, ROOT, pick_free_port


def test(mc, chera=None, cvera=None, mhera=None):
    build = ROOT / "src/neoforge" / mc / "build"
    manifest = json.loads((build / "client-server-live/launch.json").read_text())
    args = manifest["server"]["jvmArgs"]
    args.extend(["-Dmnera.qa.mode=flat", "-Dmnera.qa.phase=commission"])
    run = Path(tempfile.mkdtemp(prefix="commerce-", dir=build)) / "run"
    # Cultivera needs the current field-breeding interfaces, absent from older cached builds.
    manifest["mheraJar"] = str(mhera or ROOT.parent / "Machinera" / "src/neoforge" / mc / "build/libs" /
                               Path(manifest["mheraJar"]).name)
    session = LiveJointSession(mc, "enhanced", "zh_cn", manifest, run, pick_free_port())
    session.prepare_dirs()
    version = Path(manifest["mneraJar"]).stem.split("-")[-1]
    for name, mod, custom in [("Chemiera", "chera", chera), ("Cultivera", "cvera", cvera)]:
        libs = ROOT.parent / name / "src/neoforge" / mc / "build/libs"
        jar = custom or libs / f"{mod}-neoforge-{mc}-{version}.jar"
        shutil.copy2(jar, session.server_dir / "mods" / jar.name)
    print(run, flush=True)
    proc = session._spawn("server")
    try:
        proc.wait(timeout=150)
    except subprocess.TimeoutExpired:
        proc.terminate()
        proc.wait(timeout=20)
        raise
    log = (run / "server.log").read_text()
    report = session.server_dir / "qa-report-enhanced-commission.json"
    if proc.returncode or not report.is_file():
        raise SystemExit(log[-3000:])
    results = json.loads(report.read_text())
    if results.get("status") != "passed":
        raise SystemExit(results.get("problem", log[-2000:]))
    print(report)
    print("passed", len(results["checks"]), "in", results["ticks"], "ticks")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--mc", default="1.21.1", choices=("1.21.1", "26.1.2", "26.2"))
    cli.add_argument("--chera", type=Path)
    cli.add_argument("--cvera", type=Path)
    cli.add_argument("--mhera", type=Path)
    options = cli.parse_args()
    test(options.mc, options.chera, options.cvera, options.mhera)
