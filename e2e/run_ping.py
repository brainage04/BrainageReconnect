#!/usr/bin/env python3
"""Measure real Velocity/Limbo keepalives during a long backend outage."""
import argparse
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import zipfile

from report_ping import report
from run_lounge import wait_for

HERE = Path(__file__).resolve().parent


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    for key in ("work", "velocity-jar", "limboapi-jar", "plugin-jar", "fabric-runtime", "fabric-api-jar", "fabric-proxy-jar", "waiting-room"):
        ap.add_argument("--" + key, required=True)
    ap.add_argument("--seconds", type=float, default=210)
    ap.add_argument("--proxy-port", type=int, default=25837)
    ap.add_argument("--game-port", type=int, default=25838)
    ap.add_argument("--blackhole-down", action="store_true", help="exercise the full configured backend ping timeout")
    ap.add_argument("--probe-ping-interval", type=float, default=.1)
    args = ap.parse_args()
    work = Path(args.work).resolve()
    work.mkdir(parents=True, exist_ok=True)
    classes = work / "observer-classes"
    classes.mkdir(exist_ok=True)
    subprocess.run(["javac", "-proc:none", "-cp", args.velocity_jar, "-d", str(classes), str(HERE / "ping-proxy/PingObserver.java")], check=True)
    plugins = work / "stack/proxy/plugins"
    plugins.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(plugins / "ping-observer.jar", "w") as jar:
        for path in classes.rglob("*.class"):
            jar.write(path, path.relative_to(classes))
        jar.writestr("velocity-plugin.json", json.dumps({"id": "pingobserver", "name": "Ping observer", "version": "test",
            "main": "ping.e2e.PingObserver", "authors": ["brainage04"]}))
    ctl = work / "control"
    ctl.mkdir(exist_ok=True)
    command = [sys.executable, str(HERE / "run_e2e.py"), "--work", str(work / "stack"), "--control", str(ctl),
               "--clients", "2", "--proxy-port", str(args.proxy_port), "--game-port", str(args.game_port),
               "--probe-ping-interval", str(args.probe_ping_interval)]
    if args.blackhole_down:
        command.append("--blackhole-down")
    for key in ("velocity_jar", "limboapi_jar", "plugin_jar", "fabric_runtime", "fabric_api_jar", "fabric_proxy_jar", "waiting_room"):
        command += ["--" + key.replace("_", "-"), getattr(args, key)]
    with (work / "stack.log").open("wb") as log:
        stack = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        try:
            def ready():
                if stack.poll() is not None:
                    raise AssertionError("Stack exited: " + str(work / "stack.log"))
                return (ctl / "ready").exists()
            wait_for(ready, "stack ready", 300)
            (ctl / "restart").write_text(str(args.seconds))
            wait_for(lambda: (ctl / "restart.done").exists() if stack.poll() is None else ready(), "long restart completed", args.seconds + 330)
            (ctl / "quit").touch()
            stack.wait(120)
            assert stack.returncode == 0, "Stack failed: " + str(work / "stack.log")
        finally:
            (ctl / "quit").touch()
            try:
                if stack.poll() is None:
                    try:
                        stack.wait(args.seconds + 180)
                    except subprocess.TimeoutExpired:
                        os.killpg(stack.pid, signal.SIGTERM)
                        stack.wait(30)
            finally:
                try:
                    os.killpg(stack.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
    observations = [json.loads(line.split("PING_OBSERVER ", 1)[1]) for line in (work / "stack/out/proxy.log").read_text().splitlines()
                    if "PING_OBSERVER " in line]
    (work / "observations.jsonl").write_text("".join(json.dumps(row) + "\n" for row in observations))
    result = report(work)
    for player in ("Probe1", "Probe2"):
        assert result[player]["keepalive_rtt"]["samples"] >= int(args.seconds / 15), "Missing held keepalives"
        assert not result[player]["keepalive_missing_echo"], "A held keepalive was not echoed"
        assert not result[player]["keepalive_missing_client_observation"], "A held keepalive was not observed by the client"
    (work / "verdict.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result, indent=2), flush=True)


if __name__ == "__main__":
    main()
