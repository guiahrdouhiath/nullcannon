# NULL Cannon 2.0.76

Adds target-specific support for Minecraft 26.3, 26.4 and 26.4.1. Install only the JAR matching the server version.

## Compatibility

| Minecraft | Fabric API used to build | VexBot minimum | Asset |
|---|---|---|---|
| 26.3 | 0.170.0+26.3 | 3.3.59+mc26.3 | `nullcannon-2.0.76-mc26.3.jar` |
| 26.4 | 0.169.4+26.4 | 3.3.55+mc26.4 | `nullcannon-2.0.76-mc26.4.jar` |
| 26.4.1 | 0.170.1+26.4.1 | 3.3.55+mc26.4 | `nullcannon-2.0.76-mc26.4.1.jar` |

All artifacts require Fabric Loader 0.20.1+ and Java 25+. The 26.4 targets use a version-specific adapter for the changed command argument, permission and execution APIs. The rest of the mod logic remains shared.

## AI Architect and stair-route correction

The multi-floor stair fix generates a separate physical transition between every adjacent pair of floors. Adjacent flights alternate between the two sides of the doorway to preserve headroom. Voxel-level BFS continues to verify that each room is physically reachable.

AI Architect supports six compositions, six roof forms and six styles. It retains the existing CivilizationExecutor and NULL-builder interaction pipeline. Validator behavior, Stage 1 functionality and the open foundation-support question are unchanged.

## Tests

Each target passed a clean Java 25 build and 21/21 JUnit tests. Each target also passed 26 Python unittests, `py_compile`, the flyer and owner-attack regression harnesses, the 7/7 movement-policy tests and `git diff --check`. The Stage 2 suite checks 18 composition/floor combinations, negative blocked-route cases, and voxel BFS. A separate targeted test verified documented seed examples 101, 202 and 303.

No live Minecraft or VexBot acceptance test was performed for 2.0.76. Static inspection of the VexBot target JARs is not a runtime test.
