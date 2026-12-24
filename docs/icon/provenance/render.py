#!/usr/bin/env python3
"""RestartLounge icon: Minecraft's campfire in front of its clock, each stretched over the whole canvas.

Usage: render.py MINECRAFT_CLIENT_JAR [OUTPUT_PNG]   (needs Pillow)

Without their empty rows and columns the clock texture is 14x16 pixels and the campfire 14x14. On a 112x112 grid the
clock's pixels are 8x7 and the campfire's 8x8. Then the clock moves up and the campfire down by one of its own pixels,
and the row of each that leaves the canvas is cut off.
"""
import io
import sys
import zipfile
from pathlib import Path

from PIL import Image

GRID = 112
SCALE = 8
UP, DOWN = -1, 1


def layer(jar, name, step):
    texture = Image.open(io.BytesIO(jar.read(f"assets/minecraft/textures/item/{name}.png"))).convert("RGBA")
    texture = texture.crop(texture.getbbox())
    if GRID % texture.width or GRID % texture.height:
        raise SystemExit(f"{name} is {texture.size} without its empty edges, which does not divide {GRID}")
    canvas = Image.new("RGBA", (GRID, GRID))
    canvas.paste(texture.resize((GRID, GRID), Image.NEAREST), (0, step * GRID // texture.height))
    return canvas


def main():
    if len(sys.argv) not in (2, 3):
        raise SystemExit(__doc__)
    output = Path(sys.argv[2]) if len(sys.argv) == 3 else Path(__file__).parent.parent / "icon.png"
    with zipfile.ZipFile(sys.argv[1]) as jar:
        icon = layer(jar, "clock_00", UP)
        icon.alpha_composite(layer(jar, "campfire", DOWN))
    icon.resize((GRID * SCALE, GRID * SCALE), Image.NEAREST).save(output, optimize=True)


if __name__ == "__main__":
    main()
