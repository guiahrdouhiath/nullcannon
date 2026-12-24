# NULL Cannon

A fully **server-side** Minecraft Java Fabric mod for **Minecraft 26.3** that adds an orbital ender-pearl cannon, a ranked NULL army (Commander, Colonel, soldiers), addressed `/nullsay` tasks and persistent sessions by default.

Because everything happens on the server with plain vanilla items, sounds and particles, **Bedrock players join through Geyser + Hydraulic without installing anything**, and Java players do not need the mod either.

* Minecraft 26.3, Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3, Java 25
* Requires **VexBot 3.3.35+mc26.3 or newer** for native shield/axe combat; current compatibility review used **3.3.59+mc26.3** (server-side bots are managed through VexBot commands).
* Optional: **SkinsRestorer**. When its `skin` command is registered, NULL Cannon requests the skin of account `289uqwa98syhfi` for each bot as it joins; SkinsRestorer is not a required dependency.
* Server environment only (`"environment": "server"`), MIT license. Copyright (c) 2026 `al_cull`; everyone may use, modify, copy, publish and distribute the code under the MIT terms in `LICENSE`.

---

## English

### How it works

1. An operator runs `/nullcannon` (or `/nullcannon give`). The mod stores the operator's UUID and gives them two marked vanilla items: a **one-shot fishing rod** (`minecraft:fishing_rod`, damage 63 = 1/64 durability left) and a **control totem** (`minecraft:totem_of_undying`). Both carry a unique mark in `minecraft:custom_data`.
2. The operator casts the rod. The mod remembers the bobber (cast and reel are detected on the server tick, which works for Java and Bedrock alike). When the bobber is reeled in, lands or is replaced, the cannon fires at the bobber position.
3. A radial fan of **25 ender pearls** (1 in `/nullcannon test`) is created on a single launch point directly above the target at `Y + 50`, tracked by UUID every server tick. From that common point the pearls fan outward and downward in separate radial directions toward a **35-block radius** landing circle (70-block diameter); they do not start from a large orbital ring.
4. At the first two landings it spawns the Commander `___________` and a randomly named Colonel containing exactly two underscores; soldiers take unique canonical scrambled NULL names first, then unique randomly generated 16-character names without a `NULL` prefix if the canonical pool is exhausted. This lets the configured civilization roster reach its full size instead of silently stopping at the canonical-name limit. The OP operator is the formation leader. Everyone receives enchanted armor, a sword, an enchanted black banner shield (gray rhombus, then white roundel), netherite pickaxe/shovel/axe/hoe, torches, food, buffs and **128 cobblestone**. The shield has Unbreaking III and Mending; the separate owner-bound control totem is unchanged. The Commander receives an elytra, mace, wind charges, rockets and a netherite spear with Lunge V; a Silence-pattern/quartz-material trimmed netherite chestplate is equipped, and enchanted elytra are kept in inventory. The Colonel wears the same trimmed chestplate and carries a Lunge V netherite spear.
5. The team is set to `targets mode specific` with the owner on its roster. Team-level `targetplayers false` blocks autonomous selection of neutral players while explicit NULL attack orders remain possible; `targetmobs true` allows VexBot to hunt hostile `Enemy` mobs. In neutral mode, when one is nearby, NULL Cannon cancels its own idle waypoint and yields movement to VexBot combat instead of pinning the soldier to a patrol route. Target selection is synchronized every 10 ticks, but stable follow/formation routes ignore waypoint drift under 1.5 blocks, normally resend no more often than every 20 ticks, and allow an immediate correction for a displacement of 20 blocks or more. Follow heading comes only from accumulated horizontal travel, is smoothed, and ground-projected slots ignore head turns and small vertical changes. VexBot has several complementary ways to close distance: its VexNav pathfinding (ON by default) routes around ordinary obstacles; team `placeblocksmoving` enables sprint-jump block placement on long approaches; `buildup` with `buildupminheight 1` lets a bot tower toward an elevated target. The mod supplies the cobblestone these building modes consume. It also assigns the team the VexBot `aggressive` playstyle once all soldiers have joined. The PvP controller receives explicit assigned player targets. Since VexBot 3.3.35, its native SMP shield/axe AI times blocks, shield baits and openings; NULL Cannon leaves shield timing to that controller instead of holding the shield up continuously. This applies wherever VexBot's player-combat controller is active and a shield is equipped, but is not a guarantee against attacks from every angle or a promise to block every ranged hit.
6. Every 10 ticks the mod synchronizes only online players in the bot's loaded area and within configurable `targetVisibilityRange` (70 blocks by default). The owner is excluded by default but may explicitly opt in with `null attack me`; session bots, spectators, eliminated players, players in other dimensions and unloaded/out-of-range players remain excluded. VexBot's own confirmed `attackrange` remains at a 64-block maximum. The first target sync is performed as soon as an equipped soldier is available; the mod enables global and team `autotarget`, enables team `targetmobs`, disables team `targetplayers`, and explicitly keeps global `targetbots` false for the whole session. This lets autonomous combat pick hostile mobs without choosing neutral players. Group miners are temporarily moved into separate VexBot teams, and global bot targeting would otherwise make them attack one another.
7. A session does **not** end when targets die, the owner disconnects, or a timer expires under the defaults. It ends only when an OP runs `/nullcannon stop` or `null thanks`, the control totem is lost, or an explicitly configured abort/timeout is enabled. `/nullcannon test` also has no auto-finish by default.

If SkinsRestorer is installed, each NULL bot receives an in-game request for account `289uqwa98syhfi`'s skin immediately after joining. Without SkinsRestorer, spawning and equipping continue normally.


### Cleanup (strict order)

1. Every session soldier: `clear` the whole inventory and gear, then delete whatever dropped on the ground.
2. Teleport every active soldier to the retreat point (`0, 300, 0` by default).
3. Immediately call VexBot's remove command for every soldier (`vexbot kill`).
4. Restore the VexBot global and team-level settings changed by the setup, wipe tracked pearls and the whole session state.
5. **Strictly last**: the owner tells himself `done` with `execute as <owner> run msg @s done`.

### Commands

| Command | Permission | What it does |
|---|---|---|
| `/nullcannon` or `/nullcannon give` | OP level 2 (gamemasters) | Gives the rod and the control totem, starts a regular armed session |
| `/nullcannon give notview` | OP level 2 (gamemasters) | Starts the same NULL army without worn armor; bots are invisible until `null charge` / `нулл заряжай`, which equips them and grants 5 minutes of invisibility |
| `/nullcannon give super` | OP level 2 (gamemasters) | Starts 25 bots: Commander and Colonel with the full NULL kit plus flyer extras, 8 sword-fighting surface soldiers, 7 artillery soldiers and 8 flyers. Every division uses VexBot's native `attack`/PvP controller: surface bots use their swords, artillery bots use their equipped bow through VexBot attack; no crossbow is given so they do not slow down, and flyers receive the native `useelytramace` ability with wind charges, mace and elytra. NULL Cannon equips the banner shield but does not hold it up; VexBot 3.3.35+ controls tactical shield timing during supported player combat. This behavior still needs live PvP validation on 3.3.59. |
| `/nullcannon give civilization` | OP level 2 (gamemasters) | Starts the configured civilization roster (50 by default), using unique generated names without a `NULL` prefix after the canonical pool runs out. They do **not** build automatically. After the leader says `null here we build a civilization`, the executor assigns distinct blocks outward from the civilization anchor to joined NULL builders; if no immediately placeable block exists, it routes builders to different unloaded/unsupported targets rather than leaving the whole roster idle. Builders click the center of the chosen sturdy support face, and the executor waits until the hit point is within 4 blocks of the builder's eyes before interacting. Stall logs distinguish exact matches, protected non-air blocks, liquids, invalid air targets, unloaded chunks, missing supports and out-of-reach builders; exhausted placement retries log the builder position, hit distance, support face, interaction result and final block state. A block still unplaceable after 100 interactions spanning at least 160 ticks is logged and skipped so it cannot pin the roster. A target outside interaction reach for 1200 ticks (60 seconds) is reassigned to another builder; after four expired leases it is explicitly logged and skipped rather than pinning the package. A target with no sturdy adjacent support is skipped after 600 ticks (30 seconds), and the executor stops repeating full scans once it finds no assignable block. For a fast test, use `нулл постройте цивилизацию здесь с креативом`; joined NULL bots switch to Creative before the executor starts. Creative mode never enables executor-side direct block writes. |
| `/nullcannon test` | OP level 2 | Same, but 1 pearl and 1 soldier; uses the real targeting/movement/attack path and stays active until manually stopped or the control totem is lost (unless a test timeout is explicitly configured) |
| `/nullcannon stop` | OP level 2 | Finishes the own session with the full cleanup |
| `/nullcannon status` | OP level 2 | Lists live sessions (owner, phase, soldiers) |
| `/nullcannon reload` | OP level 2 | Re-reads `config/nullcannon.json` |
| `/nullcannon civilization list` | OP level 2 | Lists validated manifests from `config/nullcannon/civilizations` |
| `/nullcannon civilization build <id>` | OP level 2 | Refuses to start without joined NULL builder assignments; start construction through the leader chat order in an active civilization session |
| `/nullsay <bot> <request>` | OP level 2 | Assigns one online soldier a `kill`, `find`, `follow me`, or mining task; mining aliases and amount are optional |


### Commander chat control

The OP who owns the active session may issue these commands without `/`, using `null "command"` or `нулл «команда»`. A non-OP session owner may only explicitly make their own army target them and stop that order; this does not remove their ownership or session-control identity:

* `null guard "nick"` / `нулл охраняйте «ник»`
* `null kill "nick"` / `нулл убейте «ник»`
* `null attack me` / `нулл убейте меня` — explicitly makes your own army target you; creative-mode players remain protected. Use `null stop` / `нулл стоп` to cancel.
* `null thanks` / `нулл спасибо` — dismisses the army; departure and dismissal notices are sent only to the session owner
* `null to "nick"` / `нулл к «ник»` — teleports the active roster around the named player
* `null from "nick"` / `нулл от «ник»` — retreats to a fixed point 16 blocks away instead of continually moving its destination
* `null follow "nick"` / `нулл следуйте «ник»` — all modes arrange available followers around the target in a complete 360° circle, including while the target moves; bots retain their normal combat response to hostile targets. Movement, not look jitter, controls the heading
* `null ranks N` / `нулл шеренга по N` — follows the commander in stable rows of N soldiers; the maximum is the active roster size (25 in the usual regular/super modes, 50 by default in civilization mode)
* `null mine/dig/excavate/harvest/chop down <item> [amount]` / `нулл вскопай/накопай/наруби «предмет» [количество]` — accepts natural verb variants and multi-word item names; amount is optional. Without it each miner works until its tool breaks or `null stop` is issued. `wood`, `logs`, and `дерево` mean all vanilla log/stem types.
* `null stop` / `нулл стоп` — cancels movement, attacks and personal orders, then holds position without removing the army
* `null charge` / `нулл заряжай` — in a `notview` session, equips every available NULL bot and refreshes invisibility for 5 minutes
* `null destroy everyone` / `нулл уничтожьте всех` (also `все`, `destroy all`, `kill all`) — orders the NULL army to fight every loaded living entity in every loaded dimension, including passive animals, dogs and the Warden. Targets die through normal NULL attacks rather than a server-side instant kill. It excludes creative/spectator/dead players, the leader and all NULL soldiers.
* `null ignore everyone` / `нулл никого не трогать`
* `null neutral` / `нулл нейтрально` — roams and hunts hostile mobs while ignoring players until one attacks the commander or a NULL soldier
* `null free` / `нулл свободны` — resumes independent roaming while remaining neutral to players
* `null hold position` / `нулл стойте смирно`

`/nullcannon give civilization` is the civilization mode. The 50 fake players retain the Super NULL roles and native combat controllers, but idle routes are not clipped to the leader's 64-block roaming circle. Construction starts only after the leader order `нулл здесь строим цивилизацию`, `null here we build a civilization`, or the Creative test variant. Runtime construction uses validated sparse manifests in `config/nullcannon/civilizations` and requires active, joined NULL builders. The executor leases one distinct package block to each joined builder at a time and orders the package from the civilization anchor outward, rather than sending the whole roster to distant edge chunks first. When no immediately placeable block is found, it still sends different NULLs toward distinct unloaded or unsupported targets and waits for the world/support to become available. It chooses a sturdy adjacent support face, clicks its face center, and waits until that point is within four blocks of the builder's eyes before interacting. It accepts only the exact state produced by a builder's item-on-block interaction; it never calls `Level#setBlock` or a whole-template placement fallback. Stone as an expected target is a material requested by the loaded manifest, not evidence that the executor is mining; it only attempts item-on-block placement. The `fd41859` log confirms failed attempts to place expected stone and, at the end, one target waiting for sturdy support; it does not establish that builders were mining. The `7587fdc` log shows the build reached 6,106 placed blocks before a remaining task repeatedly waited beyond interaction reach; this patch adds finite leases for that condition. The same log contains separate failed item-on-block results (`Fail[]`) against air, whose cause is not established and is not bypassed with direct world writes. A block still unplaceable after 100 interactions spanning at least 160 ticks is logged and skipped with the builder's position, hit distance, chosen support/face, interaction result and observed state. A target without any sturdy adjacent support is skipped after 600 ticks (30 seconds), and repeated full scans stop when no block can be assigned. Stall logs identify whether targets are already exact, protected non-air, liquid, invalid air, in unloaded chunks, missing support, or outside interaction reach; the owner receives a status message instead of builders silently remaining idle. Interactions per tick are capped by `civilization.maxBlocksPerTick`, the number of joined builders, and a hard limit of 256, including Creative tests. If canonical NULL usernames are exhausted, unique 16-character generated names without a `NULL` prefix fill the configured roster. All NULL loadouts use an enchanted black shield with a gray rhombus and white roundel in the offhand; the separate owner-bound control totem remains unchanged.

When validated sparse manifests exist under `config/nullcannon/civilizations`, the same leader order starts the runtime work-package executor for the first loaded manifest at the civilization anchor. If no runtime manifest is loaded, construction fails closed; there is no legacy whole-template placement fallback. `/nullcannon civilization list` shows loaded manifests; `/nullcannon civilization build <id>` cannot run without an assigned NULL builder; use the active session leader order so the executor receives the joined builders. Stone listed as an expected block comes from the manifest; the executor does not mine. The `fd41859` log confirms failed placement attempts for expected stone and one final target without sturdy adjacent support, but does not prove mining. Out-of-reach leases now expire after 1200 ticks and are reassigned, with an explicit warning after four expired leases; separate `Fail[]` results remain handled by the existing policy pending a proven cause. Live-server validation is still needed. A separate, offline-only soil-profile validator for inspecting sparse packages is documented in [tools/README.md](tools/README.md); it does not change runtime behavior or the world.

NULL never targets or retaliates against creative-mode players, including through manual `kill` and `/nullsay ... kill` orders. By default it is neutral to other players until one attacks the commander or a NULL soldier. VexBot automatic player targeting is disabled for the NULL team, while automatic hostile-mob hunting is enabled; food foraging remains a separate low-food behavior. With no player target, each soldier makes an irregular random walk: waypoints are 16–40 blocks from its current position inside a 64-block roaming area around the commander, with occasional random turns, reduced route overlap and a preference against immediately revisiting the previous waypoint. Progress is checked every 10 ticks; a route is replaced on arrival or after 30 seconds without progress. An idle route yields to combat only when a hostile mob is within 12 blocks or the soldier is already fighting; distant mobs do not freeze patrols. During free patrol soldiers use vanilla movement speed, have no Speed effect, and are kept out of sprinting. To let VexBot occasionally scaffold around terrain, `placeblocksmoving` is enabled for a brief six-second window, first after 2.5–5 minutes and then every 5–10 minutes of free roaming; outside that window it stays off unless a real job or fight needs it. The Commander may very rarely make one mace strike against a nearby healthy ordinary Soldier (never the Colonel), only while neutral and idle, with a minimum 10-minute cooldown. Random mining is not started autonomously, to avoid digging into player builds; explicit mining orders are unchanged. Player combat, food foraging, courier work and explicit orders take priority over roaming. Food hunting is separate: a soldier only hunts nearby adult meat animals (cows, mooshrooms, pigs, chickens, sheep or rabbits) when its food level is 6 or lower and it has no edible food in inventory. `null stop` cancels roaming, mob targeting, movement and attacks; `null free` or another order restores the appropriate behavior.

Idle patrol checks that a waypoint is dry and that the sampled ground corridor beyond its starting point does not cross water or lava. If a bot is already in liquid, it may attempt to leave from that starting cell, but subsequent samples must be dry. If no dry route is found, NULL cancels the stale idle `goto` and retries later instead of choosing a wet waypoint. The periodic scaffold window may help around ordinary terrain, but this is not a guarantee that a bot can bridge every body of water; unsafe routes are skipped.

After a target dies or the owner disconnects, the soldiers remain in the world; session and test timeouts are disabled by default. Each active NULL session runs `vexbot settings leavewhenempty off`, so VexBot does not kick all soldiers after 30 seconds without a human player. The bots remain VexBot fake players (`ServerPlayer` entities): the multiplayer server-list count includes them, but this does not turn them into authenticated Mojang/Microsoft accounts or human players for third-party host/accounting systems. The army leaves through `/nullcannon stop`, loss of the control totem, or `null "thanks"` / `нулл «спасибо»`; bot departure and dismissal notices go only to the session owner, not global chat. When VexBot fake players join or leave, NULL Cannon invalidates the cached server status so the vanilla multiplayer server-list player count refreshes and includes them.

### Addressed soldier requests (`/nullsay`)

Only an OP can issue this command, and it addresses a bot in that operator's own active army. Examples: `/nullsay ___________ "убить Alex"`, `/nullsay авренин "найди Alex"`, `/nullsay авренин "следуй за мной"`, `/nullsay авренин "наруби дубовые брёвна 32"`, and `/nullsay awrenin "chop down logs"`. Cyrillic spellings of bot/player nicks match their Latin names (`авренин` → `awrenin`; `в` → `w`). Kill/find verbs work in Russian or English. Mining accepts variants such as `вскопай`, `накопайте`, `выкопай`, `добывай`, `наруби`, `сруби`, `dig`, `mine`, `harvest`, `gather`, and `chop down`, plus courtesy leads such as `please` / `пожалуйста`. Multi-word item names stay together; amount is optional, and without one the soldier mines until its suitable tool breaks. Mining recognizes common Russian resource names and vanilla item/block IDs, and searches loaded blocks within 16 horizontal and 32 vertical blocks of the soldier. `дерево` / `logs` searches all vanilla logs and stems; species names such as `дубовые брёвна` / `oak logs` select that wood family. `stone` maps to cobblestone drops and searches both `stone` and `cobblestone`; an explicit `булыжник` / `cobblestone` request searches only actual cobblestone blocks, so it will not tunnel through natural stone. A block ID such as `cobbled_deepslate` targets that block type, not natural `deepslate`; quoted multi-word Russian names are supported. These filters match block type, not provenance: the mod cannot tell who placed a matching block. Ore IDs normalize to their normal drops (`iron_ore` → `raw_iron`, `nether_gold_ore` → `gold_nugget`); it does not use Silk Touch. VexBot TeamMine is isolated to each miner and selects an appropriate tool from its inventory; move soldiers closer if the target block is outside the loaded search area.

### Automatic death-drop delivery

No chat command is needed. During an active session the mod captures fresh drops near a player's death and assigns them to one available nearby soldier, not directly to the leader. That specific carrier walks to the session owner and throws the captured stacks toward them; the thrown items are owner-locked so only the leader can pick them up. Drops are reserved for up to five minutes while a carrier is unavailable or has no inventory space; any remainder stays at the death site. This requires the carrier and leader to be in the same dimension. No delivery is possible when there are no loose drops (for example, with `keepInventory`); only fresh drops close to the death position are tracked.

### Installation

1. Download `nullcannon-2.0.24.jar` from `nullcannon-mod/build/libs/` (or the GitHub release) and drop it **only into the server's `mods/` folder**. Do not put it on clients.
2. The server needs Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3 and VexBot 3.3.35+mc26.3 or newer in `mods/` as well (3.3.59+mc26.3 is the current reviewed release).
3. Set `pause-when-empty-seconds=0` in `server.properties` (a paused server never places bots). NULL Cannon also turns VexBot `leavewhenempty` off when it starts a session; this keeps the fake players connected but does not convert them to real authenticated accounts.
4. Start the server once. `config/nullcannon.json` is created next to the other mods' configs; edit it, then `/nullcannon reload`.
5. OP the operator (`op <name>`). If `config/nullcannon.json` already exists, set `ringRadius` to `35.0` and optionally `pearlLaunchSpeed` to `1.15`; new installations receive these values automatically. For large modpacks, set `gameplay.command-suggestions: false` in `config/Geyser-Fabric/config.yml` and restart the server; this prevents Bedrock command-tree packets from exceeding the client's limits.

### Configuration

`config/nullcannon.json` is generated from `nullcannon-mod/src/main/resources/nullcannon.default.json`. Missing keys are merged on start; existing configs get one-time migrations for movement, tools, officer equipment, idle behavior (`ignorecreative`, `wanderwhenidle`, `pickuplot`), removal of the default Speed effect, idle sprint-jump building control, persistent-session defaults and the `targetbots false` friendly-fire fix. Legacy defaults `12000` (`sessionTimeoutTicks`), `200` or `1200` (`testAutoFinishTicks`) and `abortIfOwnerOffline: true` are changed to the new no-timeout defaults; other explicit timeout values are preserved.

| Key | Default | Meaning |
|---|---|---|
| `team` | `nullcannon` | VexBot team that holds the soldiers |
| `pearlCount` | `25` | Pearls per shot |
| `testPearlCount` | `1` | Pearls in `/nullcannon test` |
| `civilizationPearlCount` | `50` | Total NULLs in `/nullcannon give civilization` |
| `civilization.maxBlocksPerTick` | `256` | Upper bound for builder interactions per tick; work is also limited by joined builders and a hard cap of 256 |
| `dropHeight` | `50.0` | Pearls spawn this many blocks above the bobber |
| `ringRadius` / `ringStartAngleDegrees` / `pearlVerticalJitter` | `35.0` / `0.0` / `0.8` | Radial landing radius (70-block diameter), fan rotation and legacy jitter field |
| `pearlLaunchSpeed` / `pearlMaxFlightTicks` | `1.15` / `400` | Inward launch speed and safety limit for a pearl that never lands |
| `spawnPerTick` / `equipPerTick` | `3` / `1` | How many soldiers are spawned / equipped per tick (keeps the server smooth) |
| `botJoinTimeoutTicks` / `equipDelayTicks` | `300` / `10` | Time VexBot gets to join a bot before it is considered lost; delay before equipping |
| `completionGraceTicks` | `60` | Legacy completion setting; target death no longer dismisses the army |
| `sessionTimeoutTicks` | `0` | Session timeout in ticks; `0` disables it |
| `abortIfOwnerOffline` | `false` | Whether to finish the session when the owner disconnects |
| `lootSweepRadius` | `4.0` | Radius used to delete dropped items around a soldier and the retreat point |
| `targetVisibilityRange` | `70.0` | Maximum server-side distance for adding a loaded player to the VexBot target list; editable without rebuilding |
| `neutralUntilAttacked` | `true` | Ignore players until they damage the commander or a NULL soldier |
| `namePrefix` / `nameHexDigits` | `NULL_` / `8` | Legacy compatibility fields; generated fallback usernames ignore the prefix and contain no `NULL` prefix |
| `testUseTeamTargeting` | `true` | Legacy compatibility key; `/nullcannon test` always uses the real team targeting/movement/attack path |
| `testAutoFinishTicks` | `0` | Test-session safety timeout; `0` disables it |
| `retreat` | `minecraft:overworld, 0, 300, 0` | Where soldiers are teleported before removal |
| `commands` | see below | Every VexBot/vanilla command as a template |
| `commands.movementTeamSetup` | `placeblocksmoving true`, `buildup true`, `buildupminheight 1` | Applies building movement settings to temporary mining teams |
| `commands.commanderEquip` / `commands.colonelEquip` / `commands.commanderSetup` | see `nullcannon.default.json` | Officer equipment and the Commander's VexBot ability setting |

Command templates use the placeholders `{name}` (bot name), `{x}` `{y}` `{z}` (coordinates), `{owner}` (player name), `{team}` and `{dim}` (dimension id). Lists run top to bottom; every line is one full command line executed through the server command dispatcher with full permissions and without output. When a VexBot update changes its syntax, edit the JSON file only, no rebuild is needed.

### VexBot commands used here and compatibility checks

Earlier live command tests were run on VexBot 3.3.29. For the current minimum (3.3.35+) and latest reviewed Fabric release (3.3.59+mc26.3), the TeamMine public method signature and selected class references were checked from the local JAR; a fresh command-tree capture and live PvP/movement test remain pending. The syntax and `yes` entries below refer only to the earlier 3.3.29 live tests unless explicitly noted; they do not claim a 3.3.59 live test. The mod uses:

| Template | Syntax observed in 3.3.29 | Earlier live test |
|---|---|---|
| `vexbot spawn <name> <x> <y> <z>` | `spawn name <name> pos <pos>` | yes: bot joined about 1 s later, `vexbot list` shows it |
| `vexbot team create <team>` | `team create teamName <team>` | yes |
| `vexbot team create <team> addplayer <player>` | `team create teamName addplayer player <player>` | yes (player must be online) |
| `vexbot team create <team> addbot <bot>` | `team create teamName addbot bot <bot>` | yes |
| `vexbot team <team> targets mode <none\|all\|specific\|teams>` | `team teamName targets mode mode <mode>` | yes; this mod uses `specific` and synchronizes targets itself |
| `vexbot team <team> targets add/remove <player>` | `team teamName targets add/remove player <player>` | tested on 3.3.29; not re-tested on 3.3.59 |
| `vexbot attack <bot> <player>` / `vexbot attack stop <bot>` | `attack <botName> <playerName>` / `attack stop <botName>` | tested on 3.3.29; not re-tested on 3.3.59 |
| `vexbot team <team> settings <setting> <value>` | `team teamName settings setting <setting> value <value>` | yes, including confirmed `attackrange 64` |
| `vexbot teamplaystyle <team> aggressive` | `teamplaystyle <team> <style>` | tested on 3.3.29; assigned once after all soldiers join |
| `vexbot team <team> settings usebows true` | `team teamName settings setting usebows value true` | enables VexBot's native ranged controller; surface soldiers still use swords because they have no bow |
| `vexbot team <team> settings useelytramace true` | `team teamName settings setting useelytramace value true` | enables VexBot's native elytra-mace controller; the `elytramace` difficulty knob alone does not enable the technique |

| `vexbot settings <setting> <value>` (global) | `settings setting <setting> value <value>` | yes: `autotarget`, `targetplayers`, `targetbots`, `gamelogs` |
| `vexbot kill <name>` | `kill name <name>` | yes, drops the inventory, so we `clear` first |
| `vexbot list`, `vexbot team list`, `vexbot team <team> members list`, `vexbot team <team> targets list` | same tree | used for manual verification |

This release synchronizes targets every 10 ticks. Follow/formation ignores waypoint drift under 1.5 blocks, normally resends `vexbot goto` no more than once per 20 ticks, and bypasses that cooldown only for a correction of at least 20 blocks. A heading is derived from accumulated horizontal travel (0.35-block threshold), smoothly turns from actual movement, and never uses look direction; slots are projected onto standable ground so small height changes do not rebuild the formation. All follow modes keep a full 360° circle around the target while stationary or moving; the 50-NULL civilization circle expands with roster size to roughly 20 blocks radius. Bots currently targeting a hostile retain that combat target. Civilization guard circles also scale with the joined roster. Guard/approach maintain spaced perimeter slots, and retreat points stay 16 blocks from the target instead of moving away as the soldiers run. VexBot VexNav (default ON), and team settings `buildup true`, `buildupminheight 1`, and `placeblocksmoving true` remain enabled. The 3.3.29 `ScaffoldController` was observed scanning inventory slots 0–35 and the offhand for safe block items; the mod supplies two 64-block cobblestone stacks and mining tools. Individual mining uses the public `TeamMine.startFiltered` API and temporarily moves the miner into its own VexBot team; the method signature was confirmed in the 3.3.59 JAR, but runtime behavior has not been tested on that version. Each TeamMine job now covers a real 25×25×17 working region around a discovered matching block instead of a one-block region, allowing VexBot to approach and continue finding matching blocks through normal terrain. Group mining can use a shared item count or continue until each miner's matching tool breaks; `null stop` cancels it and returns miners to the main team. Team `autotarget`/`targetmobs` are enabled and team `targetplayers` is false so neutral players are not auto-selected; idle goto yields to hostile-mob combat. Global `targetbots` must remain false while temporary teams exist; otherwise VexBot can treat the separated NULL soldiers as enemies. The Commander wears an enchanted netherite chestplate with Silence trim and quartz material and carries enchanted elytra in inventory; the Colonel wears the same trimmed chestplate. Both officers receive enchanted netherite spears. `usebows true` is explicitly enabled on the NULL team, so artillery uses VexBot's ranged bow controller through `vexbot attack`; surface soldiers have no bow and remain on the sword controller. The crossbow is not issued because VexBot otherwise keeps selecting it and slows the artillery role. `useelytramace true` is explicitly enabled on the VexBot team; the invalid per-bot `elytramace 5` difficulty command was removed from defaults and is also removed from existing configs by a one-time migration. Flyers receive the native VexBot elytra-mace controller after the mace, wind charges, rockets, spear and inventory elytra have been installed.

Vanilla commands used: `item replace entity <bot> armor.<slot> with <item>[enchantments] 1`, `item replace entity <bot> weapon.mainhand|weapon.offhand with ...`, `item replace entity <bot> inventory.9|inventory.10 with minecraft:cobblestone 64`, `effect give <bot> <effect> <seconds> <amplifier> true`, `clear <bot>`, `execute in <dim> run tp <bot> <x> <y> <z>`, `execute as <owner> run msg @s done`.

### Building

Requirements: JDK 25. Minecraft 26.3 is shipped unobfuscated, so the build uses the non-remapping `net.fabricmc.fabric-loom` plugin and no mappings line.

```bash
cd nullcannon-mod
./gradlew build
# result: nullcannon-mod/build/libs/nullcannon-2.0.24.jar
```

(Windows: `gradlew.bat build`. The Gradle wrapper downloads Gradle 9.9.4, Minecraft 26.3 and Fabric API from the Fabric/Mojang Maven repositories.)

### Test checklist

1. **Clean start.** Put the jar in `mods/` and start the server. Verify `nullcannon 2.0.24`, `[NULL Cannon] loaded (server side only)` and `[NULL Cannon] config loaded from .../config/nullcannon.json`; `config/nullcannon.json` exists; no stack traces; session timeout defaults are `0`.
2. **`/nullcannon test`.** As an OP run `/nullcannon test` and cast/reel the rod. Expect the Commander `___________` wearing the Silence/Quartz trimmed chestplate, with enchanted elytra in inventory plus its mace/wind charges/spear and tools. The test army remains until `/nullcannon stop` or totem loss unless an explicit test timeout is configured.
3. **Full drop.** `/nullcannon` and fire once: 25 pearls, 25 soldiers. `vexbot team <team> targets list` shows `mode = specific`; a nearby loaded player is added, while the owner is excluded by default (the owner's explicit `null attack me` order opts in), and soldiers or distant/unloaded players are not. The radius-35 / diameter-70 trajectory and this new target filter still need a fresh live-server run; the previous live test covered the Bedrock connection and the earlier radius-75 build.
4. **Control totem loss.** During a session run `clear <owner>` (or throw the totem away). The session logs `control totem lost`, performs the full cleanup and sends `done`.
5. **No loot.** After `done`, `vexbot list` does not show any session bot and there are no dropped items near the retreat point (`/execute if entity @e[type=item,distance=..5]` around `0 300 0`).
6. **Settings restored.** After a finished session the global `vexbot settings autotarget` and `targetbots`, plus the NULL team's `autotarget` and `targetmobs`, show `off` (see `teardown`); team `targetplayers false` is intentionally retained to preserve player neutrality.
7. **Chat orders and neutral behavior.** Test Cyrillic nick matching with `/nullsay авренин "найди Nick"` when the bot is named `awrenin`. Test Russian/English mining verbs and multi-word items: `null вскопай землю 4`, `null please chop down дубовые брёвна 4`, `/nullsay авренин "наруби дубовые брёвна 3"`, and mining without an amount until tool break. `дерево` / `logs` should search multiple wood types; verify `null stop` cancels mining and returns miners to the main team. Also regression-test `null neutral`, kill/find, and the 13/12 and 8/8/9 target splits.
8. **Stop and dismiss.** While the army attacks/follows a player and one bot has a `/nullsay` task, send `null stop`; verify movement, attacks, personal tasks, roaming and mob targeting all stop without removing bots. Send another order and verify idle behavior is restored; then send `null thanks` and verify every removed bot gets a “left the game” line in chat.
9. **Creative and idle behavior.** A creative player must not be added as a target or attacked by neutral retaliation, `null kill` or `/nullsay ... kill`; `find` may still approach them. With no player target, verify long irregular walks across the 64-block area, no short repeated loops or formations, ordinary walking without Speed or sprinting, and a brief scaffold window only every several minutes. Routes should change on arrival or after 30 seconds without progress; combat/food tasks interrupt the patrol. Confirm random mining does not start (explicit `null mine` remains available). Very rare Commander sparring may target only a nearby healthy ordinary Soldier, never the Colonel. Verify adult meat-animal hunting only at food level ≤6 with no edible inventory food.
10. **Death-drop courier.** Kill a player who drops items in the same dimension. Verify a single available soldier gets the captured items, approaches the leader, and throws them toward the leader; confirm another nearby player cannot pick up the owner-locked items. Test full soldier inventory and `keepInventory` as well.
11. **Reach and fight.** On a live VexBot 3.3.59 server, test a target on a one-block ledge, a taller platform and behind a long obstacle. Check VexNav routing, tower-up, sprint-jump block placement, cobblestone consumption, aggressive team playstyle and sword attacks, plus native shield timing/axe openings in a close player fight. No terrain or PvP test on 3.3.59 has yet been run.
12. **Stable formations and neutral mob combat.** In neutral mode, verify that a skeleton/zombie/spider interrupts idle goto and is attacked, while neutral and creative players are not auto-selected; run `null stop` during combat. For follow/ranks, test head-only turns while standing, slow and diagonal walking, stopping, sharp reversal, climbing and descending 1–2 blocks, and switching FOLLOW → FORMATION → STOP. There must be no continuous goto resets. Verify both officers wear the trimmed chestplate and the Commander has enchanted elytra in inventory.
13. **Optional skin and liquid-safe roaming.** If SkinsRestorer is installed, verify every joining NULL bot receives the skin for `289uqwa98syhfi`; without it, spawning/equipping must still succeed. In idle mode, test dry routes beside, toward and around water and lava; bots should receive no waypoint whose sampled route crosses either liquid after departure (a bot already in liquid may try to exit), and should wait/retry when no safe route exists. Verify that scaffold use is not treated as a guarantee of crossing liquids.

### Notes and limits

* **Bedrock disconnect with `MALFORMED_PACKET`, `packetCauseId: 76`, or `too many input elements, expected no more than 250`:** this is emitted by Geyser before gameplay reaches NULL Cannon. It is commonly caused by the very large command tree in a modded server, especially when `gameplay.command-suggestions: true`. Set it to `false` under `gameplay` in `config/Geyser-Fabric/config.yml`, restart the server, and test again. If the server uses MCXboxBroadcast/NetherNet, also test a direct Geyser connection without the broadcast extension; the log should no longer show the NetherNet violation. NULL Cannon does not register custom blocks, entities, client packets, or resource packs.

* The first two usernames are reserved for the Commander (`___________`) and a random alphanumeric Colonel name with exactly two underscores. Remaining soldiers use the 37 ordinary scrambled usernames on the [Minor Characters: NULL page](https://unstable-universe-mc.fandom.com/wiki/Minor_Characters:_NULL). All names are collision-checked against online players and the current army; if a required role name is occupied, that spawn is skipped rather than duplicated.

* VexBot team-level `autotarget` did not make the bots hunt in our tests; only the **global** `vexbot settings autotarget true` did. The mod enables global `autotarget` during a session and sets `targetbots false` so miners in separate temporary teams cannot attack one another. If your server normally has global `targetbots on`, change the `targetbots false` line in `teardown` to `vexbot settings targetbots true` to restore that server preference after cleanup; do not enable it in `setup`.
* VexNav is enabled by default in VexBot 3.3.59. NULL Cannon additionally enables team `buildup` (towering starts with a target just one block higher) and `placeblocksmoving`, and equips 128 cobblestone per soldier. Those tools cover different terrain cases, but they do not guarantee access through every obstruction or world setting. Placed cobblestone remains in the world after the soldier is removed; only bot inventories and dropped items are cleared.
* VexBot 3.3.59 exposes `attackrange` (2–64 blocks), but no confirmed command-level visibility or loaded-chunk filter. NULL Cannon therefore uses the verified `specific` target commands plus a server-side check of dimension, loaded chunk and configurable `targetVisibilityRange` (70 by default). No server raycast is used to reject a target before VexBot navigation; VexBot itself still has a confirmed 64-block attack-range ceiling. Server code cannot know a Bedrock client's personal render distance exactly; targets outside the bot's loaded/visible server view are nevertheless excluded.
* A pearl that passes through a thin surface lands in the cave below it, so a soldier can appear underground; this is the same behaviour as VexBot's own NULL pearl drop.
* Cross-dimension teleport of fake players can disconnect them (`vexbot kill` then reports "No targets matched"). The retreat point is in the overworld by default; keep it in the same dimension you fire from.
* VexBot bots are fake players, so a server that forbids online-mode bots or restricts the player list may reject them; this is outside the scope of the mod.

---

## Русский

### Что это

Полностью **серверный** мод для Minecraft Java Fabric **26.3**: орбитальная пушка эндер-жемчуга, которая превращает каждую упавшую жемчужину в **NULL-солдата VexBot** (незерит, зачарованный щит с чёрным флагом, серым ромбом и белым кругом, боевые баффы), атакующего только подходящих видимых игроков в загруженной области; владелец защищён по умолчанию, но может явно разрешить армии атаковать себя, а боты сессии никогда не становятся целями друг для друга. Отдельный помеченный тотем владельца по-прежнему нужен для контроля сессии.

Всё работает на сервере только с ванильными предметами, звуками и частицами, поэтому **игроки Bedrock через Geyser + Hydraulic не ставят никаких модов**, и Java-игрокам мод тоже не нужен.

* Minecraft 26.3, Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3, Java 25
* Нужен **VexBot 3.3.35+mc26.3 или новее** для штатной тактики щита/топора; совместимость статически проверена на **3.3.59+mc26.3**. Ботами управляет VexBot, NULL Cannon сам фейк-игроков не создаёт.
* Необязательно: **SkinsRestorer**. Если его команда `skin` зарегистрирована, NULL Cannon запрашивает скин аккаунта `289uqwa98syhfi` для каждого вошедшего бота; SkinsRestorer не является обязательной зависимостью.
* Только сервер (`"environment": "server"`), лицензия MIT. Copyright (c) 2026 `al_cull`; любой человек может использовать, изменять, копировать, публиковать и распространять код на условиях MIT из файла `LICENSE`.

Офлайн-проверка почвенных профилей и sparse-пакетов цивилизаций описана в [tools/README.md](tools/README.md); она работает с файлами manifest/package и не меняет мир или runtime executor.

### Как это работает

1. Оператор вводит `/nullcannon` (или `/nullcannon give`). Мод запоминает UUID оператора и выдаёт два помеченных ванильных предмета: **одноразовую удочку** (`minecraft:fishing_rod`, damage 63, то есть 1/64 прочности) и **контрольный тотем** (`minecraft:totem_of_undying`). Оба содержат уникальную метку в `minecraft:custom_data`. Команда `/nullcannon give notview` запускает тот же NULL, но до приказа `нулл заряжай` боты остаются без надетой брони и невидимы.
2. Оператор забрасывает удочку. Мод запоминает поплавок на серверном тике (заброс и сматывание одинаково видны для Java и Bedrock). Когда поплавок смотан, упал или заменён, пушка стреляет в его позицию.
3. Все **25 эндер-жемчугов** (1 в `/nullcannon test`) появляются в одной точке прямо над местом удара удочкой на высоте `Y + 50`, каждая отслеживается по UUID каждый тик. Оттуда они сразу расходятся веером наружу и вниз по разным радиальным направлениям к окружности радиусом **35 блоков** — то есть диаметром 70 блоков; они больше не стартуют с большой орбитальной окружности.
4. В точке приземления мод вызывает `vexbot spawn`: сначала появляются Commander `___________` и Colonel со случайным ником, содержащим ровно две подчёркивания, затем обычные солдаты. В обычном режиме все получают зачарованную незеритовую броню, оружие, чёрный щит с серым ромбом и белым кругом, кирку, лопату, топор, мотыгу, факелы, еду и блоки для строительства. Щит имеет Unbreaking III и Mending; в режиме `notview` предметы выдаются теми же командами, но броня снимается со слотов; невидимость действует до приказа зарядки. Командир и полковник также получают зачарованное копьё с Lunge V; Commander дополнительно получает булаву, элитры, заряды ветра и ракеты.
5. Команде выставляется `targets mode specific`, владелец добавлен в её ростер. Пока NULL нейтрален к игрокам, если никто не атаковал командира или солдата. Цели и позиции строя пересчитываются каждые 10 тиков, но `vexbot goto <bot> <x> <y> <z>` повторно отправляется только при смене цели или заметном сдвиге точки — без постоянного сброса маршрута. Для разных препятствий сочетаются три пути VexBot: VexNav (включён по умолчанию) обходит стены; командный `placeblocksmoving` ставит блоки при спринт-прыжках на длинном подходе; `buildup` с `buildupminheight 1` строит башню к цели выше бота. Когда все солдаты подключились, команде назначается стиль VexBot `aggressive`. Мечевой и луковой PvP-контроллеры VexBot получают назначенную цель; арбалет намеренно не выдаётся, чтобы артиллеристы не держали его постоянно. Начиная с VexBot 3.3.35, его штатный SMP AI тактически поднимает щит, делает shield bait и использует окна для топора; NULL Cannon не удерживает щит принудительно и не мешает этим решениям. Это относится к PvP-контроллеру VexBot при наличии щита, но не гарантирует блок от любого угла или каждого дальнего удара.
6. Каждые 10 тиков мод синхронизирует онлайн-игроков в загруженной области и настраиваемом `targetVisibilityRange` (70 блоков). Владельцы, боты сессии, зрители, устранённые игроки, игроки в другом измерении и вне области исключаются; предел VexBot `attackrange` — 64 блока. Глобальные `autotarget` и `targetplayers` включаются на сессию, а `targetbots` принудительно выключается, чтобы солдаты в отдельных временных командах для добычи не нападали друг на друга.
6. Армия стоит в строю в порядке: оператор-лидер, Commander, Colonel, затем солдаты. Сессия остаётся активной после уничтожения целей и выхода владельца. По умолчанию тайм-ауты отключены; завершить армию можно `/nullcannon stop`, потерей контрольного тотема или явной командой ухода.

Если установлен **SkinsRestorer**, после входа каждого NULL-бота мод выполняет команду установки скина аккаунта `289uqwa98syhfi`. Если SkinsRestorer отсутствует, создание и экипировка ботов продолжаются как обычно.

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
| `/nullcannon give super` | OP уровень 2 | Запускает 25 ботов: Commander и Colonel с полной экипировкой NULL и дополнительными предметами летунов, 8 мечников поверхности, 7 артиллеристов и 8 летунов. Все три подразделения используют штатный `vexbot attack`: мечники — мечевой PvP-контроллер VexBot, артиллеристы — встроенную логику лука VexBot; арбалет им не выдаётся, чтобы они не держали его постоянно, летуны — подтверждённый `elytramace` с зарядами ветра, булавой и элитрами в инвентаре. NULL Cannon выдаёт щит, но не удерживает его поднятым; штатный PvP AI VexBot 3.3.35+ управляет таймингом блоков. Поведение 3.3.59 нужно проверить в живом бою. |
| `/nullcannon give notview` | OP уровень 2 | Тот же NULL без надетой брони и с невидимостью до приказа `нулл заряжай`; после зарядки экипировка надевается, невидимость действует 5 минут |
| `/nullcannon give civilization` | OP уровень 2 | Запускает ростер строителей (50 по умолчанию); после приказа лидера executor назначает строителям разные клетки от точки старта наружу, вместо рассылки всего ростера к дальним краям пакета. Если готовых целей нет — отправляет их к разным целям без загруженного чанка/прочной опоры вместо полного простоя. Для установки выбирается прочная грань соседнего блока, точка клика ставится в центр грани; взаимодействие выполняется только в пределах 4 блоков от глаз строителя. Камень как ожидаемая цель задан манифестом и не означает, что executor копает: он только пытается поставить блок взаимодействием строителя. Лог различает причины ожидания/пропуска; неустанавливаемые блоки и цели без прочной опоры (после 600 тиков ожидания) пропускаются, чтобы не блокировать пакет. После отсутствия доступных целей executor также не повторяет полный скан на каждого строителя; прямой записи блоков модом нет. Лог `fd41859` показывает неудачные попытки поставить ожидаемый камень и одну цель без прочной опоры в конце, но не доказывает добычу камня. Новые тайм-ауты требуют проверки на живом сервере. |
| `/nullcannon test` | OP уровень 2 | То же, но 1 жемчужина и 1 бот; используется настоящий путь выбора цели, движения и атаки. По умолчанию сессия не завершается ни после смерти целей, ни по тайм-ауту; атака повторяется после экипировки |
| `/nullcannon stop` | OP уровень 2 | Завершает собственную сессию с полной очисткой |
| `/nullcannon status` | OP уровень 2 | Список живых сессий (владелец, фаза, солдаты) |
| `/nullcannon reload` | OP уровень 2 | Перечитывает `config/nullcannon.json` |
| `/nullsay <ник-бота> "убить <Ник>"` | OP уровень 2 | Даёт одному боту приказ атаковать указанного игрока |
| `/nullsay <ник-бота> "найти <ник>"` | OP уровень 2 | Просит одного бота найти указанного онлайн-игрока в том же измерении |
| `/nullsay <ник-бота> "вскопай/накопай/наруби <предмет> [сколько]"` | OP уровень 2 | Русские и английские синонимы, многословные предметы; без количества добывает до поломки инструмента |

Количество считается по фактическим предметам-дропам. Можно писать `вскопай`, `копай`, `накопай`, `выкопай`, `добывай`, `наруби`, `сруби`, а по-английски — `dig`, `mine`, `excavate`, `harvest`, `gather`, `chop down`, `cut down` и другие варианты; количество необязательно. Названия предметов могут состоять из нескольких слов и заключаться в кавычки/гильеметы. `дерево`/`logs` охватывает ванильные породы брёвен и стеблей, а `дубовые брёвна`/`oak logs` выбирает дуб. Кириллический ник сопоставляется с латинским: `/nullsay авренин ...` найдёт `awrenin` (`в` → `w`; остальные русские буквы транслитерируются). Например, `камень`/`stone` даёт булыжник (без Silk Touch), обычная золотая руда — `raw_gold`, а `nether_gold_ore` — `gold_nugget`. Если явно запросить `булыжник`/`cobblestone`, боты ищут только блоки булыжника, а запрос `«колотый глубинный сланец»` / `cobbled_deepslate` — только блоки `cobbled_deepslate`, не природный `deepslate`. Так же работают другие vanilla block IDs, например `andesite` или `polished_deepslate`; русское многословное название можно вводить в кавычках/гильеметах. Фильтр распознаёт тип блока, но не автора установки: армия может подобрать любой соответствующий блок в радиусе поиска, не только поставленный ею.


### Управление армией через чат

Большинство команд чата принимает только OP — владелец активной сессии. Владелец без OP может только явно направить собственную армию на себя и остановить этот приказ; он остаётся владельцем сессии. Команды вводятся без `/`, в формате `null "command"` или `нулл «команда»`; адресный `/nullsay` доступен только OP и направляется боту именно в его собственной армии:

Кириллическое написание ника принимается вместо латинского: `авренин` найдёт бота `awrenin` (например, `а` → `a`, `в` → `w`, `р` → `r`, `н` → `n`).

* `null guard "nick"` / `нулл охраняйте «ник»`
* `null kill "nick"` / `нулл убейте «ник»`
* `null attack me` / `нулл убейте меня` — разрешает собственной армии атаковать вызвавшего игрока; в творческом режиме он по-прежнему защищён. Отменить приказ: `null stop` / `нулл стоп`.
* `null thanks` / `нулл спасибо` — армия удаляется; сообщения об уходе и роспуске получает только лидер
* `null to "nick"` / `нулл к «ник»` — телепортирует весь активный ростер по кругу вокруг игрока
* `null from "nick"` / `нулл от «ник»` — отходит в фиксированную точку в 16 блоках от цели, а не уводит её дальше каждый тик
* `null follow "nick"` / `нулл следуйте «ник»` — в обычном режиме, пока цель стоит, NULL располагаются кругом, а при движении следуют колонной по одному; в цивилизации весь отряд держится расширенным кругом и при движении (примерно 20 блоков радиуса при 50 NULL). Направление берётся из перемещения, не из поворотов головы
* `null ranks N` / `нулл шеренга по N` — следует за командиром устойчивыми рядами; предел равен размеру активного ростера (обычно 25, в цивилизации по умолчанию 50)
* `null mine/dig/excavate/harvest/chop down <item> [amount]` / `нулл вскопай/накопай/выкопай/наруби/сруби «предмет» [количество]` — синонимы и многословные названия; количество необязательно. Без числа каждый копает до поломки инструмента или команды `нулл стоп`. `дерево`/`logs` означает все ванильные типы брёвен и стеблей; `дубовые брёвна`/`oak logs` выбирает дуб. Например: `нулл накопай «колотый глубинный сланец» 16` ищет именно `cobbled_deepslate`.
* `null stop` / `нулл стоп` — отменяет движение, атаки и личные приказы, затем удерживает позицию без удаления армии
* `null destroy everyone` / `нулл уничтожьте всех` (также `все`, `destroy all`, `kill all`) — приказывает NULL сражаться со всеми загруженными живыми сущностями во всех загруженных измерениях, включая животных, собак и Вардена. Сущности погибают от обычных атак NULL, а не от мгновенного серверного `kill`; исключаются игроки в креативе/спектаторе/уже умершие, лидер и все NULL-солдаты.
* `null ignore everyone` / `нулл никого не трогать`
* `null neutral` / `нулл нейтрально` — свободно ходит и охотится на враждебных мобов, игнорируя игроков до атаки на командира или солдата NULL
* `null free` / `нулл свободны` — возобновляет независимое блуждание, сохраняя нейтралитет к игрокам
* `null hold position` / `нулл стойте смирно`

NULL никогда не выбирает и не атакует игроков в творческом режиме — в том числе по ручным приказам `kill` и `/nullsay ... убить`. По умолчанию к остальным игрокам армия нейтральна, пока кто-либо не атакует командира или солдата NULL. Если цели среди игроков нет, каждый солдат идёт случайным маршрутом: waypoint находится в 16–40 блоках от текущей позиции, в пределах 64 блоков от командира; направление часто сохраняется, но случайно меняется, маршруты стараются не пересекаться, а последнюю точку солдат не выбирает сразу повторно. Прогресс проверяется каждые 10 тиков; новая точка выбирается по достижении или после 30 секунд без прогресса. Патруль уступает бою только если враждебный моб не дальше 12 блоков или солдат уже сражается; дальний моб не останавливает блуждание. На свободном патруле у солдат обычная скорость, нет эффекта Speed и отключён спринт. Чтобы VexBot иногда строил обход через рельеф, `placeblocksmoving` включается коротким окном на 6 секунд: впервые через 2,5–5 минут, затем раз в 5–10 минут свободного блуждания; в остальное время строительство выключено, если нет работы или боя. Командир очень редко наносит один удар булавой по здоровому обычному солдату рядом (не полковнику), только в нейтральном режиме и без других задач; между ударами не менее 10 минут. Самопроизвольную добычу блоков не запускаем, чтобы не рыть в постройках; добыча по явной команде работает как прежде. Бой, добыча еды, доставка вещей и явные приказы важнее патруля. Охота ради еды отдельная: солдат ищет взрослых животных, дающих мясо (коров, грибных коров, свиней, кур, овец и кроликов), только при уровне еды не выше 6 и полном отсутствии съедобной еды в инвентаре. `нулл стоп` отменяет патруль, охоту на мобов, движение и атаки; `нулл свободны` возобновляет независимое блуждание.

Перед выдачей idle `goto` мод проверяет сухую точку назначения и дискретно проверяет участок земли по маршруту: после стартовой позиции путь, пересекающий воду или лаву, пропускается. Если бот уже находится в жидкости, он может попытаться выйти из стартовой клетки, но все следующие точки должны быть сухими. Если безопасного маршрута нет, NULL останавливает старый idle `goto` и пробует снова позднее. Периодическое строительство может помочь обойти обычный рельеф, но не гарантирует переправу через любой водоём; опасный маршрут пропускается.

После смерти цели или выхода владельца солдаты остаются в мире; штатные тайм-ауты сессии и теста отключены. Армия уходит по `/nullcannon stop`, при потере контрольного тотема либо по `null "thanks"` / `нулл «спасибо»`; уведомления об уходе ботов и роспуске армии видит только лидер, не весь чат. При входе и выходе VexBot fake-player’ов мод сбрасывает кэш статуса сервера, чтобы обновлялся счётчик игроков в меню списка серверов и учитывал NULL.

### Передача дропа после смерти

Команда не нужна: во время активной сессии мод сам замечает свежие предметы возле места смерти и назначает одного свободного ближайшего солдата-курьера. Предметы сначала попадают в инвентарь этого солдата, затем он подходит к лидеру и бросает их в его сторону; подбор выброшенных предметов ограничен UUID лидера, то есть посторонний игрок не сможет забрать их. Пока курьер или свободное место в его инвентаре недоступны, предметы зарезервированы до пяти минут, после чего остаток остаётся доступен в мире. Курьер и лидер должны находиться в одном измерении. При `keepInventory` или отсутствии свежего дропа доставлять нечего; учитываются только свежие предметы рядом с местом смерти.

### Установка

1. Возьмите `nullcannon-2.0.22.jar` из `nullcannon-mod/build/libs/` (или из GitHub Release) и положите **только в папку `mods/` сервера**. Клиентам его не ставить.
2. На сервере должны быть Fabric Loader 0.20.1+, Fabric API 0.169.4+26.3 и VexBot 3.3.35+mc26.3 или новее (сейчас проверен 3.3.59+mc26.3).
3. В `server.properties` поставьте `pause-when-empty-seconds=0` (на сервере в паузе боты не ставятся).
4. Запустите сервер один раз. Создастся `config/nullcannon.json`; отредактируйте его и выполните `/nullcannon reload`.
5. Выдайте оператору OP (`op <name>`). Если `config/nullcannon.json` уже существует, установите `ringRadius` в `35.0`, а при необходимости `pearlLaunchSpeed` в `1.15`; в новой установке эти значения появятся автоматически. Для больших сборок установите `gameplay.command-suggestions: false` в `config/Geyser-Fabric/config.yml` и перезапустите сервер: это не даёт пакету дерева команд Bedrock превысить ограничения клиента.

### Конфигурация

`config/nullcannon.json` генерируется из `nullcannon-mod/src/main/resources/nullcannon.default.json`. Недостающие ключи дописываются при старте; старые конфиги однократно получают настройки idle-поведения (`ignorecreative`, `wanderwhenidle`, `pickuplot`), отключение team-level player auto-targeting, Trim Silence/Quartz в командных шаблонах, удаление стандартного эффекта Speed для спокойной ходьбы, прочие обновления и исправление `targetbots false` против взаимных атак. Значения `sessionTimeoutTicks=12000`, `testAutoFinishTicks=200` или `1200` и `abortIfOwnerOffline=true` мигрируются к отключённым; другие явно заданные лимиты сохраняются.

| Ключ | По умолчанию | Смысл |
|---|---|---|
| `team` | `nullcannon` | Команда VexBot, в которой находятся солдаты |
| `pearlCount` | `25` | Жемчужин за выстрел |
| `testPearlCount` | `1` | Жемчужин в `/nullcannon test` |
| `civilizationPearlCount` | `50` | Всего нуллов в `/nullcannon give civilization` |
| `civilization.maxBlocksPerTick` | `256` | Верхний предел взаимодействий строителей за тик; работа также ограничена числом подключённых NULL-строителей и внутренним пределом 256 |
| `dropHeight` | `50.0` | На сколько блоков выше поплавка появляются жемчужины |
| `ringRadius` / `ringStartAngleDegrees` / `pearlVerticalJitter` | `35.0` / `0.0` / `0.8` | Радиус разлёта (диаметр 70 блоков), поворот веера и устаревшее поле дрожания |
| `pearlLaunchSpeed` / `pearlMaxFlightTicks` | `1.15` / `400` | Скорость запуска внутрь и предел на случай, если жемчужина не приземлится |
| `spawnPerTick` / `equipPerTick` | `3` / `1` | Сколько солдат создаётся / экипируется за тик (чтобы не нагружать сервер) |
| `botJoinTimeoutTicks` / `equipDelayTicks` | `300` / `10` | Время на подключение бота VexBot; пауза перед экипировкой |
| `completionGraceTicks` | `60` | Устаревшая настройка; смерть целей больше не завершает армию |
| `sessionTimeoutTicks` | `0` | Тайм-аут сессии отключён (`0`); положительное значение включает ограничение |
| `abortIfOwnerOffline` | `false` | Выход владельца сам по себе не завершает сессию |
| `lootSweepRadius` | `4.0` | Радиус удаления выпавших предметов у солдата и в точке отхода |
| `targetVisibilityRange` | `70.0` | Максимальная серверная дистанция добавления видимого игрока в список целей VexBot; меняется без пересборки |
| `neutralUntilAttacked` | `true` | Игнорировать игроков до тех пор, пока они не нанесут урон командиру или солдату NULL |
| `namePrefix` / `nameHexDigits` | `NULL_` / `8` | Устаревшие поля совместимости; случайные запасные ники больше не получают префикс `NULL` |
| `testUseTeamTargeting` | `true` | Устаревший ключ совместимости; `/nullcannon test` всегда использует настоящий путь выбора цели, движения и атаки |
| `testAutoFinishTicks` | `0` | Тайм-аут тестовой сессии отключён (`0`); положительное значение включает ограничение |
| `retreat` | `minecraft:overworld, 0, 300, 0` | Куда телепортируются солдаты перед удалением |
| `commands` | см. ниже | Все команды VexBot/ванилла в виде шаблонов |
| `commands.teamAutoTarget` | `vexbot team {team} settings autotarget {value}` | Включает mob auto-target именно на уровне команды VexBot (global setting для участника команды недостаточно) |
| `commands.teamTargetPlayers` | `vexbot team {team} settings targetplayers false` | Блокирует автономный PvP-выбор игроков в NULL team, не отменяя явный приказ `vexbot attack` |
| `commands.movementTeamSetup` | `placeblocksmoving true`, `buildup true`, `buildupminheight 1` | Настройки строительного движения для временных mining-команд |
| `commands.commanderEquip` / `commands.colonelEquip` / `commands.commanderSetup` | см. штатный JSON | Экипировка офицеров и настройка способности VexBot командира |

Плейсхолдеры: `{name}` (имя бота), `{x}` `{y}` `{z}` (координаты), `{owner}` (имя игрока), `{team}`, `{dim}` (id измерения). Списки выполняются сверху вниз, каждая строка — одна полная команда через диспетчер команд сервера с полными правами и без вывода. Если VexBot поменяет синтаксис, достаточно отредактировать JSON-файл, пересобирать `.jar` не нужно.

### Совместимость и команды VexBot

Ранее команды тестировались вживую на VexBot 3.3.29. Для 3.3.59 статически проверены публичная сигнатура `TeamMine.startFiltered` и наличие используемых командных классов; свежий снимок Brigadier-дерева и игровой тест на 3.3.59 пока не выполнены. Поэтому отметки «да» ниже относятся к прежним живым проверкам, а не к новой версии. Используются:

| Шаблон | Синтаксис, наблюдавшийся в 3.3.29 | Ранее проверено вживую |
|---|---|---|
| `vexbot spawn <name> <x> <y> <z>` | `spawn name <name> pos <pos>` | да: бот заходит через ~1 с, виден в `vexbot list` |
| `vexbot team create <team>` | `team create teamName <team>` | да |
| `vexbot team create <team> addplayer <player>` | `team create teamName addplayer player <player>` | да (игрок должен быть онлайн) |
| `vexbot team create <team> addbot <bot>` | `team create teamName addbot bot <bot>` | да |
| `vexbot team <team> targets mode <none\|all\|specific\|teams>` | `team teamName targets mode mode <mode>` | да; мод использует `specific` и сам синхронизирует цели |
| `vexbot team <team> targets add/remove <player>` | `team teamName targets add/remove player <player>` | команда проверялась на 3.3.29; радиус/фильтр на 3.3.59 не тестировались |
| `vexbot team <team> settings <setting> <value>` | `team teamName settings setting <setting> value <value>` | да, включая подтверждённый `attackrange 64` |
| `vexbot teamplaystyle <team> aggressive` | `teamplaystyle <team> <style>` | применяется после подключения солдат; синтаксис на 3.3.59 в игре не перепроверен |
| `vexbot settings <setting> <value>` (глобально) | `settings setting <setting> value <value>` | да: `autotarget`, `targetplayers`, `targetbots`, `gamelogs` |
| `vexbot kill <name>` | `kill name <name>` | да, выпадает инвентарь, поэтому сначала `clear` |
| `vexbot list`, `vexbot team list`, `vexbot team <team> members list`, `vexbot team <team> targets list` | там же | для ручной проверки |

Мод синхронизирует цели каждые 10 тиков. Для следования и шеренги мелкие сдвиги слотов меньше 1,5 блока игнорируются, обычный `goto` повторяется не чаще раза в 20 тиков, а коррекция на 20 блоков и больше выполняется сразу. Стоящий лидер остаётся центром круга; движущийся ведёт колонну по одному. Heading вычисляется только из накопленного горизонтального перемещения (порог 0,35 блока за интервал), ограниченно сглаживается и не зависит от поворота головы; после подтверждённой остановки строй возвращается в круг. Слоты спроецированы на устойчивую поверхность в пределах поиска `WorldUtil.standable`, поэтому подъём или спуск лидера на 1–2 блока не должен вызывать циклическое перестроение. Охрана и приказ «к» удерживают разнесённые кольцевые позиции, а «от» задаёт стабильную точку в 16 блоках от цели. NULL Cannon задаёт `buildup true`, `buildupminheight 1` и `placeblocksmoving true`; их работа на VexBot 3.3.59 не проверялась в игре. В VexBot 3.3.29 `ScaffoldController` наблюдался при поиске безопасных блоков в слотах 0–35 и второй руке; мод выдаёт блоки для строительства и набор инструментов. Индивидуальный `/nullsay` и общий `нулл накопай` используют публичный API `TeamMine.startFiltered`: каждый добывающий бот изолируется в отдельной команде VexBot. `commands.movementTeamSetup` повторно включает `placeblocksmoving`, `buildup` и `buildupminheight` для временных команд добычи. Групповой приказ поддерживает общий лимит или работу до поломки подходящего инструмента; `нулл стоп` останавливает TeamMine и возвращает солдат в основную команду. Глобальный `targetbots` обязательно выключен на время сессии: иначе VexBot может принять временно разделённых солдат за врагов и начать взаимные атаки. В проверенной ранее VexBot 3.3.29 для команды задавались `autotarget true`, `targetmobs true` и `targetplayers false`; это поведение и выбор целей на 3.3.59 пока не проверены в игре. Idle `goto` отменяется, когда NULL уступает маршрут моб-бою. Запрос `булыжник`/`cobblestone` фильтрует только реальные блоки `cobblestone`, не природный `stone`; происхождение блока (кто его поставил) не отслеживается. Commander носит незеритовый нагрудник с Trim Silence и кварцевым материалом, а зачарованные элитры держит в инвентаре; Colonel носит такой же нагрудник. Оба также имеют зачарованные незеритовые копья. Старые алиасы вроде `vexbot teamsettings <team> <setting> <value>` существуют, но мод использует нативную форму `vexbot team <team> settings ...`.

Ванильные команды: `item replace entity <bot> armor.<slot> with <item>[enchantments] 1`, `item replace entity <bot> weapon.mainhand|weapon.offhand with ...`, `item replace entity <bot> inventory.9|inventory.10 with minecraft:cobblestone 64`, `effect give <bot> <effect> <seconds> <amplifier> true`, `clear <bot>`, `execute in <dim> run tp <bot> <x> <y> <z>`, `execute as <owner> run msg @s done`.

### Сборка

Нужен JDK 25. Minecraft 26.3 поставляется без обфускации, поэтому сборка идёт через не-ремапящий плагин `net.fabricmc.fabric-loom` без строки mappings.

```bash
cd nullcannon-mod
./gradlew build
# результат: nullcannon-mod/build/libs/nullcannon-2.0.22.jar
```

(На Windows: `gradlew.bat build`. Gradle wrapper сам скачает Gradle 9.9.4, Minecraft 26.3 и Fabric API с Maven-репозиториев Fabric/Mojang.)

### Чек-лист проверки

1. **Чистый запуск.** Положите jar в `mods/` и запустите сервер. Проверьте версию `nullcannon 2.0.22`, `[NULL Cannon] loaded (server side only)` и `[NULL Cannon] config loaded from .../config/nullcannon.json`; появился `config/nullcannon.json`; исключений нет; тайм-ауты по умолчанию равны `0`.
2. **`/nullcannon test`.** Забросьте и смотайте удочку. Ожидайте Commander `___________` в нагруднике с Trim Silence и кварцевым материалом; элитры находятся в его инвентаре вместе с булавой, зарядами ветра, копьём и инструментами. Тестовая армия остаётся до `/nullcannon stop` или потери тотема, если тайм-аут явно не включён в конфиге.
3. **Полный залп.** `/nullcannon` и один выстрел: 25 жемчужин, 25 солдат. `vexbot team <team> targets list` показывает `mode = specific`: ближайший загруженный игрок добавляется; владелец исключён по умолчанию, но может включить себя приказом `нулл убейте меня`; солдаты и дальние/незагруженные игроки не добавляются. Траекторию радиуса 35 (диаметра 70) и новый фильтр видимости ещё нужно отдельно прогнать на живом сервере; предыдущий live-тест покрывал подключение Bedrock и сборку с радиусом 75.
4. **Потеря контрольного тотема.** Во время сессии выполните `clear <owner>` (или выбросьте тотем). В логе `control totem lost`, идёт полная очистка, приходит `done`.
5. **Без лута.** После `done` в `vexbot list` нет ботов сессии, рядом с точкой отхода нет выпавших предметов (`/execute if entity @e[type=item,distance=..5]` вокруг `0 300 0`).
6. **Настройки после очистки.** После завершённой сессии глобальные `vexbot settings autotarget` и `targetbots`, а также командные `autotarget` и `targetmobs`, должны быть `off` (см. `teardown`); командный `targetplayers false` намеренно сохраняется для нейтралитета к игрокам.
7. **Чат-команды и добыча.** Проверьте `/nullsay авренин «наруби дубовые брёвна 3»` и `/nullsay авренин «следуй за мной»` для бота с ником `awrenin`; испытайте `вскопай`, `накопай`, `выкопай`, `добывай`, `наруби`, `сруби`, английские `dig`/`chop down`, многословные ресурсы и отсутствие количества (добыча до поломки инструмента). `дерево`/`logs` должны выбирать разные типы брёвен и стеблей. Убедитесь, что `нулл стоп` отменяет добычу и возвращает солдат в главную команду; проверьте нейтралитет к игрокам и приказ уничтожения всех сущностей.
8. **Остановка и уход.** Когда армия атакует/следует за игроком и у солдата есть `/nullsay` приказ, введите `нулл стоп`: должны остановиться атаки, движение, личные задания, блуждание и охота на мобов; сами боты остаются. Новый приказ возвращает idle-поведение. Затем `нулл спасибо` должен показать лидеру, что каждый бот покинул игру, и не отправлять уведомления остальным игрокам.
9. **Креатив и idle-поведение.** Игрок в креативе не добавляется в цели и не атакуется обычной нейтральной реакцией, `null kill` или `/nullsay ... убить`; `найти` может приблизиться к нему. Без цели среди игроков проверить длинные хаотичные маршруты по зоне 64 блока, отсутствие коротких повторяющихся кругов и строя, обычную ходьбу без Speed и спринта, редкое шестисекундное строительное окно, смену точки после достижения/30 секунд без прогресса; бой и добыча еды должны прерывать патруль. Убедиться, что случайная добыча не запускается (для неё остаётся `нулл накопай`), а редкий удар командира может быть направлен только на обычного солдата, не полковника. Проверить добычу взрослых животных только при голоде (уровень ≤6) и без еды в инвентаре.
10. **Курьер дропа.** Убить игрока с выпадающими предметами в том же измерении; проверить, что один свободный солдат получает свежие вещи, подходит к лидеру и бросает их именно ему, а другой игрок не может их подобрать. Проверить полное хранилище солдата и `keepInventory`.
11. **Дойти и сражаться.** На живом VexBot 3.3.59 проверьте цель на уступе в один блок, высокой платформе и за длинным препятствием; проверьте обход, башню, спринт-прыжки с блоками, расход булыжников, стиль `aggressive`, удары мечом и тактику щита/топора в ближнем PvP. Игровой тест пока не выполнялся.
12. **Устойчивые построения и нейтральный бой.** В нейтральном режиме проверьте скелета/зомби/паука, что NULL прекращают idle `goto` и вступают в бой, но нейтральный игрок (включая creative) не становится целью; проверить `нулл стоп` во время боя. Для follow/formation: только повернуть голову стоя; медленно идти и идти по диагонали; остановиться; резко развернуться; подняться/спуститься на 1–2 блока; сменить FOLLOW на FORMATION и снова на STOP. Не должно быть непрерывных goto-перезапусков или перемещения от одного поворота головы. Проверить, что Commander носит trimmed chestplate, а элитры лежат в его инвентаре; Colonel носит нагрудник.
13. **Скин и безопасный патруль.** При установленном SkinsRestorer проверьте скин `289uqwa98syhfi` у каждого вошедшего NULL-бота; без SkinsRestorer спавн и экипировка должны работать. В idle-режиме испытайте сухие маршруты возле воды и лавы и маршруты, ведущие к ним: после стартовой позиции бот не должен получать waypoint с проверенным участком через жидкость (если он уже в ней, допускается попытка выйти), а без безопасного пути должен остановиться и повторить попытку позже. Строительство не гарантирует переправу через жидкости.

### Примечания и ограничения

* **Bedrock отключается с `MALFORMED_PACKET`, `packetCauseId: 76` или `too many input elements, expected no more than 250`:** эту ошибку выдаёт Geyser до того, как игровой трафик доходит до NULL Cannon. Обычно причина — очень большое дерево команд модовой сборки, особенно при `gameplay.command-suggestions: true`. Поставьте `gameplay.command-suggestions: false` в `config/Geyser-Fabric/config.yml`, перезапустите сервер и повторите вход. Если используется MCXboxBroadcast/NetherNet, дополнительно проверьте прямое подключение к Geyser без расширения трансляции: в логе больше не должно быть нарушения NetherNet. NULL Cannon не регистрирует кастомные блоки, сущности, клиентские пакеты и resource pack.

* Первые два имени зарезервированы за Commander (`___________`) и Colonel (случайное имя из букв и цифр с ровно двумя подчёркиваниями). Остальные солдаты получают уникальные обычные scrambled-имена со [страницы Minor Characters: NULL](https://unstable-universe-mc.fandom.com/wiki/Minor_Characters:_NULL). Имена проверяются на совпадения с онлайн-игроками и армией; если имя роли занято, соответствующий спавн пропускается, дубликат не создаётся.

* В прежних живых тестах VexBot 3.3.29 настройки команды имели приоритет над global-настройками; это поведение на 3.3.59 не перепроверено. В конфигурации NULL по-прежнему задаются `targetmobs true`, `autotarget true`, `targetplayers false` и глобальный `targetbots false`.
* В VexBot 3.3.29 VexNav наблюдался включённым по умолчанию. NULL Cannon конфигурирует `buildup`, `buildupminheight 1`, `placeblocksmoving` и выдаёт каждому боту 128 булыжников; работу этих функций на 3.3.59 в игре пока не проверяли. Поставленные блоки остаются после ухода армии; инвентарь и выпавшие предметы очищаются, рельеф — нет.
* Живой тест VexBot 3.3.29 подтвердил `attackrange` до 64 блоков; предел и поведение фильтров на 3.3.59 ещё не проверены. NULL Cannon отдельно фильтрует измерение, загруженность чанков и расстояние `targetVisibilityRange` (70 по умолчанию). Сервер не может точно узнать личную дальность прорисовки Bedrock-клиента.
* Жемчужина, прошедшая сквозь тонкую поверхность, приземляется в пещере под ней, и солдат может появиться под землёй; это то же поведение, что и у собственного NULL-сброса жемчуга VexBot.
* Телепорт фейк-игроков между измерениями может их отключить (`vexbot kill` потом отвечает «No targets matched»). Точка отхода по умолчанию в оверворлде; держите её в том же измерении, из которого стреляете.
* Боты VexBot — это фейк-игроки; сервер, который запрещает ботов или ограничивает список игроков, может их не принять, это вне рамок мода.
