#!/usr/bin/env python3
"""Two real Minecraft 26.3 clients under private Xvfb displays.

Uses run_e2e.py's local-only stack and a supplied, working vanilla Fabric client JVM argfile.
The test-only mixins observe decoded client state and issue real client chat/keyboard input.
No mock clients, production servers, displays in use or production plugin configuration are used.
"""
import argparse
import json
import os
from pathlib import Path
import shlex
import signal
import subprocess
import sys
import time
import zipfile

from run_e2e import patch_yaml

HERE = Path(__file__).resolve().parent

# The scene of the frozen view: a cabin with a path and two trees on the flat world, whose ground is at y -61.
CABIN = """time set noon
fill -5 -60 -8 5 -57 -2 spruce_planks hollow
fill -5 -60 -8 -5 -57 -8 stripped_spruce_log
fill 5 -60 -8 5 -57 -8 stripped_spruce_log
fill -5 -60 -2 -5 -57 -2 stripped_spruce_log
fill 5 -60 -2 5 -57 -2 stripped_spruce_log
fill -6 -57 -1 6 -57 -1 spruce_stairs[facing=north]
fill -6 -56 -2 6 -56 -2 spruce_stairs[facing=north]
fill -6 -55 -3 6 -55 -3 spruce_stairs[facing=north]
fill -6 -54 -4 6 -54 -4 spruce_stairs[facing=north]
fill -6 -53 -5 6 -53 -5 spruce_slab
fill -6 -54 -6 6 -54 -6 spruce_stairs[facing=south]
fill -6 -55 -7 6 -55 -7 spruce_stairs[facing=south]
fill -6 -56 -8 6 -56 -8 spruce_stairs[facing=south]
fill -6 -57 -9 6 -57 -9 spruce_stairs[facing=south]
fill -5 -56 -7 5 -56 -3 spruce_planks
fill -5 -55 -6 5 -55 -4 spruce_planks
fill -5 -54 -5 5 -54 -5 spruce_planks
fill -4 -59 -2 -2 -58 -2 glass_pane[east=true,west=true]
fill 2 -59 -2 4 -58 -2 glass_pane[east=true,west=true]
setblock 0 -60 -2 spruce_door[half=lower,facing=north]
setblock 0 -59 -2 spruce_door[half=upper,facing=north]
setblock -1 -58 -1 wall_torch[facing=south]
setblock 1 -58 -1 wall_torch[facing=south]
fill 0 -61 -1 0 -61 14 dirt_path
place feature oak -11 -60 -4
place feature oak 11 -60 -6
"""
CABIN_VIEW = "0.5 -60 11.5 180 -4"


def wait_for(predicate, description, timeout=90):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        result = predicate()
        if result:
            return result
        time.sleep(0.25)
    raise AssertionError("Timed out: " + description)


def rows(path):
    if not path.exists():
        return []
    # A writer can be halfway through the final line.
    lines = path.read_text().splitlines()
    result = []
    for line in lines:
        try:
            result.append(json.loads(line))
        except json.JSONDecodeError:
            pass
    return result


def snapshots(path, since=0):
    return [row for row in rows(path) if row["event"] == "snapshot" and row["wall"] >= since]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--work", required=True)
    ap.add_argument("--renders", required=True)
    ap.add_argument("--client-args", required=True)
    ap.add_argument("--minecraft-jar", default=str(Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-merged.jar"),
                    help="clean vanilla merged 26.3 jar, not a mod workspace's interface-injected jar")
    ap.add_argument("--minecraft-version", default="26.3", help="version of the clients and server given, 26.2 or 26.3")
    ap.add_argument("--native-libraries", required=True)
    ap.add_argument("--dri-path", required=True)
    for key in ("velocity-jar", "limboapi-jar", "plugin-jar", "fabric-runtime", "fabric-api-jar", "fabric-proxy-jar"):
        ap.add_argument("--" + key, required=True)
    ap.add_argument("--waiting-room", required=True)
    ap.add_argument("--proxy-port", type=int, default=25737)
    ap.add_argument("--game-port", type=int, default=25738)
    ap.add_argument("--display", type=int, default=437)
    ap.add_argument("--hold-seconds", type=float, default=120)
    ap.add_argument("--gallery", action="store_true",
                    help="take the five store pictures instead of running the checks, with players in default skins")
    ap.add_argument("--measure-ping", action="store_true", help="observe keepalive RTT and send normal debug-chart ping requests")
    args = ap.parse_args()
    # The pictures are 2560x1440, on which 5 is the GUI scale that a client picks itself. The whole view is loaded.
    width, height, gui_scale, view_distance = (2560, 1440, 5, 12) if args.gallery else (1600, 900, 3, 4)
    work, renders = Path(args.work).resolve(), Path(args.renders).resolve()
    work.mkdir(parents=True, exist_ok=True)
    if renders.exists() and any(renders.iterdir()):
        raise SystemExit(f"--renders {renders} is not empty: give a new folder, because captures replace files there")
    renders.mkdir(parents=True, exist_ok=True)
    ctl = work / "control"
    ctl.mkdir(exist_ok=True)
    for stale in ctl.iterdir():
        stale.unlink()
    template = shlex.split(Path(args.client_args).read_text())
    cp = template[template.index("-cp") + 1]
    cp = os.pathsep.join([args.minecraft_jar, *[p for p in cp.split(os.pathsep) if not Path(p).name.startswith("minecraft-")]])
    template[template.index("-cp") + 1] = cp
    classes = work / "client-classes"
    classes.mkdir(exist_ok=True)
    subprocess.run(["javac", "-proc:none", "-cp", cp, "-d", str(classes),
                    *map(str, (HERE / "lounge-client").glob("*.java"))], check=True)
    mod = work / "lounge-e2e-client.jar"
    with zipfile.ZipFile(mod, "w") as jar:
        for path in classes.rglob("*.class"):
            jar.write(path, path.relative_to(classes))
        jar.writestr("fabric.mod.json", json.dumps({"schemaVersion": 1, "id": "lounge_e2e", "version": "1.0.0",
            "environment": "client", "mixins": ["lounge-e2e.mixins.json"], "depends": {"minecraft": args.minecraft_version}}))
        jar.writestr("lounge-e2e.mixins.json", json.dumps({"required": True, "package": "lounge.e2e.mixin", "compatibilityLevel": "JAVA_25",
            "client": ["LoungeClient", "LoungePackets", "NetworkPing"], "injectors": {"defaultRequire": 1}}))
    proxy_classes = work / "proxy-classes"
    proxy_classes.mkdir(exist_ok=True)
    subprocess.run(["javac", "-proc:none", "-cp", args.velocity_jar, "-d", str(proxy_classes),
                    str(HERE / "lounge-proxy/LoungeProfiles.java")], check=True)
    plugins = work / "stack/proxy/plugins"
    plugins.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(plugins / "lounge-e2e-fixture.jar", "w") as jar:
        for path in proxy_classes.rglob("*"):
            if path.is_file():
                jar.write(path, path.relative_to(proxy_classes))
        jar.writestr("velocity-plugin.json", json.dumps({"id": "loungefixture", "name": "Lounge e2e profiles",
            "version": "test", "main": "lounge.e2e.LoungeProfiles", "authors": ["brainage04"]}))
    profiles = "{}" if args.gallery else (HERE / "lounge-profiles.json").read_text()
    (plugins.parent / "lounge-profiles.json").write_text(profiles)
    if args.measure_ping:
        subprocess.run(["javac", "-proc:none", "-cp", args.velocity_jar, "-d", str(proxy_classes),
                        str(HERE / "ping-proxy/PingObserver.java")], check=True)
        with zipfile.ZipFile(plugins / "ping-observer.jar", "w") as jar:
            for path in proxy_classes.rglob("ping/**/*.class"):
                jar.write(path, path.relative_to(proxy_classes))
            jar.writestr("velocity-plugin.json", json.dumps({"id": "pingobserver", "name": "Ping observer",
                "version": "test", "main": "ping.e2e.PingObserver", "authors": ["brainage04"]}))
    processes, logs = [], []
    clients = []

    def start(command, log, env=None, cwd=None, own_session=False):
        output = open(log, "wb")
        logs.append(output)
        process = subprocess.Popen(command, stdout=output, stderr=subprocess.STDOUT, env=env, cwd=cwd,
                                   start_new_session=own_session)
        processes.append(process)
        return process

    def command(client, name, text=""):
        (client["control"] / name).write_text(text)

    def capture(client, name):
        target = renders / (name + ".png")
        target.unlink(missing_ok=True)
        t = time.time()
        command(client, "capture", str(target))
        wait_for(lambda: any(r["event"] == "screenshot" and r["wall"] >= t and r["value"] == str(target)
                            for r in rows(client["evidence"])), "native full-frame client screenshot", 20)

    def see_peer(client, peer, since):
        for row in reversed(snapshots(client["evidence"], since)):
            value = row["value"]
            tab = [p["name"] for p in value["tab"]]
            entities = [p for p in value["entities"] if p["name"] == peer and p["id"] >= 1_000_000]
            if peer in tab and client["name"] in tab and entities:
                return row
        return None

    def hold(seconds):
        """Stops the game server for a while and returns when both clients are in the lounge."""
        (ctl / "restart.done").unlink(missing_ok=True)
        start = time.time()
        (ctl / "restart").write_text(str(seconds))
        for client in clients:
            wait_for(lambda: any(r["event"] == "title" and r["wall"] >= start for r in rows(client["evidence"])), "held", 90)
        return time.time()

    def take_gallery(a, b):
        """The five store pictures. The estimate is 60 seconds, the default before any restart is recorded."""
        start = hold(62)  # with the start of the server, this is longer than the estimate

        def at(elapsed):
            time.sleep(max(0, start + elapsed - time.time()))

        # Lounge.java puts the first player two blocks behind player-coords.
        spawn = json.loads((Path(args.waiting_room) / "waiting_room.json").read_text())["playerCoords"]
        view = f"{spawn['x']} {spawn['y']} {spawn['z'] + 2} {spawn['yaw']} {spawn['pitch']}"
        command(a, "pose", view)
        command(b, "pose", "16 111 17 180 0")
        at(22)
        capture(a, "02-waiting-room")
        # At this angle the other player's face is above the title, and their name is below the player list.
        command(a, "pose", "16 111 11 180 0")
        command(b, "pose", "16 111 7 0 17")
        command(b, "tab")
        at(34)
        capture(b, "01-shared-lounge")
        (b["control"] / "tab").unlink()
        command(b, "pose", "16 111 17 180 0")
        command(a, "pose", view)
        at(64)
        capture(a, "03-longer-than-usual")
        wait_for(lambda: any(r["event"] == "title" and r["wall"] >= start and r["value"].startswith("Connecting")
                             for r in rows(a["evidence"])), "server is back", 200)
        capture(a, "04-server-is-back")
        wait_for(lambda: all(sum(r["event"] == "join" for r in rows(c["evidence"])) >= 3 for c in clients),
                 "both clients returned to backend", 90)
        wait_for(lambda: (ctl / "restart.done").exists(), "backend restarted", 90)

        patch_yaml(work / "stack/proxy/plugins/restartlounge/config.yml", {"use-limbo": "false"})
        (ctl / "proxy-console").write_text("restartlounge reload\n")
        (ctl / "console").write_text(CABIN + f"tp {a['name']} {CABIN_VIEW}\ntp {b['name']} 0.5 -60 30.5\n")
        time.sleep(15)
        start = hold(30)
        at(20)
        capture(a, "05-frozen-view")

    def stop(process):
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(15)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(10)

    report = {}
    try:
        stack_cmd = [sys.executable, str(HERE / "run_e2e.py"), "--work", str(work / "stack"), "--control", str(ctl),
                     "--clients", "0", "--view-distance", str(view_distance), "--proxy-port", str(args.proxy_port), "--game-port", str(args.game_port)]
        for key in ("velocity_jar", "limboapi_jar", "plugin_jar", "fabric_runtime", "fabric_api_jar", "fabric_proxy_jar", "waiting_room"):
            stack_cmd += ["--" + key.replace("_", "-"), getattr(args, key)]
        stack = start(stack_cmd, work / "stack.log", own_session=True)

        def stack_ready():
            if stack.poll() is not None:
                raise AssertionError("Local stack exited; see " + str(work / "stack.log"))
            return (ctl / "ready").exists()

        wait_for(stack_ready, "local stack ready", 300)
        for index, name in enumerate(("LoungeAlice", "LoungeBob")):
            game_dir = work / name
            game_dir.mkdir(exist_ok=True)
            control = game_dir / "control"
            control.mkdir(exist_ok=True)
            for stale in control.iterdir():
                stale.unlink()
            evidence = game_dir / "evidence.jsonl"
            evidence.unlink(missing_ok=True)
            (game_dir / "options.txt").write_text("\n".join([
                "version:5023", f"guiScale:{gui_scale}", "maxFps:20", f"renderDistance:{view_distance}", "simulationDistance:5", "fov:0.0",
                "enableVsync:false", "pauseOnLostFocus:false", "cloudStatus:0", "soundCategory_master:0.0",
                "onboardAccessibility:false", "skipMultiplayerWarning:true", "tutorialStep:none", "modelPart_hat:true", ""]))
            display = ":" + str(args.display + index)
            start(["Xvfb", display, "-screen", "0", f"{width}x{height}x24", "-nolisten", "tcp"], game_dir / "xvfb.log")
            client_args = template.copy()
            for key, value in (("--username", name), ("--gameDir", str(game_dir)), ("--width", str(width)), ("--height", str(height))):
                client_args[client_args.index(key) + 1] = value
            client_args = [a for a in client_args if not a.startswith(("-Xmx", "-XX:ActiveProcessorCount", "-Dfabric.addMods"))]
            client_args[:0] = ["-Xmx2500M", "-XX:ActiveProcessorCount=3", "-Dfabric.addMods=" + str(mod),
                "-Dlounge.log=" + str(evidence), "-Dlounge.renders=" + str(renders), "-Dlounge.control=" + str(control)]
            if args.measure_ping:
                client_args[:0] = ["-Dlounge.ping=true"]
            argfile = game_dir / "client.args"
            argfile.write_text("\n".join('"' + a.replace('\\', '\\\\').replace('"', '\\"') + '"' for a in client_args) + "\n")
            env = os.environ.copy()
            env.pop("WAYLAND_DISPLAY", None)
            env.update(DISPLAY=display, XDG_SESSION_TYPE="x11", LD_LIBRARY_PATH=args.native_libraries,
                       LIBGL_DRIVERS_PATH=args.dri_path, LIBGL_ALWAYS_SOFTWARE="1", LP_NUM_THREADS="3", ALSOFT_DRIVERS="null")
            process = start(["java", "@" + str(argfile), "--quickPlayMultiplayer", "127.0.0.1:" + str(args.proxy_port)],
                            game_dir / "client.log", env, game_dir)
            clients.append(dict(name=name, evidence=evidence, control=control, process=process, display=display))
        wait_for(lambda: all(snapshots(c["evidence"]) for c in clients), "both real clients in backend", 240)
        a, b = clients
        if args.gallery:
            time.sleep(10)
            take_gallery(a, b)
            report["ok"] = True
            return
        hold_start = time.time()
        (ctl / "restart").write_text(str(args.hold_seconds))
        first = [wait_for(lambda c=c, p=p: see_peer(c, p["name"], hold_start), "tab and entity at both clients", 90)
                 for c, p in ((a, b), (b, a))]
        report["mutual_tab_and_player_entities"] = first
        assigned_spawn = first[0]["value"]["self"]
        for client, peer in ((a, b), (b, a)):
            wait_for(lambda: any(p["name"] == peer["name"] and p["textures"] and "skins/" in p["skin"]
                for r in snapshots(client["evidence"], hold_start) for p in r["value"]["tab"]), "signed skin loaded at peer", 30)
        report["signed_skins_loaded"] = True
        for client, peer in ((a, b), (b, a)):
            text = "hello from " + client["name"] + " <red>literal</red>"
            command(client, "chat", text)
            wait_for(lambda: any(r["event"] == "chat" and r["value"] == "[Lounge] " + client["name"] + ": " + text
                                 for r in rows(peer["evidence"]) if r["wall"] >= hold_start), "proxy-local chat to peer")
        report["bidirectional_literal_chat"] = True
        movement_start = time.time()
        command(a, "walk", "10")
        wait_for(lambda: any(abs(e["z"] - first[1]["value"]["entities"][0]["z"]) > 0.5
                            for r in snapshots(b["evidence"], movement_start) for e in r["value"]["entities"]
                            if e["name"] == a["name"]), "movement relayed into the other client's entity")
        command(a, "pose", "16 111 10 135 15")
        wait_for(lambda: any(abs((e["yaw"] - 135 + 180) % 360 - 180) < 2 and abs(e["pitch"] - 15) < 2
                            and abs((e["head_yaw"] - 135 + 180) % 360 - 180) < 2
                            for r in snapshots(b["evidence"], time.time() - 5) for e in r["value"]["entities"]
                            if e["name"] == a["name"]), "body rotation relayed")
        report["movement_and_rotation"] = True
        edge_results = []
        # Four sides plus all four notched corners. Movement and jumping use Minecraft's real input/physics.
        for pose in ("1.5 111 10 90 0", "30.5 111 10 270 0", "16 111 1.5 180 0", "16 111 20.5 0 0",
                     "3.5 111 3.5 135 0", "28.5 111 3.5 225 0", "3.5 111 18.5 45 0", "28.5 111 18.5 315 0"):
            t = time.time()
            command(a, "pose", pose)
            command(a, "jump")
            command(a, "walk", "60")
            time.sleep(4)
            samples = snapshots(a["evidence"], t + 0.5)
            assert len(samples) >= 3, "missing edge movement observations"
            assert max(row["value"]["self"]["y"] for row in samples) > 111.3, "jump input did not execute"
            for row in samples:
                p = row["value"]["self"]
                assert 0.29 <= p["x"] <= 31.71 and 0.29 <= p["z"] <= 21.71 and p["y"] >= 110.9, p
                assert not ((p["x"] < 2 or p["x"] > 30) and (p["z"] < 2 or p["z"] > 20)), p
            edge_results.append({"pose": pose, "samples": len(samples), "last": samples[-1]["value"]["self"]})
        (a["control"] / "jump").unlink(missing_ok=True)
        report["walking_and_jumping_contained"] = edge_results
        t = time.time()
        command(a, "pose", "-5 105 10 180 10")
        rescue = wait_for(lambda: next((r for r in snapshots(a["evidence"], t + 0.25)
            if all(abs(r["value"]["self"][axis] - assigned_spawn[axis]) < 0.1 for axis in ("x", "y", "z"))),
            None), "fallen player returned to their assigned lounge spawn", 10)
        report["fall_rescue"] = rescue
        # Looking down moves the other player's face above the title.
        for c, pose in ((a, "16 111 10 180 20"), (b, "16 111 6 0 20")):
            command(c, "pose", pose)
            command(c, "tab")
        time.sleep(3)
        for c in clients:
            capture(c, c["name"] + "-held")
        for c in clients:
            sounds = [r for r in rows(c["evidence"]) if r["event"] == "sound" and r["wall"] >= hold_start]
            assert [r["value"] for r in sounds] == ["minecraft:entity.experience_orb.pickup"], sounds
        wait_for(lambda: (ctl / "restart.done").exists(), "backend restarted", args.hold_seconds + 90)
        wait_for(lambda: all(sum(r["event"] == "join" for r in rows(c["evidence"])) >= 3 for c in clients), "both clients returned to backend", 90)
        time.sleep(3)
        for c in clients:
            sounds = [r for r in rows(c["evidence"]) if r["event"] == "sound" and r["wall"] >= hold_start]
            assert [r["value"] for r in sounds] == ["minecraft:entity.experience_orb.pickup", "minecraft:entity.player.levelup"], sounds
            connecting_title = next(r for r in rows(c["evidence"]) if r["event"] == "title"
                                    and r["wall"] >= hold_start and r["value"].startswith("Connecting"))
            assert 0 <= sounds[1]["wall"] - connecting_title["wall"] < 1, "connecting sound was not sent with the title"
            report[c["name"] + "_hold_sound_packets"] = sounds
            capture(c, c["name"] + "-returned")
            bars = [r["value"] for r in rows(c["evidence"]) if r["event"] == "action_bar" and r["wall"] >= hold_start]
            assert not bars, bars
        report["both_returned_to_backend"] = True
        # A second outage checks removal while another player remains held, then another successful return.
        (ctl / "restart.done").unlink()
        second_start = time.time()
        (ctl / "restart").write_text("15")
        wait_for(lambda: see_peer(a, b["name"], second_start), "second shared hold")
        departure = time.time()
        stop(b["process"])
        gone = wait_for(lambda: next((r for r in snapshots(a["evidence"], departure)
            if b["name"] not in [p["name"] for p in r["value"]["tab"]]
            and b["name"] not in [p["name"] for p in r["value"]["entities"]]), None), "departed peer removed from tab and world")
        report["departure_cleanup"] = gone
        wait_for(lambda: (ctl / "restart.done").exists(), "second backend restart", 90)
        wait_for(lambda: sum(r["event"] == "join" for r in rows(a["evidence"])) >= 5, "remaining client returned again", 90)
        report["ok"] = True
    finally:
        (ctl / "quit").touch()
        if "stack" in locals():
            try:
                stack.wait(180)
            except subprocess.TimeoutExpired:
                os.killpg(stack.pid, signal.SIGTERM)
                stop(stack)
            finally:
                # The dedicated session contains only this task's stack and its Java children.
                # Reap orphans even when Python exited before its own finally block could run.
                try:
                    os.killpg(stack.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
        for process in reversed(processes):
            stop(process)
        for log in logs:
            log.close()
        (work / "verdict.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
