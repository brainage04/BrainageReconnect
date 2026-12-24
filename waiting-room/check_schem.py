#!/usr/bin/env python3
"""Re-reads out/waiting_room.schem the way LimboAPI 1.1.27 does and checks it against LimboAPI's own mapping.

    python3 waiting-room/check_schem.py [file.schem] [--jar limboapi.jar] [--mcmeta-blocks blocks.json]

What it reproduces (LimboAPI WorldEditSchemFile, SimpleBlock.fromModernID, SimpleBlockEntity):
  * the gzip NBT root is read as a compound with Width/Height/Length (shorts), Palette (compound of key ->
    int), BlockData (byte array of VarInts, one per block, index (y * Length + z) * Width + x) and
    BlockEntities (list of compounds with Pos int[3], Id string);
  * the palette indices are contiguous from 0 (LimboAPI sizes an array by the number of keys);
  * every palette key goes through createSimpleBlock(String): the id is remapped (modern_block_id_remap.json), the
    properties are merged over defaultblockproperties.json, and the resulting set must be a key of blockstates.json,
    otherwise LimboAPI replaces the block with air; the state id is then followed through blockstates_mapping.json to
    the protocol versions 26.2 and 26.3 the way SimpleBlock.init carries ids forward;
  * every BlockEntities Id must exist in blockentities_mapping.json for 26.2 and 26.3 and sit on a sign block;
  * every sign block has a waxed block entity of four lines, each cut to MAX_LINE_PX font pixels by the client;
  * every stair is a bench whose tall half is against the back wall and whose low step is open to the room
    (check_bench_stairs).
With --mcmeta-blocks (misode/mcmeta 26.2 blocks.json, as downloaded by the map render tool) every palette key is also
checked against the vanilla 26.2 block and property lists.

The jar comes from --jar or $LIMBOAPI_JAR.
"""

import gzip
import io
import json
import os
import re
import struct
import sys
import zipfile

JAR_CANDIDATES = [os.environ.get("LIMBOAPI_JAR", "")]
MCMETA_CANDIDATES = [os.environ.get("MCMETA_BLOCKS", ""), "/tmp/wr-render/assets/blocks.json"]
TARGET_VERSIONS = ("26.2", "26.3")

# Minecraft's default font: advance widths in pixels (glyph width + 1); every other ASCII character is 6.
MAX_LINE_PX = 90
NARROW = {" ": 4, "!": 2, '"': 5, "'": 3, "(": 5, ")": 5, "*": 5, ",": 2, ".": 2, ":": 2, ";": 2, "<": 5, ">": 5,
          "@": 7, "I": 4, "[": 4, "]": 4, "`": 3, "f": 5, "i": 2, "k": 5, "l": 3, "t": 4, "{": 5, "|": 2, "}": 5, "~": 7}


def text_width(line):
    """Width in font pixels of a line (the trailing gap is not counted)."""
    return sum(NARROW.get(ch, 6) for ch in line) - 1 if line else 0


# ---- NBT reading: compounds are dicts of key -> (tag id, value) ---------------------------------------------------

def _read(buf, tid):
    if tid == 1:
        return struct.unpack(">b", buf.read(1))[0]
    if tid == 2:
        return struct.unpack(">h", buf.read(2))[0]
    if tid == 3:
        return struct.unpack(">i", buf.read(4))[0]
    if tid == 4:
        return struct.unpack(">q", buf.read(8))[0]
    if tid == 5:
        return struct.unpack(">f", buf.read(4))[0]
    if tid == 6:
        return struct.unpack(">d", buf.read(8))[0]
    if tid == 7:
        return buf.read(struct.unpack(">i", buf.read(4))[0])
    if tid == 8:
        return buf.read(struct.unpack(">H", buf.read(2))[0]).decode("utf-8")
    if tid == 9:
        element, count = buf.read(1)[0], struct.unpack(">i", buf.read(4))[0]
        return [(element, _read(buf, element)) for _ in range(count)]
    if tid == 10:
        out = {}
        while True:
            child = buf.read(1)[0]
            if child == 0:
                return out
            name = _read(buf, 8)
            out[name] = (child, _read(buf, child))
    if tid == 11:
        count = struct.unpack(">i", buf.read(4))[0]
        return list(struct.unpack(f">{count}i", buf.read(4 * count)))
    if tid == 12:
        count = struct.unpack(">i", buf.read(4))[0]
        return list(struct.unpack(f">{count}q", buf.read(8 * count)))
    raise ValueError(f"unknown tag {tid}")


def read_gzip_nbt(path):
    buf = io.BytesIO(gzip.decompress(open(path, "rb").read()))
    assert buf.read(1)[0] == 10, "the root is not a compound"
    _read(buf, 8)  # root name
    root = _read(buf, 10)
    assert buf.read(1) == b"", "trailing bytes after the root compound"
    return root


def need(compound, key, tid, label):
    assert key in compound, f"{label}: missing {key}"
    assert compound[key][0] == tid, f"{label}: {key} is tag {compound[key][0]}, expected {tid}"
    return compound[key][1]


# ---- LimboAPI mapping ----------------------------------------------------------------------------------------------

def version_key(text):
    return tuple(int(p) for p in text.split("."))


class Mapping:
    def __init__(self, jar):
        z = zipfile.ZipFile(jar)
        load = lambda name: json.loads(z.read("mapping/" + name))  # noqa: E731
        self.blockstates = load("blockstates.json")  # state string -> base state id
        self.defaults = load("defaultblockproperties.json")
        self.remap = load("modern_block_id_remap.json")
        self.block_ids = load("blocks.json")
        self.state_versions = load("blockstates_mapping.json")  # base state id -> {version: id}
        self.block_entities = load("blockentities_mapping.json")
        self.by_name = {}  # SimpleBlock.MODERN_BLOCK_STATE_STRING_MAP
        for key, value in self.blockstates.items():
            name, _, rest = key.partition("[")
            self.by_name.setdefault(name, {})[frozenset(rest[:-1].split(",")) if rest else None] = int(value)
        self.versions = sorted({v for m in self.state_versions.values() for v in m}, key=version_key)

    def resolve(self, key):
        """SimpleBlock.fromModernID(key): the base state id, or None where LimboAPI would warn and use air."""
        parts = [p for p in re.split(r"[\[\]]", key)]
        while parts and parts[-1] == "":  # Java's String.split drops trailing empty strings
            parts.pop()
        name = parts[0]
        props = {}
        if len(parts) >= 2:
            for item in parts[1].split(","):
                k, v = item.split("=")
                props[k] = v
        name = self.remap.get(name, name)
        defaults = self.defaults.get(name)
        if not defaults:
            wanted = None
        else:
            wanted = frozenset(f"{k}={props.get(k, v).lower()}" for k, v in defaults.items())
        return name, self.by_name.get(name, {}).get(wanted)

    def for_version(self, base, version):
        """The protocol id of a base state id (SimpleBlock.init: carried forward from the previous version)."""
        steps = self.state_versions.get(str(base))
        if steps is None:
            return base
        current = None
        for v in self.versions:
            current = steps.get(v, current)
            if v == version:
                break
        assert current is not None, f"no id for {base} up to {version}"
        return int(current)


def find(candidates, what):
    for c in candidates:
        if c and os.path.exists(c):
            return c
    return None

# The block one step in each horizontal direction. This script has no Java API to call, so the four vectors are
# copied from Direction.java:35-38 (NORTH (0, 0, -1), SOUTH (0, 0, 1), WEST (-1, 0, 0), EAST (1, 0, 0)).
FACING_STEP = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}


def read_blocks(root):
    """(width, height, length, key_at) of a parsed Sponge v2 schematic root, key_at(x, y, z) giving the block state."""
    width = need(root, "Width", 2, "root")
    height = need(root, "Height", 2, "root")
    length = need(root, "Length", 2, "root")
    palette = need(root, "Palette", 10, "root")
    values = {}
    for key, (tid, value) in palette.items():
        assert tid == 3, f"palette value of {key} is not an int"
        values[value] = key
    assert sorted(values) == list(range(len(palette))), "palette indices are not contiguous from 0"
    blocks, buf = [], io.BytesIO(need(root, "BlockData", 7, "root"))
    for _ in range(width * height * length):
        shift = result = 0
        while True:
            byte = buf.read(1)[0]
            result |= (byte & 0x7F) << shift
            shift += 7
            if not byte & 0x80:
                break
        assert result < len(palette), f"block index {result} outside the palette"
        blocks.append(result)
    assert buf.read(1) == b"", "BlockData has trailing bytes"
    def key_at(x, y, z):
        assert 0 <= x < width and 0 <= y < height and 0 <= z < length, f"{(x, y, z)} is outside the schematic"
        return values[blocks[(y * length + z) * width + x]]
    return width, height, length, key_at


def check_bench_stairs(key_at, width, height, length):
    """Every stair in this map is a bench with its tall half against the brick back and its low step open to the room.

    A stair's FACING is the side its tall half is on: SHAPE_OUTER's top box sits at the north for the unrotated,
    north-facing shape (StairBlock.java:32-33), and placement sets FACING to the player's look direction
    (StairBlock.java:92), so a player walking up a stair has the tall half away from them. A bench therefore faces
    away from the room's middle: the tall half is against the brick back and the low step is where a player sits.

    The rule is for this map's two rows along x, one either side of the room's middle at x = width // 2. A stair
    facing north or south is not a bench and fails here, so a decorative stair added later needs its own rule.
    """
    middle = width // 2
    stairs = [(x, y, z) for y in range(height) for z in range(length) for x in range(width)
              if key_at(x, y, z).split("[")[0].endswith("_stairs")]
    assert stairs, "the schematic has no stairs"
    for x, y, z in stairs:
        key = key_at(x, y, z)
        assert "[" in key, f"stair at {(x, y, z)} has no properties: {key}"
        props = dict(item.split("=") for item in key.partition("[")[2][:-1].split(","))
        facing = props["facing"]
        assert facing in ("west", "east"), (
            f"stair at {(x, y, z)} faces {facing}: this map's stairs are the two bench rows along x, so a stair "
            f"facing north or south needs its own rule")
        dx, dz = FACING_STEP[facing]
        try:
            back = key_at(x + dx, y, z + dz).split("[")[0]
            front = key_at(x - dx, y, z - dz).split("[")[0]
        except AssertionError as e:
            raise AssertionError(f"stair at {(x, y, z)} facing {facing} reads outside the schematic: {e}") from None
        assert (x < middle) == (facing == "west"), (
            f"stair at {(x, y, z)} faces {facing}: its tall half is toward the room's middle (x = {middle}), "
            f"so the low step is against the back wall")
        assert back == "minecraft:deepslate_bricks", (
            f"stair at {(x, y, z)} facing {facing} has {back} behind its tall half, not the brick back")
        assert front == "minecraft:air", f"stair at {(x, y, z)} facing {facing} has {front} in front of its low step"
    return stairs


def check(path, strict=True, jar=None, mcmeta=None):
    """Raises AssertionError on the first problem; returns a list of lines describing what was verified."""
    root = read_gzip_nbt(path)
    report = []
    width = need(root, "Width", 2, "root")
    height = need(root, "Height", 2, "root")
    length = need(root, "Length", 2, "root")
    palette = need(root, "Palette", 10, "root")
    entities = need(root, "BlockEntities", 9, "root")
    assert need(root, "Version", 3, "root") == 2 and "Schematic" not in root
    assert need(root, "PaletteMax", 3, "root") == len(palette)
    width, height, length, key_at = read_blocks(root)
    report.append(f"{width}x{height}x{length}, {width * height * length} blocks decoded exactly, {len(palette)} palette entries contiguous 0..{len(palette) - 1}")
    stairs = check_bench_stairs(key_at, width, height, length)
    report.append(f"{len(stairs)} bench stairs, each with its tall half against the back wall and its low step open to the room")

    jar = jar or find(JAR_CANDIDATES, "LimboAPI jar")
    if jar is None:
        assert not strict, "LimboAPI jar not found (set LIMBOAPI_JAR or pass --jar)"
        report.append("LimboAPI jar not found: mapping checks skipped")
    else:
        m = Mapping(jar)
        for key in sorted(palette):
            name, base = m.resolve(key)
            assert base is not None, f"palette key {key} is not in LimboAPI's blockstates.json: LimboAPI would use air"
            assert key == name + (key[key.index("["):] if "[" in key else ""), f"{key} is remapped to {name}"
            exact = key in m.blockstates
            assert exact, f"{key} is not spelled exactly as a blockstates.json key (property order or a missing property)"
            for v in TARGET_VERSIONS:
                pid = m.for_version(base, v)
                assert key == "minecraft:air" or pid != 0, f"{key} resolves to air for {v}"
                assert pid < 40000, f"{key}: implausible protocol id {pid} for {v}"
        report.append(f"all {len(palette)} palette keys resolve through LimboAPI's SimpleBlock mapping to non-air state ids for {', '.join(TARGET_VERSIONS)} (jar {os.path.basename(jar)})")
        for entity in entities:
            tid, tag = entity
            kind = need(tag, "Id", 8, "block entity")
            for v in TARGET_VERSIONS:
                assert kind in m.block_entities and v in m.block_entities[kind], f"block entity {kind} unmapped for {v}"
        report.append(f"{len(entities)} block entities, ids {sorted({e[1]['Id'][1] for e in entities})} mapped for {', '.join(TARGET_VERSIONS)}")

    seen = set()
    for _, entity in entities:
        x, y, z = need(entity, "Pos", 11, "block entity")
        assert 0 <= x < width and 0 <= y < height and 0 <= z < length, f"block entity at {(x, y, z)} outside the schematic"
        name = key_at(x, y, z).split("[")[0]
        assert name.endswith("_sign"), f"block entity {need(entity, 'Id', 8, 'be')} on {name}"
        assert need(entity, "Id", 8, "be") == ("minecraft:hanging_sign" if "hanging" in name else "minecraft:sign")
        assert need(entity, "is_waxed", 1, "sign") == 1, "sign is not waxed"
        for side in ("front_text", "back_text"):
            text = need(entity, side, 10, "sign")
            lines = need(text, "messages", 9, side)
            assert len(lines) == 4, f"{side} has {len(lines)} lines"
            for tid, line in lines:
                assert tid == 10, "messages entries must be compounds {text:...}"
                literal = need(line, "text", 8, "line")
                assert text_width(literal) <= MAX_LINE_PX and len(literal) <= 15, f"sign line {literal!r} is too wide"
            need(text, "color", 8, side)
            need(text, "has_glowing_text", 1, side)
        seen.add((x, y, z))
    expected = {(x, y, z) for y in range(height) for z in range(length) for x in range(width)
                if key_at(x, y, z).split("[")[0].endswith("_sign")}
    assert seen == expected, f"sign blocks without a block entity: {sorted(expected - seen)}"
    report.append(f"{len(seen)} sign blocks, each with a waxed block entity of four lines, all <= {MAX_LINE_PX} font pixels")

    mcmeta = mcmeta or find(MCMETA_CANDIDATES, "mcmeta blocks.json")
    if mcmeta:
        vanilla = json.load(open(mcmeta))
        for key in palette:
            name, _, rest = key.partition("[")
            props = dict(item.split("=") for item in rest[:-1].split(",")) if rest else {}
            short = name.removeprefix("minecraft:")
            assert short in vanilla, f"{name} is not a 26.2 block"
            allowed = vanilla[short][0]
            assert set(props) == set(allowed), f"{key}: properties {sorted(props)} differ from the 26.2 block's {sorted(allowed)}"
            for k, v in props.items():
                assert v in allowed[k], f"{key}: {k}={v} is not a 26.2 value"
        report.append(f"all palette keys are valid 26.2 blocks and property values ({os.path.basename(os.path.dirname(os.path.dirname(mcmeta)))}/assets/blocks.json)")
    else:
        report.append("no mcmeta 26.2 blocks.json found: vanilla cross-check skipped")
    for line in report:
        print("check_schem:", line)
    return report


if __name__ == "__main__":
    args = sys.argv[1:]
    jar = mcmeta = None
    files = []
    while args:
        a = args.pop(0)
        if a == "--jar":
            jar = args.pop(0)
        elif a == "--mcmeta-blocks":
            mcmeta = args.pop(0)
        else:
            files.append(a)
    check(files[0] if files else os.path.join(os.path.dirname(os.path.abspath(__file__)), "out", "waiting_room.schem"),
          jar=jar, mcmeta=mcmeta)
