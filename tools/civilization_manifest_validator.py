#!/usr/bin/env python3
"""Safely inspect and optionally prune natural-terrain records from civilization packages.

This offline tool never connects to Minecraft and never edits a world. Its geometry
inference is provisional. By default it only prints a dry-run report; modifying files
requires an exact plan hash and an explicit acknowledgement of provisional boundaries.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import stat
import sys
import tempfile
from collections import Counter, defaultdict, deque
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterable

TOOL_VERSION = "0.1.0"
ALGORITHM_VERSION = "terrain-profile-v1"
MAX_MANIFEST_BYTES = 4 * 1024 * 1024
MAX_PACKAGE_BYTES = 64 * 1024 * 1024
DEFAULT_MAX_PACKAGE_BLOCKS = 250_000
DEFAULT_MAX_TOTAL_BLOCKS = 10_000_000
PACKAGE_RE = re.compile(r"^wp_[0-9]{5}\.json$")
CIV_ID_RE = re.compile(r"^[a-z0-9_.-]+$")
STATE_RE = re.compile(
    r"^(?P<base>[a-z0-9_.-]+:[a-z0-9_./-]+)(?:\[(?P<properties>[a-z0-9_.,=:/-]+)\])?$"
)
CONFIDENCE_RANK = {"low": 0, "medium": 1, "high": 2}
NATURAL_EXACT = {
    "minecraft:dirt",
    "minecraft:grass_block",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:mycelium",
    "minecraft:rooted_dirt",
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:granite",
    "minecraft:diorite",
    "minecraft:deepslate",
    "minecraft:tuff",
    "minecraft:gravel",
    "minecraft:sand",
    "minecraft:red_sand",
    "minecraft:clay",
    "minecraft:water",
    "minecraft:lava",
}
LIQUIDS = {"minecraft:water", "minecraft:lava"}


class ValidationError(ValueError):
    """Input is malformed, unsafe, or inconsistent with the runtime package contract."""


@dataclass(frozen=True)
class Block:
    pos: tuple[int, int, int]
    state: str
    package: str
    index: int

    @property
    def base(self) -> str:
        match = STATE_RE.fullmatch(self.state)
        return match.group("base") if match else ""

    def report(self) -> dict[str, Any]:
        return {
            "p": [self.pos[0], self.pos[1], self.pos[2]],
            "s": self.state,
            "package": self.package,
            "index": self.index,
        }


@dataclass
class Dataset:
    directory: Path
    manifest_path: Path
    manifest_raw: bytes
    manifest: dict[str, Any]
    package_raw: dict[str, bytes]
    package_docs: dict[str, dict[str, Any]]
    package_paths: dict[str, Path]
    blocks: dict[tuple[int, int, int], Block]
    input_hashes: dict[str, str]

    @property
    def civilization_id(self) -> str:
        return str(self.manifest["id"])


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def state_base(state: str) -> str:
    match = STATE_RE.fullmatch(state)
    return match.group("base") if match else ""


def is_air(state: str) -> bool:
    return state_base(state) in {"minecraft:air", "minecraft:cave_air", "minecraft:void_air"}


def is_liquid(state: str) -> bool:
    return state_base(state) in LIQUIDS


def is_natural(state: str) -> bool:
    base = state_base(state)
    return base in NATURAL_EXACT or (base.startswith("minecraft:") and base.endswith("_ore"))


def is_unknown_namespace(state: str) -> bool:
    base = state_base(state)
    return bool(base) and not base.startswith("minecraft:")


def _read_json_object(raw: bytes, label: str) -> dict[str, Any]:
    try:
        value = json.loads(raw.decode("utf-8"), parse_constant=lambda value: (_ for _ in ()).throw(ValueError(value)))
    except (UnicodeDecodeError, json.JSONDecodeError, ValueError) as exc:
        raise ValidationError(f"invalid JSON in {label}: {exc}") from exc
    if not isinstance(value, dict):
        raise ValidationError(f"{label} must be a JSON object")
    return value


def _safe_file(root: Path, filename: str) -> Path:
    unresolved = root / filename
    if unresolved.is_symlink():
        raise ValidationError(f"symlink package is not allowed: {filename!r}")
    path = unresolved.resolve()
    base = root.resolve()
    if path.parent != base:
        raise ValidationError(f"unsafe package path: {filename!r}")
    return path


def load_dataset(path: Path, *, max_package_blocks: int = DEFAULT_MAX_PACKAGE_BLOCKS,
                 max_total_blocks: int = DEFAULT_MAX_TOTAL_BLOCKS) -> Dataset:
    given = path.expanduser().resolve()
    if given.is_dir():
        directory = given
        manifest_path = directory / "manifest.json"
    elif given.is_file() and given.name == "manifest.json":
        directory = given.parent
        manifest_path = given
    else:
        raise ValidationError("input must be a civilization directory or its manifest.json")
    if not manifest_path.is_file() or manifest_path.is_symlink():
        raise ValidationError(f"manifest.json not found or is a symlink in {directory}")
    if manifest_path.stat().st_size > MAX_MANIFEST_BYTES:
        raise ValidationError(f"manifest.json exceeds {MAX_MANIFEST_BYTES} bytes")
    manifest_raw = manifest_path.read_bytes()
    manifest = _read_json_object(manifest_raw, "manifest.json")
    civilization_id = manifest.get("id")
    if not isinstance(civilization_id, str) or not CIV_ID_RE.fullmatch(civilization_id):
        raise ValidationError("manifest id is missing or unsafe")
    packages = manifest.get("packages")
    if not isinstance(packages, list) or not all(isinstance(name, str) for name in packages):
        raise ValidationError("manifest packages must be an array of filenames")
    if len(packages) != len(set(packages)):
        raise ValidationError("manifest contains duplicate package names")
    package_count = manifest.get("package_count")
    if package_count is not None and (type(package_count) is not int or package_count != len(packages)):
        raise ValidationError("manifest package_count does not match packages array")

    package_raw: dict[str, bytes] = {}
    package_docs: dict[str, dict[str, Any]] = {}
    package_paths: dict[str, Path] = {}
    blocks: dict[tuple[int, int, int], Block] = {}
    hashes = {"manifest.json": sha256_bytes(manifest_raw)}
    for name in packages:
        if not PACKAGE_RE.fullmatch(name):
            raise ValidationError(f"unsafe package filename: {name!r}")
        package_path = _safe_file(directory, name)
        if not package_path.is_file():
            raise ValidationError(f"listed package is missing: {name}")
        if package_path.stat().st_size > MAX_PACKAGE_BYTES:
            raise ValidationError(f"package {name} exceeds {MAX_PACKAGE_BYTES} bytes")
        raw = package_path.read_bytes()
        doc = _read_json_object(raw, name)
        entries = doc.get("blocks")
        if not isinstance(entries, list):
            raise ValidationError(f"package {name} must contain a blocks array")
        if len(entries) > max_package_blocks:
            raise ValidationError(f"package {name} has {len(entries)} blocks; limit is {max_package_blocks}")
        package_raw[name] = raw
        package_docs[name] = doc
        package_paths[name] = package_path
        hashes[name] = sha256_bytes(raw)
        for index, entry in enumerate(entries):
            if not isinstance(entry, dict):
                raise ValidationError(f"{name} block {index}: entry must be an object")
            position = entry.get("p")
            state = entry.get("s")
            if (not isinstance(position, list) or len(position) != 3
                    or any(type(value) is not int for value in position)
                    or any(value < -(2**31) or value > 2**31 - 1 for value in position)):
                raise ValidationError(f"{name} block {index}: p must be three signed 32-bit integers")
            if not isinstance(state, str) or not STATE_RE.fullmatch(state):
                raise ValidationError(f"{name} block {index}: invalid block state {state!r}")
            pos = (position[0], position[1], position[2])
            if pos in blocks:
                other = blocks[pos]
                raise ValidationError(
                    f"duplicate block position {pos} in {other.package}[{other.index}] and {name}[{index}]"
                )
            blocks[pos] = Block(pos, state, name, index)
            if len(blocks) > max_total_blocks:
                raise ValidationError(f"total block count exceeds limit {max_total_blocks}")

    declared = manifest.get("total_non_air_blocks")
    if declared is not None:
        if type(declared) is not int or declared < 0:
            raise ValidationError("manifest total_non_air_blocks must be a non-negative integer")
        if declared != len(blocks):
            raise ValidationError(
                f"manifest total_non_air_blocks={declared} but packages contain {len(blocks)} records"
            )
    dataset = Dataset(directory, manifest_path, manifest_raw, manifest, package_raw,
                      package_docs, package_paths, blocks, hashes)
    _verify_inputs_unchanged(dataset)
    return dataset


def _verify_inputs_unchanged(dataset: Dataset) -> None:
    paths = {"manifest.json": dataset.manifest_path, **dataset.package_paths}
    for name, path in paths.items():
        try:
            current = sha256_bytes(path.read_bytes())
        except OSError as exc:
            raise ValidationError(f"stale_plan: could not re-read {name}: {exc}") from exc
        if current != dataset.input_hashes[name]:
            raise ValidationError(f"stale_plan: {name} changed during validation; run dry-run again")


def _neighbors26(pos: tuple[int, int, int]) -> Iterable[tuple[int, int, int]]:
    x, y, z = pos
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for dz in (-1, 0, 1):
                if dx or dy or dz:
                    yield (x + dx, y + dy, z + dz)


def structural_components(dataset: Dataset, min_component_blocks: int) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    structural = {pos for pos, block in dataset.blocks.items() if not is_air(block.state) and not is_natural(block.state)}
    unseen = set(structural)
    components: list[dict[str, Any]] = []
    ignored: list[dict[str, Any]] = []
    while unseen:
        start = min(unseen)
        unseen.remove(start)
        queue = deque([start])
        members = [start]
        while queue:
            current = queue.popleft()
            for neighbor in _neighbors26(current):
                if neighbor in unseen:
                    unseen.remove(neighbor)
                    queue.append(neighbor)
                    members.append(neighbor)
        members.sort()
        if len(members) < min_component_blocks:
            ignored.append({"block_count": len(members), "sample_position": list(members[0]), "reason": "component_below_minimum"})
            continue
        digest_input = ";".join(f"{x},{y},{z}" for x, y, z in members).encode()
        component_id = "cmp-" + hashlib.sha256(digest_input).hexdigest()[:12]
        columns: dict[tuple[int, int], int] = {}
        for x, y, z in members:
            key = (x, z)
            columns[key] = min(columns.get(key, y), y)
        cluster_bottom = min(y for _, y, _ in members)
        components.append({
            "id": component_id,
            "positions": members,
            "block_count": len(members),
            "columns": columns,
            "cluster_bottom_y": cluster_bottom,
            "provisional": True,
        })
    components.sort(key=lambda component: component["id"])
    return components, ignored


def _dirt_runs(column: dict[int, Block], construction_bottom: int) -> list[dict[str, int]]:
    ys = sorted((y for y, block in column.items()
                 if y < construction_bottom and state_base(block.state) == "minecraft:dirt"), reverse=True)
    runs: list[list[int]] = []
    for y in ys:
        if not runs or y != runs[-1][-1] - 1:
            runs.append([y])
        else:
            runs[-1].append(y)
    result = []
    for run in runs:
        top, bottom = run[0], run[-1]
        result.append({"top_y": top, "bottom_y": bottom, "length": len(run)})
    return result


def _candidate_id(component_id: str, x: int, z: int, confidence: str,
                  pad_bottom_y: int, run_top_y: int) -> str:
    payload = f"{component_id}|{x}|{z}|{confidence}|{pad_bottom_y}|{run_top_y}".encode()
    return "cand-" + hashlib.sha256(payload).hexdigest()[:16]


def _cut_below_pad(dataset: Dataset, x: int, z: int, pad_bottom_y: int,
                    column: dict[int, Block]) -> tuple[list[Block], str | None, list[Block]]:
    lower = [block for y, block in column.items() if y < pad_bottom_y]
    lower.sort(key=lambda block: block.pos[1], reverse=True)
    removable: list[Block] = []
    protected: list[Block] = []
    for block in lower:
        if is_unknown_namespace(block.state):
            protected.append(block)
            return removable, "unknown_state_below_pad", protected
        if not is_natural(block.state):
            protected.append(block)
            return removable, "structure_below_pad", protected
        removable.append(block)
    return removable, None, protected


def analyze(dataset: Dataset, *, min_column_confidence: str = "high",
            min_plane_coverage: float = 0.0, contact_tolerance: int = 2,
            min_component_blocks: int = 4) -> dict[str, Any]:
    components, ignored_components = structural_components(dataset, min_component_blocks)
    blocks_by_column: dict[tuple[int, int], dict[int, Block]] = defaultdict(dict)
    for block in dataset.blocks.values():
        x, y, z = block.pos
        blocks_by_column[(x, z)][y] = block

    component_reports: list[dict[str, Any]] = []
    candidates: list[dict[str, Any]] = []
    diagnostics: list[dict[str, Any]] = []
    for component in components:
        comp_id = component["id"]
        columns: dict[tuple[int, int], int] = component["columns"]
        cluster_bottom = component["cluster_bottom_y"]
        # A conservative provisional contact footprint: projected columns whose
        # lowest structural block is close to the component's lowest structural Y.
        footprint = sorted((xz for xz, bottom in columns.items()
                            if bottom <= cluster_bottom + contact_tolerance))
        if not footprint:
            footprint = sorted(columns)
        per_component_candidates: list[dict[str, Any]] = []
        high_columns: set[tuple[int, int]] = set()
        for x, z in footprint:
            bottom = columns[(x, z)]
            column = blocks_by_column.get((x, z), {})
            runs = _dirt_runs(column, bottom)
            high_runs: set[tuple[int, int]] = set()
            for run in runs:
                grass_y = run["top_y"] + 1
                grass = column.get(grass_y)
                if (run["length"] >= 3 and grass is not None
                        and state_base(grass.state) == "minecraft:grass_block"
                        and grass_y < bottom):
                    high_runs.add((run["top_y"], run["bottom_y"]))
                    high_columns.add((x, z))
                    pad_top = grass_y - 1
                    pad_bottom = grass_y - 3
                    removals, blocked_reason, protected = _cut_below_pad(dataset, x, z, pad_bottom, column)
                    candidate = {
                        "candidate_id": _candidate_id(comp_id, x, z, "high", pad_bottom, run["top_y"]),
                        "component_id": comp_id,
                        "column": [x, z],
                        "confidence": "high",
                        "reason": "grass_over_three_dirt_layers",
                        "anchor_gy": grass_y,
                        "run_id": f"run-{x}-{z}-{run['top_y']}-{run['bottom_y']}",
                        "run_top_y": run["top_y"],
                        "run_bottom_y": run["bottom_y"],
                        "construction_bottom_y": bottom,
                        "pad_top_y": pad_top,
                        "pad_bottom_y": pad_bottom,
                        "cut_from_y": pad_bottom - 1,
                        "provisional_boundary": True,
                        "removals": [block.report() for block in removals],
                        "protected_below_pad": [block.report() for block in protected],
                        "blocked_reason": blocked_reason,
                        "overlap_with": [],
                        "eligible_by_threshold": False,
                    }
                    per_component_candidates.append(candidate)

            for run in runs:
                run_key = (run["top_y"], run["bottom_y"])
                if run_key in high_runs:
                    continue
                grass_y = run["top_y"] + 1
                grass = column.get(grass_y)
                if (grass is not None and state_base(grass.state) == "minecraft:grass_block"
                        and grass_y < bottom):
                    diagnostics.append({
                        "component_id": comp_id, "column": [x, z],
                        "confidence": "low", "reason": "grass_over_fewer_than_three_dirt_layers",
                        "run_top_y": run["top_y"], "run_bottom_y": run["bottom_y"],
                        "provisional": True,
                    })
                    continue
                if run["length"] < 2:
                    diagnostics.append({
                        "component_id": comp_id, "column": [x, z],
                        "confidence": "low", "reason": "thin_soil_run",
                        "run_top_y": run["top_y"], "run_bottom_y": run["bottom_y"],
                        "provisional": True,
                    })
                    continue
                keep_count = min(3, run["length"])
                pad_top = run["top_y"]
                pad_bottom = pad_top - keep_count + 1
                removals, blocked_reason, protected = _cut_below_pad(dataset, x, z, pad_bottom, column)
                candidate = {
                    "candidate_id": _candidate_id(comp_id, x, z, "medium", pad_bottom, run["top_y"]),
                    "component_id": comp_id,
                    "column": [x, z],
                    "confidence": "medium",
                    "reason": "no_grass_confirmation",
                    "anchor_gy": None,
                    "run_id": f"run-{x}-{z}-{run['top_y']}-{run['bottom_y']}",
                    "run_top_y": run["top_y"],
                    "run_bottom_y": run["bottom_y"],
                    "construction_bottom_y": bottom,
                    "pad_top_y": pad_top,
                    "pad_bottom_y": pad_bottom,
                    "cut_from_y": pad_bottom - 1,
                    "provisional_boundary": True,
                    "removals": [block.report() for block in removals],
                    "protected_below_pad": [block.report() for block in protected],
                    "blocked_reason": blocked_reason,
                    "overlap_with": [],
                    "eligible_by_threshold": False,
                }
                per_component_candidates.append(candidate)

            if not runs:
                below = [block for y, block in column.items() if y < bottom and is_natural(block.state)]
                diagnostics.append({
                    "component_id": comp_id, "column": [x, z],
                    "confidence": "low", "reason": "no_dirt_run" if below else "no_terrain_profile",
                    "natural_blocks_below": [block.report() for block in sorted(below, key=lambda b: b.pos[1], reverse=True)],
                    "provisional": True,
                })

        coverage = len(high_columns) / len(footprint) if footprint else 0.0
        component_report = {
            "component_id": comp_id,
            "structural_block_count": component["block_count"],
            "cluster_bottom_y": cluster_bottom,
            "projection_column_count": len(columns),
            "contact_footprint": [[x, z] for x, z in footprint],
            "contact_tolerance": contact_tolerance,
            "plane_coverage": round(coverage, 6),
            "high_columns": [[x, z] for x, z in sorted(high_columns)],
            "candidate_ids": [candidate["candidate_id"] for candidate in per_component_candidates],
            "provisional": True,
        }
        component_reports.append(component_report)
        for candidate in per_component_candidates:
            candidate["plane_coverage"] = component_report["plane_coverage"]
            candidate["plane_coverage_sufficient"] = coverage >= min_plane_coverage
            candidate["confidence_threshold_met"] = (
                CONFIDENCE_RANK[candidate["confidence"]] >= CONFIDENCE_RANK[min_column_confidence]
            )
            candidate["eligible_by_threshold"] = (
                candidate["confidence_threshold_met"]
                and candidate["plane_coverage_sufficient"]
                and candidate["blocked_reason"] is None
                and bool(candidate["removals"])
            )
            candidates.append(candidate)

    # A candidate conflicts both with another candidate's proposed removals and
    # with another profile's retained soil pad. Report conflicts; never choose.
    removal_positions = {
        candidate["candidate_id"]: {tuple(entry["p"]) for entry in candidate["removals"]}
        for candidate in candidates
    }
    pad_positions = {
        candidate["candidate_id"]: {
            (candidate["column"][0], y, candidate["column"][1])
            for y in range(candidate["pad_bottom_y"], candidate["pad_top_y"] + 1)
        }
        for candidate in candidates
    }
    for i, candidate in enumerate(candidates):
        own_id = candidate["candidate_id"]
        own_removed = removal_positions[own_id]
        overlaps: set[str] = set()
        for other in candidates:
            other_id = other["candidate_id"]
            if other_id == own_id:
                continue
            if own_removed & removal_positions[other_id] or own_removed & pad_positions[other_id]:
                overlaps.add(other_id)
        candidate["overlap_with"] = sorted(overlaps)
        if overlaps:
            candidate["overlap_requires_selection"] = True
        else:
            candidate["overlap_requires_selection"] = False

    # Diagnostics for modded/unknown namespaces are intentionally never candidates.
    unknown_states: dict[str, list[dict[str, Any]]] = defaultdict(list)
    liquid_entries: list[dict[str, Any]] = []
    ore_entries: list[dict[str, Any]] = []
    for block in dataset.blocks.values():
        if is_unknown_namespace(block.state):
            unknown_states[state_base(block.state)].append(block.report())
        if is_liquid(block.state):
            liquid_entries.append(block.report())
        if state_base(block.state).startswith("minecraft:") and state_base(block.state).endswith("_ore"):
            ore_entries.append(block.report())

    # Include all candidates in the plan fingerprint, not only those currently
    # eligible for application; applying always binds to one complete analysis.
    candidates.sort(key=lambda item: item["candidate_id"])
    diagnostics.sort(key=lambda item: (item.get("component_id", ""), item.get("column", []), item.get("reason", "")))
    component_reports.sort(key=lambda item: item["component_id"])
    return {
        "tool_version": TOOL_VERSION,
        "algorithm_version": ALGORITHM_VERSION,
        "civilization_id": dataset.civilization_id,
        "directory": str(dataset.directory),
        "input_hashes": dict(sorted(dataset.input_hashes.items())),
        "manifest_block_count": len(dataset.blocks),
        "components": component_reports,
        "ignored_components": ignored_components,
        "candidates": candidates,
        "diagnostics": diagnostics,
        "liquids": sorted(liquid_entries, key=lambda entry: (entry["p"], entry["package"])),
        "ores": sorted(ore_entries, key=lambda entry: (entry["p"], entry["package"])),
        "unknown_states": {key: sorted(value, key=lambda entry: (entry["p"], entry["package"]))
                           for key, value in sorted(unknown_states.items())},
        "parameters": {
            "min_column_confidence": min_column_confidence,
            "min_plane_coverage": min_plane_coverage,
            "contact_tolerance": contact_tolerance,
            "min_component_blocks": min_component_blocks,
        },
        "provisional": True,
        "warnings": [
            "All inferred components, footprints, and construction bottoms are provisional until calibrated against real schematics.",
            "Dry-run is the default. Unknown namespaces are never removable candidates.",
            "Removing records changes only the package data; this tool never edits a Minecraft world.",
        ],
    }


def _select_candidates(report: dict[str, Any], candidate_ids: list[str] | None) -> list[dict[str, Any]]:
    if candidate_ids:
        if len(candidate_ids) != len(set(candidate_ids)):
            raise ValidationError("--candidate-id was repeated with a duplicate ID")
        known = {candidate["candidate_id"] for candidate in report["candidates"]}
        missing = sorted(set(candidate_ids) - known)
        if missing:
            raise ValidationError("unknown candidate id(s): " + ", ".join(missing))
        selected_ids = set(candidate_ids)
        return [candidate for candidate in report["candidates"]
                if candidate["candidate_id"] in selected_ids and candidate["eligible_by_threshold"]]
    return [candidate for candidate in report["candidates"] if candidate["eligible_by_threshold"]]


def _plan_id(report: dict[str, Any], selected: list[dict[str, Any]], candidate_filter: list[str] | None) -> str:
    payload = {
        "tool_version": report["tool_version"],
        "algorithm_version": report["algorithm_version"],
        "input_hashes": report["input_hashes"],
        "parameters": report["parameters"],
        "candidate_filter": sorted(candidate_filter or []),
        "candidates": [
            {"id": candidate["candidate_id"],
             "pad": [candidate["pad_top_y"], candidate["pad_bottom_y"]],
             "removals": sorted((entry["package"], tuple(entry["p"]), entry["s"])
                                 for entry in candidate["removals"])}
            for candidate in report["candidates"]
        ],
        "selected_candidate_ids": sorted(candidate["candidate_id"] for candidate in selected),
    }
    canonical = json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    return hashlib.sha256(canonical).hexdigest()


def _removed_indices(selected: list[dict[str, Any]]) -> dict[str, set[int]]:
    removed: dict[str, set[int]] = defaultdict(set)
    seen: dict[tuple[int, int, int], tuple[str, str]] = {}
    for candidate in selected:
        for entry in candidate["removals"]:
            pos = tuple(entry["p"])
            current = (entry["package"], entry["state"] if "state" in entry else entry["s"])
            previous = seen.get(pos)
            if previous is not None:
                raise ValidationError(f"selected candidates overlap at {pos}; select one candidate explicitly")
            seen[pos] = current
            removed[entry["package"]].add(entry["index"])
    return removed


def _serialize_json(value: Any) -> bytes:
    return (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def _write_fsynced(path: Path, data: bytes, mode: int | None = None) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("xb") as stream:
        stream.write(data)
        stream.flush()
        os.fsync(stream.fileno())
    if mode is not None:
        path.chmod(mode)


def _validate_updated(manifest: dict[str, Any], package_docs: dict[str, dict[str, Any]]) -> int:
    names = manifest.get("packages")
    if not isinstance(names, list) or len(names) != len(set(names)):
        raise ValidationError("staged manifest package list is invalid")
    total = 0
    seen: set[tuple[int, int, int]] = set()
    for name in names:
        if name not in package_docs:
            raise ValidationError(f"staged manifest references missing package {name}")
        blocks = package_docs[name].get("blocks")
        if not isinstance(blocks, list):
            raise ValidationError(f"staged package {name} has no blocks array")
        for index, entry in enumerate(blocks):
            if not isinstance(entry, dict) or not isinstance(entry.get("p"), list) or len(entry["p"]) != 3:
                raise ValidationError(f"staged package {name}[{index}] has invalid position")
            if any(type(value) is not int for value in entry["p"]):
                raise ValidationError(f"staged package {name}[{index}] has non-integer position")
            if not isinstance(entry.get("s"), str) or not STATE_RE.fullmatch(entry["s"]):
                raise ValidationError(f"staged package {name}[{index}] has invalid state")
            pos = tuple(entry["p"])
            if pos in seen:
                raise ValidationError(f"staged packages contain duplicate position {pos}")
            seen.add(pos)
            total += 1
    if "total_non_air_blocks" in manifest:
        if manifest["total_non_air_blocks"] != total:
            raise ValidationError("staged manifest total_non_air_blocks does not match packages")
    if "package_count" in manifest and manifest["package_count"] != len(names):
        raise ValidationError("staged manifest package_count does not match packages")
    return total


def apply_plan(dataset: Dataset, report: dict[str, Any], selected: list[dict[str, Any]]) -> dict[str, Any]:
    if not selected:
        raise ValidationError("no eligible removals selected; nothing to apply")
    indices = _removed_indices(selected)
    updated_packages = {name: json.loads(json.dumps(doc)) for name, doc in dataset.package_docs.items()}
    removed_by_package: dict[str, int] = {}
    for name, remove_set in indices.items():
        original = updated_packages[name]["blocks"]
        updated_packages[name]["blocks"] = [entry for index, entry in enumerate(original) if index not in remove_set]
        removed_by_package[name] = len(remove_set)

    updated_manifest = json.loads(json.dumps(dataset.manifest))
    total_after = sum(len(doc["blocks"]) for doc in updated_packages.values())
    if "total_non_air_blocks" in updated_manifest:
        updated_manifest["total_non_air_blocks"] = total_after
    if "package_count" in updated_manifest:
        updated_manifest["package_count"] = len(updated_manifest.get("packages", []))
    if "material_summary" in updated_manifest:
        summary: Counter[str] = Counter()
        for doc in updated_packages.values():
            for entry in doc["blocks"]:
                summary[state_base(entry["s"])] += 1
        updated_manifest["material_summary"] = dict(sorted(summary.items()))

    total_checked = _validate_updated(updated_manifest, updated_packages)
    if total_checked != total_after:
        raise ValidationError("staged total count mismatch")

    # Verify every selected coordinate is absent from the staged files.
    removed_positions = {tuple(entry["p"]) for candidate in selected for entry in candidate["removals"]}
    staged_positions = {
        tuple(entry["p"])
        for doc in updated_packages.values()
        for entry in doc["blocks"]
    }
    if removed_positions & staged_positions:
        raise ValidationError("staged result still contains candidate removal coordinates")

    timestamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
    plan_id = report["plan_id"]
    backup_root = dataset.directory / ".backup"
    if backup_root.is_symlink():
        raise ValidationError("backup directory must not be a symlink")
    _verify_inputs_unchanged(dataset)
    backup_dir = backup_root / f"{timestamp}-{plan_id[:12]}"
    if backup_dir.exists():
        raise ValidationError(f"backup directory already exists: {backup_dir}")
    backup_dir.mkdir(parents=True, exist_ok=False)
    changed_names = sorted(set(indices) | {"manifest.json"})
    original_paths = {"manifest.json": dataset.manifest_path, **dataset.package_paths}
    original_raw = {"manifest.json": dataset.manifest_raw, **dataset.package_raw}
    output_bytes: dict[str, bytes] = {"manifest.json": _serialize_json(updated_manifest)}
    for name in indices:
        output_bytes[name] = _serialize_json(updated_packages[name])
    before_modes = {name: stat.S_IMODE(original_paths[name].stat().st_mode) for name in changed_names}
    after_hashes = {name: sha256_bytes(output_bytes[name]) for name in changed_names}
    before_hashes = {name: sha256_bytes(original_raw[name]) for name in changed_names}
    apply_log = {
        "tool_version": TOOL_VERSION,
        "algorithm_version": ALGORITHM_VERSION,
        "timestamp_utc": timestamp,
        "plan_id": plan_id,
        "civilization_id": dataset.civilization_id,
        "selected_candidate_ids": sorted(candidate["candidate_id"] for candidate in selected),
        "removed_records": sum(removed_by_package.values()),
        "removed_by_package": dict(sorted(removed_by_package.items())),
        "total_non_air_blocks_before": len(dataset.blocks),
        "total_non_air_blocks_after": total_after,
        "before_sha256": before_hashes,
        "after_sha256": after_hashes,
        "backup_directory": str(backup_dir),
    }
    stage_dir = Path(tempfile.mkdtemp(prefix=".validator-txn-", dir=dataset.directory))
    replaced: list[str] = []
    try:
        # Save recoverable pre-images before touching any live file.
        for name in changed_names:
            _write_fsynced(backup_dir / name, original_raw[name], before_modes[name])
            stage_file = stage_dir / name
            _write_fsynced(stage_file, output_bytes[name], before_modes[name])
        # Validate staged JSON and package aggregates before the first replacement.
        staged_manifest = _read_json_object((stage_dir / "manifest.json").read_bytes(), "staged manifest")
        staged_docs = dict(updated_packages)
        for name in indices:
            staged_docs[name] = _read_json_object((stage_dir / name).read_bytes(), f"staged {name}")
        _validate_updated(staged_manifest, staged_docs)
        _verify_inputs_unchanged(dataset)
        # Replace packages first and manifest last. If any step fails, restore every
        # already replaced file from its pre-image; backups remain available either way.
        ordered = sorted(indices) + ["manifest.json"]
        for name in ordered:
            os.replace(stage_dir / name, original_paths[name])
            replaced.append(name)
        _write_fsynced(backup_dir / "apply_log.json", _serialize_json(apply_log))
    except Exception as exc:
        restore_errors: list[str] = []
        for name in reversed(replaced):
            try:
                restore_temp = stage_dir / f"restore-{name}"
                _write_fsynced(restore_temp, (backup_dir / name).read_bytes(), before_modes[name])
                os.replace(restore_temp, original_paths[name])
            except Exception as restore_exc:  # keep backup path visible for manual recovery
                restore_errors.append(f"{name}: {restore_exc}")
        detail = f"transaction failed and was rolled back: {exc}"
        if restore_errors:
            detail += f"; RESTORE ERRORS: {restore_errors}; originals are in {backup_dir}"
        raise ValidationError(detail) from exc
    finally:
        shutil.rmtree(stage_dir, ignore_errors=True)
    return {**apply_log, "status": "applied"}


def make_plan(dataset: Dataset, args: argparse.Namespace) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    report = analyze(
        dataset,
        min_column_confidence=args.min_column_confidence,
        min_plane_coverage=args.min_plane_coverage,
        contact_tolerance=args.contact_tolerance,
        min_component_blocks=args.min_component_blocks,
    )
    selected = _select_candidates(report, args.candidate_id)
    report["selected_candidate_ids"] = sorted(candidate["candidate_id"] for candidate in selected)
    report["plan_id"] = _plan_id(report, selected, args.candidate_id)
    return report, selected


def _format_text(report: dict[str, Any], selected: list[dict[str, Any]]) -> str:
    lines = [
        f"Civilization: {report['civilization_id']}",
        f"Blocks checked: {report['manifest_block_count']}",
        f"Structural components: {len(report['components'])} (provisional)",
        f"Candidates: {len(report['candidates'])}; eligible under current filters: {len(selected)}",
        f"Plan ID: {report['plan_id']}",
        "Mode: dry-run (no files changed)" if not report.get("applied") else "Mode: applied",
    ]
    for component in report["components"]:
        lines.append(
            f"  {component['component_id']}: structural={component['structural_block_count']}, "
            f"contact-columns={len(component['contact_footprint'])}, "
            f"bottomY={component['cluster_bottom_y']}, plane={component['plane_coverage']:.3f}"
        )
    for candidate in report["candidates"]:
        marks = []
        if candidate["candidate_id"] in report["selected_candidate_ids"]:
            marks.append("selected")
        if candidate.get("blocked_reason"):
            marks.append(candidate["blocked_reason"])
        if candidate.get("overlap_with"):
            marks.append("overlap")
        if not candidate["removals"]:
            marks.append("no-removals")
        lines.append(
            f"  {candidate['candidate_id']} {candidate['confidence']} {candidate['reason']} "
            f"column={candidate['column']} pad={candidate['pad_top_y']}..{candidate['pad_bottom_y']} "
            f"remove={len(candidate['removals'])} [{', '.join(marks)}]"
        )
        for entry in candidate["removals"]:
            lines.append(f"    REMOVE {entry['package']} {entry['p']} {entry['s']}")
    if report["ignored_components"]:
        lines.append(f"Ignored tiny structural components: {len(report['ignored_components'])}")
    if report["liquids"]:
        lines.append(f"Liquid records (review separately): {len(report['liquids'])}")
    if report["ores"]:
        lines.append(f"Ore records (review separately): {len(report['ores'])}")
    if report["unknown_states"]:
        lines.append(f"Unknown/modded states (never removable): {sum(map(len, report['unknown_states'].values()))}")
    return "\n".join(lines)


def _write_report(path: Path | None, report: dict[str, Any], dataset: Dataset) -> None:
    if path is None:
        return
    target = path.expanduser().absolute()
    if target.is_symlink():
        raise ValidationError("report path must not be a symlink")
    protected = {dataset.manifest_path.resolve(), *(p.resolve() for p in dataset.package_paths.values())}
    if target.resolve() in protected:
        raise ValidationError("report path must not overwrite manifest.json or a package")
    target.parent.mkdir(parents=True, exist_ok=True)
    fd, temp_name = tempfile.mkstemp(prefix=f".{target.name}.", suffix=".tmp", dir=target.parent)
    try:
        with os.fdopen(fd, "wb") as handle:
            handle.write(_serialize_json(report))
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(temp_name, target)
    finally:
        try:
            os.unlink(temp_name)
        except FileNotFoundError:
            pass


def _make_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("civilization", type=Path, help="civilization directory or path to manifest.json")
    parser.add_argument("--report", type=Path, help="write the full JSON report (including exact candidate coordinates)")
    parser.add_argument("--min-column-confidence", choices=("high", "medium", "low"), default="high")
    parser.add_argument("--min-plane-coverage", type=float, default=0.0)
    parser.add_argument("--contact-tolerance", type=int, default=2)
    parser.add_argument("--min-component-blocks", type=int, default=4)
    parser.add_argument("--max-package-blocks", type=int, default=DEFAULT_MAX_PACKAGE_BLOCKS)
    parser.add_argument("--max-total-blocks", type=int, default=DEFAULT_MAX_TOTAL_BLOCKS)
    parser.add_argument("--candidate-id", action="append", help="limit the plan to an explicitly selected candidate; repeatable")
    parser.add_argument("--apply", action="store_true", help="apply the current plan; requires --confirm and --accept-provisional")
    parser.add_argument("--confirm", help="must exactly match the dry-run plan ID")
    parser.add_argument("--accept-provisional", action="store_true", help="explicitly acknowledge inferred geometry")
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = _make_parser()
    args = parser.parse_args(argv)
    if not 0.0 <= args.min_plane_coverage <= 1.0:
        parser.error("--min-plane-coverage must be between 0 and 1")
    if args.contact_tolerance < 0 or args.min_component_blocks < 1:
        parser.error("--contact-tolerance must be non-negative and --min-component-blocks must be positive")
    if args.max_package_blocks < 1 or args.max_total_blocks < 1:
        parser.error("block limits must be positive")
    if args.confirm and not args.apply:
        parser.error("--confirm is only valid with --apply")
    if args.apply and not args.confirm:
        parser.error("--apply requires --confirm=<plan_id> from a dry-run")
    if args.apply and not args.accept_provisional:
        parser.error("--apply requires --accept-provisional because inferred geometry is provisional")
    try:
        dataset = load_dataset(args.civilization, max_package_blocks=args.max_package_blocks,
                               max_total_blocks=args.max_total_blocks)
        report, selected = make_plan(dataset, args)
        if args.apply:
            if args.confirm != report["plan_id"]:
                raise ValidationError(
                    f"confirm_mismatch/stale_plan: expected current plan {report['plan_id']}; "
                    "re-run dry-run and inspect its diff"
                )
            if not selected:
                raise ValidationError("no eligible candidates for the selected filters; no files changed")
            ids = {candidate["candidate_id"] for candidate in selected}
            overlap_conflicts = [candidate for candidate in selected
                                 if any(other in ids for other in candidate.get("overlap_with", []))]
            requires_explicit_choice = any(candidate.get("overlap_with") for candidate in selected)
            if overlap_conflicts or (requires_explicit_choice and not args.candidate_id):
                raise ValidationError(
                    "selected candidates overlap; choose one explicitly with --candidate-id: "
                    + ", ".join(candidate["candidate_id"] for candidate in selected
                                 if candidate.get("overlap_with"))
                )
            # Write the inspected plan before mutating inputs. If the final report
            # update later fails, the dry-run plan remains available and the CLI
            # still reports the successful apply and backup location.
            _write_report(args.report, report, dataset)
            applied = apply_plan(dataset, report, selected)
            report["applied"] = applied
            if args.report:
                try:
                    _write_report(args.report, report, dataset)
                except (ValidationError, OSError) as exc:
                    print(f"WARNING: files were applied, but final report update failed: {exc}", file=sys.stderr)
        else:
            _write_report(args.report, report, dataset)
        print(_format_text(report, selected))
        if args.report:
            print(f"Full JSON report: {args.report.expanduser().resolve()}")
        if args.apply:
            print(f"Applied plan. Backup and apply log: {report['applied']['backup_directory']}")
        return 0
    except (ValidationError, OSError) as exc:
        print(f"VALIDATION REFUSED: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
