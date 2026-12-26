#!/usr/bin/env python3
"""Run a real graphical Minecraft Client connected to a Dedicated Server for Monetera NeoForge Joint QA."""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
import time


ROOT = Path(__file__).resolve().parents[2]
HOST = "127.0.0.1"
SERVER_READY = re.compile(r"\bDone \(\d+(?:\.\d+)?s\)!")
ENV_WHITELIST = {
    "PATH", "HOME", "USER", "LOGNAME", "TMPDIR", "TEMP", "TMP", "LANG",
    "DISPLAY", "WAYLAND_DISPLAY", "XDG_RUNTIME_DIR", "XAUTHORITY", "SystemRoot",
}


def pick_free_port() -> int:
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        return sock.getsockname()[1]


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8", errors="replace") if path.is_file() else ""


def write_json_atomic(path: Path, data: dict) -> None:
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    tmp.replace(path)


class LiveJointSession:
    def __init__(self, mc_version: str, profile: str, lang: str, manifest: dict, run_dir: Path, port: int, gui_scale: int = 3):
        self.mc_version = mc_version
        self.profile = profile
        self.lang = lang
        self.gui_scale = gui_scale
        self.manifest = manifest
        self.run_dir = run_dir
        self.server_dir = run_dir / "server"
        self.client_dir = run_dir / "client"
        self.port = port
        self.server: subprocess.Popen | None = None
        self.client: subprocess.Popen | None = None
        self.seq = 0
        self.checks: dict = {}

    def prepare_dirs(self) -> None:
        if self.run_dir.exists():
            shutil.rmtree(self.run_dir)
        (self.server_dir / "mods").mkdir(parents=True)
        (self.client_dir / "mods").mkdir(parents=True)

        mnera_jar = Path(self.manifest["mneraJar"])
        mhera_jar = Path(self.manifest["mheraJar"])
        trera_jar = Path(self.manifest["treraJar"])
        for side_dir in (self.server_dir, self.client_dir):
            shutil.copy2(mnera_jar, side_dir / "mods" / mnera_jar.name)
            if self.profile == "enhanced":
                shutil.copy2(mhera_jar, side_dir / "mods" / mhera_jar.name)
                shutil.copy2(trera_jar, side_dir / "mods" / trera_jar.name)

        (self.server_dir / "eula.txt").write_text("eula=true\n", encoding="utf-8")
        (self.server_dir / "server.properties").write_text(
            "\n".join([
                f"server-ip={HOST}",
                f"server-port={self.port}",
                "online-mode=false",
                "level-name=world",
                "level-seed=20261123",
                "level-type=minecraft:flat",
                'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:stone","height":60},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains","structure_overrides":[]}',
                "generate-structures=false",
                "spawn-protection=0",
                "difficulty=peaceful",
                "view-distance=8",
                "simulation-distance=6",
                "",
            ]),
            encoding="utf-8",
        )
        (self.client_dir / "config").mkdir(parents=True, exist_ok=True)
        (self.client_dir / "config" / "fml.toml").write_text("earlyWindowControl = false\n", encoding="utf-8")
        (self.client_dir / "options.txt").write_text(
            "\n".join([
                "onboardAccessibility:false",
                f"lang:{self.lang}",
                "fullscreen:false",
                "tutorialStep:none",
                "pauseOnLostFocus:false",
                "overrideWidth:1280",
                "overrideHeight:720",
                "renderDistance:8",
                "simulationDistance:6",
                f"guiScale:{self.gui_scale}",
                "fov:0.0",
                "gamma:1.0",
                "narrator:0",
                "soundCategory_master:0.0",
                "",
            ]),
            encoding="utf-8",
        )

    def _spawn(self, role: str) -> subprocess.Popen:
        launch = self.manifest[role]
        env = {k: v for k, v in os.environ.items() if k in ENV_WHITELIST or k.startswith("LC_")}
        env.update(launch.get("environment", {}))
        jvm = list(launch["jvmArgs"])
        args = list(launch["args"])
        extra_props = [
            f"-Dmnera.qa.clientHost={HOST}",
            f"-Dmnera.qa.clientPort={self.port}",
            f"-Dmnera.qa.profile={self.profile}",
        ]
        macos_first_thread = ["-XstartOnFirstThread"] if (role == "client" and sys.platform == "darwin") else []
        cmd = [
            launch["java"],
            *macos_first_thread,
            *jvm,
            *extra_props,
            "-cp",
            launch["classpath"],
            launch["mainClass"],
            *args,
        ]
        log_path = self.run_dir / f"{role}.log"
        log_file = log_path.open("wb")
        proc = subprocess.Popen(
            cmd,
            cwd=self.server_dir if role == "server" else self.client_dir,
            env=env,
            stdin=subprocess.PIPE if role == "server" else subprocess.DEVNULL,
            stdout=log_file,
            stderr=subprocess.STDOUT,
            encoding="utf-8",
            start_new_session=True,
        )
        log_file.close()
        return proc

    def start(self) -> dict:
        self.prepare_dirs()
        print(f"[{self.mc_version}/{self.profile}] Starting Dedicated Server on {HOST}:{self.port}...", flush=True)
        self.server = self._spawn("server")
        self._wait_for_server(180)
        site_path = self.server_dir / "live-site.json"
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline and not site_path.is_file():
            time.sleep(0.2)
        if not site_path.is_file():
            raise RuntimeError("Dedicated server started but did not write live-site.json")
        site = json.loads(site_path.read_text(encoding="utf-8"))
        print(f"[{self.mc_version}/{self.profile}] Dedicated server ready! site={site}", flush=True)

        print(f"[{self.mc_version}/{self.profile}] Starting real graphical Minecraft Client (1280x720)...", flush=True)
        self.client = self._spawn("client")
        return site

    def _wait_for_server(self, timeout: int) -> None:
        deadline = time.monotonic() + timeout
        log_path = self.run_dir / "server.log"
        while time.monotonic() < deadline:
            assert self.server is not None
            if self.server.poll() is not None:
                raise RuntimeError(
                    f"Dedicated server exited early with code {self.server.returncode}\n"
                    + read_text(log_path)[-2500:]
                )
            if SERVER_READY.search(read_text(log_path)):
                return
            time.sleep(0.25)
        raise TimeoutError(f"Server did not finish starting within {timeout}s")

    def server_cmd(self, cmd: str) -> None:
        assert self.server is not None and self.server.stdin is not None
        self.server.stdin.write(cmd + "\n")
        self.server.stdin.flush()

    def server_live_action(self, action: str) -> dict:
        state_file = self.server_dir / "server-state.json"
        before_mtime = state_file.stat().st_mtime_ns if state_file.is_file() else 0
        self.server_cmd(f"mneralive {action}")
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            if state_file.is_file() and state_file.stat().st_mtime_ns > before_mtime:
                return json.loads(state_file.read_text(encoding="utf-8"))
            time.sleep(0.1)
        raise TimeoutError(f"Timed out waiting for server-state.json after /mneralive {action}")

    def act(self, action: str, **kwargs) -> dict:
        self.seq += 1
        payload = {"seq": self.seq, "action": action, **kwargs}
        write_json_atomic(self.client_dir / "qa-input.txt", payload)
        out_path = self.client_dir / "qa-output.json"
        deadline = time.monotonic() + 120
        while time.monotonic() < deadline:
            assert self.client is not None
            if self.client.poll() is not None:
                raise RuntimeError(
                    f"Client exited early ({self.client.returncode}) during {action}\n"
                    + read_text(self.run_dir / "client.log")[-2500:]
                )
            if out_path.is_file():
                try:
                    data = json.loads(out_path.read_text(encoding="utf-8"))
                except json.JSONDecodeError:
                    time.sleep(0.05)
                    continue
                if data.get("seq") == self.seq:
                    if "error" in data:
                        raise RuntimeError(f"Client error on {action}: {data['error']}")
                    return data
            time.sleep(0.08)
        raise TimeoutError(f"Client did not respond to {action} within 120s")

    def wait_until(self, label: str, pred, timeout: float = 90.0, interval: float = 0.2) -> dict:
        deadline = time.monotonic() + timeout
        last = {}
        while time.monotonic() < deadline:
            last = self.act("state")
            if pred(last):
                self.checks[label] = last
                return last
            time.sleep(interval)
        raise AssertionError(f"Timed out waiting for [{label}]; last state={json.dumps(last)}")

    def wait_screenshot(self, filename: str, timeout: float = 25.0) -> Path:
        shot_path = self.client_dir / "screenshots" / filename
        if shot_path.exists():
            shot_path.unlink()
        self.act("screenshot", name=filename)
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if shot_path.is_file() and shot_path.stat().st_size > 4096:
                time.sleep(0.25)
                return shot_path
            time.sleep(0.15)
        raise TimeoutError(f"Screenshot {filename} was not written to {shot_path}")

    def stop(self) -> tuple[int, int]:
        client_exit = 0
        server_exit = 0
        if self.client is not None:
            if self.client.poll() is None:
                try:
                    write_json_atomic(self.client_dir / "qa-input.txt", {"seq": self.seq + 999, "action": "quit"})
                except Exception:
                    pass
                try:
                    client_exit = self.client.wait(25)
                except subprocess.TimeoutExpired:
                    self.client.terminate()
                    try:
                        client_exit = self.client.wait(10)
                    except subprocess.TimeoutExpired:
                        self.client.kill()
                        client_exit = self.client.wait(10)
            else:
                client_exit = self.client.returncode

        if self.server is not None:
            if self.server.poll() is None:
                try:
                    self.server_cmd("stop")
                except Exception:
                    pass
                try:
                    server_exit = self.server.wait(30)
                except subprocess.TimeoutExpired:
                    self.server.terminate()
                    try:
                        server_exit = self.server.wait(10)
                    except subprocess.TimeoutExpired:
                        self.server.kill()
                        server_exit = self.server.wait(10)
            else:
                server_exit = self.server.returncode
        return client_exit, server_exit


def scan_log_for_errors(log_path: Path, role: str) -> None:
    text = read_text(log_path)
    bad = []
    for idx, line in enumerate(text.splitlines(), 1):
        lower = line.lower()
        is_mixin = (
            "MixinApplyError" in line
            or "InvalidMixinException" in line
            or "MixinTransformerError" in line
            or "MixinPrepareError" in line
            or "Critical injection failure" in line
            or ("mixin" in lower and ("mnera" in lower ) and ("error" in lower or "failed" in lower))
        )
        is_classload = (
            "NoClassDefFoundError" in line
            or "ClassNotFoundException" in line
            or "NoSuchMethodError" in line
            or "NoSuchFieldError" in line
            or "AbstractMethodError" in line
        )
        is_mnera_err = (
            ("/ERROR]" in line or "Exception" in line or "AssertionError" in line)
            and (
                "com.monetera.mnera" in line
                or "mnera:" in line
                or "mnera.mixins.json" in line
                or ("missing texture" in lower and "mnera" in lower)
                or ("unable to load model" in lower and "mnera" in lower)
            )
        )
        if is_mixin or is_classload or is_mnera_err:
            bad.append(f"L{idx}: {line}")
    if bad:
        raise AssertionError(f"Errors detected in {role} log ({log_path}):\n" + "\n".join(bad[:25]))


def verify_land(session, hub, lang, prefix, capture):
    def click(name):
        session.act("click_trade_panel", control=name, row=0)
        time.sleep(.32)

    def open_growth():
        session.act("click_button_contains", text="发展" if lang == "zh_cn" else "Growth")
        time.sleep(.25)
        session.act("click_button_contains", text="土地勘察" if lang == "zh_cn" else "Land survey")
        time.sleep(.35)

    # A previous paid shift can already have delivered torches to outbound storage.
    initial_stock = session.server_live_action("prepare_land")["torchStock"]
    time.sleep(.7)
    session.act("right_click_block",x=28,y=hub[1]-1,z=10,face="up")
    time.sleep(.8)
    placed=session.server_live_action("dump_state")
    if placed.get("lightPlan")!="16":
        raise AssertionError(f"Placing an actual beacon did not trigger a valid survey: {placed}")
    capture(f"{prefix}_08_post.png")
    session.act("right_click_block",x=28,y=hub[1],z=10,face="south")
    session.wait_until("beacon",lambda s: s.get("screen")=="BeaconScreen",timeout=12)
    time.sleep(.6)
    capture(f"{prefix}_08_beacon.png")
    first = session.server_live_action("dump_state")
    if (first["lightPlan"] != "16" or first["pins"] or first["groundTorches"] != 16
            or first["oldMarkers"] != 16 or not first["fixed"] or first["torchStock"] != initial_stock):
        raise AssertionError(f"Standing lights wrongly blocked or moved during preview: {first}")
    click("rotate")
    capture(f"{prefix}_08_rotation.png")
    click("view")
    session.act("close_screen")
    session.server_live_action("view_land")
    time.sleep(.9)
    capture(f"{prefix}_08_outline.png")
    session.server_live_action("tp_hub")
    time.sleep(.6)
    session.act("right_click_block",x=hub[0],y=hub[1],z=hub[2],face="south")
    session.wait_until("hub_planning",lambda s: s.get("screen")=="CooperationHubScreen",timeout=12)
    time.sleep(.4)
    open_growth()
    capture(f"{prefix}_08_hub_survey.png")
    click("confirm")
    pinned = session.server_live_action("dump_state")
    if pinned["pins"] != 1 or pinned["villageBalance"] != 500 or pinned["plannedFace"] != "EAST":
        raise AssertionError(f"Failed to reserve the rotated site: {pinned}")
    click("rules")
    capture(f"{prefix}_08_permissions.png")
    session.act("close_screen")
    time.sleep(.3)
    session.server_live_action("land_terminal")
    time.sleep(.35)
    session.act("right_click_air")
    session.wait_until("terminal_planning",lambda s: s.get("screen")=="CommTerminalScreen",timeout=12)
    time.sleep(.45)
    open_growth()
    click("list")
    capture(f"{prefix}_08_remote_sites.png")
    click("locate")
    session.act("close_screen")
    session.server_live_action("view_land")
    live=session.server_live_action("launch_land")
    deadline=time.monotonic()+38
    while live["work"] and time.monotonic()<deadline:
        time.sleep(1)
        live=session.server_live_action("dump_state")
    recovered = live["torchStock"] - initial_stock
    lights = live["groundTorches"] + recovered
    if (live["work"] or live["pins"] or not live["built"] or not live["fixed"]
            or recovered < 0 or lights != 16 or live["oldMarkers"] or live["villageBalance"] != 280):
        raise AssertionError(f"Beacon job did not preserve all lights and consume one budget: {live}")
    capture(f"{prefix}_08_complete.png")
    report = {k: live[k] for k in ("pins", "work", "groundTorches", "oldMarkers", "fixed", "built", "villageBalance")}
    report.update(lights=lights, initialTorchStock=initial_stock, recoveredTorches=recovered)
    return report


def run_joint_test(mc_version: str, profile: str, lang: str, screenshots_dir: Path | None, gui_scale: int = 3) -> dict:
    manifest_path = ROOT / "src" / "neoforge" / mc_version / "build" / "client-server-live" / "launch.json"
    if not manifest_path.is_file():
        raise FileNotFoundError(
            f"Missing launch manifest {manifest_path}; run: "
            f"./gradlew --init-script src/qa/neoforge-init.gradle :neoforge:{mc_version}:prepareClientServerPlay"
        )
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    run_dir = ROOT / "src" / "neoforge" / mc_version / "build" / "run" / "client-server-live" / f"session-{profile}-{lang}"
    if gui_scale != 3:
        run_dir = run_dir.with_name(f"{run_dir.name}-gui{gui_scale}")
    port = pick_free_port()
    session = LiveJointSession(mc_version, profile, lang, manifest, run_dir, port, gui_scale)
    saved_shots: list[str] = []

    def capture(filename: str) -> None:
        shot = session.wait_screenshot(filename)
        if screenshots_dir is not None:
            screenshots_dir.mkdir(parents=True, exist_ok=True)
            dst = screenshots_dir / filename
            shutil.copy2(shot, dst)
            saved_shots.append(str(dst))
        else:
            saved_shots.append(str(shot))

    try:
        site = session.start()

        # Include new assets in the expected count even if the client checklist is stale.
        expected_sprites = sum(1 for _ in (ROOT / "assets/mnera/textures").rglob("*.png"))
        session.wait_until("client_booted", lambda s: not s.get("overlay", True), timeout=120.0)
        sprites = session.act("check_sprites")
        if not sprites.get("spritesOk") or sprites.get("spritesChecked") != expected_sprites:
            raise AssertionError(
                f"Sprite audit on {mc_version}: checked={sprites.get('spritesChecked')}/{expected_sprites}, "
                f"missing={sprites.get('missingSprites')}"
            )
        print(f"[{mc_version}/{profile}] Sprite audit PASSED ({sprites['spritesChecked']}/{expected_sprites} textures)", flush=True)

        # 2. Connect real client to dedicated server over TCP
        session.act("connect")
        session.wait_until("joined_world", lambda s: s.get("world") and not s.get("screen"), timeout=90.0)
        time.sleep(1.5)
        session.act("clear_hud")

        # Verify /mnera status command works live from client -> server -> client chat!
        before_chat = session.act("state").get("chatCount", 0)
        session.act("command", cmd="mnera status")
        st_chat = session.wait_until(
            "mnera_status_chat",
            lambda s: s.get("chatCount", 0) > before_chat
            and ("[MNERA]" in s.get("lastChat", "") or "Nearest:" in s.get("lastChat", "")),
            timeout=15.0,
        )
        last_chat = st_chat.get("lastChat", "")
        if "[MNERA]" not in last_chat and "Nearest:" not in last_chat:
            raise AssertionError(f"Unexpected /mnera status chat response: {last_chat}")

        # Screenshot 1: Daylight showcase plaza (Primitive Mint lit firebox + Electric Mint + ATM + Hub [+ Machinera/Transitera])
        session.act("clear_hud")
        session.act("hide_gui", value=True)
        session.server_live_action("tp_plaza")
        time.sleep(0.8)
        session.act("look", yaw=180.0, pitch=11.0)
        time.sleep(0.5)
        lang_suffix = "" if lang == "en_us" else f"_{lang}"
        prefix = f"mnera_{mc_version.replace('.', '_')}_{profile}{lang_suffix}"
        capture(f"{prefix}_01_plaza.png")
        session.server_live_action("tp_hub")
        time.sleep(0.5)
        session.act("look", yaw=180.0, pitch=29.0)
        time.sleep(0.4)
        capture(f"{prefix}_01b_hub_block.png")
        session.act("hide_gui", value=False)

        # Screenshot 2a & 2b: Open PrimitiveMintMachineScreen (active coal minting + amber upgrade-required warning!)
        prim_mint = site["primMint"]
        session.server_live_action("tp_prim_mint")
        time.sleep(0.4)
        session.act("right_click_block", x=prim_mint[0], y=prim_mint[1], z=prim_mint[2], face="south")
        session.wait_until("prim_mint_screen_open", lambda s: s.get("screen") == "PrimitiveMintMachineScreen", timeout=15.0)
        time.sleep(0.6)
        capture(f"{prefix}_02a_primitive_mint_active.png")
        session.server_live_action("prim_set_blocked")
        time.sleep(0.8)
        capture(f"{prefix}_02b_primitive_mint_blocked.png")
        session.act("close_screen")

        # Screenshot 2: Open Pure-Electric MintMachineScreen via real block right-click
        mint = site["mint"]
        session.server_live_action("tp_mint")
        time.sleep(0.4)
        session.act("right_click_block", x=mint[0], y=mint[1], z=mint[2], face="south")
        session.wait_until("mint_screen_open", lambda s: s.get("screen") == "MintMachineScreen", timeout=15.0)
        time.sleep(0.6)
        capture(f"{prefix}_02_mint_gui.png")
        session.act("close_screen")

        # Screenshot 3: Open AtmMachineScreen via real block right-click (verifies S2C ATM sync!)
        atm = site["atm"]
        session.server_live_action("tp_atm")
        time.sleep(0.4)
        session.act("right_click_block", x=atm[0], y=atm[1], z=atm[2], face="south")
        session.wait_until("atm_screen_open", lambda s: s.get("screen") == "AtmMachineScreen", timeout=15.0)
        time.sleep(0.6)
        capture(f"{prefix}_03_atm_gui.png")
        session.act("close_screen")

        # Screenshot 4a..4d: Open CooperationHubScreen (orders, warehouse, market, growth and industry)
        hub = site["hub"]
        session.server_live_action("tp_hub")
        time.sleep(0.4)
        session.act("right_click_block", x=hub[0], y=hub[1], z=hub[2], face="south")
        hub_st = session.wait_until("hub_screen_open", lambda s: s.get("screen") == "CooperationHubScreen", timeout=15.0)
        time.sleep(0.6)
        capture(f"{prefix}_04_hub_orders.png")
        session.act("click_button_contains", text="村庄收购" if lang == "zh_cn" else "Village buys")
        time.sleep(0.3)
        capture(f"{prefix}_04a_hub_purchases.png")
        session.act("click_button_contains", text="长期订单" if lang == "zh_cn" else "Long-term")
        time.sleep(0.3)
        capture(f"{prefix}_04a_hub_unsigned.png")
        pick = "选品" if lang == "zh_cn" else "Pick"
        back = "返回" if lang == "zh_cn" else "Back"
        session.act("click_button_contains", text=pick)
        time.sleep(0.4)
        capture(f"{prefix}_04c_offers.png")
        for row in range(3):
            session.act("click_trade_row", row=row)
            session.act("click_trade_row", row=row)
            time.sleep(0.3)
        session.act("click_button_contains", text=back)
        time.sleep(0.3)
        capture(f"{prefix}_04d_contracts.png")
        projects = session.server_live_action("dump_state")
        if projects.get("offerCount") != 20 or projects.get("signedCount") != 3:
            raise AssertionError(f"Missing shortlist: {projects}")
        if len(hub_st.get("screenButtons", [])) >= 4:
            session.act("click_button_contains", text="仓库" if lang == "zh_cn" else "Warehouse")
            time.sleep(0.5)
            capture(f"{prefix}_04b_hub_warehouse.png")
            session.act("click_button_contains", text="行情" if lang == "zh_cn" else "Economy")
            time.sleep(0.5)
            capture(f"{prefix}_05_hub_cpi_chart.png")
            session.act("click_button_contains", text="发展" if lang == "zh_cn" else "Growth")
            time.sleep(0.5)
            capture(f"{prefix}_05b_hub_expansion.png")
            industry_tab = "产业" if lang == "zh_cn" else "Industry"
            session.act("click_button_contains", text="援建" if lang == "zh_cn" else "Aid")
            for back_index in range(1, 12):
                session.act("click_button_contains", text="<")
                page = {1: "lamps", 4: "office", 7: "townhouse", 11: "lighting"}.get(back_index)
                if page:
                    time.sleep(0.35)
                    capture(f"{prefix}_05c_{page}.png")
            session.act("click_button_contains", text=industry_tab)
            time.sleep(0.5)
            before_work = session.server_live_action("dump_state")
            session.act("click_button_contains", text="+")
            time.sleep(0.3)
            session.act("click_button_contains", text="雇佣设置" if lang == "zh_cn" else "Hire")
            time.sleep(0.3)
            capture(f"{prefix}_05d_confirm.png")
            if session.server_live_action("dump_state")["playerBalance"] != before_work["playerBalance"]:
                raise AssertionError("A wage was charged before confirmation")
            session.act("click_button_contains", text="确认生效" if lang == "zh_cn" else "Confirm")
            time.sleep(0.5)
            started = session.server_live_action("dump_state")
            if (not started["paidShift"] or started["configuredWorkers"] != 1
                    or started["playerBalance"] != before_work["playerBalance"] - 5
                    or started["villageBalance"] != before_work["villageBalance"] + 5
                    or started["delivered"] != 0):
                raise AssertionError(f"Payroll mismatch: {before_work} -> {started}")
            session.server_live_action("advance_work")
            deadline = time.monotonic() + 12.0
            while time.monotonic() < deadline:
                mid = session.server_live_action("dump_state")
                if mid["delivered"]:
                    break
                time.sleep(0.4)
            if not (0 < mid["delivered"] < mid["batchSize"]) or mid["playerBalance"] != started["playerBalance"]:
                raise AssertionError(f"Expected partial output and a single debit: {mid}")
            session.act("click_button_contains", text=industry_tab)
            time.sleep(0.5)
            capture(f"{prefix}_05e_production.png")
        session.act("close_screen")

        # Screenshot 6a..6d: Open all five pages of the Comm Terminal
        session.act("right_click_air")
        term_st = session.wait_until("terminal_screen_open", lambda s: s.get("screen") == "CommTerminalScreen", timeout=15.0)
        time.sleep(0.6)
        capture(f"{prefix}_06_comm_terminal.png")
        session.act("click_button_contains", text=pick)
        time.sleep(0.3)
        session.act("click_button_contains", text="村庄出售" if lang == "zh_cn" else "Village sells")
        time.sleep(0.3)
        capture(f"{prefix}_06e_offers.png")
        for row in range(3):
            session.act("click_trade_row", row=row)
            session.act("click_trade_row", row=row)
            time.sleep(0.3)
        session.act("click_button_contains", text=back)
        time.sleep(0.3)
        capture(f"{prefix}_06f_contracts.png")
        signed = session.server_live_action("dump_state")
        if signed.get("signedCount") != 6:
            raise AssertionError(f"Remote sign did not activate a contract: {signed}")
        if signed.get("villageLevel") != 2 or signed.get("fee") != 200:
            raise AssertionError(f"Expected a 200 UC replacement quote for the level 2 village: {signed}")
        # A signed row overlapping this week's seasonal list only activates next week.
        # Use a live sale to confirm a swap and verify exactly one debit on the server.
        if "replaceSale" in signed:
            session.act("click_button_contains", text=pick)
            time.sleep(0.3)
            session.act("click_trade_row", row=signed["replaceSale"])
            session.act("click_trade_row", row=3)
            time.sleep(0.3)
            capture(f"{prefix}_06g_swap.png")
            if session.server_live_action("dump_state")["playerBalance"] != signed["playerBalance"]:
                raise AssertionError("Swap preview charged the account")
            session.act("click_trade_row", row=3)
            time.sleep(0.4)
            paid = session.server_live_action("dump_state")
            if (paid["playerBalance"] != signed["playerBalance"] - signed["fee"]
                    or paid["contractCount"] != signed["contractCount"] or paid["signedCount"] != 6):
                raise AssertionError(f"Unexpected swap result: {signed} -> {paid}")
            capture(f"{prefix}_06h_scheduled.png")
            session.act("click_button_contains", text=back)
        if len(term_st.get("screenButtons", [])) >= 4:
            session.act("click_button_contains", text="库存" if lang == "zh_cn" else "Stock")
            time.sleep(0.5)
            capture(f"{prefix}_06b_comm_terminal_stock.png")
            session.act("click_button_contains", text="行情" if lang == "zh_cn" else "CPI")
            time.sleep(0.5)
            capture(f"{prefix}_06c_comm_terminal_cpi.png")
            session.act("click_button_contains", text="发展" if lang == "zh_cn" else "Growth")
            time.sleep(0.5)
            capture(f"{prefix}_06d_comm_terminal_growth.png")
            session.act("click_button_contains", text="产业" if lang == "zh_cn" else "Industry")
            time.sleep(0.5)
            capture(f"{prefix}_06i_production.png")
            initial_payroll = session.server_live_action("dump_state")
            session.act("click_button_contains", text="保留额" if lang == "zh_cn" else "Reserve")
            time.sleep(0.3)
            session.act("set_reserve_input", amount=250)
            time.sleep(0.3)
            session.act("click_button_contains", text="保存保留额" if lang == "zh_cn" else "Set reserve")
            time.sleep(0.3)
            capture(f"{prefix}_06i_reserve.png")
            if session.server_live_action("dump_state")["payrollReserve"] != 0:
                raise AssertionError("Reserve changed before confirmation")
            session.act("click_button_contains", text="确认生效" if lang == "zh_cn" else "Confirm")
            time.sleep(0.5)
            before_stop = session.server_live_action("dump_state")
            if (before_stop["payrollReserve"] != 250 or not before_stop["paidShift"]
                    or before_stop["playerBalance"] != initial_payroll["playerBalance"]):
                raise AssertionError(f"Unexpected reserve result: {before_stop}")
            session.act("click_button_contains", text="停止续雇" if lang == "zh_cn" else "Stop")
            time.sleep(0.3)
            session.act("click_button_contains", text="确认停雇" if lang == "zh_cn" else "End hire")
            time.sleep(0.5)
            stopped = session.server_live_action("dump_state")
            if (stopped["configuredWorkers"] != 0 or not stopped["paidShift"]
                    or stopped["playerBalance"] != before_stop["playerBalance"]):
                raise AssertionError(f"Remote stop failed or cancelled earned output: {stopped}")
            capture(f"{prefix}_06j_stopped.png")
            session.act("click_button_contains", text="服务" if lang == "zh_cn" else "Services")
            time.sleep(0.4)
            capture(f"{prefix}_06n_services.png")
        session.act("close_screen")

        # The village has only 5 UC against a 30 UC delivery. A manual basket can still settle.
        session.server_live_action("tp_hub")
        before = session.server_live_action("prepare_basket")
        if before["villageBalance"] != 5 or before["goldIn"] < 2:
            raise AssertionError(f"Missing net settlement fixture: {before}")

        def basket_click(control: str, row: int = 0) -> None:
            session.act("click_trade_panel", control=control, row=row)
            time.sleep(0.20)

        basket_evidence = []
        for remote, books, net in [(False, 2, 4), (True, 3, -7)]:
            if remote:
                session.act("right_click_air")
            else:
                session.act("right_click_block", x=hub[0], y=hub[1], z=hub[2], face="south")
            expected_screen = "CommTerminalScreen" if remote else "CooperationHubScreen"
            session.wait_until("basket_open", lambda s: s.get("screen") == expected_screen, timeout=15.0)
            time.sleep(0.5)
            # Opening a terminal consumes 80 FE before any order is selected.
            opened = session.server_live_action("dump_state")
            if opened["terminalFe"] != before["terminalFe"] - (80 if remote else 0):
                raise AssertionError(f"Unexpected opening energy: {before} -> {opened}")
            before = opened
            capture(f"{prefix}_06k_{'remote' if remote else 'local'}_badges.png")
            # Go from 16 to one, then add from different filters while the treasury is short.
            for _ in range(3):
                session.act("click_button_contains", text="数量 " if lang == "zh_cn" else "Qty ")
            session.act("click_button_contains", text="村庄收购" if lang == "zh_cn" else "Village buys")
            basket_click("add", 0)
            session.act("click_button_contains", text="村庄出售" if lang == "zh_cn" else "Village sells")
            basket_click("add", 1)
            basket_click("add", 0)
            capture(f"{prefix}_06k_{'remote' if remote else 'local'}_added.png")
            session.act("click_button_contains", text="购物车 3" if lang == "zh_cn" else "Cart 3")
            time.sleep(0.3)
            # Unchecking the books leaves the village short, checking again restores the draft.
            basket_click("check", 1)
            capture(f"{prefix}_06k_{'remote' if remote else 'local'}_short.png")
            basket_click("check", 1)
            for _ in range(books - 1):
                basket_click("plus", 1)
            capture(f"{prefix}_06k_{'remote' if remote else 'local'}_cart.png")
            basket_click("confirm")
            capture(f"{prefix}_06m_basket_pay.png" if remote else f"{prefix}_06l_basket_receive.png")
            expected = {"playerBalance": net, "villageBalance": -net, "goldIn": -1, "paperOut": 1,
                        "bookOut": books, "terminalFe": -200 if remote else 0, "tradeVolume": 30 + 4 + books * 11,
                        "qa_basket_gold": 1, "qa_basket_paper": 1, "qa_basket_book": books}
            preview = session.server_live_action("dump_state")
            if any(preview[key] != before[key] for key in expected):
                raise AssertionError(f"Preview modified server state: {before} -> {preview}")
            basket_click("confirm")
            deadline = time.monotonic() + 6.0
            while True:
                after = session.server_live_action("dump_state")
                if after["qa_basket_gold"] != before["qa_basket_gold"] or time.monotonic() >= deadline:
                    break
                time.sleep(0.15)
            actual = {key: after[key] - before[key] for key in expected}
            if actual != expected:
                raise AssertionError(f"Net settlement on {expected_screen}: expected {expected}, got {actual}")
            time.sleep(0.3)
            capture(f"{prefix}_06m_{'remote' if remote else 'local'}_settled.png")
            basket_evidence.append({"screen": expected_screen, "changes": actual})
            session.act("close_screen")
            time.sleep(0.3)
            before = after

        # Validate the server totals after both user interfaces settled on the same open week.
        if (before["cpiHistoryPoints"] != 36 or before["weeklyIssuance"] != -450
                or before["playerTradeBalance"] != -2850 or not 0 < before["weeklyChange"] <= 0.05):
            raise AssertionError(f"Market moved before close or lost its last reading: {before}")
        close = session.server_live_action("close_market")
        if (close["cpiHistoryPoints"] != 37 or close["playerTradeBalance"] != 4 - 7
                or not 1 / 1.05 - 1e-10 <= close["cpi"] / before["cpi"] <= 1.05 + 1e-10):
            raise AssertionError(f"Weekly market disagrees with paid settlements: {close}")

        # After closing the week, exercise both directions through the actual row hitboxes.
        # A purchase of 16 paper replenishes village funds enough for exactly two gold ingots.
        direct_trades = []
        for remote in (False, True):
            if remote:
                session.act("right_click_air")
            else:
                session.act("right_click_block", x=hub[0], y=hub[1], z=hub[2], face="south")
            screen = "CommTerminalScreen" if remote else "CooperationHubScreen"
            session.wait_until("direct_trade", lambda s: s.get("screen") == screen, timeout=15.0)
            time.sleep(0.5)
            for buying, label, units, payment in [
                (False, "村庄出售" if lang == "zh_cn" else "Village sells", 16, -64),
                (True, "村庄收购" if lang == "zh_cn" else "Village buys", 2, 60),
            ]:
                start = session.server_live_action("dump_state")
                session.act("click_button_contains", text=label)
                time.sleep(0.3)
                session.act("click_trade_row", row=0)
                expected = {"playerBalance": payment, "villageBalance": -payment,
                            "terminalFe": -200 if remote else 0, "tradeVolume": abs(payment),
                            "goldIn": -units if buying else 0, "paperOut": 0 if buying else units,
                            "qa_basket_gold": units if buying else 0, "qa_basket_paper": 0 if buying else units}
                deadline = time.monotonic() + 6.0
                while True:
                    current = session.server_live_action("dump_state")
                    if current["tradeVolume"] != start["tradeVolume"] or time.monotonic() >= deadline:
                        break
                    time.sleep(0.15)
                actual = {key: current[key] - start[key] for key in expected}
                if actual != expected:
                    raise AssertionError(f"{screen} {label}: expected {expected}, got {actual}")
                direct_trades.append({"screen": screen, "filter": label, "changes": actual})
            session.act("close_screen")
            time.sleep(0.3)

        # Checkout only paper, then the retained book. Neither receipt needs a delivery.
        session.act("right_click_block", x=hub[0], y=hub[1], z=hub[2], face="south")
        session.wait_until("partial_cart", lambda s: s.get("screen") == "CooperationHubScreen", timeout=15.0)
        time.sleep(0.5)
        for _ in range(3):
            session.act("click_button_contains", text="数量 " if lang == "zh_cn" else "Qty ")
        session.act("click_button_contains", text="村庄出售" if lang == "zh_cn" else "Village sells")
        basket_click("add", 0)
        basket_click("add", 1)
        session.act("click_button_contains", text="购物车 2" if lang == "zh_cn" else "Cart 2")
        time.sleep(0.3)
        basket_click("check", 1)
        partial_trades = []
        for index, price in enumerate((4, 11)):
            if index:
                basket_click("check", 0)
            start = session.server_live_action("dump_state")
            basket_click("confirm")
            preview = session.server_live_action("dump_state")
            expected = {"paperOut": 1 - index, "bookOut": index, "goldIn": 0, "tradeVolume": price,
                        "villageBalance": price, "playerBalance": -price, "terminalFe": 0}
            if any(preview[k] != start[k] for k in expected):
                raise AssertionError("Cart review moved goods, money or power")
            basket_click("confirm")
            time.sleep(0.4)
            end = session.server_live_action("dump_state")
            delta = {k: end[k] - start[k] for k in expected}
            if delta != expected:
                raise AssertionError(f"Partial cart checkout failed: {delta}")
            partial_trades.append(delta)
        session.act("close_screen")
        time.sleep(0.3)

        # Screenshot 7: Teleport to Village #2 and right-click Golden Mayor -> MayorNegotiationScreen + verify live hold!
        session.server_live_action("tp_mayor")
        time.sleep(0.8)
        session.act("interact_mayor")
        session.wait_until("mayor_screen_open", lambda s: s.get("screen") == "MayorNegotiationScreen", timeout=15.0)
        time.sleep(0.6)
        open_state = session.server_live_action("dump_state")
        if not open_state.get("mayorNegotiatingWithClient"):
            raise AssertionError(f"Mayor did not lock tradingPlayer during live negotiation: {open_state}")
        capture(f"{prefix}_07_mayor_negotiation.png")
        session.act("close_screen")
        time.sleep(0.4)
        closed_state = session.server_live_action("dump_state")
        if closed_state.get("mayorNegotiatingWithClient"):
            raise AssertionError(f"Mayor did not release tradingPlayer after closing negotiation: {closed_state}")

        srv_state = session.server_live_action("dump_state")
        land = verify_land(session, hub, lang, prefix, capture)
        print(f"[{mc_version}/{profile}] 7 GUIs, torch relocation, CPI and {expected_sprites} sprites passed", flush=True)
    finally:
        client_rc, server_rc = session.stop()
        print(f"[{mc_version}/{profile}] Shutdown exits: client={client_rc}, server={server_rc}", flush=True)

    scan_log_for_errors(run_dir / "server.log", "server")
    scan_log_for_errors(run_dir / "client.log", "client")

    summary = {
        "mcVersion": mc_version,
        "profile": profile,
        "lang": lang,
        "guiScale": gui_scale,
        "status": "PASSED",
        "port": port,
        "spritesChecked": sprites["spritesChecked"],
        "mayorNegotiationHoldVerified": True,
        "land": land,
        "netSettlements": basket_evidence,
        "directTrades": direct_trades,
        "partialCart": partial_trades,
        "market": [{k: row[k] for k in ("cpi", "cpiHistoryPoints", "weeklyIssuance", "playerTradeBalance",
                                         "weeklyChange")} for row in (before, close)],
        "payrollReserve": stopped["payrollReserve"],
        "screensVerified": [
            "PrimitiveMintMachineScreen (Active + Blocked Warning)",
            "MintMachineScreen (Pure Electric)",
            "AtmMachineScreen",
            "CooperationHubScreen (Orders + Warehouse + Economy/CPI + Expansion + Aid + Industry)",
            "CommTerminalScreen (Orders + Stock + CPI + Growth + Industry + Services)",
            "MayorNegotiationScreen",
            "BeaconScreen",
        ],
        "screenshots": saved_shots,
        "serverLog": str(run_dir / "server.log"),
        "clientLog": str(run_dir / "client.log"),
    }
    report_path = run_dir / "joint-qa-report.json"
    report_path.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print(f"[{mc_version}/{profile}/{lang}] CLIENT-SERVER JOINT QA PASSED! Report: {report_path}", flush=True)
    return summary


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mc-version", required=True, choices=["1.21.1", "26.1.2", "26.2"])
    parser.add_argument("--profile", default="standalone", choices=["standalone", "enhanced"])
    parser.add_argument("--lang", default="en_us", choices=["en_us", "zh_cn"])
    parser.add_argument("--gui-scale", type=int, choices=range(1, 9), default=3)
    parser.add_argument("--screenshots-dir", type=Path, default=None)
    args = parser.parse_args()
    run_joint_test(args.mc_version, args.profile, args.lang, args.screenshots_dir, args.gui_scale)
    return 0


if __name__ == "__main__":
    sys.exit(main())
