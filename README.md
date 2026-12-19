# NULL Cannon

A fully **server-side** Minecraft Java Fabric mod for **Minecraft 26.3** that adds an orbital ender-pearl cannon and turns every landing pearl into a VexBot **NULL soldier** (netherite gear, totem of undying, combat buffs) that hunts only eligible visible players, never its owner or another session soldier.

Because everything happens on the server with plain vanilla items, sounds and particles, **Bedrock players join through Geyser + Hydraulic without installing anything**, and Java players do not need the mod either.

* Minecraft 26.3, Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3, Java 25
* Requires **VexBot 3.3.29+mc26.3** (bots are managed through VexBot's own server commands, no fake players are written by this mod)
* Server environment only (`"environment": "server"`), MIT license. Copyright (c) 2026 `al_cull`; everyone may use, modify, copy, publish and distribute the code under the MIT terms in `LICENSE`.

---

## English

### How it works

1. An operator runs `/nullcannon` (or `/nullcannon give`). The mod stores the operator's UUID and gives them two marked vanilla items: a **one-shot fishing rod** (`minecraft:fishing_rod`, damage 63 = 1/64 durability left) and a **control totem** (`minecraft:totem_of_undying`). Both carry a unique mark in `minecraft:custom_data`.
2. The operator casts the rod. The mod remembers the bobber (cast and reel are detected on the server tick, which works for Java and Bedrock alike). When the bobber is reeled in, lands or is replaced, the cannon fires at the bobber position.
3. A radial fan of **25 ender pearls** (1 in `/nullcannon test`) is created on a single launch point directly above the target at `Y + 50`, tracked by UUID every server tick. From that common point the pearls fan outward and downward in separate radial directions toward a **35-block radius** landing circle (70-block diameter); they do not start from a large orbital ring.
4. At every landing the mod runs VexBot's `vexbot spawn` for one soldier with an ordinary canonical scrambled NULL name from the Minor Characters: NULL list, for example `0234jkska029kz` or `SPF2UroSG`, then adds it to a VexBot team, gives it full enchanted netherite armor, an enchanted netherite sword, a totem, buffs and **128 cobblestone blocks** for building.
5. The team is set to `targets mode specific` with the owner on its roster. By default, `neutralUntilAttacked` makes NULL ignore players until one damages the commander or a soldier. When a target enters the server-side visibility filter, the mod repeatedly calls `vexbot goto <bot> <x> <y> <z>` with its current coordinates every 10 ticks and assigns `vexbot attack <bot> <target>`. VexBot has several complementary ways to close distance: its VexNav pathfinding (ON by default) routes around ordinary obstacles; team `placeblocksmoving` enables sprint-jump block placement on long approaches; `buildup` with `buildupminheight 1` lets a bot tower toward an elevated target. The mod supplies the cobblestone these building modes consume. It also assigns the team the VexBot `aggressive` playstyle once all soldiers have joined. The sword-PvP controller is driven by the equipped sword and assigned attack target; VexBot 3.3.29 has no separate `pvp on` toggle for this mode.
6. Every 10 ticks the mod synchronizes only online players in the bot's loaded area and within configurable `targetVisibilityRange` (70 blocks by default). Owners, session bots, spectators, eliminated players, players in other dimensions and unloaded/out-of-range players are excluded. VexBot's own confirmed `attackrange` remains at a 64-block maximum. The first target sync is performed as soon as an equipped soldier is available; the mod sets the VexBot global `autotarget`, `targetplayers` and `targetbots` settings during a session and restores them afterwards.
7. The session ends when every target player is dead (checked through the server death event, not by scanning entities), when the owner runs `/nullcannon stop`, when the owner loses the control totem, when the owner leaves the server, or on a configurable timeout. `/nullcannon test` ends after the target is destroyed, or after the configurable safety timeout (60 seconds by default).

### Cleanup (strict order)

1. Every session soldier: `clear` the whole inventory and gear, then delete whatever dropped on the ground.
2. Teleport every active soldier to the retreat point (`0, 300, 0` by default).
3. Immediately call VexBot's remove command for every soldier (`vexbot kill`).
4. Restore the VexBot global settings changed by the setup, wipe tracked pearls and the whole session state.
5. **Strictly last**: the owner tells himself `done` with `execute as <owner> run msg @s done`.

### Commands

| Command | Permission | What it does |
|---|---|---|
| `/nullcannon` or `/nullcannon give` | OP level 2 (gamemasters) | Gives the rod and the control totem, starts an armed session |
| `/nullcannon test` | OP level 2 | Same, but 1 pearl and 1 soldier; uses the real team targeting/movement/attack path and finishes after the target is destroyed or after the 60 s safety timeout; attack is reissued every sync cycle after the soldier is equipped; overlapping or adjacent bot and target positions count as visible |
| `/nullcannon stop` | OP level 2 | Finishes the own session with the full cleanup |
| `/nullcannon status` | OP level 2 | Lists live sessions (owner, phase, soldiers) |
| `/nullcannon reload` | OP level 2 | Re-reads `config/nullcannon.json` |


### Commander chat control

Only the OP who owns the active session may issue these commands. Send them without `/`, using `null "command"` or `нулл «команда»`:

* `null guard "nick"` / `нулл охраняйте «ник»`
* `null kill "nick"` / `нулл убейте «ник»`
* `null thanks` / `нулл спасибо` — dismisses the army; chat shows a standard “left the game” message for each removed soldier
* `null to "nick"` / `нулл к «ник»` — teleports the 25 soldiers around the named player
* `null from "nick"` / `нулл от «ник»` — retreats from a loaded, nearby player
* `null follow "nick"` / `нулл следуйте «ник»`
* `null ranks N` / `нулл шеренга по N` — follows the commander in rows of N soldiers (1–25 per row)
* `null stop` / `нулл стоп` — stops following/moving and holds position without removing the army
* `null destroy everyone` / `нулл уничтожьте всех`
* `null ignore everyone` / `нулл никого не трогать`
* `null neutral` / `нулл нейтрально` — ignores players until one attacks the commander or a NULL soldier
* `null hold position` / `нулл стойте смирно`

By default, NULL is neutral to players: it ignores them until one attacks the commander or a NULL soldier, then the army retaliates. `null neutral` restores this behavior after another order. Monster targeting follows VexBot's configured behavior.

After a target dies, the soldiers remain in the world and the commander receives a private `done` message. They leave only after the commander sends `null "thanks"` / `нулл «спасибо»`; each removed soldier is announced as having left the game.

### Installation

1. Download `nullcannon-1.3.20.jar` from `nullcannon-mod/build/libs/` (or the GitHub release) and drop it **only into the server's `mods/` folder**. Do not put it on clients.
2. The server needs Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3 and VexBot 3.3.29+mc26.3 in `mods/` as well.
3. Set `pause-when-empty-seconds=0` in `server.properties` (a paused server never places bots).
4. Start the server once. `config/nullcannon.json` is created next to the other mods' configs; edit it, then `/nullcannon reload`.
5. OP the operator (`op <name>`). If `config/nullcannon.json` already exists, set `ringRadius` to `35.0` and optionally `pearlLaunchSpeed` to `1.15`; new installations receive these values automatically. For large modpacks, set `gameplay.command-suggestions: false` in `config/Geyser-Fabric/config.yml` and restart the server; this prevents Bedrock command-tree packets from exceeding the client's limits.

### Configuration

`config/nullcannon.json` is generated from `nullcannon-mod/src/main/resources/nullcannon.default.json`. Missing keys are merged on start; existing configs get a one-time migration that appends the movement settings and building-block equipment to their command lists.

| Key | Default | Meaning |
|---|---|---|
| `team` | `nullcannon` | VexBot team that holds the soldiers |
| `pearlCount` | `25` | Pearls per shot |
| `testPearlCount` | `1` | Pearls in `/nullcannon test` |
| `dropHeight` | `50.0` | Pearls spawn this many blocks above the bobber |
| `ringRadius` / `ringStartAngleDegrees` / `pearlVerticalJitter` | `35.0` / `0.0` / `0.8` | Radial landing radius (70-block diameter), fan rotation and legacy jitter field |
| `pearlLaunchSpeed` / `pearlMaxFlightTicks` | `1.15` / `400` | Inward launch speed and safety limit for a pearl that never lands |
| `spawnPerTick` / `equipPerTick` | `3` / `1` | How many soldiers are spawned / equipped per tick (keeps the server smooth) |
| `botJoinTimeoutTicks` / `equipDelayTicks` | `300` / `10` | Time VexBot gets to join a bot before it is considered lost; delay before equipping |
| `completionGraceTicks` | `60` | The session ends after all targets are gone plus this delay |
| `sessionTimeoutTicks` | `12000` | Hard limit for one session (10 minutes) |
| `abortIfOwnerOffline` | `true` | Finish the session when the owner disconnects |
| `lootSweepRadius` | `4.0` | Radius used to delete dropped items around a soldier and the retreat point |
| `targetVisibilityRange` | `70.0` | Maximum server-side distance for adding a loaded player to the VexBot target list; editable without rebuilding |
| `neutralUntilAttacked` | `true` | Ignore players until they damage the commander or a NULL soldier |
| `namePrefix` / `nameHexDigits` | `NULL_` / `8` | Legacy compatibility fields; this release never generates a random fallback name |
| `testUseTeamTargeting` | `true` | Legacy compatibility key; `/nullcannon test` always uses the real team targeting/movement/attack path |
| `testAutoFinishTicks` | `1200` | Test safety timeout; values from old configs below 1200 ticks are raised to 1200 |
| `retreat` | `minecraft:overworld, 0, 300, 0` | Where soldiers are teleported before removal |
| `commands` | see below | Every VexBot/vanilla command as a template |

Command templates use the placeholders `{name}` (bot name), `{x}` `{y}` `{z}` (coordinates), `{owner}` (player name), `{team}` and `{dim}` (dimension id). Lists run top to bottom; every line is one full command line executed through the server command dispatcher with full permissions and without output. When a VexBot update changes its syntax, edit the JSON file only, no rebuild is needed.

### VexBot commands found in `vexbot-3.3.29+mc26.3.jar` and used here

The command tree was dumped from Brigadier (`vexbot` root) and checked against the local VexBot 3.3.29 bytecode. A fresh live movement test is not available in this environment; this release switches player pursuit to VexBot’s dedicated `goto`/TeamMarch path. The ones this mod uses:

| Template | Found as | Checked live |
|---|---|---|
| `vexbot spawn <name> <x> <y> <z>` | `spawn name <name> pos <pos>` | yes: bot joined about 1 s later, `vexbot list` shows it |
| `vexbot team create <team>` | `team create teamName <team>` | yes |
| `vexbot team create <team> addplayer <player>` | `team create teamName addplayer player <player>` | yes (player must be online) |
| `vexbot team create <team> addbot <bot>` | `team create teamName addbot bot <bot>` | yes |
| `vexbot team <team> targets mode <none\|all\|specific\|teams>` | `team teamName targets mode mode <mode>` | yes; this mod uses `specific` and synchronizes targets itself |
| `vexbot team <team> targets add/remove <player>` | `team teamName targets add/remove player <player>` | command verified in the local VexBot 3.3.29 JAR; new radius/filter server test pending |
| `vexbot attack <bot> <player>` / `vexbot attack stop <bot>` | `attack <botName> <playerName>` / `attack stop <botName>` | verified in the local VexBot 3.3.29 bytecode |
| `vexbot team <team> settings <setting> <value>` | `team teamName settings setting <setting> value <value>` | yes, including confirmed `attackrange 64` |
| `vexbot teamplaystyle <team> aggressive` | `teamplaystyle <team> <style>` | present in the local 3.3.29 command implementation; assigned once after all soldiers join |
| `vexbot settings <setting> <value>` (global) | `settings setting <setting> value <value>` | yes: `autotarget`, `targetplayers`, `targetbots`, `gamelogs` |
| `vexbot kill <name>` | `kill name <name>` | yes, drops the inventory, so we `clear` first |
| `vexbot list`, `vexbot team list`, `vexbot team <team> members list`, `vexbot team <team> targets list` | same tree | used for manual verification |

This release uses `vexbot goto <bot> <x> <y> <z>` every 10 ticks, VexBot VexNav (default ON), and team settings `buildup true`, `buildupminheight 1`, `placeblocksmoving true`. The local 3.3.29 `ScaffoldController` scans inventory slots 0–35 and the offhand for safe block items; the mod supplies two 64-block cobblestone stacks. It also uses `vexbot teamplaystyle <team> aggressive` after soldiers have joined, `vexbot attack <bot> <player>`, and `vexbot attack stop <bot>`. VexBot's sword controller is automatic for the armed/targeted bot; no separate sword-PvP enable switch was found. Legacy aliases such as `vexbot teamsettings <team> <setting> <value>` exist (`LegacyCommands.rewrite`); the mod uses the native `vexbot team <team> settings ...` form.

Vanilla commands used: `item replace entity <bot> armor.<slot> with <item>[enchantments] 1`, `item replace entity <bot> weapon.mainhand|weapon.offhand with ...`, `item replace entity <bot> inventory.9|inventory.10 with minecraft:cobblestone 64`, `effect give <bot> <effect> <seconds> <amplifier> true`, `clear <bot>`, `execute in <dim> run tp <bot> <x> <y> <z>`, `execute as <owner> run msg @s done`.

### Building

Requirements: JDK 25. Minecraft 26.3 is shipped unobfuscated, so the build uses the non-remapping `net.fabricmc.fabric-loom` plugin and no mappings line.

```bash
cd nullcannon-mod
./gradlew build
# result: nullcannon-mod/build/libs/nullcannon-1.3.20.jar
```

(Windows: `gradlew.bat build`. The Gradle wrapper downloads Gradle 9.9.4, Minecraft 26.3 and Fabric API from the Fabric/Mojang Maven repositories.)

### Test checklist

1. **Clean start.** Put the jar in `mods/` and start the server. Verify `nullcannon 1.3.20`, `[NULL Cannon] loaded (server side only)` and `[NULL Cannon] config loaded from .../config/nullcannon.json`; `config/nullcannon.json` exists; no stack traces.
2. **`/nullcannon test`.** As an OP run `/nullcannon test`, cast the rod and reel it in while another player is nearby and visible. Expect: the rod is used up, 1 pearl drops from Y+50, a soldier with an ordinary scrambled NULL name from the documented pool spawns and gets netherite, sword, totem and cobblestone; the team gets aggressive playstyle, then the same targeting path issues movement and attack commands. After the target is destroyed (or after the 60-second safety timeout), cleanup runs and `done` arrives last.
3. **Full drop.** `/nullcannon` and fire once: 25 pearls, 25 soldiers. `vexbot team <team> targets list` shows `mode = specific`; a nearby loaded player is added, while the owner, soldiers and distant/unloaded players are not. The radius-35 / diameter-70 trajectory and this new target filter still need a fresh live-server run; the previous live test covered the Bedrock connection and the earlier radius-75 build.
4. **Control totem loss.** During a session run `clear <owner>` (or throw the totem away). The session logs `control totem lost`, performs the full cleanup and sends `done`.
5. **No loot.** After `done`, `vexbot list` does not show any session bot and there are no dropped items near the retreat point (`/execute if entity @e[type=item,distance=..5]` around `0 300 0`).
6. **Settings restored.** After a finished session `vexbot settings autotarget` and `vexbot settings targetbots` show `off` again (see `teardown`).
7. **Chat orders and neutral behavior.** During an active session, send `null neutral` without a slash and verify that players are ignored until one damages the commander or a NULL soldier; then verify that the attacker is targeted. Also check a targeted command such as `null kill "Nick"` with a case-sensitive player name.
8. **Stop and dismiss.** While the army follows a player, send `null stop` and verify it stops moving without being removed; then send `null thanks` and verify every removed bot gets a “left the game” line in chat.
9. **Reach and fight.** On a live VexBot 3.3.29 server, test a target on a one-block ledge, a taller platform and behind a long obstacle. Check VexNav routing, tower-up, sprint-jump block placement, cobblestone consumption, aggressive team playstyle and sword attacks; this terrain test has not yet been run.

### Notes and limits

* **Bedrock disconnect with `MALFORMED_PACKET`, `packetCauseId: 76`, or `too many input elements, expected no more than 250`:** this is emitted by Geyser before gameplay reaches NULL Cannon. It is commonly caused by the very large command tree in a modded server, especially when `gameplay.command-suggestions: true`. Set it to `false` under `gameplay` in `config/Geyser-Fabric/config.yml`, restart the server, and test again. If the server uses MCXboxBroadcast/NetherNet, also test a direct Geyser connection without the broadcast extension; the log should no longer show the NetherNet violation. NULL Cannon does not register custom blocks, entities, client packets, or resource packs.

* This release uses only the ordinary scrambled usernames explicitly listed on the [Minor Characters: NULL page](https://unstable-universe-mc.fandom.com/wiki/Minor_Characters:_NULL), not leaders, captains, commanders or underscore placeholders. The finite pool is validated against Minecraft's 16-character username limit. If all 37 names are occupied, the cannon skips spawning; it does not invent a random nickname. The wiki also documents unnamed NULL members, which cannot be represented as real usernames.

* VexBot team-level `autotarget` did not make the bots hunt in our tests; only the **global** `vexbot settings autotarget true` did. The mod therefore sets the global setting while a session runs and restores it in `teardown`. If your server already runs with `autotarget on`, change the two `teardown` lines to `vexbot settings autotarget true` / `vexbot settings targetbots true` (or remove them) so your own configuration is kept.
* VexNav is enabled by default in VexBot 3.3.29. NULL Cannon additionally enables team `buildup` (towering starts with a target just one block higher) and `placeblocksmoving`, and equips 128 cobblestone per soldier. Those tools cover different terrain cases, but they do not guarantee access through every obstruction or world setting. Placed cobblestone remains in the world after the soldier is removed; only bot inventories and dropped items are cleared.
* VexBot 3.3.29 exposes `attackrange` (2–64 blocks), but no confirmed command-level visibility or loaded-chunk filter. NULL Cannon therefore uses the verified `specific` target commands plus a server-side check of dimension, loaded chunk and configurable `targetVisibilityRange` (70 by default). No server raycast is used to reject a target before VexBot navigation; VexBot itself still has a confirmed 64-block attack-range ceiling. Server code cannot know a Bedrock client's personal render distance exactly; targets outside the bot's loaded/visible server view are nevertheless excluded.
* A pearl that passes through a thin surface lands in the cave below it, so a soldier can appear underground; this is the same behaviour as VexBot's own NULL pearl drop.
* Cross-dimension teleport of fake players can disconnect them (`vexbot kill` then reports "No targets matched"). The retreat point is in the overworld by default; keep it in the same dimension you fire from.
* VexBot bots are fake players, so a server that forbids online-mode bots or restricts the player list may reject them; this is outside the scope of the mod.

---

## Русский

### Что это

Полностью **серверный** мод для Minecraft Java Fabric **26.3**: орбитальная пушка эндер-жемчуга, которая превращает каждую упавшую жемчужину в **NULL-солдата VexBot** (незерит, тотем бессмертия, боевые баффы), атакующего только подходящих видимых игроков в загруженной области и никогда не выбирающего владельца или другого бота этой сессии.

Всё работает на сервере только с ванильными предметами, звуками и частицами, поэтому **игроки Bedrock через Geyser + Hydraulic не ставят никаких модов**, и Java-игрокам мод тоже не нужен.

* Minecraft 26.3, Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3, Java 25
* Нужен **VexBot 3.3.29+mc26.3** (ботами управляет сам VexBot через свои серверные команды, своих фейк-игроков мод не создаёт)
* Только сервер (`"environment": "server"`), лицензия MIT. Copyright (c) 2026 `al_cull`; любой человек может использовать, изменять, копировать, публиковать и распространять код на условиях MIT из файла `LICENSE`.

### Как это работает

1. Оператор вводит `/nullcannon` (или `/nullcannon give`). Мод запоминает UUID оператора и выдаёт два помеченных ванильных предмета: **одноразовую удочку** (`minecraft:fishing_rod`, damage 63, то есть 1/64 прочности) и **контрольный тотем** (`minecraft:totem_of_undying`). Оба содержат уникальную метку в `minecraft:custom_data`.
2. Оператор забрасывает удочку. Мод запоминает поплавок на серверном тике (заброс и сматывание одинаково видны для Java и Bedrock). Когда поплавок смотан, упал или заменён, пушка стреляет в его позицию.
3. Все **25 эндер-жемчугов** (1 в `/nullcannon test`) появляются в одной точке прямо над местом удара удочкой на высоте `Y + 50`, каждая отслеживается по UUID каждый тик. Оттуда они сразу расходятся веером наружу и вниз по разным радиальным направлениям к окружности радиусом **35 блоков** — то есть диаметром 70 блоков; они больше не стартуют с большой орбитальной окружности.
4. В точке приземления мод вызывает `vexbot spawn` для NULL-солдата с каноническим scrambled-ником, добавляет его в команду VexBot и выдаёт зачарованный незерит, незеритовый меч, тотем, баффы и 128 булыжников для строительства.
5. Команде выставляется `targets mode specific`, владелец добавлен в её ростер. Пока NULL нейтрален к игрокам, если никто не атаковал командира или солдата. Мод каждые 10 тиков обновляет `vexbot goto <bot> <x> <y> <z>` и назначает `vexbot attack <bot> <target>`. Для разных препятствий сочетаются три пути VexBot: VexNav (включён по умолчанию) обходит стены; командный `placeblocksmoving` ставит блоки при спринт-прыжках на длинном подходе; `buildup` с `buildupminheight 1` строит башню к цели выше бота. Когда все солдаты подключились, команде назначается стиль VexBot `aggressive`. Мечной PvP-контроллер работает с выданным мечом и назначенной целью; отдельного переключателя `pvp on` в VexBot 3.3.29 нет.
6. Каждые 10 тиков мод синхронизирует онлайн-игроков в загруженной области и настраиваемом `targetVisibilityRange` (70 блоков). Владельцы, боты сессии, зрители, устранённые игроки, игроки в другом измерении и вне области исключаются; предел VexBot `attackrange` — 64 блока. Глобальные `autotarget`, `targetplayers` и `targetbots` включаются на сессию и восстанавливаются после неё.
6. Сессия заканчивается, когда убиты все целевые игроки (отслеживается событие смерти на сервере, без перебора сущностей), по `/nullcannon stop`, при потере контрольного тотема, выходе владельца или по таймауту. `/nullcannon test` завершается после уничтожения цели либо по настраиваемому защитному таймауту (по умолчанию 60 секунд).

### Очистка (строгий порядок)

1. Каждому солдату сессии: `clear` всего инвентаря и экипировки, затем удаление выпавших на землю вещей.
2. Телепорт всех активных солдат в точку отхода (`0, 300, 0` по умолчанию).
3. Сразу после телепорта — штатная команда удаления VexBot для каждого солдата (`vexbot kill`).
4. Восстановление глобальных настроек VexBot, очистка отслеживаемых жемчужин и всего состояния сессии.
5. **Строго последним**: владелец пишет сам себе `done` командой `execute as <owner> run msg @s done`.

### Команды

| Команда | Права | Что делает |
|---|---|---|
| `/nullcannon` или `/nullcannon give` | OP уровень 2 | Выдаёт удочку и контрольный тотем, запускает «взведённую» сессию |
| `/nullcannon test` | OP уровень 2 | То же, но 1 жемчужина и 1 солдат; используется настоящий путь выбора цели, движения и атаки, завершение после уничтожения цели или через защитный таймаут 60 с; атака повторяется после экипировки солдата; пересекающиеся или соседние по высоте позиции солдата и цели считаются видимыми |
| `/nullcannon stop` | OP уровень 2 | Завершает собственную сессию с полной очисткой |
| `/nullcannon status` | OP уровень 2 | Список живых сессий (владелец, фаза, солдаты) |
| `/nullcannon reload` | OP уровень 2 | Перечитывает `config/nullcannon.json` |


### Управление армией через чат

Команды принимает только OP — владелец активной сессии. Команды вводятся без `/`, в формате `null "command"` или `нулл «команда»`:

* `null guard "nick"` / `нулл охраняйте «ник»`
* `null kill "nick"` / `нулл убейте «ник»`
* `null thanks` / `нулл спасибо` — армия удаляется; в чате показывается сообщение об уходе каждого солдата
* `null to "nick"` / `нулл к «ник»` — телепортирует 25 солдат по кругу вокруг игрока
* `null from "nick"` / `нулл от «ник»` — отходит от загруженного игрока поблизости
* `null follow "nick"` / `нулл следуйте «ник»`
* `null ranks N` / `нулл шеренга по N` — следует за командиром строем, по N солдат в шеренге (от 1 до 25)
* `null stop` / `нулл стоп` — прекращает следование/движение и удерживает позицию без удаления армии
* `null destroy everyone` / `нулл уничтожьте всех`
* `null ignore everyone` / `нулл никого не трогать`
* `null neutral` / `нулл нейтрально` — игнорирует игроков, пока один из них не атакует командира или солдата NULL
* `null hold position` / `нулл стойте смирно`

По умолчанию NULL нейтрален к игрокам: игнорирует их, пока кто-либо не атакует командира или солдата NULL; после этого армия отвечает нападающему. Команда `нулл нейтрально` возвращает это поведение после другого приказа. Охота на монстров определяется настройками VexBot.

После смерти цели солдаты остаются в мире, а командир получает личное сообщение `done`. Они уходят только после команды `null "thanks"` / `нулл «спасибо»`; для каждого удалённого солдата показывается сообщение, что он покинул игру.

### Установка

1. Возьмите `nullcannon-1.3.20.jar` из `nullcannon-mod/build/libs/` (или из GitHub Release) и положите **только в папку `mods/` сервера**. Клиентам его не ставить.
2. На сервере должны быть Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3 и VexBot 3.3.29+mc26.3.
3. В `server.properties` поставьте `pause-when-empty-seconds=0` (на сервере в паузе боты не ставятся).
4. Запустите сервер один раз. Создастся `config/nullcannon.json`; отредактируйте его и выполните `/nullcannon reload`.
5. Выдайте оператору OP (`op <name>`). Если `config/nullcannon.json` уже существует, установите `ringRadius` в `35.0`, а при необходимости `pearlLaunchSpeed` в `1.15`; в новой установке эти значения появятся автоматически. Для больших сборок установите `gameplay.command-suggestions: false` в `config/Geyser-Fabric/config.yml` и перезапустите сервер: это не даёт пакету дерева команд Bedrock превысить ограничения клиента.

### Конфигурация

`config/nullcannon.json` генерируется из `nullcannon-mod/src/main/resources/nullcannon.default.json`. Недостающие ключи дописываются при старте; старые конфиги однократно дополняются настройками движения и экипировкой строительными блоками.

| Ключ | По умолчанию | Смысл |
|---|---|---|
| `team` | `nullcannon` | Команда VexBot, в которой находятся солдаты |
| `pearlCount` | `25` | Жемчужин за выстрел |
| `testPearlCount` | `1` | Жемчужин в `/nullcannon test` |
| `dropHeight` | `50.0` | На сколько блоков выше поплавка появляются жемчужины |
| `ringRadius` / `ringStartAngleDegrees` / `pearlVerticalJitter` | `35.0` / `0.0` / `0.8` | Радиус разлёта (диаметр 70 блоков), поворот веера и устаревшее поле дрожания |
| `pearlLaunchSpeed` / `pearlMaxFlightTicks` | `1.15` / `400` | Скорость запуска внутрь и предел на случай, если жемчужина не приземлится |
| `spawnPerTick` / `equipPerTick` | `3` / `1` | Сколько солдат создаётся / экипируется за тик (чтобы не нагружать сервер) |
| `botJoinTimeoutTicks` / `equipDelayTicks` | `300` / `10` | Время на подключение бота VexBot; пауза перед экипировкой |
| `completionGraceTicks` | `60` | Сессия завершается после исчезновения всех целей с этой задержкой |
| `sessionTimeoutTicks` | `12000` | Жёсткий лимит одной сессии (10 минут) |
| `abortIfOwnerOffline` | `true` | Завершить сессию при выходе владельца |
| `lootSweepRadius` | `4.0` | Радиус удаления выпавших предметов у солдата и в точке отхода |
| `targetVisibilityRange` | `70.0` | Максимальная серверная дистанция добавления видимого игрока в список целей VexBot; меняется без пересборки |
| `neutralUntilAttacked` | `true` | Игнорировать игроков до тех пор, пока они не нанесут урон командиру или солдату NULL |
| `namePrefix` / `nameHexDigits` | `NULL_` / `8` | Поля совместимости; эта версия никогда не создаёт случайный запасной ник |
| `testUseTeamTargeting` | `true` | Устаревший ключ совместимости; `/nullcannon test` всегда использует настоящий путь выбора цели, движения и атаки |
| `testAutoFinishTicks` | `1200` | Таймаут тестовой сессии; значения старых конфигов ниже 1200 тиков повышаются до 1200 |
| `retreat` | `minecraft:overworld, 0, 300, 0` | Куда телепортируются солдаты перед удалением |
| `commands` | см. ниже | Все команды VexBot/ванилла в виде шаблонов |

Плейсхолдеры: `{name}` (имя бота), `{x}` `{y}` `{z}` (координаты), `{owner}` (имя игрока), `{team}`, `{dim}` (id измерения). Списки выполняются сверху вниз, каждая строка — одна полная команда через диспетчер команд сервера с полными правами и без вывода. Если VexBot поменяет синтаксис, достаточно отредактировать JSON-файл, пересобирать `.jar` не нужно.

### Команды VexBot, найденные в `vexbot-3.3.29+mc26.3.jar`, и те, что используются здесь

Дерево команд было снято из Brigadier (корень `vexbot`) и сверено с байткодом локального VexBot 3.3.29. Нового живого теста движения в этой среде нет; в этой версии преследование игроков переключено на специальный путь `goto`/TeamMarch VexBot. Используются:

| Шаблон | В дереве | Проверено вживую |
|---|---|---|
| `vexbot spawn <name> <x> <y> <z>` | `spawn name <name> pos <pos>` | да: бот заходит через ~1 с, виден в `vexbot list` |
| `vexbot team create <team>` | `team create teamName <team>` | да |
| `vexbot team create <team> addplayer <player>` | `team create teamName addplayer player <player>` | да (игрок должен быть онлайн) |
| `vexbot team create <team> addbot <bot>` | `team create teamName addbot bot <bot>` | да |
| `vexbot team <team> targets mode <none\|all\|specific\|teams>` | `team teamName targets mode mode <mode>` | да; мод использует `specific` и сам синхронизирует цели |
| `vexbot team <team> targets add/remove <player>` | `team teamName targets add/remove player <player>` | команда подтверждена в локальном JAR VexBot 3.3.29; новый серверный тест радиуса/фильтра ещё не выполнен |
| `vexbot team <team> settings <setting> <value>` | `team teamName settings setting <setting> value <value>` | да, включая подтверждённый `attackrange 64` |
| `vexbot teamplaystyle <team> aggressive` | `teamplaystyle <team> <style>` | команда есть в локальном VexBot 3.3.29; применяется после подключения солдат |
| `vexbot settings <setting> <value>` (глобально) | `settings setting <setting> value <value>` | да: `autotarget`, `targetplayers`, `targetbots`, `gamelogs` |
| `vexbot kill <name>` | `kill name <name>` | да, выпадает инвентарь, поэтому сначала `clear` |
| `vexbot list`, `vexbot team list`, `vexbot team <team> members list`, `vexbot team <team> targets list` | там же | для ручной проверки |

Мод обновляет `vexbot goto <bot> <x> <y> <z>` каждые 10 тиков и вместе с VexNav (по умолчанию ON) включает командные настройки `buildup true`, `buildupminheight 1` и `placeblocksmoving true`. В локальном VexBot 3.3.29 `ScaffoldController` ищет безопасные блоки в слотах 0–35 и второй руке; мод выдаёт два стака по 64 булыжника. После подключения солдат применяется `vexbot teamplaystyle <team> aggressive`; атака — `vexbot attack <bot> <player>`, остановка — `vexbot attack stop <bot>`. Мечные бои выполняет встроенный PvP-контроллер, отдельного `pvp on` нет. Старые алиасы вроде `vexbot teamsettings <team> <setting> <value>` существуют, но мод использует нативную форму `vexbot team <team> settings ...`.

Ванильные команды: `item replace entity <bot> armor.<slot> with <item>[enchantments] 1`, `item replace entity <bot> weapon.mainhand|weapon.offhand with ...`, `item replace entity <bot> inventory.9|inventory.10 with minecraft:cobblestone 64`, `effect give <bot> <effect> <seconds> <amplifier> true`, `clear <bot>`, `execute in <dim> run tp <bot> <x> <y> <z>`, `execute as <owner> run msg @s done`.

### Сборка

Нужен JDK 25. Minecraft 26.3 поставляется без обфускации, поэтому сборка идёт через не-ремапящий плагин `net.fabricmc.fabric-loom` без строки mappings.

```bash
cd nullcannon-mod
./gradlew build
# результат: nullcannon-mod/build/libs/nullcannon-1.3.20.jar
```

(На Windows: `gradlew.bat build`. Gradle wrapper сам скачает Gradle 9.9.4, Minecraft 26.3 и Fabric API с Maven-репозиториев Fabric/Mojang.)

### Чек-лист проверки

1. **Чистый запуск.** Положите jar в `mods/` и запустите сервер. Проверьте версию `nullcannon 1.3.20`, `[NULL Cannon] loaded (server side only)` и `[NULL Cannon] config loaded from .../config/nullcannon.json`; появился `config/nullcannon.json`; исключений нет.
2. **`/nullcannon test`.** Забросьте и смотайте удочку около видимого игрока. Солдат должен появиться с незеритом, мечом, тотемом и булыжниками; после экипировки получает стиль `aggressive`, команды движения и атаки. После смерти цели (или таймаута) выполняется очистка и приходит `done`.
3. **Полный залп.** `/nullcannon` и один выстрел: 25 жемчужин, 25 солдат. `vexbot team <team> targets list` показывает `mode = specific`: ближайший загруженный игрок добавляется, а владелец, солдаты и дальние/незагруженные игроки — нет. Траекторию радиуса 35 (диаметра 70) и новый фильтр видимости ещё нужно отдельно прогнать на живом сервере; предыдущий live-тест покрывал подключение Bedrock и сборку с радиусом 75.
4. **Потеря контрольного тотема.** Во время сессии выполните `clear <owner>` (или выбросьте тотем). В логе `control totem lost`, идёт полная очистка, приходит `done`.
5. **Без лута.** После `done` в `vexbot list` нет ботов сессии, рядом с точкой отхода нет выпавших предметов (`/execute if entity @e[type=item,distance=..5]` вокруг `0 300 0`).
6. **Настройки восстановлены.** После завершённой сессии `vexbot settings autotarget` и `vexbot settings targetbots` снова показывают `off` (см. `teardown`).
7. **Чат-команды и нейтралитет.** Во время активной сессии без слеша введите `нулл нейтрально`: игроки игнорируются, пока один из них не атакует командира или солдата NULL; затем проверьте, что нападающий становится целью. Дополнительно проверьте `нулл убейте «Nick»` на нике с заглавными буквами.
8. **Остановка и уход.** Пока армия следует за игроком, введите `нулл стоп` и проверьте, что она остановилась и осталась в мире; затем введите `нулл спасибо` и убедитесь, что в чате показано сообщение об уходе каждого удалённого ника.
9. **Дойти и сражаться.** На живом VexBot 3.3.29 проверьте цель на уступе в один блок, высокой платформе и за длинным препятствием; проверьте обход, башню, спринт-прыжки с блоками, расход булыжников, стиль `aggressive` и удары мечом. Игровой тест пока не выполнялся.

### Примечания и ограничения

* **Bedrock отключается с `MALFORMED_PACKET`, `packetCauseId: 76` или `too many input elements, expected no more than 250`:** эту ошибку выдаёт Geyser до того, как игровой трафик доходит до NULL Cannon. Обычно причина — очень большое дерево команд модовой сборки, особенно при `gameplay.command-suggestions: true`. Поставьте `gameplay.command-suggestions: false` в `config/Geyser-Fabric/config.yml`, перезапустите сервер и повторите вход. Если используется MCXboxBroadcast/NetherNet, дополнительно проверьте прямое подключение к Geyser без расширения трансляции: в логе больше не должно быть нарушения NetherNet. NULL Cannon не регистрирует кастомные блоки, сущности, клиентские пакеты и resource pack.

* В этой версии используются только обычные scrambled-имена, явно перечисленные на [странице Minor Characters: NULL](https://unstable-universe-mc.fandom.com/wiki/Minor_Characters:_NULL), без лидеров, капитанов, командиров и шаблонов из одних подчёркиваний. Пул из 37 имён ограничен и проверен по лимиту Minecraft в 16 символов. Если все имена заняты, пушка пропускает спавн и не выдумывает случайный ник. На wiki также есть безымянные участники NULL, но их нельзя представить настоящими игровыми никами.

* Настройка `autotarget` уровня команды VexBot в тестах не заставила ботов охотиться; охоту включает только **глобальная** `vexbot settings autotarget true`. Поэтому мод включает её на время сессии и восстанавливает в `teardown`. Если ваш сервер уже работает с `autotarget on`, замените две строки `teardown` на `vexbot settings autotarget true` / `vexbot settings targetbots true` (или удалите их), чтобы не трогать вашу конфигурацию.
* В VexBot 3.3.29 VexNav по умолчанию включён. NULL Cannon дополнительно включает `buildup` (башня начинается, когда цель выше на один блок) и `placeblocksmoving`, выдаёт каждому 128 булыжников. Эти режимы помогают на разных типах местности, но не гарантируют проход через любое препятствие или настройку сервера. Поставленные блоки останутся в мире после ухода армии; инвентарь и выпавшие предметы очистятся, рельеф — нет.
* В VexBot 3.3.29 есть `attackrange` (2–64 блока), но подтверждённой отдельной команды для фильтра видимости или загруженных чанков нет. Поэтому NULL Cannon использует проверенные команды `specific` и серверную проверку измерения, загруженности чанка и настраиваемой `targetVisibilityRange` (по умолчанию 70); raycast не отбрасывает цель до передачи её VexBot. Сам VexBot всё равно имеет подтверждённый предел атаки 64 блока. Сервер не может точно узнать личную прорисовку клиента Bedrock; игроки вне загруженной/видимой серверной области всё равно исключаются.
* Жемчужина, прошедшая сквозь тонкую поверхность, приземляется в пещере под ней, и солдат может появиться под землёй; это то же поведение, что и у собственного NULL-сброса жемчуга VexBot.
* Телепорт фейк-игроков между измерениями может их отключить (`vexbot kill` потом отвечает «No targets matched»). Точка отхода по умолчанию в оверворлде; держите её в том же измерении, из которого стреляете.
* Боты VexBot — это фейк-игроки; сервер, который запрещает ботов или ограничивает список игроков, может их не принять, это вне рамок мода.
