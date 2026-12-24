import importlib.util
import os
from pathlib import Path
import sys
import unittest

ROOM = Path(__file__).resolve().parents[1] / "waiting-room"
sys.path.insert(0, str(ROOM))
HAS_GENERATOR = "BRAINAGE_MAPS_TOOLS" in os.environ
if HAS_GENERATOR:
    spec = importlib.util.spec_from_file_location("waiting_room_builder", ROOM / "build_waiting_room.py")
    builder = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(builder)
needs_generator = unittest.skipUnless(HAS_GENERATOR, "the generator needs BRAINAGE_MAPS_TOOLS, see waiting-room/README.md")

import check_schem

SCHEM = ROOM / "out" / "waiting_room.schem"


class WaitingRoomTest(unittest.TestCase):
    @needs_generator
    def test_every_notched_rail_cell_is_contained_above_jump_reach(self):
        room = builder.build().s.blocks
        barrier_count = 0
        for x in range(builder.WIDTH):
            for z in range(builder.LENGTH):
                if not builder.rail_cell(x, z):
                    continue
                self.assertNotEqual(room[(x, builder.STAND, z)][0], "minecraft:air")
                for y in range(builder.STAND + 1, builder.STAND + 7):
                    block = room[(x, y, z)][0]
                    self.assertIn(block, ("minecraft:barrier", "minecraft:soul_lantern"))
                    barrier_count += block == "minecraft:barrier"
                self.assertEqual(room[(x, builder.STAND + 6, z)][0], "minecraft:barrier")
        self.assertGreater(barrier_count, 500)
        self.assertFalse(any(room.get((x, builder.STAND + 3, z), ("minecraft:air",))[0] == "minecraft:barrier"
                             for x in range(7, 25) for z in range(7, 19)))

    def test_every_bench_stair_faces_away_from_the_room(self):
        width, height, length, key_at = check_schem.read_blocks(check_schem.read_gzip_nbt(SCHEM))
        stairs = check_schem.check_bench_stairs(key_at, width, height, length)
        self.assertEqual(len(stairs), 12)

    @needs_generator
    def test_committed_schematic_is_what_the_generator_builds(self):
        root = check_schem.read_gzip_nbt(SCHEM)
        width, height, length, key_at = check_schem.read_blocks(root)
        room = builder.build().s.blocks
        self.assertEqual((width, length), (builder.WIDTH, builder.LENGTH))
        self.assertEqual(min(y for _, y, _ in room), 0)
        self.assertEqual(height, max(y for _, y, _ in room) + 1)
        for (x, y, z), (name, props, _) in room.items():
            self.assertEqual(key_at(x, y, z), builder.state_key(name, props), f"block at {(x, y, z)}")
        self.assertEqual(len(room), sum(1 for y in range(height) for z in range(length) for x in range(width)
                                        if key_at(x, y, z) != "minecraft:air"))
        # The schematic's NBT is tagged (tag id, value) pairs; the generator's is plain dicts. Both sides are
        # reduced to the same shape, and every key either side carries is compared, so a field the generator adds
        # later fails here instead of being dropped.
        def read_side(text):
            return {
                "messages": [{key: value for key, (_, value) in line.items()}
                             for _, line in check_schem.need(text, "messages", 9, "sign")],
                **{key: value for key, (_, value) in text.items() if key != "messages"},
            }

        expected = {(x, y, z): nbt for (x, y, z), (name, _, nbt) in room.items() if name.endswith("_sign")}
        actual = {}
        for _, entity in check_schem.need(root, "BlockEntities", 9, "root"):
            pos = tuple(check_schem.need(entity, "Pos", 11, "block entity"))
            actual[pos] = {side: read_side(check_schem.need(entity, side, 10, "sign"))
                           for side in ("front_text", "back_text")}
            actual[pos]["is_waxed"] = check_schem.need(entity, "is_waxed", 1, "sign")
        self.assertEqual(sorted(actual), sorted(expected))
        for pos, nbt in expected.items():
            for side in ("front_text", "back_text"):
                self.assertEqual(actual[pos][side], nbt[side], f"{side} at {pos}")
            self.assertEqual(actual[pos]["is_waxed"], nbt["is_waxed"], f"is_waxed at {pos}")


if __name__ == "__main__":
    unittest.main()
