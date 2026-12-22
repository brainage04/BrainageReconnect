#!/usr/bin/env python3
"""Correlate test-only server timestamps with protocol-probe or real-client keepalive observations."""
import argparse
import json
import math
from pathlib import Path
import statistics
import sys


def rows(path):
    return [json.loads(line) for line in path.read_text().splitlines() if line.strip()]


def stats(values):
    if not values:
        return {"samples": 0}
    ordered = sorted(values)
    return {"samples": len(values), "min_ms": min(values), "median_ms": statistics.median(values),
            "p95_ms": ordered[max(0, math.ceil(len(values) * .95) - 1)], "max_ms": max(values),
            "over_100ms": sum(value > 100 for value in values)}


def report(work):
    proxy = work / "stack/out/proxy.log"
    observed = [json.loads(line.split("PING_OBSERVER ", 1)[1]) for line in proxy.read_text().splitlines() if "PING_OBSERVER " in line]
    sends = {(row["player"], row["key"]): row for row in observed if row["event"] == "keepalive_send" and row["session"] == "LimboSessionHandlerImpl"}
    echoes = {(row["player"], row["key"]): row for row in observed if row["event"] == "keepalive_echo" and row["session"] == "LimboSessionHandlerImpl"}
    result = {}
    for player in sorted({key[0] for key in sends}):
        real = work / player / "evidence.jsonl"
        client = rows(real if real.exists() else work / ("stack/out/client-" + player + ".jsonl"))
        if real.exists():
            receives = {row["value"]["key"]: row["value"]["mono_ns"] for row in client if row["event"] == "keepalive_receive"}
            replies = {row["value"]["key"]: row["value"]["mono_ns"] for row in client if row["event"] == "keepalive_reply"}
        else:
            receives = {row["key"]: row["received_ns"] for row in client if row["event"] == "keepalive"}
            replies = {row["key"]: row["replied_ns"] for row in client if row["event"] == "keepalive"}
        windows = []
        entered = None
        for row in client:
            if row["event"] != "sound":
                continue
            sound = row.get("value", row.get("sound"))
            if sound.endswith("experience_orb.pickup"):
                entered = row["wall"]
            elif sound.endswith("player.levelup") and entered is not None:
                windows.append((entered, row["wall"]))
                entered = None
        if entered is not None:
            windows.append((entered, float("inf")))
        held = [row for row in client if any(start <= row["wall"] < end for start, end in windows)]
        requests = [row for row in held if row["event"] == "ping_request"]
        pongs = [row["value"] if real.exists() else row["rtt_ms"] for row in held if row["event"] in ("pong_response", "pong_response_ms")]
        matched = [(key, sent, echoes[(player, key)]) for (name, key), sent in sends.items() if name == player and (player, key) in echoes]
        missing = [key for (name, key) in sends if name == player and (player, key) not in echoes]
        client_missing = [key for key, _, _ in matched if key not in receives or key not in replies]
        send_jitter, receive_jitter = [], []
        for start, end in windows:
            group = sorted((sent["mono_ns"], receives.get(key)) for key, sent, _ in matched if start <= sent["wall"] < end)
            for previous, current in zip(group, group[1:]):
                send_jitter.append(abs((current[0] - previous[0]) / 1_000_000 - 15000))
                if previous[1] is not None and current[1] is not None:
                    receive_jitter.append(abs((current[1] - previous[1]) / 1_000_000 - 15000))
        result[player] = {
            "keepalive_rtt": stats([echo["rtt_ms"] for _, _, echo in matched]),
            "server_to_client": stats([(receives[key] - sent["mono_ns"]) / 1_000_000 for key, sent, _ in matched if key in receives]),
            "client_reply_delay": stats([(replies[key] - receives[key]) / 1_000_000 for key, _, _ in matched if key in receives and key in replies]),
            "keepalive_cadence": {"intervals": len(send_jitter), "max_send_jitter_ms": max(send_jitter, default=0),
                                  "max_client_arrival_jitter_ms": max(receive_jitter, default=0)},
            "keepalive_missing_echo": missing, "keepalive_missing_client_observation": client_missing,
            "debug_ping_requests": len(requests), "debug_pong_rtt": stats(pongs),
            "loop_lag": stats([row["ms"] for row in observed if row["event"] == "loop_lag" and row["player"] == player and row["session"] == "LimboSessionHandlerImpl"]),
        }
    return result


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("work", type=Path)
    ap.add_argument("--require-debug-pongs", action="store_true")
    ap.add_argument("--max-keepalive-ms", type=float, default=100)
    args = ap.parse_args()
    result = report(args.work)
    ok = bool(result) and all(not row["keepalive_missing_echo"] and not row["keepalive_missing_client_observation"]
        and row["keepalive_rtt"]["samples"] >= 10 and row["keepalive_rtt"]["max_ms"] < args.max_keepalive_ms
        and row["keepalive_cadence"]["max_client_arrival_jitter_ms"] < args.max_keepalive_ms for row in result.values())
    if args.require_debug_pongs:
        ok = ok and all(row["debug_ping_requests"] >= 100 and row["debug_pong_rtt"]["samples"] >= row["debug_ping_requests"] * .98 for row in result.values())
    result["ok"] = ok
    (args.work / "rtt-report.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result, indent=2))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
