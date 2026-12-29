#!/usr/bin/env python3
"""Runs a Forge (1.19.2 or 1.20.1) dedicated server smoke test via root Gradle runServer.

Verifies clean boot, Monetera initialization (standalone or with Machinera),
datapack reload, live /mnera commands, zero linkage errors, and clean shutdown.
"""

import argparse
import pathlib
import shutil
import subprocess
import sys
import threading
import time


def main() -> int:
    ap = argparse.ArgumentParser(description="Monetera Forge dedicated server smoke test")
    ap.add_argument("--repo", default=".", help="Repository root directory")
    ap.add_argument("--mc", default="1.20.1", choices=("1.19.2", "1.20.1"), help="Minecraft Forge target")
    ap.add_argument("--offline", action="store_true", help="Use already cached Gradle artifacts only")
    ap.add_argument("--with-mhera", action="store_true", help="Enable Machinera modLocalRuntime integration")
    ap.add_argument("--run-rel", default=None, help="Run directory relative to src/forge/<mc>/")
    ap.add_argument("--timeout", type=int, default=240, help="Boot timeout in seconds")
    ap.add_argument("--keep-run", action="store_true", help="Keep temporary smoke run directory after completion")
    args = ap.parse_args()

    repo = pathlib.Path(args.repo).resolve()
    version = next(
        line.split("=", 1)[1].strip()
        for line in (repo / "gradle.properties").read_text(encoding="utf-8").splitlines()
        if line.startswith("mod_version=")
    )
    mode_slug = "with-mhera" if args.with_mhera else "standalone"
    run_rel = args.run_rel or f"build/smoke-{mode_slug}"
    run_dir = repo / "src" / "forge" / args.mc / run_rel
    if run_dir.exists():
        shutil.rmtree(run_dir)
    run_dir.mkdir(parents=True, exist_ok=True)

    (run_dir / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    (run_dir / "server.properties").write_text(
        "\n".join([
            "online-mode=false",
            "server-ip=127.0.0.1",
            "server-port=0",
            "level-type=minecraft\\:flat",
            'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},'
            '{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],'
            '"biome":"minecraft:plains"}',
            "spawn-protection=0",
            "max-tick-time=120000",
            "enable-command-block=false",
            "view-distance=4",
            "simulation-distance=4",
        ]) + "\n",
        encoding="utf-8",
    )

    gradlew = repo / ("gradlew.bat" if sys.platform.startswith("win") else "gradlew")
    cmd = [
        str(gradlew),
        "-p", str(repo),
        "--no-daemon",
        "--max-workers=2",
        "--console=plain",
        f":forge:{args.mc}:runServer",
        f"-Pmnera.runDir={run_rel}",
    ]
    if args.offline:
        cmd.append("--offline")
    if args.with_mhera:
        cmd.append("-Pmnera.withMhera=true")

    proc = subprocess.Popen(
        cmd,
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        bufsize=1,
    )

    lines: list[str] = []
    booted = threading.Event()
    done_reading = threading.Event()

    def reader() -> None:
        assert proc.stdout is not None
        try:
            for line in proc.stdout:
                lines.append(line.rstrip("\n"))
                if "Done (" in line and ")! For help, type" in line:
                    booted.set()
        finally:
            done_reading.set()

    t = threading.Thread(target=reader, daemon=True)
    t.start()

    start = time.monotonic()
    deadline = start + args.timeout
    while not booted.is_set() and not done_reading.is_set():
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            break
        booted.wait(timeout=min(0.5, remaining))

    if not booted.is_set():
        if proc.poll() is None:
            proc.kill()
        print(f"FAILED/TIMEOUT waiting for Forge {args.mc} server boot ({mode_slug}, rc={proc.poll()})!")
        print("\n".join(lines[-80:]))
        if not args.keep_run and run_dir.exists():
            shutil.rmtree(run_dir, ignore_errors=True)
        return 2

    time.sleep(1.5)
    assert proc.stdin is not None
    for command in ("mnera status", "mnera cpi", "mnera season", "mnera market events", "stop"):
        proc.stdin.write(command + "\n")
        proc.stdin.flush()
        time.sleep(0.7)

    try:
        rc = proc.wait(timeout=90)
    except subprocess.TimeoutExpired:
        proc.kill()
        print(f"TIMEOUT waiting for Forge {args.mc} server stop ({mode_slug})!")
        print("\n".join(lines[-80:]))
        return 3
    t.join(timeout=5)

    full = "\n".join(lines)
    expect_mhera = "true" if args.with_mhera else "false"
    checks = [
        ("booted", "Done (" in full),
        ("mnera_init", f"Monetera {version} (Forge {args.mc}) initialized" in full),
        (f"mhera_flag_{expect_mhera}", f"mhera={expect_mhera}" in full),
        ("data_reloaded", "Monetera data reloaded:" in full),
        ("cmd_status", f"[MNERA] Machinera={expect_mhera}" in full),
        ("cmd_cpi", "[MNERA] CPI=" in full),
        ("cmd_events", "[MNERA] Market Events:" in full),
        ("no_class_def", "NoClassDefFoundError" not in full),
        ("no_class_not_found", "ClassNotFoundException: com.machinera" not in full),
        ("no_missing_method", "NoSuchMethodError" not in full),
        ("no_missing_field", "NoSuchFieldError" not in full),
        ("clean_exit", rc == 0),
    ]
    failed = [name for name, ok in checks if not ok]
    mode = "WITH_MHERA" if args.with_mhera else "STANDALONE"
    print(f"=== FORGE {args.mc} SMOKE {mode} ({time.monotonic() - start:.1f}s, rc={rc}) ===")
    for ln in lines:
        if any(k in ln for k in ("Monetera", "[MNERA]", "Done (", "Machinera", "ERROR", "FATAL", "Exception")):
            print("  " + ln)

    if not args.keep_run and run_dir.exists():
        shutil.rmtree(run_dir, ignore_errors=True)

    if failed:
        print(f"FORGE {args.mc} SMOKE {mode} FAILED checks: {failed}")
        return 1
    print(f"FORGE {args.mc} SMOKE {mode} PASSED ALL {len(checks)} CHECKS!")
    return 0


if __name__ == "__main__":
    sys.exit(main())
