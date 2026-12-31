# NULL Cannon Stage 1 checkpoint

Дата: 2026-12-30
Репозиторий: `/home/ubuntu/nullcannon`
Ветка: `main`

## Статус

Stage 1 завершён на уровне согласованного server-side рефакторинга и доступных offline/static проверок. `CannonSession` остаётся координатором server-thread tick, mutable session state, VexBot/world side effects и cleanup ownership; чистые policy/geometry helpers и узкий TeamMine adapter вынесены без передачи им session-owned mutable maps.

## Извлечённые компоненты

FormationGeometry, FormationController, MovementRouteController, MovementController, SurvivalController, CombatController, PortalController, MiningController, BoatController, TeamMineAdapter, DeathLootPolicy, CleanupPolicy.

Состояние и side effects, намеренно оставшиеся в `CannonSession`:

- lifecycle phases, spawn/equipment and army state;
- portal queue/transits/opened portal maps/shared reroute;
- TeamMine scan/claims/task lifecycle and team restore;
- boat preparation, crafting, placement, mounting, steering and owned cleanup;
- targeting/combat dispatch maps and cooldowns;
- goto/follow/stuck/retreat/hazard maps;
- food/foraging, bridge placement and per-bot counters;
- death loot records, delivery cargo, courier commands and item transfer;
- staged cleanup cancellation ordering and runtime map wipe.

## Финальный residual ownership audit

- Все 12 extracted source files существуют и непустые.
- В extracted helpers не обнаружено `Map`, `Set`, `ArrayDeque`, `portalQueue`, `portalTransits`, `deathLootByPlayer`, `deliveryCargo`, `botGotoPositions`, `claimedMineBlocks` или `bridgedCells` ownership.
- Все перечисленные mutable maps/sets подтверждены в `CannonSession`.
- ACTIVE tick order сохранён: portal -> personal -> targeting -> owner/specialized combat -> movement/recovery -> retreat/bridge -> destroy/food/idle/courier -> control/completion.
- Stage 2/AI Architect отсутствует.

## Финальный build/test цикл

- `git diff --check` — чисто.
- Java 25 `./gradlew clean build --no-daemon` — `BUILD SUCCESSFUL`.
- Python unittest — 26/26 `OK`.
- `python3 -m py_compile tools/*.py` — успешно.
- `tools/flyer_movement_harness.py` — regression pass.
- `tools/owner_attack_harness.py` — regression pass.
- `tools/__pycache__` удалён.
- Артефакт сборки: `nullcannon-2.0.74.jar`; исправленная публикация Stage 1 выполняется отдельным релизом `v2.0.74`, не затрагивая исторический `v2.0.73`.

## Ограничения и следующие действия

Offline/static проверки не заменяют live Minecraft/VexBot server test. Live-runtime claims требуют серверных логов и команд. Stage 2 AI Architect можно начинать только отдельным следующим этапом; commit/push/release по-прежнему не выполнялись и требуют отдельного явного запроса.
