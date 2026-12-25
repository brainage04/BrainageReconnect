#!/usr/bin/env python3
"""A proxy with two backends of different software and names: Paper as "survival" and Fabric as "lobby", with a probe
client on each. Checks that every backend has its own clock, estimate and history while both are down, that a backend that
crashes holds its player like one that is stopped, and that a restart hint only labels its own backend. Same requirements
as run_e2e.py, plus a Paper jar (it downloads the vanilla server on its first start):

    python3 e2e/run_network.py --work WORKDIR --velocity-jar velocity.jar --limboapi-jar limboapi.jar \\
        --plugin-jar build/libs/RestartLounge-1.0.0.jar --paper-jar paper.jar \\
        --fabric-runtime DIR --fabric-api-jar fabric-api.jar --fabric-proxy-jar FabricProxy-Lite-2.12.0.jar [--empty-room]
"""
import argparse
import json
import re
import secrets
import shutil
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

from run_e2e import HERE, SERVER_PROPERTIES, VELOCITY_TOML, VIEW_DISTANCE, Proc, patch_yaml

PORTS = {"proxy": 25677, "survival": 25678, "lobby": 25679}


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    for name in ("work", "velocity-jar", "limboapi-jar", "plugin-jar", "paper-jar", "fabric-runtime", "fabric-api-jar", "fabric-proxy-jar"):
        ap.add_argument("--" + name, required=True)
    ap.add_argument("--empty-room", action="store_true", help="use-limbo without a map, instead of the frozen world")
    args = ap.parse_args()
    work = Path(args.work).resolve()
    if work.exists():
        ap.error("--work must be a new folder: %s" % work)
    out = work / "out"
    out.mkdir(parents=True)
    secret = secrets.token_hex(12)

    survival = work / "survival"
    (survival / "config").mkdir(parents=True)
    shutil.copy(args.paper_jar, survival / "server.jar")
    (survival / "config" / "paper-global.yml").write_text(
        "proxies:\n  velocity:\n    enabled: true\n    online-mode: false\n    secret: '%s'\n" % secret)
    lobby = work / "lobby"
    shutil.copytree(args.fabric_runtime, lobby)
    (lobby / "mods").mkdir(exist_ok=True)
    shutil.copy(args.fabric_api_jar, lobby / "mods")
    shutil.copy(args.fabric_proxy_jar, lobby / "mods")
    (lobby / "config").mkdir(exist_ok=True)
    (lobby / "config" / "FabricProxy-Lite.toml").write_text('hackOnlineMode = true\nsecret = "%s"\n' % secret)
    for name, folder in (("survival", survival), ("lobby", lobby)):
        (folder / "eula.txt").write_text("eula=true\n")
        (folder / "server.properties").write_text(SERVER_PROPERTIES.format(port=PORTS[name], view_distance=VIEW_DISTANCE))

    proxy_dir = work / "proxy"
    plugins = proxy_dir / "plugins"
    plugins.mkdir(parents=True)
    shutil.copy(args.velocity_jar, proxy_dir / "velocity.jar")
    shutil.copy(args.limboapi_jar, plugins)
    shutil.copy(args.plugin_jar, plugins)
    (proxy_dir / "forwarding.secret").write_text(secret)
    toml = VELOCITY_TOML.format(port=PORTS["proxy"], game=0)
    toml = re.sub(r"\[servers\].*?\[advanced\]", """[servers]
survival = "127.0.0.1:%d"
lobby = "127.0.0.1:%d"
try = ["lobby", "survival"]
[forced-hosts]
"survival.test" = ["survival"]
"lobby.test" = ["lobby"]
[advanced]""" % (PORTS["survival"], PORTS["lobby"]), toml, flags=re.S)
    (proxy_dir / "velocity.toml").write_text(toml)

    java = shutil.which("java")
    servers = {"survival": Proc("survival", [java, "-Xmx1500M", "-jar", "server.jar", "--nogui"], survival, out / "survival.log"),
               "lobby": Proc("lobby", [java, "-Xmx1500M", "-jar", "fabric-server-launch.jar", "nogui"], lobby, out / "lobby.log")}
    proxy = Proc("proxy", [java, "-Xmx512M", "-Dio.netty.eventLoopThreads=4", "-jar", "velocity.jar"], proxy_dir, out / "proxy.log")
    clients = {}

    def events(name):
        return [json.loads(line) for line in clients[name][1].read_text().splitlines()]

    def seen(name, since, event, text=""):
        return [row for row in events(name) if row["wall"] >= since and row["event"] == event and text in row.get("text", "")]

    def wait_for(what, check, timeout):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            for name, (process, log) in clients.items():
                if process.poll() is not None:
                    raise SystemExit("the player on %s was disconnected while waiting for %s: %s" % (name, what, log.read_text().splitlines()[-1]))
            if check():
                print("[run] " + what, flush=True)
                return
            time.sleep(0.25)
        raise SystemExit("timeout: " + what)

    def start(name):
        size = servers[name].size()
        servers[name].start()
        servers[name].wait_log(r"Done \(", 300, since=size)

    def held(name, since):
        wait_for("%s: its player is held" % name, lambda: seen(name, since, "title", "Server is restarting"), 20)

    def back(name, since):
        wait_for("%s: its player is back" % name, lambda: seen(name, since, "title", "Connecting") and seen(name, since, "clear_titles")
                 and "joined the game" in servers[name].log_path.read_text(errors="replace")[marks[name]:], 60)

    marks = {}

    def mark(name):
        marks[name] = len(servers[name].log_path.read_text(errors="replace"))

    try:
        proxy.start()
        proxy.wait_log(r"Done \(", 90)
        data = next(path for path in plugins.iterdir() if (path / "config.yml").exists() and path.name != "limboapi")
        proxy.stop("end")
        overrides = {"eta.min-record-seconds": 1}
        if args.empty_room:
            overrides["use-limbo"] = "true"
        patch_yaml(data / "config.yml", overrides)
        for name in servers:
            start(name)
        size = proxy.size()
        proxy.start()
        proxy.wait_log(r"Done \(", 90, since=size)
        for name in servers:
            log = out / ("player-%s.jsonl" % name)
            process = subprocess.Popen([sys.executable, str(HERE / "probe_client.py"), "--port", str(PORTS["proxy"]), "--name", name.title(),
                                        "--address", name + ".test", "--log", str(log), "--seconds", "1800"], stdout=subprocess.DEVNULL)
            clients[name] = (process, log)
            wait_for("%s: its player joined" % name, lambda: log.exists() and seen(name, 0, "join_game")
                     and name.title() + " joined the game" in servers[name].log_path.read_text(errors="replace"), 60)
        time.sleep(3)

        # Both down at once, survival first and for longer. Only survival's stop is announced.
        (data / "next-restart.survival.json").write_text(json.dumps(
            {"cause": "update", "floorMs": 90000, "at": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")}))
        since = time.time()
        mark("survival")
        servers["survival"].stop("stop", 60)
        held("survival", since)
        if seen("lobby", since, "title"):
            raise SystemExit("the player on lobby was held by survival's restart")
        wait_for("survival: the announced 90 s are shown", lambda: seen("survival", since, "subtitle", "~01:30"), 5)
        time.sleep(15)
        lobby_since = time.time()
        mark("lobby")
        servers["lobby"].stop("stop", 60)
        held("lobby", lobby_since)
        wait_for("lobby: the default 60 s are shown from its own start", lambda: seen("lobby", lobby_since, "subtitle", "00:01 / ~01:00"), 5)
        start("lobby")
        back("lobby", lobby_since)
        if seen("survival", since, "title", "Connecting"):
            raise SystemExit("the player on survival was sent back by lobby's return")
        start("survival")
        back("survival", since)

        # A crash: SIGKILL resets the connection, and nobody sent a reason.
        for name in servers:
            time.sleep(4)
            since = time.time()
            mark(name)
            servers[name].proc.kill()
            servers[name].proc.wait()
            held(name, since)
            time.sleep(3)
            start(name)
            back(name, since)
        # Nobody was playing there, so a player whose first server is down is not held.
        log = out / "player-late.jsonl"
        clients["survival"][0].terminate()
        clients.pop("survival")
        time.sleep(2)
        servers["survival"].stop("stop", 60)
        late = subprocess.run([sys.executable, str(HERE / "probe_client.py"), "--port", str(PORTS["proxy"]), "--name", "Late",
                               "--address", "survival.test", "--log", str(log), "--seconds", "20"], stdout=subprocess.DEVNULL)
        rows = [json.loads(line)["event"] for line in log.read_text().splitlines()]
        if late.returncode != 3 or "disconnect" not in rows or "title" in rows:
            raise SystemExit("a player who joined a stopped server got %s" % rows)
        print("[run] survival: a player who joins while it is down gets Velocity's message", flush=True)
        time.sleep(1)
        samples = json.loads((data / "restarts.json").read_text())["samples"]
        shutil.copy(data / "restarts.json", out)
        print(json.dumps(samples, indent=1))
        if [(s["server"], s["cause"]) for s in samples] != [("lobby", "unknown"), ("survival", "update"), ("survival", "unknown"), ("lobby", "unknown")]:
            raise SystemExit("the history does not name the four restarts")
        if samples[0]["durationMs"] + 15000 > samples[1]["durationMs"]:
            raise SystemExit("lobby and survival shared a clock")
        print("PASS")
    finally:
        for process, _ in clients.values():
            process.terminate()
        proxy.stop("end")
        for server in servers.values():
            server.stop("stop", 60)


if __name__ == "__main__":
    main()
