#!/usr/bin/env python3
"""Builds the RestartLounge waiting room: python3 waiting-room/build_waiting_room.py

A small floating deepslate lounge (deepslate floor, yellow/black
hazard edge, waxed copper rails, soul lanterns). The player stands on the floor facing a low wall
with three waxed signs (what is happening, what will happen, where the time is shown) and a
decorative "progress track" inlaid in the floor in front of it. The wall stays low, so the sky above
it is clear for the boss bar, the title and the action bar the plugin draws.

Outputs (waiting-room/out/):
  waiting_room.schem  Sponge schematic v2 at the root (WorldEdit 1.13+), the file LimboAPI loads
  waiting_room.nbt    vanilla structure template, only used for the deepslate preview render
  waiting_room.json   size, spawn and the coordinate lines for the plugin config

x runs east, z south, y up; the schematic is placed with its (0, 0, 0) corner at the plugin's
world-coords (0, 100, 0). The player looks north (yaw 180 is -z in Minecraft's convention).

Every block entity is a waxed sign. Palette keys are complete block-state strings (every property
written), so they do not depend on LimboAPI's default-property table. check_schem.py re-reads the
result the way LimboAPI does and checks it against LimboAPI's mapping; it runs at the end of this
script when LimboAPI's jar is found (see check_schem.py).
"""

import gzip
import io
import json
import math
import os
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
if "BRAINAGE_MAPS_TOOLS" not in os.environ:
    sys.exit("set BRAINAGE_MAPS_TOOLS to the folder that holds structure.py")
sys.path.insert(0, os.environ["BRAINAGE_MAPS_TOOLS"])

from structure import Byte, Float, Int, Long, Short, Structure  # noqa: E402
from check_schem import MAX_LINE_PX, text_width  # noqa: E402

OUT = os.path.join(HERE, "out")
DATA_VERSION = 4903  # Minecraft 26.2 world_version, as structure.py
WORLD_COORDS = {"x": 0, "y": 100, "z": 0}

# Platform: x 0..WIDTH-1, z 0..LENGTH-1, the floor's top layer at y = FLOOR; players stand at y = STAND.
WIDTH, LENGTH = 32, 22
FLOOR = 10
STAND = FLOOR + 1
KEEL = FLOOR  # layers under the floor, down to y = 0
MID = WIDTH // 2  # the room is symmetric about the line x = MID, between two columns of blocks
EYE = 1.62

# The wall is z = 3..4 with towers at its ends (z = 2..5); the signs stand on the floor in front of it.
WALL_Z = (3, 4)
SIGN_Z = 5
LAMP_X = (MID - 4, MID + 3)
TOWER_X = ((4, 6), (WIDTH - 1 - 6, WIDTH - 1 - 4))
# The plugin's player coordinates are whole numbers: the player stands on the line of symmetry, between the two
# middle signs, and looks straight north.
PLAYER = (MID, STAND, 8)
PLAYER_YAW, PLAYER_PITCH = 180.0, 10.0  # yaw 180 looks north (-z)

# Sign text (front): at most 15 characters and MAX_LINE_PX font pixels a line (a longer line is cut off).
SIGNS = [
    (MID - 3, [("", None), ("Server", "dark_red"), ("restarting", "dark_red"), ("", None)]),
    (MID - 1, [("", None), ("You will be", None), ("brought back", None), ("", None)]),
    (MID, [("", None), ("automatically", None), ("Hang tight!", "dark_green"), ("", None)]),
    (MID + 2, [("", None), ("Time left shown", None), ("on your screen", None), ("", None)]),
]
SIGN_WOOD = "pale_oak"

DIRECTIONS = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}


class Room:
    """Block placement that writes every block-state property, so the palette keys are complete."""

    def __init__(self):
        self.s = Structure()

    def block(self, x, y, z, name, **props):
        self.s.set((x, y, z), name, **props)

    def slab(self, x, y, z, name, kind="bottom"):
        self.block(x, y, z, name, type=kind, waterlogged="false")

    def stairs(self, x, y, z, name, facing, half="bottom"):
        self.block(x, y, z, name, facing=facing, half=half, shape="straight", waterlogged="false")

    def lantern(self, x, y, z, hanging=False):
        self.block(x, y, z, "soul_lantern", hanging=hanging, waterlogged="false")

    def bars(self, x, y, z, joins):
        self.block(x, y, z, "waxed_copper_bars", waterlogged="false", **{d: d in joins for d in DIRECTIONS})

    def sign(self, x, y, z, facing, lines):
        messages = []
        for text, colour in lines:
            assert len(text) <= 15 and text_width(text) <= MAX_LINE_PX, f"sign line too wide: {text!r}"
            component = {"text": text}
            if colour:
                component["color"] = colour
            messages.append(component)
        front = {"messages": messages, "color": "black", "has_glowing_text": Byte(0)}
        back = {"messages": [{"text": ""} for _ in range(4)], "color": "black", "has_glowing_text": Byte(0)}
        self.s.set((x, y, z), f"minecraft:{SIGN_WOOD}_wall_sign", nbt={"front_text": front, "back_text": back, "is_waxed": Byte(1)},
                   facing=facing, waterlogged="false")


def inside(x, z):
    """The platform footprint: a rectangle with a 2 x 2 notch cut from each corner."""
    if not (0 <= x < WIDTH and 0 <= z < LENGTH):
        return False
    return not ((x <= 1 or x >= WIDTH - 2) and (z <= 1 or z >= LENGTH - 2))


def ring(x, z):
    """Edge cell: a 4-neighbour outside the platform."""
    return inside(x, z) and any(not inside(x + dx, z + dz) for dx, dz in DIRECTIONS.values())


def rail_cell(x, z):
    """Rail cell: any 8-neighbour outside, which keeps the rail one connected line round the notches."""
    return inside(x, z) and any(not inside(x + dx, z + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1))


def hazard(i):
    return "yellow_concrete" if (i // 2) % 2 == 0 else "black_concrete"


def build():
    r = Room()
    cells = [(x, z) for x in range(WIDTH) for z in range(LENGTH) if inside(x, z)]

    # The floor: deepslate tiles with a few cracked ones, a polished border and the hazard-striped edge.
    for x, z in cells:
        if ring(x, z):
            r.block(x, FLOOR, z, hazard(x + z))
        elif any(not inside(x + dx, z + dz) for dx in (-2, -1, 0, 1, 2) for dz in (-2, -1, 0, 1, 2)):
            r.block(x, FLOOR, z, "polished_deepslate")
        elif (x * 7 + z * 13) % 11 == 0:
            r.block(x, FLOOR, z, "cracked_deepslate_tiles")
        else:
            r.block(x, FLOOR, z, "deepslate_tiles")

    # The keel under the floor: a copper trim, then ever smaller layers of deepslate down to the bottom point.
    for layer in range(1, KEEL + 1):
        y = FLOOR - layer
        for x in range(layer, WIDTH - layer):
            for z in range(layer, LENGTH - layer):
                if not inside(x, z):
                    continue
                edge = x in (layer, WIDTH - 1 - layer) or z in (layer, LENGTH - 1 - layer)
                if layer == 1:
                    name = "waxed_cut_copper" if edge else "deepslate_tiles"
                elif layer % 2 == 0:
                    name = "deepslate_bricks" if edge else "deepslate_tiles"
                else:
                    name = "polished_deepslate" if edge else "deepslate_bricks"
                r.block(x, y, z, name)

    # The roundel behind the spawn: a copper heart, black and yellow rings and a polished rim.
    cx, cz = float(MID), 14.5
    for x, z in cells:
        if ring(x, z):
            continue
        d = math.hypot(x + 0.5 - cx, z + 0.5 - cz)
        for limit, name in ((1.5, "waxed_copper_block"), (2.5, "black_concrete"), (3.5, "yellow_concrete"),
                            (4.5, "black_concrete"), (5.5, "polished_deepslate")):
            if d < limit:
                r.block(x, FLOOR, z, name)
                break

    # The progress track inlaid in the floor in front of the signs: a yellow filled part, a grey rest and copper end
    # caps, with a black strip along its front. Decorative and static.
    track_z = SIGN_Z + 1
    for x in range(MID - 8, MID + 8):
        r.block(x, FLOOR, track_z + 1, "black_concrete")
    for x in range(MID - 7, MID + 7):
        r.block(x, FLOOR, track_z, "yellow_concrete" if x < MID else "light_gray_concrete")
    r.block(MID - 8, FLOOR, track_z, "waxed_copper_block")
    r.block(MID + 7, FLOOR, track_z, "waxed_copper_block")

    # The wall: low in the middle, where the signs hang on a black panel under a copper coping, and higher at the
    # sides with a hazard band, so the sky above the middle stays clear.
    for x in range(TOWER_X[0][0], TOWER_X[1][1] + 1):
        panel = MID - 6 <= x < MID + 6
        for z in WALL_Z:
            r.block(x, STAND, z, "black_concrete" if panel else "deepslate_bricks")
            if panel and x in LAMP_X:
                r.block(x, STAND + 1, z, "waxed_cut_copper")
            elif panel:
                r.slab(x, STAND + 1, z, "deepslate_tile_slab")
            else:
                r.block(x, STAND + 1, z, hazard(min(x, WIDTH - 1 - x)))
                r.slab(x, STAND + 2, z, "waxed_cut_copper_slab")
    for x in LAMP_X:  # a soul lantern on a copper post at each end of the panel, framing the signs
        r.lantern(x, STAND + 2, WALL_Z[1])
    for x, lines in SIGNS:
        r.sign(x, STAND, SIGN_Z, "south", lines)

    # The towers at the wall's ends: a polished plinth, a brick body, a chiselled and a copper band, a lantern on top.
    for x0, x1 in TOWER_X:
        mid = (x0 + x1) // 2
        for x in range(x0, x1 + 1):
            for z in range(2, SIGN_Z + 1):
                corner = x in (x0, x1) and z in (2, SIGN_Z)
                for k in range(8):
                    if k < 2 or k == 7:
                        name = "polished_deepslate"
                    elif k == 5:
                        name = "chiseled_deepslate"
                    elif k == 6:
                        name = "waxed_cut_copper"
                    else:
                        name = "polished_deepslate" if corner else "deepslate_bricks"
                    r.block(x, STAND + k, z, name)
                r.block(x, STAND + 8, z, "waxed_copper_block")
        for k in range(2, 5):  # a hazard-striped pennant down the middle of each tower's front
            r.block(mid, STAND + k, SIGN_Z, "yellow_concrete" if k % 2 == 0 else "black_concrete")
        r.lantern(mid, STAND + 9, 3)

    # The rail round the platform: waxed copper bars, with a copper post and a soul lantern now and then.
    rail = {(x, z) for x, z in cells if rail_cell(x, z)}
    posts = {(x, z) for x, z in rail if (z == LENGTH - 1 and x in (3, 9, WIDTH - 4, WIDTH - 10)) or (x in (0, WIDTH - 1) and z % 6 == 4)}
    posts |= {(2, LENGTH - 3), (WIDTH - 3, LENGTH - 3)} & rail
    for x, z in sorted(rail):
        if (x, z) in posts:
            r.block(x, STAND, z, "waxed_copper_block")
            r.lantern(x, STAND + 1, z)
        else:
            r.bars(x, STAND, z, [d for d, (dx, dz) in DIRECTIONS.items() if (x + dx, z + dz) in rail])

    # Benches along both sides, a brick pedestal with a potted plant at each end. A stair's FACING is the side its
    # tall half is on (StairBlock.java:32-33, :92), so each row faces away from the room's middle: the tall half
    # against the brick back, the low step where a player sits.
    for side, facing, back in ((5, "west", 4), (WIDTH - 6, "east", WIDTH - 5)):
        for z in range(12, 18):
            r.stairs(side, STAND, z, "deepslate_tile_stairs", facing)
            r.block(back, STAND, z, "deepslate_bricks")
        for z, plant in ((11, "potted_flowering_azalea_bush"), (18, "potted_oxeye_daisy")):
            r.block(side, STAND, z, "deepslate_bricks")
            r.block(side, STAND + 1, z, plant)
    # Invisible containment follows the complete notched rail contour, up to six blocks above the floor.
    # Keep the copper rails/posts/lanterns; their collision fills the lower part of the same wall.
    for x, z in rail:
        for y in range(STAND + 1, STAND + 7):
            if (x, y, z) not in r.s.blocks:
                r.block(x, y, z, "barrier", waterlogged="false")
    return r


# ---- NBT writing (structure.py's writer has no array tags) ---------------------------------------------------

class ByteArray(bytes):
    pass


class IntArray(list):
    pass


def _tag(value):
    if isinstance(value, ByteArray):
        return 7
    if isinstance(value, IntArray):
        return 11
    if isinstance(value, (bool, Byte)):
        return 1
    if isinstance(value, Short):
        return 2
    if isinstance(value, Long):
        return 4
    if isinstance(value, Float):
        return 5
    if isinstance(value, float):
        return 6
    if isinstance(value, int):
        return 3
    if isinstance(value, str):
        return 8
    if isinstance(value, list):
        return 9
    if isinstance(value, dict):
        return 10
    raise TypeError(value)


def _payload(out, value):
    tag = _tag(value)
    if tag == 1:
        out.write(struct.pack(">b", int(value)))
    elif tag == 2:
        out.write(struct.pack(">h", value))
    elif tag == 3:
        out.write(struct.pack(">i", value))
    elif tag == 4:
        out.write(struct.pack(">q", value))
    elif tag == 5:
        out.write(struct.pack(">f", value))
    elif tag == 6:
        out.write(struct.pack(">d", value))
    elif tag == 7:
        out.write(struct.pack(">i", len(value)) + bytes(value))
    elif tag == 8:
        data = value.encode("utf-8")
        out.write(struct.pack(">H", len(data)) + data)
    elif tag == 9:
        out.write(bytes([_tag(value[0]) if value else 0]) + struct.pack(">i", len(value)))
        for item in value:
            _payload(out, item)
    elif tag == 10:
        for key, item in value.items():
            out.write(bytes([_tag(item)]))
            _payload(out, key)
            _payload(out, item)
        out.write(b"\x00")
    else:
        out.write(struct.pack(">i", len(value)) + b"".join(struct.pack(">i", v) for v in value))


def write_gzip_nbt(path, name, root):
    buffer = io.BytesIO()
    buffer.write(b"\x0a")
    _payload(buffer, name)
    _payload(buffer, root)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with gzip.GzipFile(path, "wb", mtime=0) as file:
        file.write(buffer.getvalue())


def varint(value):
    out = bytearray()
    while True:
        part = value & 0x7F
        value >>= 7
        if value:
            out.append(part | 0x80)
        else:
            out.append(part)
            return bytes(out)


def state_key(name, props):
    return name + ("[" + ",".join(f"{k}={v}" for k, v in props) + "]" if props else "")


def write_schem(path, structure, size):
    width, height, length = size
    palette = {"minecraft:air": 0}
    data = bytearray()
    entities = []
    for y in range(height):
        for z in range(length):
            for x in range(width):
                entry = structure.blocks.get((x, y, z))
                key = state_key(*entry[:2]) if entry else "minecraft:air"
                index = palette.setdefault(key, len(palette))
                data += varint(index)
                if entry and entry[2] is not None:
                    nbt = dict(entry[2])
                    entities.append({"Pos": IntArray([x, y, z]), "Id": "minecraft:sign", **nbt})
    assert all(entry[0].endswith("_sign") for pos, entry in structure.blocks.items() if entry[2] is not None)
    root = {
        "Version": Int(2),
        "DataVersion": Int(DATA_VERSION),
        "Metadata": {"Name": "RestartLounge waiting room", "Author": "brainage04", "WorldEditVersion": "generated"},
        "Width": Short(width),
        "Height": Short(height),
        "Length": Short(length),
        "Offset": IntArray([0, 0, 0]),
        "PaletteMax": Int(len(palette)),
        "Palette": {key: Int(value) for key, value in palette.items()},
        "BlockData": ByteArray(bytes(data)),
        "BlockEntities": entities,
    }
    write_gzip_nbt(path, "Schematic", root)
    return palette


def main():
    room = build()
    s = room.s
    mins = [min(p[i] for p in s.blocks) for i in range(3)]
    assert mins == [0, 0, 0], f"the map must start at its (0, 0, 0) corner, not {mins}"
    os.makedirs(OUT, exist_ok=True)
    size = s.save(os.path.join(OUT, "waiting_room.nbt"))
    palette = write_schem(os.path.join(OUT, "waiting_room.schem"), s, size)

    px, py, pz = PLAYER
    spawn = {"x": px, "y": py, "z": pz, "yaw": PLAYER_YAW, "pitch": PLAYER_PITCH}
    player = {"x": WORLD_COORDS["x"] + px, "y": WORLD_COORDS["y"] + py, "z": WORLD_COORDS["z"] + pz,
              "pitch": PLAYER_PITCH, "yaw": PLAYER_YAW}
    with open(os.path.join(OUT, "waiting_room.json"), "w") as file:
        json.dump({"size": size, "spawn": spawn, "worldCoords": WORLD_COORDS, "playerCoords": player,
                   "eye": [px, round(py + EYE, 2), pz]}, file, indent=2)
        file.write("\n")
    print(f"size {size}, {len(palette)} palette entries, spawn {spawn}, player-coords {player}")

    import check_schem
    check_schem.check(os.path.join(OUT, "waiting_room.schem"), strict=False)


if __name__ == "__main__":
    main()
