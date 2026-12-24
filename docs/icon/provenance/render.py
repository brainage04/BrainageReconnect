#!/usr/bin/env python3
"""Draws icon.png on a 32x32 grid and enlarges it without smoothing. All original artwork: python3 render.py"""
from pathlib import Path

from iconkit import canvas, ellipse, expand, rect, write_png

OUTLINE, RIM, RIM_LIGHT = (38, 34, 52, 255), (214, 118, 66, 255), (244, 164, 100, 255)
FACE, FACE_SHADE, HAND = (240, 236, 222, 255), (206, 200, 190, 255), (38, 34, 52, 255)
DONE = (250, 190, 50, 255)
IRON, GLOW, GLOW_CORE = (74, 78, 98, 255), (70, 214, 220, 255), (222, 255, 252, 255)

icon = canvas(32)
# clock: a quarter of the wait has passed
ellipse(icon, 0, 0, 27, 27, OUTLINE)
ellipse(icon, 1, 1, 26, 26, RIM)
ellipse(icon, 1, 1, 24, 24, RIM_LIGHT)
ellipse(icon, 2, 2, 25, 25, RIM)
ellipse(icon, 4, 4, 23, 23, FACE_SHADE)
ellipse(icon, 4, 4, 23, 22, FACE)
for y in range(5, 14):
    for x in range(14, 23):
        if icon.get(x, y) == FACE:
            icon.set(x, y, DONE)
for x, y in ((13, 5), (21, 13), (13, 21), (5, 13)):
    rect(icon, x, y, x + 1, y + 1, OUTLINE)
rect(icon, 13, 7, 14, 14, HAND)
rect(icon, 13, 13, 19, 14, HAND)
# lantern in front of it
rect(icon, 23, 13, 26, 14, OUTLINE)
rect(icon, 22, 15, 27, 17, OUTLINE)
rect(icon, 23, 16, 26, 17, IRON)
rect(icon, 19, 18, 30, 31, OUTLINE)
rect(icon, 20, 19, 29, 20, IRON)
rect(icon, 20, 21, 29, 28, GLOW)
rect(icon, 23, 23, 26, 27, GLOW_CORE)
rect(icon, 20, 29, 29, 30, IRON)
write_png(Path(__file__).resolve().parents[1] / "icon.png", expand(icon, 1024))
