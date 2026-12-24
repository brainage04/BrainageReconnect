#!/usr/bin/env python3
"""Draws icon.png from two vanilla item textures, read from the client JAR because Minecraft's files are not in this repo:

    python3 render.py <Minecraft 26.3 client JAR>
"""
from pathlib import Path
import sys
import zipfile

from iconkit import canvas, expand, load, over, scale, write_png

if len(sys.argv) != 2:
    sys.exit(__doc__)
with zipfile.ZipFile(sys.argv[1]) as jar:
    clock, lantern = (load(jar.read("assets/minecraft/textures/item/%s.png" % name)) for name in ("clock_00", "soul_lantern"))
icon = canvas(32)
over(icon, scale(clock, 2))
over(icon, lantern, (17, 16))
write_png(Path(__file__).resolve().parents[1] / "icon.png", expand(icon, 1024))
