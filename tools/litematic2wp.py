#!/usr/bin/env python3
"""Convert a Litematica .litematic file into bounded sparse work packages.

This is an offline preparation tool. It never places blocks in a world and it
fails closed when the declared volume or non-air count exceeds configured
limits. The runtime mod will consume the generated manifest/packages later.

Dependency: pip install nbtlib
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import re
import sys
from pathlib import Path
from typing import Any

try:
    from nbtlib import File
except ImportError as exc:  # pragma: no cover - CLI diagnostic
    raise SystemExit("Missing dependency: install it with `python3 -m pip install nbtlib`") from exc


def scalar(value: Any) -> Any:
    if hasattr(value, "items"):
        return {str(k): scalar(v) for k, v in value.items()}
    if isinstance(value, (list, tuple)):
        return [scalar(v) for v in value]
    if hasattr(value, "item"):
        return value.item()
    return value


def safe_id(name: str) -> str:
    value = re.sub(r"[^a-zA-Z0-9_.-]+", "_", name).strip("._-").lower()
    return value or "civilization"


def bits_for_palette(size: int) -> int:
    return max(2, math.ceil(math.log2(max(2, size))))


def unpack_state(states: list[int], index: int, bits: int) -> int:
    """Read Litematica's little-endian-in-long bit storage, including crossing longs."""
    bit_index = index * bits
    long_index = bit_index >> 6
    offset = bit_index & 63
    value = (states[long_index] >> offset) & ((1 << bits) - 1)
    if offset + bits > 64:
        value |= (states[long_index + 1] & ((1 << (offset + bits - 64)) - 1)) << (64 - offset)
    return value


def block_state(palette_entry: Any) -> str:
    name = str(palette_entry.get("Name", "minecraft:air"))
    properties = palette_entry.get("Properties")
    if properties:
        props = ",".join(f"{k}={v}" for k, v in sorted(properties.items()))
        return f"{name}[{props}]"
    return name


def is_air(state: str) -> bool:
    return state == "minecraft:air" or state.startswith("minecraft:air[")


def base_block_name(state: str) -> str:
    return state.split("[", 1)[0]


def load_substitutions(path: Path | None) -> dict[str, str]:
    if path is None:
        return {}
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or not all(isinstance(k, str) and isinstance(v, str) for k, v in data.items()):
        raise ValueError("substitution file must be a JSON object of block id to block state")
    return data


def region_bounds(region: Any) -> tuple[int, int, int, int, int, int]:
    pos = scalar(region["Position"])
    size = scalar(region["Size"])
    origin = (int(pos["x"]), int(pos["y"]), int(pos["z"]))
    dimensions = (int(size["x"]), int(size["y"]), int(size["z"]))
    mins = tuple(min(origin[i], origin[i] + dimensions[i]) for i in range(3))
    maxs = tuple(max(origin[i], origin[i] + dimensions[i]) for i in range(3))
    return (*mins, *(maxs[i] - mins[i] for i in range(3)))


def flush_package(out_dir: Path, package: dict[str, Any], sequence: int) -> str:
    filename = f"wp_{sequence:05d}.json"
    (out_dir / filename).write_text(json.dumps(package, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    return filename


def convert(source: Path, destination: Path, grid: int, max_volume: int, max_non_air: int, max_package_blocks: int, unknown_policy: str, substitutions: dict[str, str]) -> dict[str, Any]:
    raw = source.read_bytes()
    digest = hashlib.sha256(raw).hexdigest()
    try:
        root = File.from_fileobj(__import__("io").BytesIO(gzip.decompress(raw)))
    except Exception as exc:
        raise ValueError(f"cannot read gzip-NBT: {exc}") from exc

    regions = root.get("Regions", {})
    if not regions:
        raise ValueError("file has no Regions compound")
    destination.mkdir(parents=True, exist_ok=True)
    packages: list[str] = []
    package_map: dict[tuple[int, int, int], dict[str, Any]] = {}
    total_volume = 0
    total_non_air = 0
    sequence = 0
    material_counts: dict[str, int] = {}
    unknown_blocks: dict[str, int] = {}
    bounds_min: list[int] | None = None
    bounds_max: list[int] | None = None

    for region_name, region in regions.items():
        min_x, min_y, min_z, size_x, size_y, size_z = region_bounds(region)
        region_min = [min_x, min_y, min_z]
        region_max = [min_x + size_x - 1, min_y + size_y - 1, min_z + size_z - 1]
        if bounds_min is None:
            bounds_min, bounds_max = region_min, region_max
        else:
            bounds_min = [min(bounds_min[i], region_min[i]) for i in range(3)]
            bounds_max = [max(bounds_max[i], region_max[i]) for i in range(3)]
        volume = size_x * size_y * size_z
        total_volume += volume
        if total_volume > max_volume:
            raise ValueError(f"declared volume {total_volume:,} exceeds limit {max_volume:,}; refusing memory-heavy import")
        palette = [block_state(entry) for entry in region["BlockStatePalette"]]
        bits = bits_for_palette(len(palette))
        states = [int(v) & ((1 << 64) - 1) for v in region["BlockStates"]]
        local_non_air = 0
        for y in range(size_y):
            for z in range(size_z):
                for x in range(size_x):
                    palette_index = unpack_state(states, x + size_x * (z + size_z * y), bits)
                    if palette_index >= len(palette):
                        raise ValueError(f"{region_name}: palette index {palette_index} out of range")
                    state = palette[palette_index]
                    if is_air(state):
                        continue
                    block_name = base_block_name(state)
                    if ":" not in block_name:
                        raise ValueError(f"{region_name}: invalid block id {block_name!r}")
                    if not block_name.startswith("minecraft:"):
                        unknown_blocks[block_name] = unknown_blocks.get(block_name, 0) + 1
                        replacement = substitutions.get(block_name) or substitutions.get(state)
                        if replacement:
                            state = replacement
                            block_name = base_block_name(state)
                        elif unknown_policy == "reject":
                            raise ValueError(f"unknown block {block_name!r}; provide --substitutions or use --unknown-policy keep")
                        elif unknown_policy == "substitute":
                            raise ValueError(f"no substitution for unknown block {block_name!r}")
                    local_non_air += 1
                    total_non_air += 1
                    if total_non_air > max_non_air:
                        raise ValueError(f"non-air count exceeds limit {max_non_air:,}; refusing oversized import")
                    world_x, world_y, world_z = min_x + x, min_y + y, min_z + z
                    key = (world_x // grid, world_y // grid, world_z // grid)
                    package = package_map.setdefault(key, {"format_version": 1, "region": str(region_name), "origin": [key[0] * grid, key[1] * grid, key[2] * grid], "size": [grid, grid, grid], "blocks": []})
                    package["blocks"].append({"p": [world_x, world_y, world_z], "s": state})
                    material_counts[block_name] = material_counts.get(block_name, 0) + 1
                    if len(package["blocks"]) >= max_package_blocks:
                        packages.append(flush_package(destination, package, sequence))
                        sequence += 1
                        del package_map[key]
        print(f"{region_name}: {size_x}x{size_y}x{size_z}, palette={len(palette)}, non_air={local_non_air:,}", file=sys.stderr)

    for package in package_map.values():
        packages.append(flush_package(destination, package, sequence))
        sequence += 1
    metadata = scalar(root.get("Metadata", {}))
    manifest = {
        "format_version": 1,
        "id": safe_id(source.stem),
        "source_file": source.name,
        "source_sha256": digest,
        "author": metadata.get("Author", ""),
        "display_name": metadata.get("Name", source.stem),
        "size": metadata.get("EnclosingSize", {}),
        "bounds": {"min": bounds_min, "max": bounds_max},
        "region_count": len(regions),
        "total_volume": total_volume,
        "total_non_air_blocks": total_non_air,
        "grid": grid,
        "package_count": len(packages),
        "material_summary": dict(sorted(material_counts.items())),
        "unknown_blocks": [{"name": name, "count": count, "policy": unknown_policy, "substitution": substitutions.get(name)} for name, count in sorted(unknown_blocks.items())],
        "packages": packages,
        "entity_policy": "strip_all",
        "container_policy": "strip_items_keep_block",
        "license_status": "unknown",
        "warnings": ["Entities, tile entities and pending ticks are not imported by this offline sparse format.", "Generated packages are reference data until a runtime executor validates them."]
    }
    (destination / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--grid", type=int, default=32)
    parser.add_argument("--max-volume", type=int, default=50_000_000)
    parser.add_argument("--max-non-air", type=int, default=10_000_000)
    parser.add_argument("--max-package-blocks", type=int, default=250_000)
    parser.add_argument("--unknown-policy", choices=("reject", "substitute", "keep"), default="keep")
    parser.add_argument("--substitutions", type=Path, help="JSON object mapping unknown block ids to replacement block states")
    args = parser.parse_args()
    if args.grid < 1 or args.max_volume < 1 or args.max_non_air < 1 or args.max_package_blocks < 1:
        parser.error("limits and grid must be positive")
    try:
        manifest = convert(args.source, args.destination, args.grid, args.max_volume, args.max_non_air, args.max_package_blocks, args.unknown_policy, load_substitutions(args.substitutions))
    except ValueError as exc:
        print(f"IMPORT REFUSED: {exc}", file=sys.stderr)
        return 2
    print(json.dumps({"id": manifest["id"], "packages": manifest["package_count"], "non_air": manifest["total_non_air_blocks"]}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
