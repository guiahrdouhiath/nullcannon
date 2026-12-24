#!/usr/bin/env python3
"""Generate the built-in, compact starter-house work package.

This deliberately uses only full-block vanilla states so the NULL builder's
normal item-on-block interaction can reproduce the blueprint without direct
world writes or orientation-sensitive states. The doorway is open (no door).
"""

from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "nullcannon-mod/src/main/resources/data/nullcannon/civilizations/default_house"

SIZE = (11, 5, 9)  # x, y, z; front entrance is at z=0


def build_blocks() -> list[dict[str, object]]:
    blocks: dict[tuple[int, int, int], str] = {}

    def put(x: int, y: int, z: int, state: str) -> None:
        if 0 <= x < SIZE[0] and 0 <= y < SIZE[1] and 0 <= z < SIZE[2]:
            blocks[(x, y, z)] = state

    # Full, flat stone-brick floor and oak-plank roof.
    for x in range(SIZE[0]):
        for z in range(SIZE[2]):
            put(x, 0, z, "minecraft:stone_bricks")
            put(x, 4, z, "minecraft:oak_planks")

    # Perimeter walls: stone-brick lower course, oak upper courses.
    for y in (1, 2, 3):
        for x in range(SIZE[0]):
            for z in (0, SIZE[2] - 1):
                put(x, y, z, "minecraft:stone_bricks" if y == 1 else "minecraft:oak_planks")
        for z in range(1, SIZE[2] - 1):
            for x in (0, SIZE[0] - 1):
                put(x, y, z, "minecraft:stone_bricks" if y == 1 else "minecraft:oak_planks")

    # Vertical oak-log corner posts; default log axis is vertical.
    for x in (0, SIZE[0] - 1):
        for z in (0, SIZE[2] - 1):
            for y in (1, 2, 3):
                put(x, y, z, "minecraft:oak_log")

    # Simple full-block windows on the front, back, and side walls.
    for x in (2, 3):
        for y in (2, 3):
            put(x, y, 0, "minecraft:glass")
            put(SIZE[0] - 1 - x, y, SIZE[2] - 1, "minecraft:glass")
    for z in (3, 4):
        for y in (2, 3):
            put(0, y, z, "minecraft:glass")
            put(SIZE[0] - 1, y, z, "minecraft:glass")

    # Open, one-block-wide doorway. Keeping it open avoids directional/two-block
    # door states that this item-on-block executor cannot yet guarantee.
    for y in (1, 2):
        blocks.pop((SIZE[0] // 2, y, 0), None)

    return [
        {"p": [x, y, z], "s": state}
        for (x, y, z), state in sorted(blocks.items(), key=lambda item: (item[0][1], item[0][2], item[0][0]))
    ]


def main() -> None:
    blocks = build_blocks()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    package = {"blocks": blocks}
    manifest = {
        "id": "default_house",
        "display_name": "Built-in starter house",
        "source": "NULL Cannon compact starter-house blueprint",
        "license": "MIT",
        "size": list(SIZE),
        "bounds": {"min": [0, 0, 0], "max": [SIZE[0] - 1, SIZE[1] - 1, SIZE[2] - 1]},
        "total_non_air_blocks": len(blocks),
        "packages": ["wp_00000.json"],
    }
    (OUTPUT / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (OUTPUT / "wp_00000.json").write_text(json.dumps(package, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"Wrote {len(blocks)} blocks to {OUTPUT}")


if __name__ == "__main__":
    main()
