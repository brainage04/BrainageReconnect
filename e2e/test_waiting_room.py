import importlib.util
from pathlib import Path
import sys
import unittest

ROOM = Path(__file__).resolve().parents[1] / "waiting-room"
sys.path.insert(0, str(ROOM))
spec = importlib.util.spec_from_file_location("waiting_room_builder", ROOM / "build_waiting_room.py")
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)


class WaitingRoomTest(unittest.TestCase):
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


if __name__ == "__main__":
    unittest.main()
