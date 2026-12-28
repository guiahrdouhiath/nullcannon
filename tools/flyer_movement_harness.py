#!/usr/bin/env python3
"""Static regression harness for the NULL flyer movement guard.

This harness intentionally fails on the current pre-fix source: the current
hasElytra() implementation accepts an elytra in any inventory slot, while
 tickFlyerCombat() injects vertical velocity.  After the production fix, the
same command should exit 0 and report that only the chest slot authorizes
custom flyer movement.

No Minecraft server or Java runtime is required.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "nullcannon-mod/src/main/java/dev/nullcannon/CannonSession.java"
DEFAULTS = ROOT / "nullcannon-mod/src/main/resources/nullcannon.default.json"


def extract_method(source: str, signature: str) -> str:
    start = source.find(signature)
    if start < 0:
        raise AssertionError(f"method not found: {signature}")
    brace = source.find("{", start)
    if brace < 0:
        raise AssertionError(f"method body not found: {signature}")
    depth = 0
    for index in range(brace, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[brace : index + 1]
    raise AssertionError(f"unterminated method: {signature}")


def load_flyer_commands() -> list[str]:
    data = json.loads(DEFAULTS.read_text(encoding="utf-8"))
    return data["commands"]["superFlyerEquip"]


def diagnose() -> list[str]:
    source = SOURCE.read_text(encoding="utf-8")
    has_elytra = extract_method(source, "private static boolean hasElytra(ServerPlayer player)")
    flyer_combat = extract_method(source, "private void tickFlyerCombat(")
    findings: list[str] = []

    # This is the desired policy: an inventory-only elytra must not authorize
    # direct velocity injection. The current implementation violates it when
    # it scans player.getInventory().
    if "getInventory()" in has_elytra or "inventory.getItem" in has_elytra:
        findings.append(
            "FAIL: hasElytra() accepts inventory-only elytra; only EquipmentSlot.CHEST may authorize flight"
        )
    else:
        findings.append("PASS: hasElytra() is chest-slot-only")

    guard = "!hasElytra(flyer)"
    velocity = "flyer.setDeltaMovement("  # direct custom movement injection
    guard_index = flyer_combat.find(guard)
    velocity_index = flyer_combat.find(velocity)
    if guard_index < 0:
        findings.append("FAIL: tickFlyerCombat() has no no-elytra guard")
    elif velocity_index < guard_index:
        findings.append("FAIL: velocity injection appears before the no-elytra guard")
    else:
        findings.append("PASS: direct velocity injection is after the no-elytra guard")

    if "bot.superDivision != SuperDivision.FLYER" not in flyer_combat:
        findings.append("FAIL: flyer division identity is not checked before movement")
    else:
        findings.append("PASS: flyer division identity is checked")

    flyer_commands = load_flyer_commands()
    if any("inventory.15" in command and "minecraft:elytra" in command for command in flyer_commands):
        findings.append(
            "INFO: default superFlyerEquip puts elytra in inventory.15 (reproduction fixture)"
        )
    if any("armor.chest" in command and "minecraft:elytra" in command for command in flyer_commands):
        findings.append("INFO: default superFlyerEquip also equips chest-slot elytra")
    else:
        findings.append("INFO: default superFlyerEquip has no chest-slot elytra command")

    # Ensure this harness stays attached to the actual custom-velocity path,
    # rather than passing merely because unrelated targeting code changed.
    if velocity_index < 0:
        findings.append("FAIL: direct flyer velocity injection was not found")
    return findings


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--expect-vulnerable",
        action="store_true",
        help="treat the current known vulnerability as the expected result (diagnostic mode)",
    )
    args = parser.parse_args()

    try:
        findings = diagnose()
    except (OSError, AssertionError, json.JSONDecodeError) as error:
        print(f"HARNESS ERROR: {error}", file=sys.stderr)
        return 2

    for finding in findings:
        print(finding)

    failures = [finding for finding in findings if finding.startswith("FAIL:")]
    if args.expect_vulnerable:
        vulnerable = any("inventory-only elytra" in finding for finding in failures)
        if vulnerable:
            print("DIAGNOSTIC PASS: current source reproduces the inventory-only flight bug")
            return 0
        print("DIAGNOSTIC FAIL: expected the inventory-only flight bug, but it was not found")
        return 1

    if failures:
        print("REGRESSION FAIL: flyer movement policy is not safe", file=sys.stderr)
        print("Run with --expect-vulnerable only to confirm the current bug fixture.", file=sys.stderr)
        return 1
    print("REGRESSION PASS: flyer movement policy is safe")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
