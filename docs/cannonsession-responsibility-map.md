# CannonSession: карта ответственности и безопасный план извлечения

Дата фиксации: 2026-12-30. Это рабочая карта этапа 1 ТЗ; она не утверждает live-поведение без серверных логов.

## Границы и инварианты

`CannonManager` владеет реестром сессий и маршрутизацией внешних событий. `CannonSession` остаётся владельцем identity сессии, mutable runtime records и серверного tick-потока. Публичная граница сохраняется: `tick`, `finish`, `shutdown`, `transferOwner`, обработчики команд/урона/смерти, identity/phase accessors и loot-предикаты.

Фазы: `ARMED -> DROPPING -> SPAWNING -> ACTIVE -> FINISHING -> DONE`. Все операции над Minecraft entities, VexBot-командами, world state и mutable session maps выполняются в server thread. Очерёдность ACTIVE tick не переставляется: portal transit/queue, personal tasks, targeting, owner/specialized combat, hazard/movement/stuck recovery, retreat/bridge assist, destroy-everyone/food/idle/courier, control/completion.

Сохраняются owner/session identity, нейтральность и target policy, fake-player архитектура VexBot, staged cleanup, TeamMine restore, portal batch/transit bookkeeping, owned-boat cleanup и текущая Commander hysteresis: близкая позиция около 2.75 блоков, отдых при расстоянии <=3.0 и reaim после >4.5.

## Карта ответственности

| Зона | Текущая ответственность в CannonSession | Основное состояние | Внешние зависимости | Безопасная граница |
|---|---|---|---|---|
| Lifecycle/spawn | phase tick, rod/bobber, pearls, landing queue, spawn/equipment, role/division allocation | phase, pearls, spawnQueue, bots, spawnFailures | CannonManager, VexBot, Config, server | извлекать поздно; сначала оставить фасадом |
| Command entry | `/nullsay`, commander chat orders, order parsing, target selection and switch | order, orderTarget, formationPreset, target flags | CommanderChat, CommandRunner, Config, owner | после чистых policy helpers |
| Portals | ordering, site search, open pair, transit, queue, retries, deadline, shared reroute | portalQueue/transits, opened maps, cursors, protected cells | PortalRouteTarget/Layout/Progress, WorldUtil, CommandRunner | отдельный adapter с явным SessionContext |
| Mining | TeamMine jobs, claim/release, scan, restore main team, mine task transitions | claimedMineBlocks, personalTask, returnToMainTeamPending | VexBot reflection, MiningCatalog, Config | после portal/command contracts |
| Boats | log preparation, crafting, boat placement/mount/steering, row slots, owned cleanup | boat UUID/maps and prep timers | VexBot, inventory/world interaction, Config | отдельный owner-scoped controller |
| Targeting/combat | eligibility, neutral/hostile policy, target sync, owner target, melee/ranged/artillery/flyer | target maps, hostilePlayers, combat cooldowns | CannonManager events, CommandRunner, VexBot | после movement destination contract |
| Movement/formation | tracked leader heading, follow/formations/rejoin, goto bookkeeping, terrain route, sprint, stuck, rare recovery, bridge, retreat | goto maps, heading samples, recovery/retreat/stuck maps | MovementPolicy, RareSituationPolicy, WorldUtil, CommandRunner | сначала чистая geometry, затем stateful adapter |
| Survival/hazards | food/foraging, hazard evacuation, auto-retreat, safe footing | foodForaging, hazard/retreat maps, Bot flags | Config, WorldUtil, inventory | side-effect adapter после movement |
| Loot/courier | death loot records, courier delivery and expiry | deathLootByPlayer, delivery cargo | CannonManager, inventory/world | извлекать после stable task lifecycle |
| Cleanup | staged clear/teleport/kill/wipe, shutdown, owned boat cleanup | finish stage/timers, all runtime maps | CannonManager, VexBot, server | последним; владеет cancellation ordering |
| Civilization glue | anchor/build windows, civilization mode, construction coordination | civilizationAnchor, build timers, mode flags | CivilizationExecutor, Config | отдельный controller только после stage 1 |

## Direct dependency hazards

`Bot`, `PersonalTask`, `PortalOrder`, `PortalTransit`, loot records и enum-ы находятся в `CannonSessionData`/`CannonSession` и не должны становиться глобальным состоянием. Компоненты не должны напрямую вызывать друг друга циклически: предпочтительны чистые value/policy classes и узкие session-owned adapters. Только `CannonSession` должен координировать tick order и cleanup ownership на первом этапе.

## Порядок извлечения

1. Чистая геометрия и policy helpers без mutable session state.
2. Formation/movement destination calculations через узкий value contract; Commander hysteresis остаётся в фасаде до отдельной проверки.
3. Survival/hazard policy adapter с явным side-effect boundary.
4. Movement controller с единственным владельцем goto maps.
5. Combat/targeting, затем portals, mining, boats.
6. Loot/courier и cleanup последними.
7. Только после полной сборки и проверок этапа 1 — `architect` package и CivilizationController integration.

## Evidence and checks per stage

Статический результат и offline harness не являются live Minecraft verification. После каждого extraction обязательны `git diff --check`, Python tests/harnesses и Java 25 `./gradlew clean build --no-daemon`; отдельно фиксируются integration/build warnings и остающиеся live-runtime assumptions.
