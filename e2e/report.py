#!/usr/bin/env python3
"""Prints the merged timeline of an e2e run (out/timeline.jsonl) as text, one line per event, seconds relative to each
restart's stop; consecutive identical title/subtitle/action bar lines of one client are collapsed to the changes.

    report.py WORKDIR/out [--client Probe1] [--changes-only]
"""
import argparse
import json
import sys
from pathlib import Path


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--client", default="Probe1")
    ap.add_argument("--brief", action="store_true", help="drop the per-second title, subtitle, boss bar title/progress and animation lines (the action bar line has the same numbers)")
    args = ap.parse_args()
    rows = [json.loads(line) for line in Path(args.out, "timeline.jsonl").read_text().splitlines() if line.strip()]
    rows.sort(key=lambda r: r["wall"])
    origin = None
    for row in rows:
        if row["src"] not in ("run", args.client):
            continue
        if row["src"] == "run" and "stop sent" in row["event"]:
            origin = row["wall"]
        if origin is None:
            continue
        if args.brief and row["event"] in ("title", "subtitle", "titles_animation", "bossbar_title", "bossbar_progress", "clear_titles"):
            continue
        detail = {k: v for k, v in row.items() if k not in ("t", "wall", "src", "event")}
        text = detail.pop("text", None)
        line = "%+8.1f  %-6s %-22s" % (row["wall"] - origin, row["src"], row["event"])
        if text is not None:
            line += " %r" % text
        if detail:
            line += " " + json.dumps(detail, ensure_ascii=False)
        print(line)


if __name__ == "__main__":
    sys.exit(main())
