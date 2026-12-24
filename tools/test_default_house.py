import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import generate_default_house  # noqa: E402


class DefaultHouseBlueprintTests(unittest.TestCase):
    def test_small_bounded_full_block_blueprint(self):
        blocks = generate_default_house.build_blocks()
        positions = [tuple(block["p"]) for block in blocks]
        self.assertEqual(len(blocks), 304)
        self.assertEqual(len(set(positions)), len(positions))
        self.assertTrue(all(0 <= x < 11 and 0 <= y < 5 and 0 <= z < 9 for x, y, z in positions))
        self.assertTrue(all(block["s"] in {
            "minecraft:stone_bricks", "minecraft:oak_planks", "minecraft:oak_log", "minecraft:glass"
        } for block in blocks))

    def test_front_doorway_is_open_and_windows_are_full_glass_blocks(self):
        blocks = {tuple(block["p"]): block["s"] for block in generate_default_house.build_blocks()}
        self.assertNotIn((5, 1, 0), blocks)
        self.assertNotIn((5, 2, 0), blocks)
        self.assertEqual(sum(state == "minecraft:glass" for state in blocks.values()), 16)


if __name__ == "__main__":
    unittest.main()
