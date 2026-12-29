#!/usr/bin/env python3
"""Static regression harness for explicit NULL self-target attacks."""

from __future__ import annotations

import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "nullcannon-mod/src/main/java/dev/nullcannon/CannonSession.java"


def main() -> int:
    source = SOURCE.read_text(encoding="utf-8")
    checks = {
        "self-target state is enabled only for KILL":
            "ownerTargetEnabled = next == Order.KILL && target != null && target.getUUID().equals(ownerUuid);",
        "owner fallback is called from the active tick":
            "tickOwnerTargetCombat(server, now);",
        "owner fallback is restricted to explicit KILL":
            "order != Order.KILL || !ownerTargetEnabled || orderTargetUuid == null",
        "owner fallback uses real server-side melee damage":
            "target.hurtServer((ServerLevel) target.level(), soldier.damageSources().playerAttack(soldier), 1.0F);",
        "owner fallback excludes only ranged artillery":
            "bot.superDivision == SuperDivision.ARTILLERY",
        "owner fallback reaches civilization flyers":
            "soldier.distanceToSqr(target) > 9.0",
        "owner fallback requires line of sight":
            "!hasGeometricLineOfSight(soldier, target)",
        "owner fallback is rate-limited":
            "now - last < 10L",
    }
    failures = [name for name, needle in checks.items() if needle not in source]
    for name in checks:
        print(f"FAIL: {name}" if name in failures else f"PASS: {name}")
    if failures:
        print("REGRESSION FAIL: explicit owner attack fallback is incomplete", file=sys.stderr)
        return 1
    print("REGRESSION PASS: explicit owner attack can deal melee damage")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
