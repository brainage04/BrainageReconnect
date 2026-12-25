#!/usr/bin/env python3
"""End-to-end run of RestartLounge on one machine: a local Velocity (the jar of the proxy to test) + LimboAPI + the
plugin, a local Fabric 26.3 server with FabricProxy-Lite behind it, and headless probe clients (probe_client.py) that stay
connected while the backend is stopped and started again. Writes the proxy and game logs, one JSON line log per client, a
merged timeline and a verdict. It starts three JVMs (about 3 GiB):

    python3 e2e/run_e2e.py --work WORKDIR \
        --velocity-jar velocity.jar --limboapi-jar limboapi-1.2.0.jar --plugin-jar build/libs/RestartLounge-1.0.0.jar \
        --fabric-runtime DIR --fabric-api-jar fabric-api.jar --fabric-proxy-jar FabricProxy-Lite-2.12.0.jar \
        [--waiting-room waiting-room/out] [--restarts 3] [--clients 2] [--extra-down 20] [--long-last 25] [--burst 3]
        [--control DIR --clients 0]    stack mode for an outside client, see the restart() driver below

--fabric-runtime holds fabric-server-launch.jar, libraries/ and versions/ of a Fabric 26.3 server (nothing else is copied).
Nothing here touches a live server: every port is on 127.0.0.1.
"""
import argparse
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import time
from pathlib import Path

from blackhole import Blackhole

HERE = Path(__file__).resolve().parent

VELOCITY_TOML = """config-version = "2.7"
bind = "127.0.0.1:{port}"
motd = "RestartLounge e2e"
show-max-players = 10
online-mode = false
force-key-authentication = false
prevent-client-proxy-connections = false
player-info-forwarding-mode = "MODERN"
forwarding-secret-file = "forwarding.secret"
announce-forge = false
kick-existing-players = false
[servers]
game = "127.0.0.1:{game}"
try = ["game"]
[forced-hosts]
[advanced]
compression-threshold = 256
compression-level = -1
login-ratelimit = 0
connection-timeout = 5000
read-timeout = 30000
failover-on-unexpected-server-disconnect = true
[query]
enabled = false
"""

VIEW_DISTANCE = 4  # chunks
SERVER_PROPERTIES = """online-mode=false
server-ip=127.0.0.1
server-port={port}
level-type=minecraft:flat
generate-structures=false
view-distance={view_distance}
simulation-distance=4
spawn-protection=0
level-seed=0
max-tick-time=-1
difficulty=peaceful
spawn-monsters=false
spawn-animals=false
motd=RestartLounge e2e game server
enforce-secure-profile=false
sync-chunk-writes=false
white-list=false
"""


def now():
    return time.monotonic()


class Proc:
    """A child process with stdin for console commands and a log file."""

    def __init__(self, name, cmd, cwd, log):
        self.name, self.cmd, self.cwd = name, cmd, cwd
        self.log_path = log
        self.proc = None

    def start(self):
        self.log = open(self.log_path, "ab", buffering=0)
        self.proc = subprocess.Popen(self.cmd, cwd=self.cwd, stdin=subprocess.PIPE, stdout=self.log, stderr=subprocess.STDOUT)

    def say(self, line):
        self.proc.stdin.write((line + "\n").encode())
        self.proc.stdin.flush()

    def alive(self):
        return self.proc is not None and self.proc.poll() is None

    def wait_log(self, pattern, timeout, since=0):
        regex = re.compile(pattern)
        deadline = now() + timeout
        while now() < deadline:
            if not self.alive():
                raise SystemExit("%s died; see %s" % (self.name, self.log_path))
            text = Path(self.log_path).read_bytes()[since:].decode("utf-8", "replace")
            match = regex.search(text)
            if match:
                return match
            time.sleep(0.25)
        raise SystemExit("timeout waiting for %r in %s" % (pattern, self.log_path))

    def size(self):
        return Path(self.log_path).stat().st_size if Path(self.log_path).exists() else 0

    def stop(self, command, timeout=40):
        if not self.alive():
            return
        try:
            self.say(command)
            self.proc.wait(timeout)
        except Exception:
            self.proc.terminate()
            try:
                self.proc.wait(10)
            except subprocess.TimeoutExpired:
                self.proc.kill()


def patch_yaml(path, overrides):
    """Sets `a.b.c` style keys in a block-style YAML file in place, keeping comments (a small indentation-aware patcher)."""
    lines = path.read_text(encoding="utf-8").splitlines()
    for dotted, value in overrides.items():
        keys = dotted.split(".")
        depth, start, found = 0, 0, False
        i = 0
        while i < len(lines) and depth < len(keys):
            line = lines[i]
            stripped = line.strip()
            indent = len(line) - len(line.lstrip())
            if stripped.startswith("#") or not stripped:
                i += 1
                continue
            if indent == depth * 2 and re.match(re.escape(keys[depth]) + r":(\s|$)", stripped):
                depth += 1
                if depth == len(keys):
                    key = keys[-1]
                    comment = ""
                    lines[i] = " " * indent + "%s: %s" % (key, value)
                    found = True
                    break
            elif indent < depth * 2:
                break
            i += 1
        if not found:
            raise SystemExit("config key not found in %s: %s" % (path, dotted))
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--work", required=True)
    ap.add_argument("--velocity-jar", required=True)
    ap.add_argument("--limboapi-jar", required=True)
    ap.add_argument("--plugin-jar", required=True)
    ap.add_argument("--fabric-runtime", required=True)
    ap.add_argument("--fabric-api-jar", required=True)
    ap.add_argument("--fabric-proxy-jar", required=True)
    ap.add_argument("--waiting-room", help="directory with waiting_room.schem and waiting_room.json (the map)")
    ap.add_argument("--restarts", type=int, default=3)
    ap.add_argument("--clients", type=int, default=2)
    ap.add_argument("--burst", type=int, default=0, help="after the restarts, log this many clients in at the same moment")
    ap.add_argument("--extra-down", type=float, default=20, help="seconds every restart keeps the backend down on purpose, so the hold lasts like a real restart")
    ap.add_argument("--abandon", action="store_true", help="after the restarts: every client quits during an outage, then a later restart is measured")
    ap.add_argument("--blackhole-down", action="store_true", help="accept backend TCP connections without replying during extra-down, exercising the status ping timeout")
    ap.add_argument("--abandon-idle", type=float, default=30, help="seconds of idle time between the abandoned outage and the next one")
    ap.add_argument("--long-last", type=float, default=25, help="seconds the last restart is held down on purpose")
    ap.add_argument("--control", help="stack mode: keep the stack up and take restart requests through files in this directory")
    ap.add_argument("--view-distance", type=int, default=VIEW_DISTANCE, help="view distance of the game server, in chunks")
    ap.add_argument("--keep-history", action="store_true", help="do not start from an empty restart history")
    ap.add_argument("--proxy-port", type=int, default=25577)
    ap.add_argument("--probe-ping-interval", type=float, default=0)
    ap.add_argument("--game-port", type=int, default=25588)
    args = ap.parse_args()
    PROXY_PORT, GAME_PORT = args.proxy_port, args.game_port

    work = Path(args.work).resolve()
    proxy_dir, game_dir = work / "proxy", work / "game"
    out = work / "out"
    for d in (proxy_dir, game_dir, out):
        d.mkdir(parents=True, exist_ok=True)
    plugins = proxy_dir / "plugins"
    data = plugins / "restartlounge"
    (plugins).mkdir(exist_ok=True)
    shutil.copy(args.velocity_jar, proxy_dir / "velocity.jar")
    shutil.copy(args.limboapi_jar, plugins / Path(args.limboapi_jar).name)
    for old in plugins.glob("RestartLounge*.jar"):
        old.unlink()
    shutil.copy(args.plugin_jar, plugins / "RestartLounge.jar")
    secret = secrets.token_hex(12)
    (proxy_dir / "forwarding.secret").write_text(secret)
    (proxy_dir / "velocity.toml").write_text(VELOCITY_TOML.format(port=PROXY_PORT, game=GAME_PORT))
    if data.exists() and not args.keep_history:
        shutil.rmtree(data)
    for log in (out).glob("*"):
        log.unlink()

    # --- game server ------------------------------------------------------------------------------------------
    rt = Path(args.fabric_runtime)
    for name in ("fabric-server-launch.jar",):
        shutil.copy(rt / name, game_dir / name)
    for name in ("libraries", "versions"):
        if not (game_dir / name).exists():
            shutil.copytree(rt / name, game_dir / name)
    (game_dir / "mods").mkdir(exist_ok=True)
    for old in (game_dir / "mods").glob("*.jar"):
        old.unlink()
    shutil.copy(args.fabric_api_jar, game_dir / "mods" / Path(args.fabric_api_jar).name)
    shutil.copy(args.fabric_proxy_jar, game_dir / "mods" / Path(args.fabric_proxy_jar).name)
    (game_dir / "config").mkdir(exist_ok=True)
    (game_dir / "config" / "FabricProxy-Lite.toml").write_text(
        'hackOnlineMode = true\nhackEarlySend = false\nhackMessageChain = false\n'
        'disconnectMessage = "This server requires you to connect through a proxy."\nsecret = "%s"\n' % secret)
    (game_dir / "eula.txt").write_text("eula=true\n")
    (game_dir / "server.properties").write_text(SERVER_PROPERTIES.format(port=GAME_PORT, view_distance=args.view_distance))

    java = shutil.which("java")
    game = Proc("game", [java, "-Xmx1500M", "-Dfabric.log.disableAnsi=true", "-jar", "fabric-server-launch.jar", "nogui"], game_dir,
                out / "game.log")
    proxy = Proc("proxy", [java, "-Xms256M", "-Xmx512M", "-XX:+UseG1GC", "-Dio.netty.eventLoopThreads=4", "-jar", "velocity.jar"],
                 proxy_dir, out / "proxy.log")
    clients = []
    timeline = []

    def mark(what, **fields):
        timeline.append({"t": round(now() - t0, 2), "wall": round(time.time(), 2), "src": "run", "event": what, **fields})
        print("[run %7.2f] %s %s" % (now() - t0, what, fields if fields else ""), flush=True)

    t0 = now()
    verdict = {}
    try:
        # --- 1. first start of the proxy writes the default config -------------------------------------------------
        before = proxy.size()
        proxy.start()
        proxy.wait_log(r"Done \(", 90, since=before)
        proxy.stop("end")
        config = data / "config.yml"
        if not config.exists():
            raise SystemExit("the plugin did not write its default config: " + str(config))
        shutil.copy(config, out / "config.defaults.yml")
        mark("default config written", file=str(config))
        overrides = {}
        if args.waiting_room:
            wr = Path(args.waiting_room)
            info = json.loads((wr / "waiting_room.json").read_text())
            shutil.copy(wr / "waiting_room.schem", data / "waiting_room.schem")
            pc, wc = info["playerCoords"], info["worldCoords"]
            overrides.update({
                "use-limbo": "true", "world.load-world": "true", "world.spread-players": "true", "world.world-file-path": '"waiting_room.schem"',
                "world.world-coords.x": wc["x"], "world.world-coords.y": wc["y"], "world.world-coords.z": wc["z"],
                "world.player-coords.x": pc["x"], "world.player-coords.y": pc["y"], "world.player-coords.z": pc["z"],
                "world.player-coords.pitch": pc.get("pitch", 0.0), "world.player-coords.yaw": pc.get("yaw", 0.0)})
        if overrides:
            patch_yaml(config, overrides)
        shutil.copy(config, out / "config.used.yml")

        # --- 2. start everything ----------------------------------------------------------------------------------
        game.start()
        game.wait_log(r"Done \(", 240)
        mark("game up")
        before = proxy.size()
        proxy.start()
        proxy.wait_log(r"Done \(", 90, since=before)
        mark("proxy up")
        def start_probe(name):
            log = out / ("client-%s.jsonl" % name)
            p = subprocess.Popen([sys.executable, str(HERE / "probe_client.py"), "--port", str(PROXY_PORT), "--name", name,
                                  "--log", str(log), "--seconds", "3600", "--ping-interval", str(args.probe_ping_interval)],
                                 stdout=subprocess.DEVNULL, stderr=open(out / ("client-%s.err" % name), "wb"))
            return (name, p, log)

        def wait_joined(group, timeout):
            deadline = now() + timeout
            while now() < deadline:
                if all(c[2].exists() and "join_game" in c[2].read_text() for c in group):
                    return True
                time.sleep(0.25)
            return False

        for n in range(args.clients):      # one after the other: see the burst test below for simultaneous logins
            clients.append(start_probe("Probe%d" % (n + 1)))
            if not wait_joined(clients[-1:], 60):
                raise SystemExit("%s did not join: see %s" % (clients[-1][0], out))
        mark("clients joined the game through the proxy", clients=len(clients))
        time.sleep(4)

        # --- 3. restarts ---------------------------------------------------------------------------------------------
        retired = set()     # probes terminated on purpose (--abandon); every other probe must stay connected

        def expected_clients():
            group = [c for c in clients if c[0] not in retired]
            if not group and not (args.control and args.clients == 0):
                raise SystemExit("no live probe clients to check")
            return group

        def check_alive(group, what):
            dead = [c[0] for c in group if c[1].poll() is not None]
            if dead:
                raise SystemExit("probe client(s) %s exited unexpectedly %s" % (", ".join(dead), what))

        def restart(r, extra_down):
            expected = expected_clients()      # snapshot: these must all be brought back, and none may exit meanwhile
            check_alive(expected, "before restart %d" % r)
            game_size = game.size()
            wall_stop = time.time()
            t_stop = now()
            mark("restart %d: stop sent" % r)
            game.stop("stop", 90)
            t_down = now()
            mark("restart %d: game exited" % r, after=round(t_down - t_stop, 1))
            if extra_down:
                blackhole = Blackhole(GAME_PORT) if args.blackhole_down else None
                try:
                    time.sleep(extra_down)
                    mark("restart %d: held the backend down on purpose" % r, seconds=extra_down,
                         blackhole_connections=len(blackhole.connections) if blackhole else 0)
                finally:
                    if blackhole:
                        blackhole.close()
            t_start = now()
            game.start()
            game.wait_log(r"Done \(", 240, since=game_size)
            t_done = now()
            mark("restart %d: game Done" % r, startup=round(t_done - t_start, 1))
            check_alive(expected, "during restart %d" % r)
            deadline = now() + 90
            while now() < deadline:
                check_alive(expected, "while waiting to be brought back after restart %d" % r)
                text = Path(game.log_path).read_bytes()[game_size:].decode("utf-8", "replace")
                if all("%s joined the game" % c[0] in text for c in expected):
                    break
                time.sleep(0.5)
            else:
                raise SystemExit("clients were not brought back after restart %d" % r)
            t_back = now()
            mark("restart %d: clients back in the game" % r, after_done=round(t_back - t_done, 1))
            for name, process, log in expected:
                sounds = [json.loads(line)["sound"] for line in log.read_text().splitlines()
                          if '"event": "sound"' in line and json.loads(line)["wall"] >= wall_stop]
                if sounds != ["entity.experience_orb.pickup", "entity.player.levelup"]:
                    raise SystemExit("%s restart %d: expected exactly two hold sounds, got %s" % (name, r, sounds))
            return {"round": r, "stop": t_stop - t0, "down": t_down - t0, "done": t_done - t0, "back": t_back - t0}

        rounds = []
        if args.control:
            # stack mode: an outside driver (for example a real client under Xvfb) asks for restarts through files in DIR:
            #   echo SECONDS > DIR/restart      -> stop the game, keep it down SECONDS extra, start it; DIR/restart.done has the timings
            #   printf 'say hi\n' > DIR/console   -> type lines into the game server's console
            #   echo COMMAND > DIR/proxy-console -> type lines into the proxy's console
            #   touch DIR/quit                  -> stop everything
            ctl = Path(args.control)
            ctl.mkdir(parents=True, exist_ok=True)
            for old in ctl.glob("*"):
                old.unlink()
            (ctl / "ready").write_text(json.dumps({"proxy_port": PROXY_PORT, "game_port": GAME_PORT, "work": str(work)}))
            mark("stack ready", control=str(ctl))
            r = 0
            while not (ctl / "quit").exists():
                for file, server in (("console", game), ("proxy-console", proxy)):
                    if (ctl / file).exists():
                        lines = (ctl / file).read_text().splitlines()
                        (ctl / file).unlink()
                        for line in lines:
                            server.say(line)
                            mark(file, line=line)
                if (ctl / "restart").exists():
                    extra = float((ctl / "restart").read_text().strip() or 0)
                    (ctl / "restart").unlink()
                    r += 1
                    rounds.append(restart(r, extra))
                    (ctl / "restart.done").write_text(json.dumps(rounds[-1]))
                time.sleep(0.5)
        else:
            for r in range(1, args.restarts + 1):
                rounds.append(restart(r, args.extra_down + (args.long_last if r == args.restarts else 0)))
                time.sleep(5)
        verdict["rounds"] = rounds
        if args.abandon:
            # everyone quits during an outage nobody watches end: the outage must be abandoned (not recorded, clock dropped),
            # and a later restart must be measured from ITS OWN hold start, not from the abandoned one
            def hold_samples():
                return len(re.findall(r"reachable after [\d.]+ s of hold", Path(proxy.log_path).read_text(errors="replace")))
            recorded_before = hold_samples()
            log_before = proxy.size()
            game_size = game.size()
            mark("abandon: stopping the game, then every client quits")
            game.stop("stop", 90)
            time.sleep(4)
            check_alive(expected_clients(), "during the abandon outage, before the quit")
            for c in expected_clients():
                retired.add(c[0])
                c[1].terminate()
            proxy.wait_log(r"Hold abandoned", 20, since=log_before)
            mark("abandon: proxy reports the hold abandoned")
            time.sleep(args.abandon_idle)
            game.start()
            game.wait_log(r"Done \(", 240, since=game_size)
            mark("abandon: game is back with nobody held")
            time.sleep(4)
            verdict["abandon"] = {"recorded_after_abandon": hold_samples() - recorded_before}
            late = start_probe("Late1")
            clients.append(late)
            if not wait_joined([late], 60):
                raise SystemExit("Late1 did not join after the abandoned outage")
            time.sleep(3)
            rounds.append(restart(len(rounds) + 1, 10))
            recorded = [float(x) for x in re.findall(r"reachable after ([\d.]+) s of hold", Path(proxy.log_path).read_text(errors="replace"))]
            verdict["abandon"]["later_hold_seconds"] = recorded[-1]
            verdict["abandon"]["ok"] = (verdict["abandon"]["recorded_after_abandon"] == 0 and 5 < recorded[-1] < args.abandon_idle)
            mark("abandon check", **verdict["abandon"])
            if not verdict["abandon"]["ok"]:
                raise SystemExit("abandoned-outage check failed: %s" % verdict["abandon"])
        if args.burst:
            burst = [start_probe("Burst%d" % (n + 1)) for n in range(args.burst)]     # all at the same moment
            clients.extend(burst)
            joined = wait_joined(burst, 45)
            mark("burst of %d simultaneous logins" % args.burst, all_joined=joined,
                 joined=[c[0] for c in burst if "join_game" in c[2].read_text()])
            verdict["burst"] = {"clients": args.burst, "all_joined": joined}
    finally:
        for name, p, log in clients:
            p.terminate()
        proxy.stop("end")
        game.stop("stop", 60)
        for name, p, log in clients:
            try:
                p.wait(5)
            except subprocess.TimeoutExpired:
                p.kill()

    # --- 4. timeline and checks ------------------------------------------------------------------------------------
    events = list(timeline)
    for name, p, log in clients:
        # client logs use their own clock started at client launch; align them by the wall clock of the join line
        rows = [json.loads(line) for line in open(log) if line.strip()]
        for row in rows:
            row["src"] = name
        events.extend(rows)
    (out / "timeline.jsonl").write_text("\n".join(json.dumps(e, ensure_ascii=False) for e in events) + "\n")
    history = data / "restarts.json"
    if history.exists():
        shutil.copy(history, out / "restarts.json")
    proxy_log = (out / "proxy.log").read_text(errors="replace")
    verdict["recorded"] = re.findall(r"reachable after ([\d.]+) s of hold \(estimate was ([\d.]+) s, cause \S+\)", proxy_log)
    (out / "verdict.json").write_text(json.dumps(verdict, indent=1))
    print(json.dumps(verdict, indent=1))
    return 0


if __name__ == "__main__":
    sys.exit(main())
