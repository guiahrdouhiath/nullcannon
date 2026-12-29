package dev.nullcannon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.lang.reflect.Method;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiPredicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * One orbital drop owned by one operator. Strict phases:
 * <pre>
 * ARMED     rod handed out, waiting for the bobber cast/reel
 * DROPPING  ender pearls are falling, every landing queues one VexBot soldier
 * SPAWNING  soldiers are joining the server one by one and getting gear
 * ACTIVE    soldiers persist after targets die; session ends on explicit stop, marked totem activation, or configured timeout
 * FINISHING strict cleanup: clear -> teleport -> vexbot kill -> wipe state -> msg @s done
 * DONE      removed from {@link CannonManager}
 * </pre>
 * Everything is server side: plain vanilla ender pearls, vanilla particles and sounds, no packets of our own.
 */
public final class CannonSession {
	public enum Phase {
		ARMED, DROPPING, SPAWNING, ACTIVE, FINISHING, DONE
	}

	private static final String PREFIX = "[NULL Cannon] ";
	private static final String NULL_SKIN_ACCOUNT = "289uqwa98syhfi";
	private static final int MAX_SPAWN_FAILURES = 30;
	private static final long PORTAL_TRANSIT_TIMEOUT_TICKS = 600L;
	private static final int PORTAL_MAX_ASSIST_BREAKS = 8;
	private static final int PORTAL_MAX_ASSIST_PLACES = 4;
	private static final int PORTAL_SITE_CANDIDATES_PER_TICK = 12;
	private static final int PORTAL_SITE_CANDIDATE_LIMIT = 96;
	private static final int MINE_SCAN_BUDGET_PER_TICK = 1024;
	private static final int MINE_HORIZONTAL_RADIUS = 16;
	private static final int MINE_VERTICAL_RADIUS = 32;
	/**
	 * Boat log mining only needs reachable lower trunk blocks. Vanilla trees on
	 * slopes can expose upper logs 40+ blocks above the bot's feet while the
	 * trunk base is behind the hill; TeamMine then climbs/times out for a
	 * minute without collecting anything. For log specs, only accept blocks at
	 * or below eye level (+1) unless no reachable log exists in a later pass.
	 */
	private static final int MINE_LOG_REACHABLE_ABOVE_FEET = 1;
	private static final long MINE_ATTEMPT_TIMEOUT_TICKS = 300L;
	/** Strict reachable-log box for log orders: supported trunk blocks only. */
	private static final int MINE_LOG_MAX_ABOVE_FEET = 6;
	private static final int MINE_LOG_MAX_HORIZONTAL = 12;
	/**
	 * TeamMine job box around the chosen nearest block. VexBot 3.3.59 claimNext picks the
	 * nearest matching block only within the current top layer (Y descending), so a wide
	 * 25x25x17 box still sends a bot to a far matching block in the top layer. Keep the
	 * box tight (9x5x9) so every candidate is genuinely near the soldier; the outer scan
	 * re-centers on the next nearest block once this box is exhausted.
	 */
	private static final int MINE_JOB_HORIZONTAL_RADIUS = 4;
	private static final int MINE_JOB_VERTICAL_RADIUS = 2;
	private static final int DEATH_LOOT_TTL_TICKS = 6000;
		private static final int MAX_DEATH_LOOT_RECORDS = 32;
		private static final int IDLE_WANDER_CHECK_TICKS = 10;
		private static final double IDLE_WANDER_RADIUS = 64.0;
		private static final double IDLE_WANDER_MIN_HOP = 16.0;
		private static final double IDLE_WANDER_MAX_HOP = 40.0;
		private static final long IDLE_BUILD_WINDOW_TICKS = 120L;

		private UUID ownerUuid;
		private final UUID sessionId = UUID.randomUUID();
		private String ownerName;
		private final boolean test;
		private final boolean notView;
		private final boolean superMode;
		private final boolean civilizationMode;
		private boolean notViewCharged;
		private final long startedAt;
	private Phase phase = Phase.ARMED;
	private long phaseSince;

	// ARMED
	private UUID bobberUuid;
	private Vec3 bobberLast;

	// DROPPING
	private final List<Pearl> pearls = new ArrayList<>();
	private final ArrayDeque<Landing> spawnQueue = new ArrayDeque<>();

	// SPAWNING / ACTIVE
		private final List<Bot> bots = new ArrayList<>();
		private final ArrayDeque<PortalOrder> portalQueue = new ArrayDeque<>();
		private final Map<String, PortalTransit> portalTransits = new HashMap<>();
		// Every portal end this session has opened (key: bot name, value:
		// source anchor). Portal ends are permanent, so when a bot's own pair
		// is broken it can still enter through another NULL's pair: Null
		// Portals links are bidirectional and usable by any player.
		private final Map<String, BlockPos> openedPortalSources = new LinkedHashMap<>();
		private final Map<String, BlockPos> openedPortalDestinations = new LinkedHashMap<>();
		private int sharedPortalCursor;
		private final Set<UUID> portalTargetsOrdered = new HashSet<>();
	private final Set<MineBlockKey> claimedMineBlocks = new HashSet<>();
	private final Map<UUID, DeathLootRecord> deathLootByPlayer = new HashMap<>();
	private long lastDeathLootDeliveryTick = Long.MIN_VALUE;
		private final Set<UUID> eliminated = new HashSet<>();
		private final Set<String> targetedPlayers = new HashSet<>();
		/** Players who hit the commander or a NULL soldier first; they lose their neutral status. */
		private final Map<UUID, String> hostilePlayers = new java.util.LinkedHashMap<>();
			private final Map<String, String> botAttackTargets = new HashMap<>();
			private final Map<String, Boolean> artilleryCombatMode = new HashMap<>();
			private final Map<String, UUID> huntEntityTargets = new HashMap<>();
				private final Map<String, Long> lastArtilleryShotTicks = new HashMap<>();
				private final Map<String, Long> lastFlyerActionTicks = new HashMap<>();
				/** Vanilla melee fallback cooldown for an explicit self-target order. */
				private final Map<String, Long> lastOwnerAttackTicks = new HashMap<>();
				private final Map<String, String> botFollowTargets = new HashMap<>();
				private final Map<String, Vec3> botGotoPositions = new HashMap<>();
				private final Map<String, Long> botGotoLastSentTicks = new HashMap<>();
				/** Temporary targeting hold while a bot escapes lava, fire, drowning or a void fall. */
				private final Map<String, Long> hazardRecoveryUntil = new HashMap<>();
				private final Map<String, Vec3> retreatDirections = new HashMap<>();
				private final Map<String, UUID> retreatDirectionTargets = new HashMap<>();
				private UUID trackedMoveTargetUuid;
				private ResourceKey<Level> trackedMoveTargetDimension;
				private Vec3 lastTrackedMovePosition;
				private Vec3 trackedMoveAnchorPosition;
			private Vec3 trackedMoveDirection = new Vec3(0.0, 0.0, 1.0);
			private boolean trackedMoveHeadingInitialized;
			private int trackedMoveStillSamples;
			private int trackedMoveMovingSamples;
			private boolean trackedMoveIsMoving;
			private int spawnFailures;
		private long lastTargetSyncTick = Long.MIN_VALUE;
		private Boolean mainTeamBuildMovementEnabled;
		private long nextIdleBuildWindowAt = Long.MIN_VALUE;
		private long idleBuildWindowUntil;
		private Vec3 civilizationAnchor;
		private long commanderSparCheckAt;
		private long commanderSparReadyAt;
		private Order order;
	private String orderTarget;
	private int formationWidth = 5;
			private UUID orderTargetUuid;
			private boolean targetDoneSent;
			private boolean ownerTargetEnabled;
		/** Boat follow ("плывите за мной"): bots mine logs, craft a table and a boat themselves, then sail in rows. */
		private long boatNextPrepTick;
		private long boatNoticeAt;
		private boolean boatPrepFailed;
		/** Boats placed by NULL bots themselves this order (entity UUID -> owning bot name), for cleanup on stop. */
		private final Map<UUID, String> boatPlacedByBot = new HashMap<>();
		/** Per-bot last boat-sailing control tick. */
		private final Map<String, Long> boatControlTicks = new HashMap<>();
		/** Per-bot tick when its boat placement was last attempted (mount retry cadence). */
		private final Map<String, Long> boatPlaceTicks = new HashMap<>();
		/** Per-bot tick when it last had a boat item placed on water and is waiting to mount (place -> mount split). */
		private final Map<String, Long> boatPlacedAtTicks = new HashMap<>();
		/** Bots whose rider loss has already been logged (diagnostic, once per mount cycle). */
		private final Set<String> boatDismountLogged = new HashSet<>();
		/** Per-bot snapped-to-water row slot (bot name -> slot point, tick). Recomputed when the leader moves >2 blocks. */
		private final Map<String, Vec3> boatRowSlots = new HashMap<>();
		private final Map<String, Long> boatRowSlotTicks = new HashMap<>();

		private enum Order {
		/** Neutral: players are ignored until they attack the commander or a soldier. */
		NEUTRAL,
		/** Destroy every eligible loaded living entity (null "destroy everyone"). */
		HUNT,
			GUARD, KILL, FOLLOW, FORMATION, APPROACH, RETREAT, HOLD,
			/** Sail behind the commander in boat rows ("нулл плывите за мной"). */
			BOAT_FOLLOW
	}

	/** Formation presets selectable with one chat order (idea 6). */
	private enum FormationPreset {
		/** Centered rows behind the commander (the classic "ranks" behaviour). */
		ROWS,
		/** Wedge: commander bot at the tip, soldiers spread behind in widening rows. */
		WEDGE,
		/** Ring around the commander at a fixed radius. */
		CIRCLE,
		/** Single file behind the commander. */
		COLUMN
	}

	private FormationPreset formationPreset = FormationPreset.ROWS;
	/** Per-bot stuck detection (idea 2): last sampled position + tick, no-progress counter. */
	private final Map<String, Vec3> stuckLastPosition = new HashMap<>();
	private final Map<String, Long> stuckLastTick = new HashMap<>();
	private final Map<String, Integer> stuckNoProgress = new HashMap<>();
	private final Map<String, Long> stuckCooldownUntil = new HashMap<>();
	/** Last sampled distance-to-destination for progress-based stuck detection. */
	private final Map<String, Double> stuckLastDistance = new HashMap<>();
	/** Per-bot last acknowledged order text, for the status report (idea 7). */
	private final Map<String, String> botLastOrder = new HashMap<>();
	private long lastStatusTick = Long.MIN_VALUE;
	/** Auto-retreat (idea): last tick each bot was checked for low health. */
	private final Map<String, Long> autoRetreatLastCheck = new HashMap<>();
	/** Bridge assist (idea): cells already bridged this session, so bots do not re-place the same block. */
	private final Set<MineBlockKey> bridgedCells = new HashSet<>();

	// FINISHING
	private int finishStep;
	private long finishNextAt;

		public CannonSession(UUID ownerUuid, String ownerName, boolean test, long now) {
			this(ownerUuid, ownerName, test, false, false, now);
		}

		public CannonSession(UUID ownerUuid, String ownerName, boolean test, boolean notView, long now) {
			this(ownerUuid, ownerName, test, notView, false, now);
		}

		public CannonSession(UUID ownerUuid, String ownerName, boolean test, boolean notView, boolean superMode, long now) {
			this(ownerUuid, ownerName, test, notView, superMode, false, now);
		}

		public CannonSession(UUID ownerUuid, String ownerName, boolean test, boolean notView, boolean superMode, boolean civilizationMode, long now) {
			this.ownerUuid = ownerUuid;
			this.ownerName = ownerName;
			this.test = test;
			this.notView = notView;
			this.superMode = superMode;
			this.civilizationMode = civilizationMode;
			this.startedAt = now;
		this.phaseSince = now;
		this.order = Config.get().neutralUntilAttacked ? Order.NEUTRAL : Order.HUNT;
	}

	public UUID ownerUuid() {
		return ownerUuid;
	}

	public UUID sessionId() {
		return sessionId;
	}

	void transferOwner(ServerPlayer nextOwner) {
		UUID previousOwner = ownerUuid;
		ownerUuid = nextOwner.getUUID();
		ownerName = nextOwner.getName().getString();
		ownerTargetEnabled = false;
		hostilePlayers.remove(ownerUuid);
		eliminated.remove(ownerUuid);
		if (orderTargetUuid != null && orderTargetUuid.equals(previousOwner)) {
			orderTargetUuid = ownerUuid;
			orderTarget = ownerName;
		}
		lastTargetSyncTick = Long.MIN_VALUE;
		CivilizationExecutor.transferOwner(previousOwner.toString(), ownerUuid.toString());
	}

	public String ownerName() {
		return ownerName;
	}

	public Phase phase() {
		return phase;
	}

		public boolean isTest() {
			return test;
		}

		public boolean isNotView() {
			return notView;
		}

		public boolean isSuper() {
			return superMode;
		}

		public boolean isCivilization() {
			return civilizationMode;
		}

	public int soldierCount() {
		return bots.size();
	}

	// ------------------------------------------------------------------ tick

	public void tick(MinecraftServer server) {
		long now = server.getTickCount();
		pruneDeathLoot(now);
		try {
			if (phase == Phase.SPAWNING || phase == Phase.ACTIVE) {
				tickDeathLootDelivery(server, now);
			}
			switch (phase) {
				case ARMED -> tickArmed(server, now);
				case DROPPING -> {
					tickPearls();
					if (pearls.isEmpty()) {
						enter(Phase.SPAWNING, now);
					}
				}
					case SPAWNING, ACTIVE -> {
						tickPearls();
						tickBots(server, now);
						if (phase == Phase.ACTIVE) {
							tickPortalTransits(server, now);
							tickPortalQueue(server, now);
						}
								tickPersonalTasks(server, now);
								tickTargeting(server, now);
								// VexBot treats the commander as a team member, so its accepted
								// attack order can move NULL into melee range without applying
								// damage. The explicit self-target exception is handled by a
								// narrow vanilla melee fallback below.
								tickOwnerTargetCombat(server, now);
								// Super divisions: artillery crossbow shots at 16-34 blocks and
								// flyer elytra-mace attacks. This was defined but never called,
								// so artillery kept its travel bow and flyers never attacked.
								tickSpecializedCombat(server, now);
								tickRareSituationRecovery(server, now);
								tickMovementPolicy(server, now);
								tickStuckRecovery(server, now);
								// Auto-retreat runs after targeting so a bot that just
								// dropped to critical health immediately stops fighting
								// and falls back; bridge assist then lays deck blocks
								// under bots travelling their goto routes.
								tickAutoRetreat(server, now);
								tickBridgeAssist(server, now);
								tickDestroyEveryone(server);
								tickFoodForaging(server, now);
							tickIdleWander(server, now);
							tickCourierTasks(server, now);
								if (civilizationMode) {
								}
					if (phase == Phase.SPAWNING || phase == Phase.ACTIVE) {
						tickControl(server, now);
					}
					if (phase == Phase.SPAWNING || phase == Phase.ACTIVE) {
						tickCompletion(server, now);
					}
				}
				case FINISHING -> tickFinish(server, now);
				default -> {
				}
			}
		} catch (Throwable t) {
			NullCannon.LOG.error("[NULL Cannon] session tick failed for owner {}", ownerName, t);
		}
	}

	private void enter(Phase next, long now) {
		NullCannon.LOG.info("[NULL Cannon] {} : {} -> {}", ownerName, phase, next);
		phase = next;
		phaseSince = now;
	}

	// ------------------------------------------------------------------ ARMED

	private void tickArmed(MinecraftServer server, long now) {
		ServerPlayer owner = owner(server);
		if (owner == null) {
			cancelArmed(server, "owner left the server");
			return;
		}
		FishingHook hook = findBobber(owner);
		if (hook == null) {
			if (bobberUuid != null) {
				// Reeled in, broken or landed: this is the moment the cannon fires.
				activate(server, owner, bobberLast, now);
				return;
			}
			if (!hasMarked(owner, NullItems.KIND_ROD)) {
				cancelArmed(server, "rod lost");
			}
			return;
		}
		if (bobberUuid == null || hook.getUUID().equals(bobberUuid)) {
			bobberUuid = hook.getUUID();
			bobberLast = hook.position();
		} else {
			// A new cast replaced the tracked bobber: fire from the old position.
			activate(server, owner, bobberLast, now);
		}
	}

	private FishingHook findBobber(ServerPlayer owner) {
		if (!(owner.level() instanceof ServerLevel level)) {
			return null;
		}
		List<FishingHook> hooks = level.getEntities(EntityTypes.FISHING_BOBBER, owner.getBoundingBox().inflate(160.0), h -> h.getPlayerOwner() == owner);
		return hooks.isEmpty() ? null : hooks.get(0);
	}

	private void cancelArmed(MinecraftServer server, String reason) {
		phase = Phase.DONE;
		NullCannon.LOG.info("[NULL Cannon] armed session of {} cancelled: {}", ownerName, reason);
		message(server, Component.literal("Session cancelled: " + reason + ".").withStyle(ChatFormatting.GRAY));
		CannonManager.remove(this);
	}

	// ------------------------------------------------------------------ ACTIVATE

	private void activate(MinecraftServer server, ServerPlayer owner, Vec3 hookPos, long now) {
		Config cfg = Config.get();
		if (server.getCommands().getDispatcher().getRoot().getChild(cfg.commands.vexbotRoot) == null) {
			cancelArmed(server, "VexBot is not installed (command '" + cfg.commands.vexbotRoot + "' not found)");
			return;
		}
		if (hookPos == null) {
			cancelArmed(server, "bobber position unknown");
			return;
		}
		if (!(owner.level() instanceof ServerLevel level)) {
			cancelArmed(server, "owner is not in a server level");
			return;
		}

		Map<String, String> vars = baseVars(cfg, ownerName, "", level, hookPos);
		// The test command must exercise the same team/global VexBot setup as a real shot.
		// A test that disables targeting can prove spawning only, not movement or combat.
		for (String template : cfg.commands.setup) {
			int result = CommandRunner.run(server, level, hookPos, vars, template);
			if (result < 0) {
				NullCannon.LOG.warn("[NULL Cannon] setup command '{}' failed ({})", CommandRunner.apply(template, vars), result);
			}
		}

			consumeRod(owner);
			launchPearls(level, owner, hookPos);
			enter(Phase.DROPPING, now);
			int n = pearlCount(cfg);
		message(server, Component.literal("Orbital drop launched: " + n + (n == 1 ? " pearl." : " pearls.")).withStyle(ChatFormatting.DARK_PURPLE));
		NullCannon.LOG.info("[NULL Cannon] {} fired at {} ({}, {}) with {} pearls", ownerName, level.dimension().identifier(), hookPos.x, hookPos.z, n);
	}

		private void launchPearls(ServerLevel level, ServerPlayer owner, Vec3 center) {
			Config cfg = Config.get();
			int n = pearlCount(cfg);
		double radius = n <= 1 ? 0.0 : cfg.ringRadius;
		double height = center.y + cfg.dropHeight;
		double base = Math.toRadians(cfg.ringStartAngleDegrees);
		for (int i = 0; i < n; i++) {
			double angle = base + (2.0 * Math.PI * i) / n;
			// All pearls leave the same point directly above the bobber. Their
			// individual radial directions create the fan at ground level.
			double px = center.x;
			double pz = center.z;
			double py = height;
			Entity pearl = EntityTypes.ENDER_PEARL.create(level, EntitySpawnReason.TRIGGERED);
			if (pearl == null) {
				double tx = center.x + radius * Math.cos(angle);
				double tz = center.z + radius * Math.sin(angle);
				spawnQueue.add(new Landing(level, WorldUtil.standable(level, tx, center.y, tz)));
				continue;
			}
			pearl.setPos(px, py, pz);
			Vec3 target = new Vec3(center.x + radius * Math.cos(angle), center.y, center.z + radius * Math.sin(angle));
			Vec3 direction = target.subtract(new Vec3(px, py, pz)).normalize();
			pearl.setDeltaMovement(direction.scale(cfg.pearlLaunchSpeed));
			level.addFreshEntity(pearl);
			level.playSound(null, px, py, pz, SoundEvents.ENDER_PEARL_THROW, SoundSource.NEUTRAL, 1.0F, 0.5F);
			pearls.add(new Pearl(pearl, level, pearl.position()));
		}
		level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.ENDER_EYE_DEATH, SoundSource.PLAYERS, 1.0F, 0.6F);
	}

	// ------------------------------------------------------------------ pearls

	private void tickPearls() {
		if (pearls.isEmpty()) {
			return;
		}
		Config cfg = Config.get();
		Iterator<Pearl> it = pearls.iterator();
		while (it.hasNext()) {
			Pearl pearl = it.next();
			pearl.age++;
			if (!pearl.entity.isRemoved() && pearl.age < cfg.pearlMaxFlightTicks) {
				pearl.last = pearl.entity.position();
				continue;
			}
			if (!pearl.entity.isRemoved()) {
				pearl.entity.discard();
			}
			it.remove();
			landed(pearl);
		}
	}

	private void landed(Pearl pearl) {
		Vec3 at = WorldUtil.standable(pearl.level, pearl.last.x, pearl.last.y, pearl.last.z);
		pearl.level.sendParticles(ParticleTypes.PORTAL, at.x, at.y + 1.0, at.z, 40, 0.3, 0.8, 0.3, 0.6);
		pearl.level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 0.2, at.z, 15, 0.4, 0.1, 0.4, 0.05);
		pearl.level.playSound(null, at.x, at.y, at.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 0.7F);
		spawnQueue.add(new Landing(pearl.level, at));
	}

	// ------------------------------------------------------------------ bots

	private void tickBots(MinecraftServer server, long now) {
		Config cfg = Config.get();
		int spawned = 0;
		while (!spawnQueue.isEmpty() && spawned < cfg.spawnPerTick) {
			Landing landing = spawnQueue.poll();
			if (spawnBot(server, landing, now)) {
				spawned++;
			} else if (++spawnFailures >= MAX_SPAWN_FAILURES) {
				spawnQueue.clear();
				NullCannon.LOG.error("[NULL Cannon] VexBot rejected {} bot spawns in a row, stopping", spawnFailures);
				break;
			}
		}
		int equipped = 0;
		for (Bot bot : bots) {
			if (bot.failed) {
				continue;
			}
			if (!bot.joined) {
				ServerPlayer player = server.getPlayerList().getPlayerByName(bot.name);
				if (player != null) {
					bot.joined = true;
					bot.uuid = player.getUUID();
					applyNullSkinIfAvailable(server, bot, player);
					bot.equipAt = now + cfg.equipDelayTicks;
				} else if (now > bot.joinDeadline) {
					bot.failed = true;
					NullCannon.LOG.warn("[NULL Cannon] bot '{}' never joined the server", bot.name);
					message(server, Component.literal("Soldier " + bot.name + " did not join the server.").withStyle(ChatFormatting.RED));
				}
			} else if (!bot.equipped && now >= bot.equipAt && equipped < cfg.equipPerTick) {
				ServerPlayer player = server.getPlayerList().getPlayerByName(bot.name);
				if (player == null) {
					bot.failed = true;
				} else {
					equipBot(server, bot, player);
					equipped++;
				}
			}
		}
	}

	private boolean spawnBot(MinecraftServer server, Landing landing, long now) {
		Config cfg = Config.get();
		Set<String> used = new HashSet<>();
		for (Bot bot : bots) {
			used.add(bot.name);
			}
			BotRole role = nextRole();
			SuperDivision division = allowsSpecialDivision(role) ? nextSuperDivision() : SuperDivision.NONE;
			for (int attempt = 0; attempt < 3; attempt++) {
			String name = switch (role) {
				case COMMANDER -> NullNames.commanderName(server, used);
				case COLONEL -> NullNames.colonelName(server, used);
				case SOLDIER -> NullNames.generate(server, cfg, used);
			};
			if (name == null) {
				NullCannon.LOG.warn("[NULL Cannon] no available username for role {}; no spawn fallback will be used", role);
				return false;
			}
			Map<String, String> vars = baseVars(cfg, ownerName, name, landing.level, landing.pos);
				int result = CommandRunner.run(server, landing.level, landing.pos, vars, cfg.commands.spawn);
				if (result > 0) {
					bots.add(new Bot(name, role, division, now + cfg.botJoinTimeoutTicks));
					if (civilizationMode && civilizationAnchor == null) {
						civilizationAnchor = landing.pos;
					}
				NullCannon.LOG.info("[NULL Cannon] {} {} spawned at {} {} {}", role, name, landing.pos.x, landing.pos.y, landing.pos.z);
				return true;
			}
			used.add(name);
			NullCannon.LOG.warn("[NULL Cannon] spawn of '{}' returned {}", name, result);
		}
		return false;
	}

	private void equipBot(MinecraftServer server, Bot bot, ServerPlayer player) {
		Config cfg = Config.get();
		ServerLevel level = (ServerLevel) player.level();
		Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, player.position());
		int team = CommandRunner.run(server, level, player.position(), vars, cfg.commands.teamAddBot);
		if (team <= 0) {
			NullCannon.LOG.warn("[NULL Cannon] could not add {} to team '{}' (result {})", bot.name, cfg.team, team);
		}
			for (String template : cfg.commands.equip) {
				int r = CommandRunner.run(server, level, player.position(), vars, template);
				if (r < 0) {
					NullCannon.LOG.warn("[NULL Cannon] equip '{}' failed ({})", CommandRunner.apply(template, vars), r);
					}
				}
				if (bot.role != BotRole.COMMANDER) {
					for (String template : cfg.commands.maxSurvivalEnchantEquip) {
						int r = CommandRunner.run(server, level, player.position(), vars, template);
						if (r < 0) {
							NullCannon.LOG.warn("[NULL Cannon] survival enchant equipment '{}' failed ({})", CommandRunner.apply(template, vars), r);
						}
					}
				}
				if (allowsSpecialDivision(bot.role)) {
				List<String> specialGear = switch (bot.superDivision) {
					case ARTILLERY -> cfg.commands.superArtilleryEquip;
					case FLYER -> cfg.commands.superFlyerEquip;
					default -> List.of();
				};
				for (String template : specialGear) {
					int r = CommandRunner.run(server, level, player.position(), vars, template);
					if (r < 0) {
						NullCannon.LOG.warn("[NULL Cannon] super {} equipment '{}' failed ({})", bot.superDivision, CommandRunner.apply(template, vars), r);
					}
				}
			}
			List<String> roleGear = switch (bot.role) {
			case COMMANDER -> cfg.commands.commanderEquip;
			case COLONEL -> cfg.commands.colonelEquip;
			case SOLDIER -> List.of();
		};
			for (String template : roleGear) {
				int r = CommandRunner.run(server, level, player.position(), vars, template);
				if (r < 0) {
					NullCannon.LOG.warn("[NULL Cannon] {} equipment '{}' failed ({})", bot.role, CommandRunner.apply(template, vars), r);
				}
			}
				if ((superMode || civilizationMode) && bot.role == BotRole.COLONEL) {
				for (String template : cfg.commands.superColonelEquip) {
					int r = CommandRunner.run(server, level, player.position(), vars, template);
					if (r < 0) {
						NullCannon.LOG.warn("[NULL Cannon] super Colonel equipment '{}' failed ({})", CommandRunner.apply(template, vars), r);
					}
				}
			}
			if (bot.role == BotRole.COMMANDER) {
			for (String template : cfg.commands.commanderSetup) {
				int r = CommandRunner.run(server, level, player.position(), vars, template);
				if (r < 0) {
					NullCannon.LOG.warn("[NULL Cannon] Commander setup '{}' failed ({})", CommandRunner.apply(template, vars), r);
				}
			}
		}
				for (String template : cfg.commands.effects) {
					int r = CommandRunner.run(server, level, player.position(), vars, template);
					if (r < 0) {
						NullCannon.LOG.warn("[NULL Cannon] effect '{}' failed ({})", CommandRunner.apply(template, vars), r);
					}
				}
				if (!notView) {
					runEffect(server, level, player, vars, "effect clear {name} minecraft:invisibility");
				}
				if (notView) {
				if (!notViewCharged) {
					clearArmor(server, level, player, vars);
					clearHands(server, level, player, vars);
					runEffect(server, level, player, vars, "effect give {name} minecraft:invisibility 1000000 0 true");
				} else {
					runEffect(server, level, player, vars, "effect give {name} minecraft:invisibility 6000 0 true");
				}
			}
				bot.equipped = true;
				NullCannon.LOG.info("[NULL Cannon] {} {} is ready in team '{}'", bot.role, bot.name, cfg.team);
		}

		private void syncArtilleryWeapon(MinecraftServer server, ServerLevel level, ServerPlayer player, Bot bot, boolean combat, Map<String, String> vars) {
			if (notView && !notViewCharged) {
				clearHands(server, level, player, vars);
				return;
			}
			Boolean previous = artilleryCombatMode.get(bot.name);
				if (previous != null && previous == combat) return;
				Config.Commands commands = Config.get().commands;
				String template = combat ? commands.superArtilleryCombatWeapon : commands.superArtilleryTravelWeapon;
				int result = CommandRunner.run(server, level, player.position(), vars, template);
				if (result < 0) {
					NullCannon.LOG.warn("[NULL Cannon] could not switch artillery {} to {} weapon (result {})", bot.name, combat ? "combat" : "travel", result);
				} else {
					artilleryCombatMode.put(bot.name, combat);
				}
			}

			private void tickArtilleryTravelWeapons(MinecraftServer server) {
				if (phase != Phase.SPAWNING && phase != Phase.ACTIVE) return;
				Config.Commands commands = Config.get().commands;
					for (Bot bot : bots) {
						if (bot.superDivision != SuperDivision.ARTILLERY || bot.failed || !bot.equipped) continue;
						ServerPlayer player = onlineBot(server, bot);
						if (player == null) continue;
						if (notView && !notViewCharged) {
							Map<String, String> hiddenVars = baseVars(Config.get(), ownerName, bot.name,
								(ServerLevel) player.level(), player.position());
							clearHands(server, (ServerLevel) player.level(), player, hiddenVars);
							continue;
						}
						if (artilleryHasActiveTarget(server, bot, player)) continue;
						artilleryCombatMode.put(bot.name, false);
						if (player.getMainHandItem().is(Items.BOW)) continue;
					ServerLevel level = (ServerLevel) player.level();
					Map<String, String> vars = baseVars(Config.get(), ownerName, bot.name, level, player.position());
					int result = CommandRunner.run(server, level, player.position(), vars, commands.superArtilleryTravelWeapon);
					if (result < 0) {
						NullCannon.LOG.warn("[NULL Cannon] could not enforce bow for artillery {} (result {})", bot.name, result);
					}
				}
			}

			private boolean artilleryHasActiveTarget(MinecraftServer server, Bot bot, ServerPlayer player) {
				String playerTarget = botAttackTargets.get(bot.name);
				if (playerTarget != null) {
					ServerPlayer target = server.getPlayerList().getPlayerByName(playerTarget);
					if (target != null && target.level() == player.level() && attacksTarget(target)
						&& player.distanceToSqr(target) <= 1024.0) return true;
				}
				UUID entityTarget = huntEntityTargets.get(bot.name);
				if (entityTarget != null) {
					Entity target = player.level().getEntity(entityTarget);
					if (target instanceof LivingEntity living && living.isAlive()
						&& player.distanceToSqr(living) <= 20.25) return true;
				}
				return false;
			}

		private void clearArmor(MinecraftServer server, ServerLevel level, ServerPlayer player, Map<String, String> vars) {
			for (String slot : List.of("head", "chest", "legs", "feet")) {
				int result = CommandRunner.run(server, level, player.position(), vars,
					"item replace entity {name} armor." + slot + " with minecraft:air 1");
				if (result < 0) {
					NullCannon.LOG.warn("[NULL Cannon] could not clear notview armor slot {} for {} (result {})", slot, player.getName().getString(), result);
				}
			}
		}

		private void clearHands(MinecraftServer server, ServerLevel level, ServerPlayer player, Map<String, String> vars) {
			for (String slot : List.of("weapon.mainhand", "weapon.offhand")) {
				int result = CommandRunner.run(server, level, player.position(), vars,
					"item replace entity {name} " + slot + " with minecraft:air 1");
				if (result < 0) {
					NullCannon.LOG.warn("[NULL Cannon] could not clear notview hand slot {} for {} (result {})", slot, player.getName().getString(), result);
				}
			}
		}

		private void runEffect(MinecraftServer server, ServerLevel level, ServerPlayer player, Map<String, String> vars, String template) {
			int result = CommandRunner.run(server, level, player.position(), vars, template);
			if (result < 0) {
				NullCannon.LOG.warn("[NULL Cannon] effect '{}' failed ({})", CommandRunner.apply(template, vars), result);
			}
		}

		private void chargeNotView(MinecraftServer server) {
			if (!notView) return;
			if (notViewCharged) {
				commanderMessage(server, "NULL is already charged.");
				return;
			}
			notViewCharged = true;
			for (Bot bot : bots) {
				if (bot.failed || !bot.joined) continue;
				ServerPlayer player = onlineBot(server, bot);
				if (player != null) {
					equipBot(server, bot, player);
				}
			}
			commanderMessage(server, "NULL charged: armor equipped, invisibility lasts 5 minutes.");
		}

	private void applyNullSkinIfAvailable(MinecraftServer server, Bot bot, ServerPlayer player) {
		if (server.getCommands().getDispatcher().getRoot().getChild("skin") == null) {
			return;
		}
		ServerLevel level = (ServerLevel) player.level();
		Map<String, String> vars = baseVars(Config.get(), ownerName, bot.name, level, player.position());
		int result = CommandRunner.run(server, level, player.position(), vars,
			"skin set " + NULL_SKIN_ACCOUNT + " {name}");
		if (result < 0) {
			NullCannon.LOG.warn("[NULL Cannon] SkinsRestorer skin assignment failed for '{}' (result {})", bot.name, result);
		} else {
			NullCannon.LOG.info("[NULL Cannon] requested SkinsRestorer skin '{}' for '{}'", NULL_SKIN_ACCOUNT, bot.name);
		}
	}

		private BotRole nextRole() {
			if (bots.stream().noneMatch(bot -> bot.role == BotRole.COMMANDER)) return BotRole.COMMANDER;
			if (bots.stream().noneMatch(bot -> bot.role == BotRole.COLONEL)) return BotRole.COLONEL;
			return BotRole.SOLDIER;
		}

		private SuperDivision nextSuperDivision() {
			long surface = bots.stream().filter(bot -> bot.superDivision == SuperDivision.SURFACE).count();
			long artillery = bots.stream().filter(bot -> bot.superDivision == SuperDivision.ARTILLERY).count();
			if (surface < 8) return SuperDivision.SURFACE;
			if (artillery < 7) return SuperDivision.ARTILLERY;
			return SuperDivision.FLYER;
		}

		/** Only specialized soldier rosters may ever receive a super division. */
		private boolean allowsSpecialDivision(BotRole role) {
			return (superMode || civilizationMode) && role == BotRole.SOLDIER;
		}

		private int pearlCount(Config cfg) {
			return test ? cfg.testPearlCount : (civilizationMode ? cfg.civilizationPearlCount : (superMode ? cfg.superPearlCount : cfg.pearlCount));
		}

		private int maxFormationWidth() {
			return Math.max(1, pearlCount(Config.get()));
		}

		public boolean handleNullSay(MinecraftServer server, String botName, String request) {
			if (phase != Phase.ACTIVE) {
				commanderMessage(server, "Wait until the army is fully deployed before sending /nullsay.");
				return true;
			}
			Bot bot = bots.stream().filter(candidate -> CommandAliases.namesMatch(candidate.name, botName)).findFirst().orElse(null);
			if (bot != null && bot.returnToMainTeamPending) {
				commanderMessage(server, bot.name + " is still being returned to the main team; retry this request shortly.");
				return true;
			}
			if (bot == null || bot.failed || !bot.equipped || onlineBot(server, bot) == null) {
			commanderMessage(server, "Soldier '" + botName + "' is not currently available in your army.");
			return true;
		}
			List<String> tokens = CommanderChat.tokenize(request == null ? "" : request.strip());
			String normalizedRequest = CommanderChat.joinLower(tokens, 0);
			if (normalizedRequest.equals("стоп") || normalizedRequest.equals("stop")) {
				if (bot.personalTask != null) {
					clearPersonalTask(server, bot, bot.name + " stopped its individual order.");
				} else {
					commanderMessage(server, bot.name + " has no individual order.");
				}
				return true;
			}
			if (normalizedRequest.equals("следуй за мной") || normalizedRequest.equals("за мной")
				|| normalizedRequest.equals("follow me") || normalizedRequest.equals("follow")) {
				ServerPlayer soldier = onlineBot(server, bot);
				ServerPlayer leader = owner(server);
				if (soldier == null || leader == null) {
					commanderMessage(server, "The soldier or leader is not currently online.");
					return true;
				}
				clearPersonalTask(server, bot, null);
				if (bot.returnToMainTeamPending) return true;
				stopBotOrders(server, bot, soldier);
				bot.personalTask = new PersonalTask(PersonalOrder.FOLLOW, leader.getUUID(), leader.getName().getString());
				commanderMessage(server, bot.name + " will follow you. Use /nullsay " + bot.name + " stop to cancel.");
				return true;
			}
			if (tokens.size() < 2) {
				commanderMessage(server, "Use /nullsay <soldier> <kill|find|follow|mine/dig/chop> <target or item> [amount].");
				return true;
			}
			String verb = tokens.get(0).toLowerCase(java.util.Locale.ROOT);
			int miningVerbStart = CommandAliases.findMiningVerbStart(tokens);
			boolean kill = Set.of("убить", "убей", "убейте", "уничтожь", "уничтожьте", "атакуй", "атакуйте", "kill", "attack", "eliminate").contains(verb);
			boolean find = Set.of("найти", "найди", "найдите", "ищи", "ищите", "отыщи", "отыщите", "find", "locate", "search").contains(verb);
			if (kill || find) {
				String targetName = String.join(" ", tokens.subList(1, tokens.size()));
				ServerPlayer target = findOnlinePlayer(server, targetName);
			if (target == null || !target.isAlive()) {
				commanderMessage(server, "Target player '" + targetName + "' is not online and alive.");
				return true;
			}
			if (target.getUUID().equals(ownerUuid) || isSessionBot(target) || target.isSpectator()) {
				commanderMessage(server, "That player cannot be selected as an individual target.");
				return true;
			}
			if (kill && target.isCreative()) {
				commanderMessage(server, "NULL will not attack a player in creative mode.");
				return true;
			}
			ServerPlayer soldier = onlineBot(server, bot);
			if (target.level() != soldier.level()) {
				commanderMessage(server, "The soldier and target must be in the same dimension.");
				return true;
			}
			clearPersonalTask(server, bot, null);
			if (bot.returnToMainTeamPending) return true;
			stopBotOrders(server, bot, soldier);
			bot.personalTask = new PersonalTask(kill ? PersonalOrder.KILL : PersonalOrder.FIND,
				target.getUUID(), target.getName().getString());
			commanderMessage(server, bot.name + " received the order to " + (kill ? "kill " : "find ") + target.getName().getString() + ".");
			return true;
		}
			if (miningVerbStart >= 0) {
				int itemStart = miningVerbStart + CommandAliases.miningVerbLength(tokens, miningVerbStart);
				if (itemStart >= tokens.size()) {
					commanderMessage(server, "Add a block/item after the mining verb, optionally followed by an amount (1–256). Without an amount, the soldier mines until its tool breaks.");
					return true;
				}
				Integer amount = null;
				int itemEnd = tokens.size();
				if (itemEnd > itemStart + 1) {
					try {
						amount = Integer.parseInt(tokens.get(itemEnd - 1));
						itemEnd--;
					} catch (NumberFormatException ignored) {
						// The whole remaining phrase names the requested block/item.
					}
				}
				if (amount != null && (amount < 1 || amount > 256)) {
					commanderMessage(server, "Mining amount must be from 1 to 256 items.");
					return true;
				}
				String itemName = String.join(" ", tokens.subList(itemStart, itemEnd));
				if (itemName.isBlank()) {
					commanderMessage(server, "Add a block/item after the mining verb.");
					return true;
				}
				MineSpec spec = MiningCatalog.resolveMineSpec(itemName);
				if (spec == null) {
					commanderMessage(server, "Unsupported mining item '" + itemName + "'. Try dirt/земля, stone/камень, logs/брёвна, or a vanilla item/block ID.");
					return true;
				}
				ServerPlayer soldier = onlineBot(server, bot);
				MiningTool tool = amount == null ? MiningCatalog.findMiningTool(soldier, spec) : null;
				if (amount == null && tool == null) {
					commanderMessage(server, bot.name + " has no suitable tool to mine " + spec.displayName + ".");
					return true;
				}
				clearPersonalTask(server, bot, null);
				if (bot.returnToMainTeamPending) return true;
				stopBotOrders(server, bot, soldier);
				int before = MiningCatalog.countItems(soldier, spec.items);
				PersonalTask task = new PersonalTask(PersonalOrder.MINE, null, spec.displayName);
				task.mineSpec = spec;
				task.mineUntilToolBreak = amount == null;
				task.targetItemCount = amount == null ? before : before + amount;
				if (tool != null) {
					task.mineToolSlot = tool.slot();
					task.mineToolItem = tool.item();
				}
				task.mineTeam = "nc_m_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
				bot.personalTask = task;
			if (!assignBotTeam(task.mineTeam, bot.name)) {
				bot.personalTask = null;
				commanderMessage(server, "Could not isolate the soldier in a mining team; VexBot TeamMine is unavailable.");
				return true;
				}
				configureMovementTeam(server, soldier, task.mineTeam);
				commanderMessage(server, amount == null
					? bot.name + " will mine " + spec.displayName + " until the suitable tool breaks."
					: bot.name + " will mine " + amount + " " + spec.displayName + " item(s); VexBot will select the suitable tool.");
				return true;
			}
			commanderMessage(server, "Unknown /nullsay request. Use kill/find <name> or a mining verb such as dig, mine, вскопай, накопай, or наруби.");
		return true;
	}

		private void orderPortals(MinecraftServer server, String requestedTarget) {
			orderPortals(server, requestedTarget, false);
		}

		private void orderPortals(MinecraftServer server, String requestedTarget, boolean exactAtTarget) {
			if (phase != Phase.ACTIVE) {
				commanderMessage(server, "Сначала дождитесь полной высадки и экипировки NULL.");
				return;
			}
			if (server.getCommands().getDispatcher().getRoot().getChild("portal") == null) {
				commanderMessage(server, "Null Portals не установлен: сервер не зарегистрировал команду /portal.");
				return;
			}
			ServerPlayer target = findOnlinePlayer(server, requestedTarget);
			if (target == null || !target.isAlive() || target.isSpectator() || isSessionBot(target)) {
				commanderMessage(server, "Игрок-цель «" + requestedTarget + "» не в сети, не жив или не может быть целью.");
				return;
			}
			if (portalTargetsOrdered.contains(target.getUUID())) {
				commanderMessage(server, "Для «" + target.getName().getString() + "» портал-пара уже заказывалась в этой сессии; повтор не создаю, чтобы не плодить постоянные порталы.");
				return;
			}
			List<Bot> available = bots.stream()
				.filter(bot -> !bot.failed && bot.joined && bot.equipped
					&& !bot.returnToMainTeamPending && onlineBot(server, bot) != null)
				.toList();
			if (available.isEmpty()) {
				commanderMessage(server, "Нет экипированных NULL в сети; приказ порталов не поставлен в очередь.");
				return;
			}
			PortalBatch batch = new PortalBatch(target.getUUID(), target.getName().getString(), available.size());
			portalTargetsOrdered.add(target.getUUID());
			for (int i = 0; i < available.size(); i++) {
				portalQueue.addLast(new PortalOrder(available.get(i), batch, i, exactAtTarget));
			}
				commanderMessage(server, "Приказ принят: все " + available.size() + " экипированных NULL (включая несущих вещи) получат отдельные случайные порталы в 1–4 чанках от «"
					+ target.getName().getString() + "» и пойдут через них. Пары запускаются быстро, по одной за тик; при срочном бое NULL временно ждёт.");
		}

		private void tickPortalTransits(MinecraftServer server, long now) {
			for (PortalTransit transit : List.copyOf(portalTransits.values())) {
				ServerPlayer soldier = onlineBot(server, transit.bot);
				if (soldier == null || transit.bot.failed) {
					portalTransits.remove(transit.bot.name);
					completePortalOrder(server, transit.order, false);
					continue;
				}
				boolean changedDimension = !soldier.level().dimension().equals(transit.sourceDimension);
				Vec3 expectedArrival = new Vec3(transit.destination.getX() + 0.5, transit.destination.getY(),
					transit.destination.getZ() + 0.5);
				boolean reachedDestination = soldier.level().dimension().equals(transit.targetDimension)
					&& soldier.position().distanceToSqr(expectedArrival) <= 4.0;
				if (changedDimension || reachedDestination) {
					portalTransits.remove(transit.bot.name);
					Config cfg = Config.get();
					ServerLevel level = (ServerLevel) soldier.level();
					Map<String, String> vars = baseVars(cfg, ownerName, transit.bot.name, level, soldier.position());
					CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.stopGoTo);
					botGotoPositions.remove(transit.bot.name);
					botGotoLastSentTicks.remove(transit.bot.name);
					boolean arrivedAtDestination = reachedDestination;
					NullCannon.LOG.info("[NULL Cannon] {} finished portal transit in {} near expected destination {} {} {}: {}",
						transit.bot.name, soldier.level().dimension().identifier(), transit.destination.getX(),
						transit.destination.getY(), transit.destination.getZ(), arrivedAtDestination);
					completePortalOrder(server, transit.order, arrivedAtDestination);
					continue;
				}
				// Combat must not cancel a transit on the very first tick it is
				// noticed. On a live server (log 2a6f96b, 2.0.54) three bots that
				// had their portal pair opened and were sent through the portal
				// were cancelled 0-5 seconds later because a hostile mob stood
				// within 12 blocks of the lineup (hasNearbyHostileMob) or the
				// generic target sync had already assigned them an attack
				// target — even though the transit needs only ~80 ticks of
				// portal contact and the bot is teleported into the portal cell
				// and held there. Count sustained pressure instead: once the
				// bot has touched the portal, let the transit finish (the
				// 600-tick deadline still bounds it); only a bot that never
				// reached the portal and stays under pressure for 100 ticks
				// yields, and then it is re-queued for a fresh attempt rather
				// than dropped from the batch.
				boolean combatPressure = transit.bot.emergencyCombat
					|| botAttackTargets.containsKey(transit.bot.name)
					|| hasNearbyHostileMob(transit.bot, soldier, now);
				if (combatPressure) {
					transit.combatPressureTicks++;
				} else {
					transit.combatPressureTicks = 0;
				}
					boolean insidePortalCell = soldier.blockPosition().equals(
						BlockPos.containing(PortalRouteTarget.portalInterior(transit.sourceAnchor, transit.approachDirection)));
					if (insidePortalCell) {
						transit.portalContactStarted = true;
					}
					// A portal can still be destroyed under a bot that is
					// already standing in it (a neighbour's route assist, a
					// mob, terrain). Null Portals then deletes the link and
					// no amount of standing in the empty cell will transit.
					// Detect that within the first seconds and switch this
					// bot to another NULL's intact pair instead of waiting
					// out the full 600-tick deadline.
					// "No portal contact" alone is the wrong trigger: the bot
					// is teleported into the cell almost immediately, so by
					// the time the break is noticed portalContactStarted is
					// already true (live test, 2.0.56 candidate: own link
					// removed, bot stood in the empty cell, never rerouted).
					// The reliable signal is the cell itself being empty:
					// while the bot stands in it, the block at its feet must
					// be nether_portal; if it is air, the end is gone.
					// Do not also require insidePortalCell: the hold logic
					// parks the bot on the cell boundary (blockPosition can
					// be the neighbouring block while the bot still counts
					// as inside), so that equality misses real breaks
					// (live test, 2.0.56 candidate 2: bot at 303.5 stood in
					// the broken end while portalInterior block was 304).
					// Gate on a dedicated 40-tick timer, NOT lastProgressTick:
					// the no-progress retry below resets lastProgressTick
					// every 40 ticks, so a "100 ticks since progress" gate
					// never fires (live test, 2.0.56 candidate 3: bot stood
					// in the broken end until the 600-tick deadline).
					boolean portalCellEmpty = !((ServerLevel) soldier.level()).getBlockState(
						soldier.blockPosition()).is(Blocks.NETHER_PORTAL);
					if (!transit.sharedPortal && portalCellEmpty
						&& now - transit.lastBrokenCheckTick >= 40L
						&& !isPortalEndIntact((ServerLevel) soldier.level(), transit.sourceAnchor,
							transit.approachDirection)) {
						transit.lastBrokenCheckTick = now;
						PortalTransit shared = tryStartSharedPortalTransit(server, transit, soldier, now);
						if (shared != null) {
							portalTransits.put(transit.bot.name, shared);
							continue;
						}
						NullCannon.LOG.warn("[NULL Cannon] portal pair for {} is broken and no intact shared portal is available yet; will retry",
							transit.bot.name);
					}
					if (combatPressure && !transit.portalContactStarted
						&& transit.combatPressureTicks >= 100) {
					portalTransits.remove(transit.bot.name);
					stopBotOrders(server, transit.bot, soldier);
					transit.order.siteAttempts = 0;
					portalQueue.addLast(transit.order);
					NullCannon.LOG.info("[NULL Cannon] portal approach for {} yielded to combat after {} ticks without portal contact; re-queued",
						transit.bot.name, transit.combatPressureTicks);
					continue;
				}
					double routeDistance = soldier.position().distanceTo(transit.routeTarget);
					// Hold the bot inside the source portal cell while the
					// transit is pending. VexBot's own AI (and the initial goto
					// issued when the pair opens) keeps walking the fake player
					// out of the cell within a few ticks, and the vanilla
					// portal timer decays by 4 per tick spent outside, so it
					// never reaches the 80-tick threshold. Teleporting back
					// into the exact cell every 10 ticks (without any goto)
					// keeps continuous portal contact until transit fires;
					// a session-less VexBot bot tp'd into a linked portal
					// transits on its own after ~80 ticks (live test server).
					if (now - transit.lastProgressTick >= 10L) {
						Vec3 holdCell = PortalRouteTarget.portalInterior(transit.sourceAnchor, transit.approachDirection);
						Vec3 holdPos = soldier.position();
						double holdDx = holdPos.x - holdCell.x;
						double holdDy = holdPos.y - holdCell.y;
						double holdDz = holdPos.z - holdCell.z;
						if (holdDx * holdDx + holdDy * holdDy + holdDz * holdDz > 0.25) {
							Map<String, String> holdVars = baseVars(Config.get(), ownerName, transit.bot.name,
								(ServerLevel) soldier.level(), soldier.position());
							holdVars.put("x", CommandRunner.coord(holdCell.x));
							holdVars.put("y", CommandRunner.coord(holdCell.y));
							holdVars.put("z", CommandRunner.coord(holdCell.z));
							CommandRunner.run(server, (ServerLevel) soldier.level(), soldier.position(), holdVars,
								Config.get().commands.teleport);
						}
					}
					if (PortalRouteProgress.distanceImproved(transit.lastProgressRouteDistance, routeDistance)) {
						transit.lastProgressRouteDistance = routeDistance;
						transit.lastProgressTick = now;
						// Players need 80 ticks of continuous portal contact
						// (gamerule playersNetherPortalDefaultDelay) before
						// transit fires, and the timer decays by 4 per tick
						// spent outside. Retrying later than that (100 ticks)
						// teleports the bot out of the portal cell before the
						// timer can mature, so keep the retry well inside it:
						// each re-teleport lands in the same cell, preserving
						// continuous contact across retries.
						} else if (now - transit.lastProgressTick >= 40L) {
							Map<String, String> retryVars = baseVars(Config.get(), ownerName, transit.bot.name,
								(ServerLevel) soldier.level(), soldier.position());
							retryVars.put("x", CommandRunner.coord(transit.routeTarget.x));
						retryVars.put("y", CommandRunner.coord(transit.routeTarget.y));
						retryVars.put("z", CommandRunner.coord(transit.routeTarget.z));
							Vec3 retryInterior = PortalRouteTarget.portalInterior(transit.sourceAnchor, transit.approachDirection);
							Vec3 retryLineup = PortalRouteTarget.portalLineup(transit.sourceAnchor, transit.approachDirection);
							buildPortalDeck((ServerLevel) soldier.level(), soldier, retryLineup, retryInterior, transit.sourceAnchor.getY());
							Map<String, String> retryTpVars = baseVars(Config.get(), ownerName, transit.bot.name,
								(ServerLevel) soldier.level(), soldier.position());
							// Step the bot INTO the portal cell itself. VexBot accepts the
							// goto through the portal but its pathfinder will not walk
							// through nether_portal blocks (confirmed on a live test
							// server with 2.0.48: gotoResult=1 yet the bot never moved).
							// Standing inside the portal lets the vanilla portal timer
							// accumulate until Null Portals transit fires. Do NOT
							// re-issue the goto afterwards: on a live test server
							// (2.0.51) the renewed goto made VexBot walk the bot
							// back OUT of the portal cell within a few ticks, so
							// the timer never matured. With the goto stopped the
							// bot simply stands in the portal (same behaviour as
							// a session-less VexBot fake player tp'd into a
							// linked portal, which transits after ~80 ticks).
							// The re-teleport every 40 ticks only re-asserts the
							// cell if VexBot's idle AI drifts the bot out.
							retryTpVars.put("x", CommandRunner.coord(retryInterior.x));
							retryTpVars.put("y", CommandRunner.coord(retryInterior.y));
							retryTpVars.put("z", CommandRunner.coord(retryInterior.z));
							CommandRunner.run(server, (ServerLevel) soldier.level(), soldier.position(), retryTpVars,
								Config.get().commands.teleport);
							Map<String, String> retryStopVars = baseVars(Config.get(), ownerName, transit.bot.name,
								(ServerLevel) soldier.level(), soldier.position());
							CommandRunner.run(server, (ServerLevel) soldier.level(), soldier.position(),
								retryStopVars, Config.get().commands.stopGoTo);
							assistPortalRoute(soldier, transit);
							logPortalTransitDiagnostics("no-progress", soldier, transit, 1);
							transit.lastProgressRouteDistance = routeDistance;
							transit.lastProgressTick = now;
						}
				if (now >= transit.deadline) {
					portalTransits.remove(transit.bot.name);
					stopBotOrders(server, transit.bot, soldier);
					completePortalOrder(server, transit.order, false);
					logPortalTransitDiagnostics("timeout", soldier, transit, null);
				}
			}
		}

/**
 * True when every interior cell of the 2x3 end at {@code anchor} still
 * holds a nether_portal block with the axis matching the movement
 * direction — the same condition Null Portals' LinkManager.isIntact
 * uses to keep (or delete) the link. An unloaded chunk counts as
 * intact, mirroring isIntact's leniency.
 */
private boolean isPortalEndIntact(ServerLevel level, BlockPos anchor, Direction movementDirection) {
Direction width = PortalRouteTarget.portalWidthDirection(movementDirection);
Direction.Axis axis = movementDirection.getAxis() == Direction.Axis.Z
? Direction.Axis.X : Direction.Axis.Z;
if (!level.hasChunkAt(anchor)
|| !level.hasChunkAt(anchor.offset(width.getStepX(), 2, width.getStepZ()))) {
return true;
}
for (int w = 0; w < 2; w++) {
for (int h = 0; h < 3; h++) {
BlockPos cell = anchor.offset(width.getStepX() * w, h, width.getStepZ() * w);
BlockState state = level.getBlockState(cell);
if (!state.is(Blocks.NETHER_PORTAL)
|| state.getValue(NetherPortalBlock.AXIS) != axis) {
return false;
}
}
}
return true;
}

/**
 * True when {@code pos} lies inside the full 4x5 frame box (width
 * indices -1..2, height indices -1..3) of any portal end this session
 * has opened, source or destination side. Route assist and deck
 * building must never destroy blocks there: breaking even one frame
 * or interior block makes Null Portals delete the whole link.
 */
private boolean isProtectedPortalCell(ServerLevel level, BlockPos pos) {
for (Map.Entry<String, BlockPos> entry : openedPortalSources.entrySet()) {
if (isInPortalBox(entry.getValue(), pos)) return true;
}
for (Map.Entry<String, BlockPos> entry : openedPortalDestinations.entrySet()) {
if (isInPortalBox(entry.getValue(), pos)) return true;
}
return false;
}

private boolean isInPortalBox(BlockPos anchor, BlockPos pos) {
int dx = pos.getX() - anchor.getX();
int dz = pos.getZ() - anchor.getZ();
int dy = pos.getY() - anchor.getY();
if (dy < -1 || dy > 3) return false;
// The end extends +X or +Z from its anchor; cover both axes with
// a 4x4 horizontal box so protection never depends on guessing
// which axis a particular end was built with.
return dx >= -1 && dx <= 2 && dz >= -1 && dz <= 2;
}

/**
 * Starts a replacement transit for {@code failed} through another
 * NULL's already-open pair. The destination end of that pair is
 * near the same portal target, which is exactly where this bot was
 * supposed to arrive. Returns null when no intact shared pair (or
 * no buildable approach) is available right now.
 */
private PortalTransit tryStartSharedPortalTransit(MinecraftServer server, PortalTransit failed,
ServerPlayer soldier, long now) {
ServerLevel sourceLevel = (ServerLevel) soldier.level();
List<Map.Entry<String, BlockPos>> candidates = new ArrayList<>(openedPortalSources.entrySet());
if (candidates.isEmpty()) return null;
int start = Math.floorMod(sharedPortalCursor++, candidates.size());
for (int i = 0; i < candidates.size(); i++) {
Map.Entry<String, BlockPos> candidate = candidates.get((start + i) % candidates.size());
String ownerName = candidate.getKey();
if (ownerName.equals(failed.bot.name)) continue;
BlockPos sharedAnchor = candidate.getValue();
Direction sharedDirection = null;
PortalTransit ownerTransit = portalTransits.get(ownerName);
if (ownerTransit != null && ownerTransit.sourceAnchor.equals(sharedAnchor)) {
sharedDirection = ownerTransit.approachDirection;
} else {
sharedDirection = inferSharedPortalDirection(sourceLevel, sharedAnchor);
}
if (sharedDirection == null) continue;
if (!isPortalEndIntact(sourceLevel, sharedAnchor, sharedDirection)) continue;
BlockPos sharedDestination = openedPortalDestinations.get(ownerName);
if (sharedDestination == null) continue;
Vec3 lineup = PortalRouteTarget.portalLineup(sharedAnchor, sharedDirection);
Vec3 interior = PortalRouteTarget.portalInterior(sharedAnchor, sharedDirection);
buildPortalDeck(sourceLevel, soldier, lineup, interior, sharedAnchor.getY());
Map<String, String> vars = baseVars(Config.get(), ownerName, failed.bot.name,
sourceLevel, soldier.position());
String moveToLineup = "tp {name} " + CommandRunner.coord(lineup.x) + " "
+ CommandRunner.coord(lineup.y) + " " + CommandRunner.coord(lineup.z) + " "
+ CommandRunner.coord(soldier.getYRot()) + " " + CommandRunner.coord(soldier.getXRot());
if (CommandRunner.run(server, sourceLevel, soldier.position(), vars, moveToLineup) <= 0) {
continue;
}
Vec3 routeTarget = PortalRouteTarget.portalExit(sharedAnchor, sharedDirection);
Map<String, String> gotoVars = baseVars(Config.get(), ownerName, failed.bot.name,
sourceLevel, soldier.position());
gotoVars.put("x", CommandRunner.coord(routeTarget.x));
gotoVars.put("y", CommandRunner.coord(routeTarget.y));
gotoVars.put("z", CommandRunner.coord(routeTarget.z));
int gotoResult = CommandRunner.run(server, sourceLevel, soldier.position(), gotoVars,
Config.get().commands.goToPosition);
if (gotoResult <= 0) continue;
PortalTransit shared = new PortalTransit(failed.bot, failed.order,
failed.sourceDimension, failed.targetDimension, sharedDestination,
sharedAnchor, sharedDirection, routeTarget,
now + PORTAL_TRANSIT_TIMEOUT_TICKS, soldier.position(), now);
shared.sharedPortal = true;
shared.sharedSourceAnchor = sharedAnchor;
shared.sharedApproachDirection = sharedDirection;
NullCannon.LOG.info("[NULL Cannon] {} rerouted through shared portal of {} at {} {} {} -> {} {} {}",
failed.bot.name, ownerName, sharedAnchor.getX(), sharedAnchor.getY(), sharedAnchor.getZ(),
sharedDestination.getX(), sharedDestination.getY(), sharedDestination.getZ());
logPortalTransitDiagnostics("sent", soldier, shared, gotoResult);
return shared;
}
return null;
}

/**
 * Movement direction for a shared source end whose owner is no
 * longer in transit: the end's portal blocks carry their axis, and
 * the movement axis is perpendicular to it. The sign is chosen so
 * the lineup sits on the side the stranded bot can be teleported
 * to (both sides are equivalent for a linked pair).
 */
private Direction inferSharedPortalDirection(ServerLevel level, BlockPos anchor) {
BlockState state = level.getBlockState(anchor);
if (!state.is(Blocks.NETHER_PORTAL)) return null;
Direction.Axis portalAxis = state.getValue(NetherPortalBlock.AXIS);
return portalAxis == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
}

		private void buildPortalDeck(ServerLevel level, ServerPlayer soldier, Vec3 lineup, Vec3 interior, int floorY) {
			int x0 = (int) Math.floor(Math.min(lineup.x, interior.x));
			int x1 = (int) Math.floor(Math.max(lineup.x, interior.x));
			int z0 = (int) Math.floor(Math.min(lineup.z, interior.z));
			int z1 = (int) Math.floor(Math.max(lineup.z, interior.z));
			for (int x = x0; x <= x1; x++) {
				for (int z = z0; z <= z1; z++) {
					BlockPos floor = new BlockPos(x, floorY - 1, z);
					if (!level.hasChunkAt(floor)) continue;
					BlockState current = level.getBlockState(floor);
					if (!current.isAir()) continue;
					for (int y = floorY; y <= floorY + 1; y++) {
						BlockPos cell = new BlockPos(x, y, z);
						if (!level.hasChunkAt(cell)) continue;
						BlockState cellState = level.getBlockState(cell);
						// Never demolish the portal we just placed (or its obsidian
						// frame): Null Portals deletes the link as soon as any cell
						// of an end is no longer intact.
						if (isProtectedPortalCell(level, cell)
							|| cellState.isAir() || cellState.hasBlockEntity() || cellState.is(BlockTags.PORTALS)
							|| cellState.is(Blocks.OBSIDIAN)
							|| cellState.getDestroySpeed(level, cell) < 0.0F) continue;
						level.destroyBlock(cell, true, soldier);
					}
					level.setBlock(floor, Blocks.COBBLESTONE.defaultBlockState(), 3);
				}
			}
		}

		private void assistPortalRoute(ServerPlayer soldier, PortalTransit transit) {
			ServerLevel level = (ServerLevel) soldier.level();
			BlockPos feet = soldier.blockPosition();
			Direction forward = transit.approachDirection;
			BlockPos deckFeet = new BlockPos(feet.getX(), transit.sourceAnchor.getY(), feet.getZ());
			for (int step = 0; step <= 2 && transit.blocksBroken < PORTAL_MAX_ASSIST_BREAKS; step++) {
				BlockPos column = deckFeet.relative(forward, step);
				for (int y = 0; y <= 1 && transit.blocksBroken < PORTAL_MAX_ASSIST_BREAKS; y++) {
					BlockPos pos = column.above(y);
					if (pos.closerToCenterThan(Vec3.atCenterOf(transit.sourceAnchor), 1.5)
						|| !level.hasChunkAt(pos)) continue;
					BlockState state = level.getBlockState(pos);
					// On a crowded lineup a bot's approach column can overlap a
					// neighbour's portal frame/interior (log d236606: the only
					// three failures were exactly this — another bot's assist
					// broke blocks inside their portal cells, Null Portals
					// dropped the link, and the owner stood in an empty cell
					// until timeout). Never break inside any opened portal end.
					if (isProtectedPortalCell(level, pos)
						|| state.isAir() || state.hasBlockEntity() || state.is(BlockTags.PORTALS)
						|| state.getDestroySpeed(level, pos) < 0.0F) continue;
					if (level.destroyBlock(pos, true, soldier)) {
						transit.blocksBroken++;
						NullCannon.LOG.info("[NULL Cannon] portal route cleared obstructing block for {} at {} ({} of {})",
							soldier.getName().getString(), pos, transit.blocksBroken, PORTAL_MAX_ASSIST_BREAKS);
						return;
					}
				}
			}
			if (transit.blocksPlaced >= PORTAL_MAX_ASSIST_PLACES) return;
			BlockPos footing = new BlockPos(feet.getX(), transit.sourceAnchor.getY() - 1, feet.getZ()).relative(forward);
			if (!level.hasChunkAt(footing) || !level.getBlockState(footing).isAir()) return;
			BlockPos support = footing.below();
			if (!level.hasChunkAt(support) || level.getBlockState(support).isAir()
				|| level.getBlockState(support).hasBlockEntity()) return;
			Inventory inventory = soldier.getInventory();
			for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
				ItemStack stack = inventory.getItem(slot);
				if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)
					|| !blockItem.getBlock().defaultBlockState().isSolid()) continue;
				ItemStack previous = soldier.getMainHandItem().copy();
				soldier.setItemInHand(InteractionHand.MAIN_HAND, stack);
				try {
					BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0),
						Direction.UP, support, false);
					var result = soldier.gameMode.useItemOn(soldier, level, stack, InteractionHand.MAIN_HAND, hit);
					if (!(result instanceof net.minecraft.world.InteractionResult.Fail)
						&& !level.getBlockState(footing).isAir()) {
						transit.blocksPlaced++;
						NullCannon.LOG.info("[NULL Cannon] portal route placed footing for {} at {} ({} of {})",
							soldier.getName().getString(), footing, transit.blocksPlaced, PORTAL_MAX_ASSIST_PLACES);
						return;
					}
				} finally {
					soldier.setItemInHand(InteractionHand.MAIN_HAND, previous);
				}
			}
		}

		private void logPortalTransitDiagnostics(String event, ServerPlayer soldier, PortalTransit transit,
			Integer commandResult) {
			Vec3 currentPosition = soldier.position();
			Vec3 displacement = currentPosition.subtract(transit.initialPosition);
			Vec3 velocity = soldier.getDeltaMovement();
			double distanceToRouteTarget = currentPosition.distanceTo(transit.routeTarget);
			String result = commandResult == null ? "n/a" : commandResult.toString();
			String message = "[NULL Cannon] portal transit diagnostic stage={} bot={} dimension={} "
				+ "start=({}, {}, {}) current=({}, {}, {}) displacement=({}, {}, {}) movedFromStart={} "
				+ "velocity=({}, {}, {}) onGround={} routeTarget={} distanceToRouteTarget={} gotoResult={}";
			if ("sent".equals(event)) {
				NullCannon.LOG.info(message, event, transit.bot.name, soldier.level().dimension().identifier(),
					transit.initialPosition.x, transit.initialPosition.y, transit.initialPosition.z,
					currentPosition.x, currentPosition.y, currentPosition.z,
					displacement.x, displacement.y, displacement.z, displacement.length(),
					velocity.x, velocity.y, velocity.z, soldier.onGround(), transit.routeTarget,
					distanceToRouteTarget, result);
			} else {
				NullCannon.LOG.warn(message, event, transit.bot.name, soldier.level().dimension().identifier(),
					transit.initialPosition.x, transit.initialPosition.y, transit.initialPosition.z,
					currentPosition.x, currentPosition.y, currentPosition.z,
					displacement.x, displacement.y, displacement.z, displacement.length(),
					velocity.x, velocity.y, velocity.z, soldier.onGround(), transit.routeTarget,
					distanceToRouteTarget, result);
			}
		}

		private void tickPortalQueue(MinecraftServer server, long now) {
			if (portalQueue.isEmpty()) return;
			PortalOrder task = portalQueue.removeFirst();
			ServerPlayer target = server.getPlayerList().getPlayer(task.batch.targetUuid);
			ServerPlayer soldier = onlineBot(server, task.bot);
			if (target == null || !target.isAlive() || soldier == null || task.bot.failed) {
				completePortalOrder(server, task, false);
				return;
			}
			if (task.bot.emergencyCombat || botAttackTargets.containsKey(task.bot.name)
				|| hasNearbyHostileMob(task.bot, soldier, now)) {
				// Do not teleport a NULL away from an immediate fight; rotate it behind the queue.
				portalQueue.addLast(task);
				return;
			}

			ServerLevel sourceLevel = (ServerLevel) soldier.level();
			ServerLevel targetLevel = (ServerLevel) target.level();
			Direction facing = soldier.getDirection();
			BlockPos requestedSourceAnchor = soldier.blockPosition().relative(facing, 1).above();
			java.util.Optional<BlockPos> sourceSite = portalSiteAnchor(sourceLevel, requestedSourceAnchor, facing.getOpposite());
			if (sourceSite.isEmpty()) {
				NullCannon.LOG.warn("[NULL Cannon] skipping portal pair for {} -> {}: no valid source portal site at {} {} {}",
					task.bot.name, target.getName().getString(), requestedSourceAnchor.getX(), requestedSourceAnchor.getY(),
					requestedSourceAnchor.getZ());
				completePortalOrder(server, task, false);
				return;
			}
			BlockPos sourceAnchor = sourceSite.get();
			BlockPos destination = task.exactAtTarget
				? findExactPortalDestination(targetLevel, target, task, facing.getOpposite())
				: findRandomPortalDestination(targetLevel, target, task, facing.getOpposite());
			if (destination == null) {
				if (task.siteAttempts < PORTAL_SITE_CANDIDATE_LIMIT) {
					portalQueue.addLast(task);
					return;
				}
				NullCannon.LOG.warn("[NULL Cannon] target portal search exhausted for {} -> {} after {} candidates: no-site={}, outside-range={}, too-close={}",
					task.bot.name, target.getName().getString(), task.siteAttempts, task.noSiteCandidates,
					task.outsideRangeCandidates, task.tooCloseCandidates);
				completePortalOrder(server, task, false);
				return;
			}

			Vec3 original = soldier.position();
			if (task.bot.personalTask != null) clearPersonalTask(server, task.bot, null);
			stopFoodForaging(server, task.bot, soldier);
			stopBotOrders(server, task.bot, soldier);
			// Null Portals resolves its source anchor three blocks ahead of the command position.
			// Keep the bot at a height-matched lineup on the same portal-width cell during transit.
			// Restoring its lower pre-portal position makes VexBot approach beneath the raised portal.
			Vec3 temporary = PortalRouteTarget.portalLineup(sourceAnchor, facing);
			Map<String, String> vars = baseVars(Config.get(), ownerName, task.bot.name, sourceLevel, original);
			String moveBack = "tp {name} " + CommandRunner.coord(original.x) + " " + CommandRunner.coord(original.y)
				+ " " + CommandRunner.coord(original.z) + " " + CommandRunner.coord(soldier.getYRot())
				+ " " + CommandRunner.coord(soldier.getXRot());
			String moveToPortalLineup = "tp {name} " + CommandRunner.coord(temporary.x) + " " + CommandRunner.coord(temporary.y)
				+ " " + CommandRunner.coord(temporary.z) + " " + CommandRunner.coord(soldier.getYRot())
				+ " " + CommandRunner.coord(soldier.getXRot());
			int moved = CommandRunner.run(server, sourceLevel, original, vars, moveToPortalLineup);
			if (moved <= 0) {
				completePortalOrder(server, task, false);
				return;
			}
			// Do NOT use the `portal open` command here. Null Portals derives the
			// source site from the executing player's live facing (3 blocks ahead),
			// and VexBot constantly re-aims its fake players, so the created portal
			// lands up to several blocks away from the anchor we computed for the
			// lineup/deck/goto geometry (confirmed on a live test server: bots
			// walked to an empty spot and timed out, e.g. log after 2.0.45).
			// The deck is built only AFTER the portal pair exists: building it
			// first fills the approach column with cobblestone floor, which makes
			// PortalBuilder.findSite reject the walk-through orientation and
			// silently fall back to a portal perpendicular to the movement
			// direction (confirmed on a live test server with 2.0.46: the bot
			// faced a 1-wide wall instead of the 2-wide walk-through opening).
			boolean openedPair = openPortalPair(sourceLevel, sourceAnchor, facing.getOpposite(),
				targetLevel, destination, facing.getOpposite());
			int result = openedPair ? 1 : -1;
			if (openedPair) {
				buildPortalDeck(sourceLevel, soldier, temporary, PortalRouteTarget.portalInterior(sourceAnchor, facing), sourceAnchor.getY());
			}
			if (!openedPair) {
				int restored = CommandRunner.run(server, sourceLevel, temporary, vars, moveBack);
				if (restored <= 0) {
					NullCannon.LOG.error("[NULL Cannon] failed to restore portal source bot {} to its original position", task.bot.name);
				}
			}
			if (result <= 0) {
				NullCannon.LOG.warn("[NULL Cannon] Null Portals rejected pair for {} -> {} (result {})",
					task.bot.name, target.getName().getString(), result);
				completePortalOrder(server, task, false);
				return;
			}
			NullCannon.LOG.info("[NULL Cannon] retaining height-matched portal lineup for {} at {}",
				task.bot.name, temporary);
			NullCannon.LOG.info("[NULL Cannon] opened coordinate portal pair for {} -> {} from {} {} {} to {} {} {} in {}",
				task.bot.name, target.getName().getString(), sourceAnchor.getX(), sourceAnchor.getY(), sourceAnchor.getZ(),
				destination.getX(), destination.getY(), destination.getZ(),
				targetLevel.dimension().identifier());
			openedPortalSources.put(task.bot.name, sourceAnchor);
			openedPortalDestinations.put(task.bot.name, destination);
			Map<String, String> gotoVars = baseVars(Config.get(), ownerName, task.bot.name, sourceLevel, soldier.position());
			Vec3 routeTarget = PortalRouteTarget.portalExit(sourceAnchor, facing);
			gotoVars.put("x", CommandRunner.coord(routeTarget.x));
			gotoVars.put("y", CommandRunner.coord(routeTarget.y));
			gotoVars.put("z", CommandRunner.coord(routeTarget.z));
			int gotoResult = CommandRunner.run(server, sourceLevel, soldier.position(), gotoVars,
				Config.get().commands.goToPosition);
			if (gotoResult <= 0) {
				NullCannon.LOG.warn("[NULL Cannon] portal pair opened but VexBot goto failed for {} (result {})",
					task.bot.name, gotoResult);
				int restored = CommandRunner.run(server, sourceLevel, temporary, vars, moveBack);
				if (restored <= 0) {
					NullCannon.LOG.error("[NULL Cannon] failed to restore portal source bot {} after goto failure", task.bot.name);
				}
				completePortalOrder(server, task, false);
				return;
			}
			PortalTransit transit = new PortalTransit(task.bot, task,
				sourceLevel.dimension(), targetLevel.dimension(), destination, sourceAnchor, facing, routeTarget,
				now + PORTAL_TRANSIT_TIMEOUT_TICKS, soldier.position(), now);
			portalTransits.put(task.bot.name, transit);
			logPortalTransitDiagnostics("sent", soldier, transit, gotoResult);
		}

		private BlockPos findRandomPortalDestination(ServerLevel level, ServerPlayer target, PortalOrder task, Direction direction) {
			int candidatesThisTick = 0;
			while (task.siteAttempts < PORTAL_SITE_CANDIDATE_LIMIT
				&& candidatesThisTick++ < PORTAL_SITE_CANDIDATES_PER_TICK) {
				task.siteAttempts++;
			PortalTargetLayout.Offset offset = PortalTargetLayout.randomOffset(PortalTargetLayout.MAX_TARGET_DISTANCE);
				int candidateX = (int) Math.floor(target.getX()) + offset.x();
				int candidateZ = (int) Math.floor(target.getZ()) + offset.z();
				BlockPos column = new BlockPos(candidateX, target.blockPosition().getY(), candidateZ);
				if (!ensurePortalChunkLoaded(level, column)) {
					task.noSiteCandidates++;
					continue;
				}
				int surfaceBlockY = portalSurfaceBlockY(level, candidateX, candidateZ);
				if (surfaceBlockY < level.getMinY() || surfaceBlockY >= level.getMaxY()) {
					task.outsideRangeCandidates++;
					continue;
				}
				java.util.OptionalInt candidateY = PortalTargetLayout.randomTargetY(surfaceBlockY, level.getMaxY());
				if (candidateY.isEmpty()) {
					task.outsideRangeCandidates++;
					continue;
				}
				BlockPos candidate = new BlockPos(candidateX, candidateY.getAsInt(), candidateZ);
				if (!hasClearPortalColumn(level, candidate, surfaceBlockY)) {
					task.noSiteCandidates++;
					continue;
				}
				java.util.Optional<BlockPos> site = portalSiteAnchor(level, candidate, direction);
				if (site.isEmpty()) {
					task.noSiteCandidates++;
					continue;
				}
				BlockPos found = site.get();
				if (!ensurePortalChunkLoaded(level, found) || !hasClearPortalColumn(level, found)) {
					task.noSiteCandidates++;
					continue;
				}
				double horizontalDistance = Math.hypot(found.getX() + 0.5 - target.getX(), found.getZ() + 0.5 - target.getZ());
				double distance = Vec3.atCenterOf(found).distanceTo(target.position());
				if (horizontalDistance < PortalTargetLayout.MIN_TARGET_DISTANCE
					|| horizontalDistance > PortalTargetLayout.MAX_TARGET_DISTANCE || distance > PortalTargetLayout.MAX_TARGET_DISTANCE) {
					task.outsideRangeCandidates++;
					continue;
				}
				boolean tooNearExisting = task.batch.targetSites.stream().anyMatch(existing ->
					Vec3.atCenterOf(existing).distanceToSqr(Vec3.atCenterOf(found))
						< PortalTargetLayout.MIN_SITE_SEPARATION * PortalTargetLayout.MIN_SITE_SEPARATION);
				if (tooNearExisting) {
					task.tooCloseCandidates++;
					continue;
				}
				task.batch.targetSites.add(found);
				return found;
			}
			return null;
		}

	/**
	 * Exact-exit search for portal recall (idea 8): the exit end must land right
	 * at the target player instead of 1-4 chunks away, so recalled NULL arrive
	 * next to the commander. Tries ring slots around the target, nearest first,
	 * reusing the same site validation as the random search.
	 */
	private BlockPos findExactPortalDestination(ServerLevel level, ServerPlayer target, PortalOrder task, Direction direction) {
		int baseX = (int) Math.floor(target.getX());
		int baseY = target.blockPosition().getY();
		int baseZ = (int) Math.floor(target.getZ());
		Direction.Axis axis = direction.getAxis() == Direction.Axis.Z ? Direction.Axis.X : Direction.Axis.Z;
		java.util.List<BlockPos> candidates = new java.util.ArrayList<>();
		for (int radius = 2; radius <= 10; radius++) {
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
					for (int dy = -2; dy <= 2; dy++) {
						candidates.add(new BlockPos(baseX + dx, baseY + dy, baseZ + dz));
					}
				}
			}
		}
		candidates.sort(java.util.Comparator.comparingDouble(pos -> pos.distSqr(new BlockPos(baseX, baseY, baseZ))));
			int checked = 0;
			for (BlockPos column : candidates) {
				if (checked >= PORTAL_SITE_CANDIDATES_PER_TICK) break;
				checked++;
				task.siteAttempts++;
				if (!ensurePortalChunkLoaded(level, column)) {
					task.noSiteCandidates++;
					continue;
				}
				// Recall exits must land at the COMMANDER's height, not at the
				// world surface: in layered test worlds (and caves) the surface
				// can be dozens of blocks above/below the commander, which put
				// exits 30+ blocks away vertically. Try the target's own level
				// first (column.getY() already encodes baseY+dy), and only fall
				// back to a surface anchor that is close to the commander.
				java.util.List<Integer> heights = new java.util.ArrayList<>();
				heights.add(column.getY());
				heights.add(column.getY() + 1);
				heights.add(column.getY() - 1);
				int surfaceBlockY = portalSurfaceBlockY(level, column.getX(), column.getZ());
				if (surfaceBlockY != Integer.MIN_VALUE
					&& Math.abs(surfaceBlockY + 1 - baseY) <= 4) {
					heights.add(surfaceBlockY + 1);
					heights.add(surfaceBlockY + 2);
				}
				for (int anchorY : heights) {
					BlockPos anchor = new BlockPos(column.getX(), anchorY, column.getZ());
					if (portalEndFits(level, anchor, axis)) {
						return anchor;
					}
				}
				task.noSiteCandidates++;
			}
			return null;
		}

		private int portalSurfaceBlockY(ServerLevel level, int x, int z) {
			return level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
		}

		private boolean hasClearPortalColumn(ServerLevel level, BlockPos anchor) {
			return hasClearPortalColumn(level, anchor, portalSurfaceBlockY(level, anchor.getX(), anchor.getZ()));
		}

		private boolean hasClearPortalColumn(ServerLevel level, BlockPos anchor, int surfaceBlockY) {
			int clearance = anchor.getY() - surfaceBlockY;
			if (clearance < PortalTargetLayout.MIN_SURFACE_CLEARANCE
				|| clearance > PortalTargetLayout.MAX_SURFACE_CLEARANCE || anchor.getY() + 3 >= level.getMaxY()) {
				return false;
			}
			for (int y = surfaceBlockY + 1; y <= anchor.getY() + 3; y++) {
				if (!level.getBlockState(new BlockPos(anchor.getX(), y, anchor.getZ())).isAir()) {
					return false;
				}
			}
			return true;
		}

		private boolean portalSiteAtExactAnchor(ServerLevel level, BlockPos anchor, Direction direction) {
			return portalSiteAnchor(level, anchor, direction).filter(anchor::equals).isPresent();
		}

		/**
		 * Creates and links the exact portal ends at the two anchors, via Null
		 * Portals' {@code PortalBuilder.place} + {@code LinkManager.add}. The
		 * {@code portal open} command is deliberately avoided for placement: it
		 * re-derives the source site from the executing player's live facing,
		 * which VexBot changes constantly for fake players. The ends are also
		 * not taken from {@code PortalBuilder.findSite} unchecked, because that
		 * method silently falls back to a portal perpendicular to the requested
		 * direction when the preferred orientation does not fit — the bot would
		 * then face a 1-wide wall instead of the 2-wide walk-through opening the
		 * route geometry assumes. Instead both ends are constructed directly
		 * with the axis matching the movement direction (see
		 * {@link PortalRouteTarget#portalWidthDirection}) and validated with
		 * {@code findSite} (exact anchor AND axis must match) before placement.
		 * Returns false (and removes anything placed) if either end does not
		 * validate exactly at its anchor with the requested axis.
		 */
		private boolean openPortalPair(ServerLevel sourceLevel, BlockPos sourceAnchor, Direction sourceDirection,
				ServerLevel targetLevel, BlockPos destinationAnchor, Direction targetDirection) {
			Direction.Axis axis = sourceDirection.getAxis() == Direction.Axis.Z
				? Direction.Axis.X : Direction.Axis.Z;
			try {
				Class<?> builder = Class.forName("dev.nullportals.PortalBuilder");
				Class<?> portalEndClass = Class.forName("dev.nullportals.PortalEnd");
					Class<?> dimClass = Class.forName("dev.nullportals.Dim");
					java.lang.reflect.Constructor<?> endConstructor = portalEndClass.getConstructor(
						String.class, BlockPos.class, Direction.Axis.class, int.class, int.class, int.class);
					java.lang.reflect.Method place = builder.getMethod("place", ServerLevel.class, portalEndClass);
					java.lang.reflect.Method remove = builder.getMethod("remove", ServerLevel.class, portalEndClass);
					java.lang.reflect.Method dimId = dimClass.getMethod("id", ServerLevel.class);

					int front = sourceDirection.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
					Object sourceEnd = endConstructor.newInstance(
						dimId.invoke(null, sourceLevel), sourceAnchor, axis, 2, 3, front);
					Object targetEnd = endConstructor.newInstance(
						dimId.invoke(null, targetLevel), destinationAnchor, axis, 2, 3, front);

					// Validate the exact sites with a local reimplementation of
					// PortalBuilder.fits for precisely our anchor and axis.
					// PortalBuilder.findSite cannot be used for this: it scans a
					// +/-6 cube of offsets, so it almost never returns the exact
					// anchor we picked (a neighbouring anchor that also fits
					// wins), and when the preferred orientation fails it silently
					// falls back to a portal perpendicular to the movement. We
					// place our own ends instead, so the orientation can never
					// silently flip and the route geometry stays exact.
					if (!portalEndFits(sourceLevel, sourceAnchor, axis)
						|| !portalEndFits(targetLevel, destinationAnchor, axis)) {
						NullCannon.LOG.warn("[NULL Cannon] no exact portal site at {} / {} (axis {}); refusing to place. "
								+ "sourceFits={} ({}) destinationFits={} ({})",
							sourceAnchor, destinationAnchor, axis,
							portalEndFits(sourceLevel, sourceAnchor, axis),
							portalEndFitsDiagnostic(sourceLevel, sourceAnchor, axis),
							portalEndFits(targetLevel, destinationAnchor, axis),
							portalEndFitsDiagnostic(targetLevel, destinationAnchor, axis));
						return false;
					}

				place.invoke(null, sourceLevel, sourceEnd);
				try {
					place.invoke(null, targetLevel, targetEnd);
				} catch (ReflectiveOperationException e) {
					remove.invoke(null, sourceLevel, sourceEnd);
					throw e;
				}
				Class<?> linkManager = Class.forName("dev.nullportals.LinkManager");
				Object manager = linkManager.getMethod("get").invoke(null);
				if (manager == null) {
					remove.invoke(null, sourceLevel, sourceEnd);
					remove.invoke(null, targetLevel, targetEnd);
					return false;
				}
				linkManager.getMethod("add", portalEndClass, portalEndClass).invoke(manager, sourceEnd, targetEnd);
				return true;
			} catch (ReflectiveOperationException | LinkageError e) {
				NullCannon.LOG.warn("[NULL Cannon] could not open portal pair {} -> {} via Null Portals API: {}",
					sourceAnchor, destinationAnchor, e.toString());
				return false;
			}
		}

		/**
		 * Local reimplementation of Null Portals 0.2 {@code PortalBuilder.fits}
		 * for a 2x3 end at exactly this anchor with exactly this axis: every
		 * frame cell (width index -1..2, height index -1..3) must be inside the
		 * build height, in a loaded chunk and currently air, and every interior
		 * cell must additionally be passable (empty collision shape and no
		 * fluid) one block to either side along the portal normal. This mirrors
		 * the bytecode of {@code fits}/{@code passable} exactly, but unlike
		 * {@code findSite} it never moves the anchor and never flips the axis.
		 */
		private boolean portalEndFits(ServerLevel level, BlockPos anchor, Direction.Axis axis) {
			int hx = axis == Direction.Axis.X ? 1 : 0;
			int hz = axis == Direction.Axis.Z ? 1 : 0;
			int nx = hz;
			int nz = hx;
			for (int w = -1; w <= 2; w++) {
				for (int h = -1; h <= 3; h++) {
					BlockPos cell = anchor.offset(hx * w, h, hz * w);
					if (level.isOutsideBuildHeight(cell) || !level.hasChunkAt(cell)) return false;
					if (!level.getBlockState(cell).isAir()) return false;
					boolean interior = w >= 0 && w < 2 && h >= 0 && h < 3;
					if (!interior) continue;
					for (int side = -1; side <= 1; side += 2) {
						BlockPos beside = cell.offset(nx * side, 0, nz * side);
						if (level.isOutsideBuildHeight(beside) || !level.hasChunkAt(beside)) return false;
						net.minecraft.world.level.block.state.BlockState state = level.getBlockState(beside);
						if (!state.getCollisionShape(level, beside).isEmpty() || !state.getFluidState().isEmpty()) {
							return false;
						}
					}
				}
			}
			return true;
		}

		/** Human-readable first reason {@link #portalEndFits} rejects this end. */
		private String portalEndFitsDiagnostic(ServerLevel level, BlockPos anchor, Direction.Axis axis) {
			int hx = axis == Direction.Axis.X ? 1 : 0;
			int hz = axis == Direction.Axis.Z ? 1 : 0;
			int nx = hz;
			int nz = hx;
			for (int w = -1; w <= 2; w++) {
				for (int h = -1; h <= 3; h++) {
					BlockPos cell = anchor.offset(hx * w, h, hz * w);
					if (level.isOutsideBuildHeight(cell)) return "outside height at " + cell;
					if (!level.hasChunkAt(cell)) return "chunk unloaded at " + cell;
					net.minecraft.world.level.block.state.BlockState state = level.getBlockState(cell);
					if (!state.isAir()) return "cell not air at " + cell + " (" + state.getBlock() + ")";
					boolean interior = w >= 0 && w < 2 && h >= 0 && h < 3;
					if (!interior) continue;
					for (int side = -1; side <= 1; side += 2) {
						BlockPos beside = cell.offset(nx * side, 0, nz * side);
						if (level.isOutsideBuildHeight(beside)) return "side outside height at " + beside;
						if (!level.hasChunkAt(beside)) return "side chunk unloaded at " + beside;
						net.minecraft.world.level.block.state.BlockState sideState = level.getBlockState(beside);
						if (!sideState.getCollisionShape(level, beside).isEmpty()) {
							return "side blocked at " + beside + " (" + sideState.getBlock() + ")";
						}
						if (!sideState.getFluidState().isEmpty()) return "side fluid at " + beside;
					}
				}
			}
			return "fits";
		}

		/**
		 * Finds the nearest anchor to {@code anchor} (within the same +/-6 cube
		 * Null Portals searches, ordered by squared distance) where a 2x3 end
		 * with the axis matching {@code direction} fits. Unlike
		 * {@code PortalBuilder.findSite} this never returns a perpendicular
		 * portal: when the walk-through orientation does not fit anywhere the
		 * result is empty instead of a sideways portal the bot cannot enter.
		 */
		private java.util.Optional<BlockPos> portalSiteAnchor(ServerLevel level, BlockPos anchor, Direction direction) {
			if (!ensurePortalChunkLoaded(level, anchor)) return java.util.Optional.empty();
			Direction.Axis axis = direction.getAxis() == Direction.Axis.Z ? Direction.Axis.X : Direction.Axis.Z;
			java.util.List<BlockPos> offsets = new java.util.ArrayList<>();
			for (int dx = -6; dx <= 6; dx++) {
				for (int dy = -6; dy <= 6; dy++) {
					for (int dz = -6; dz <= 6; dz++) {
						offsets.add(anchor.offset(dx, dy, dz));
					}
				}
			}
			offsets.sort(java.util.Comparator.comparingDouble(pos -> pos.distSqr(anchor)));
			for (BlockPos candidate : offsets) {
				if (portalEndFits(level, candidate, axis)) {
					return java.util.Optional.of(candidate);
				}
			}
			return java.util.Optional.empty();
		}

		private boolean ensurePortalChunkLoaded(ServerLevel level, BlockPos anchor) {
			try {
				Class<?> builder = Class.forName("dev.nullportals.PortalBuilder");
				builder.getMethod("ensureLoaded", ServerLevel.class, BlockPos.class).invoke(null, level, anchor);
				return true;
			} catch (ReflectiveOperationException | LinkageError e) {
				NullCannon.LOG.warn("[NULL Cannon] could not load portal candidate chunk near {} {} {}: {}",
					anchor.getX(), anchor.getY(), anchor.getZ(), e.toString());
				return false;
			}
		}

		private void completePortalOrder(MinecraftServer server, PortalOrder task, boolean success) {
			task.batch.finished++;
			if (success) task.batch.succeeded++;
			if (task.batch.finished >= task.batch.total) {
				commanderMessage(server, "Приказ порталов к «" + task.batch.targetName + "» завершён: в портал вошли "
					+ task.batch.succeeded + " из " + task.batch.total + " NULL. Остальные пары/подходы не удались, были прерваны боем "
					+ "или NULL не достиг портала за 30 секунд; существующие блоки не заменяются.");
			}
		}

		public boolean handleCommanderCommand(MinecraftServer server, String raw) {
			java.util.List<String> tokens = CommanderChat.tokenize(stripQuotes(raw.strip()));
			if (tokens.isEmpty()) return false;
			String verb = tokens.get(0).toLowerCase(java.util.Locale.ROOT);
			String joined = CommanderChat.joinLower(tokens, 0);
			int portalStart = (verb.equals("нулл") || verb.equals("null")) ? 1 : 0;
			if (tokens.size() >= portalStart + 3
				&& (tokens.get(portalStart).equalsIgnoreCase("портал") || tokens.get(portalStart).equalsIgnoreCase("portal"))
				&& (tokens.get(portalStart + 1).equalsIgnoreCase("к") || tokens.get(portalStart + 1).equalsIgnoreCase("to"))) {
				orderPortals(server, String.join(" ", tokens.subList(portalStart + 2, tokens.size())));
				return true;
			}

			if (joined.equals("нулл заряжай") || joined.equals("null charge")
				|| joined.equals("заряжай") || joined.equals("charge")) {
				if (!notView) {
					commanderMessage(server, "This is a regular NULL army; it is already charged.");
				} else {
					chargeNotView(server);
				}
				return true;
			}

			if (joined.equals("нулл здесь строим дом") || joined.equals("здесь строим дом")
				|| joined.equals("null here we build a house") || joined.equals("here we build a house")
				|| joined.equals("null build house") || joined.equals("build house")
				|| joined.equals("null build a house here") || joined.equals("build a house here")
				|| joined.equals("постройте дом здесь")) {
				if (phase != Phase.ACTIVE) {
					commanderMessage(server, "Сначала дождитесь полной высадки и экипировки NULL.");
					return true;
				}
				if (CivilizationExecutor.isActive(ownerUuid.toString())) {
					CivilizationExecutor.setBuilders(ownerUuid.toString(), runtimeBuilderNames(server));
					order = Order.HOLD;
					commanderMessage(server, "У этой армии уже есть активное строительство; новое задание не запускаю.");
					return true;
				}
				ServerPlayer commander = owner(server);
				CivilizationPackageStore.Manifest house = CivilizationPackageStore.manifest(CivilizationPackageStore.DEFAULT_HOUSE_ID);
				List<String> builders = runtimeBuilderNames(server);
				if (commander == null || !(commander.level() instanceof ServerLevel level) || house == null || house.packages().isEmpty()) {
					commanderMessage(server, "Дом пока недоступен: нет проверенной встроенной схемы или загруженного лидера.");
					return true;
				}
				if (builders.isEmpty()) {
					commanderMessage(server, "Пока нет экипированных NULL-строителей; дождитесь их входа и повторите приказ.");
					return true;
				}
				BlockPos origin = commander.blockPosition();
				if (CivilizationExecutor.start(ownerUuid.toString(), level, origin, house.id(), false, builders)) {
					order = Order.HOLD;
					commanderMessage(server, "Приказ принят: " + builders.size() + " NULL строят компактный дом от вашей текущей позиции. Перед лидером оставьте свободный участок примерно 11×9 блоков.");
				} else {
					commanderMessage(server, "Дом не запущен: проверьте, что у армии нет другой стройки и доступны NULL-строители.");
				}
				return true;
			}

			if (civilizationMode && (joined.equals("нулл здесь строим цивилизацию")
				|| joined.equals("здесь строим цивилизацию")
				|| joined.equals("null here we build a civilization")
				|| joined.equals("here we build a civilization")
				|| joined.equals("нулл постройте цивилизацию здесь с креативом")
				|| joined.equals("постройте цивилизацию здесь с креативом")
				|| joined.equals("null build a civilization here in creative")
				|| joined.equals("build a civilization here in creative"))) {
				if (phase != Phase.ACTIVE) {
					commanderMessage(server, "Сначала дождитесь полной высадки NULL.");
					return true;
				}
				boolean creativeBuild = joined.endsWith("с креативом") || joined.endsWith("in creative");
				int creativeBuilders = creativeBuild ? setCivilizationBuildersCreative(server) : 0;
				List<CivilizationPackageStore.Manifest> manifests = CivilizationPackageStore.civilizationManifests();
				ServerPlayer commander = owner(server);
				if (CivilizationExecutor.isActive(ownerUuid.toString())) {
					CivilizationExecutor.setBuilders(ownerUuid.toString(), runtimeBuilderNames(server));
					order = Order.HOLD;
					commanderMessage(server, creativeBuild
						? "Runtime executor уже активен; NULL продолжают физически строить."
						: "Runtime executor уже активен; NULL продолжают строительство.");
					return true;
				}
				if (commander != null && commander.level() instanceof ServerLevel level && civilizationAnchor != null && !manifests.isEmpty()) {
					CivilizationPackageStore.Manifest manifest = manifests.get(0);
					boolean started = CivilizationExecutor.start(ownerUuid.toString(), level, BlockPos.containing(civilizationAnchor), manifest.id(), creativeBuild, runtimeBuilderNames(server));
					if (started) {
						order = Order.HOLD;
						commanderMessage(server, creativeBuild
							? "Приказ принят: " + creativeBuilders + " NULL физически строят " + manifest.displayName() + "."
							: "Приказ принят: NULL начинают строить " + manifest.displayName() + " из sparse work packages. Пакеты устанавливаются постепенно, чанки и существующие блоки защищены.");
						return true;
					}
				}
				order = Order.HOLD;
				commanderMessage(server, manifests.isEmpty()
					? "Строительство не запущено: нет проверенной runtime-схемы. Старый прямой шаблонный fallback отключён; загрузите manifest, чтобы NULL строили через пакеты."
					: "Строительство не запущено: runtime executor не смог назначить NULL-строителей; повторите приказ после проверки активных строителей.");
				return true;
			}

			if (isOwnerAttackCommand(joined)) {
			ServerPlayer commander = owner(server);
			if (commander == null) return false;
			if (commander.isCreative()) {
				commanderMessage(server, "NULL will not attack a player in creative mode.");
				return true;
			}
			switchTo(server, Order.KILL, commander);
			commanderMessage(server, "Order accepted: NULL will attack you. Use 'null stop' to cancel.");
			return true;
		}

		if (joined.equals("спасибо") || joined.equals("спс") || joined.equals("thanks") || joined.equals("thank you") || joined.equals("thx")) {
			commanderMessage(server, "Commander dismissed the army.");
			finish(server, "commander thanks", server.getTickCount());
			return true;
		}
		// Formation presets (idea 6): "строй клин/круг/колонна/шеренга", one word each.
		if (tokens.size() == 2 && (verb.equals("строй") || verb.equals("стройся") || verb.equals("formation")
			|| verb.equals("preset"))) {
			FormationPreset preset = switch (tokens.get(1).toLowerCase(java.util.Locale.ROOT)) {
				case "клин", "wedge" -> FormationPreset.WEDGE;
				case "круг", "circle", "кольцо", "ring" -> FormationPreset.CIRCLE;
				case "колонна", "column", "цепочка" -> FormationPreset.COLUMN;
				case "шеренга", "ряды", "rows", "line" -> FormationPreset.ROWS;
				default -> null;
			};
			if (preset != null) {
				ServerPlayer commander = owner(server);
				if (commander == null) return false;
				formationPreset = preset;
				switchTo(server, Order.FORMATION, commander);
				String label = switch (preset) {
					case WEDGE -> "wedge";
					case CIRCLE -> "circle";
					case COLUMN -> "column";
					case ROWS -> "rows";
				};
				commanderMessage(server, "Order accepted: formation preset '" + label + "'. NULL will hold the " + label
					+ " around/behind you. Use 'null stop' to cancel.");
				return true;
			}
		}
		// Status report (idea 7): per-bot acknowledgement + army summary.
		if (joined.equals("статус") || joined.equals("status") || joined.equals("состояние")
			|| joined.equals("доклад") || joined.equals("report")) {
			sendStatusReport(server);
			return true;
		}
		// Portal recall (idea 8): every NULL goes through a portal pair to the commander.
		if (joined.equals("все в портал ко мне") || joined.equals("все к мне через портал")
			|| joined.equals("отзови всех через портал") || joined.equals("recall through portal")
			|| joined.equals("all portal to me") || joined.equals("portal recall")) {
			ServerPlayer commander = owner(server);
			if (commander == null) return false;
			orderPortals(server, commander.getName().getString(), true);
			return true;
		}
		if (verb.equals("строй") || verb.equals("стройся") || verb.equals("шеренга") || verb.equals("шеренгой")
			|| verb.equals("ряд") || verb.equals("ряды") || verb.equals("formation") || verb.equals("ranks") || verb.equals("line")) {
			int maxWidth = maxFormationWidth();
			int widthIndex = tokens.size() > 1 && tokens.get(1).equalsIgnoreCase("по") ? 2 : 1;
			if (tokens.size() != widthIndex + 1) {
				commanderMessage(server, "Use: null ranks <1-" + maxWidth + "> / нулл шеренга <число>.");
				return true;
			}
			int width;
			try {
				width = Integer.parseInt(tokens.get(widthIndex));
			} catch (NumberFormatException e) {
				commanderMessage(server, "Formation width must be a whole number from 1 to " + maxWidth + ".");
				return true;
			}
			if (width < 1 || width > maxWidth) {
				commanderMessage(server, "Formation width must be from 1 to " + maxWidth + " soldiers per row in this mode.");
				return true;
			}
			ServerPlayer commander = owner(server);
			if (commander == null) return false;
			formationWidth = width;
			switchTo(server, Order.FORMATION, commander);
			commanderMessage(server, "Order accepted: formation. NULL will keep stable rows with " + width + " soldiers per row. Use 'null stop' to cancel.");
			return true;
		}
		if (joined.equals("стоп") || joined.equals("stop")) {
			switchTo(server, Order.HOLD, null);
			commanderMessage(server, "Order accepted: stop. NULL will stop moving and hold position.");
			return true;
		}
		if (joined.equals("нейтрально") || joined.equals("нейтральный") || joined.equals("нейтрален") || joined.equals("нейтралитет")
			|| joined.equals("neutral") || joined.equals("neutral mode") || joined.equals("passive")) {
			switchTo(server, Order.NEUTRAL, null);
			commanderMessage(server, "Order accepted: neutral. NULL will roam and hunt hostile mobs while ignoring players until attacked.");
			return true;
		}
		if (joined.equals("свободны") || joined.equals("свободен") || joined.equals("свободно")
			|| joined.equals("free") || joined.equals("roam") || joined.equals("wander")) {
			switchTo(server, Order.NEUTRAL, null);
			commanderMessage(server, "Order accepted: free roam. NULL will wander and hunt hostile mobs, while remaining neutral to players.");
				return true;
			}
			if (joined.equals("никого не трогать") || joined.equals("никого") || joined.equals("стойте смирно") || joined.equals("стойте")
				|| joined.equals("стой") || joined.equals("hold position") || joined.equals("hold") || joined.equals("ignore everyone")) {
				switchTo(server, Order.HOLD, null);
				commanderMessage(server, "Order accepted: hold position. Players are ignored.");
				return true;
			}
				if (joined.equals("уничтожьте всех") || joined.equals("убейте всех") || joined.equals("атакуйте всех")
				|| joined.equals("уничтожьте все") || joined.equals("убейте все") || joined.equals("атакуйте все")
				|| joined.equals("всех") || joined.equals("все")
				|| joined.equals("destroy everyone") || joined.equals("kill everyone") || joined.equals("attack everyone")
				|| joined.equals("destroy all") || joined.equals("kill all") || joined.equals("attack all")) {
			switchTo(server, Order.HUNT, null);
			commanderMessage(server, "Order accepted: destroy everyone.");
			return true;
		}
		if (joined.equals("следуйте за мной") || joined.equals("следуй за мной") || joined.equals("за мной")
			|| joined.equals("follow me") || joined.equals("follow")) {
				ServerPlayer commander = owner(server);
				if (commander == null) return false;
				switchTo(server, Order.FOLLOW, commander);
				commanderMessage(server, "Order accepted: NULL follows in rows behind you while you move and forms a circle around you when you stop. Use 'null stop' to cancel.");
			return true;
		}
		// Boat follow: NULL put oak boats on the water and sail behind the commander in rows.
		if (joined.equals("плывите за мной") || joined.equals("плыви за мной") || joined.equals("плывем за мной")
			|| joined.equals("плывите следом") || joined.equals("sail behind me") || joined.equals("boat follow me")
			|| joined.equals("sail with me") || joined.equals("boats follow me")) {
				ServerPlayer commander = owner(server);
				if (commander == null) return false;
				switchTo(server, Order.BOAT_FOLLOW, commander);
				commanderMessage(server, "Приказ принят: NULL садятся в лодки и плывут за вами рядами. Отмена — «нулл стоп».");
			return true;
		}
		if (joined.equals("помощь") || joined.equals("команды") || joined.equals("help") || joined.equals("commands")) {
			sendHelp(server);
			return true;
		}
			int miningVerbStart = CommandAliases.findMiningVerbStart(tokens);
			if (miningVerbStart >= 0) {
				if (phase != Phase.ACTIVE) {
					commanderMessage(server, "Wait until the army is fully deployed before assigning a group mining order.");
					return true;
				}
				int itemStart = miningVerbStart + CommandAliases.miningVerbLength(tokens, miningVerbStart);
				if (itemStart >= tokens.size()) {
					commanderMessage(server, "Add a block/item after the mining verb; amount is optional.");
					return true;
				}
				Integer amount = null;
				int itemEnd = tokens.size();
				if (itemEnd > itemStart + 1) {
					try {
						amount = Integer.parseInt(tokens.get(itemEnd - 1));
						itemEnd--;
					} catch (NumberFormatException ignored) {
						// No numeric amount: keep the full multi-word item/block name.
					}
				}
				if (amount != null && (amount < 1 || amount > 256)) {
					commanderMessage(server, "Mining amount must be from 1 to 256 items.");
					return true;
				}
				String itemName = String.join(" ", tokens.subList(itemStart, itemEnd));
				if (itemName.isBlank()) {
					commanderMessage(server, "Add a block/item after the mining verb.");
					return true;
				}
				MineSpec spec = MiningCatalog.resolveMineSpec(itemName);
				if (spec == null) {
					commanderMessage(server, "Unsupported mining item '" + itemName + "'. Try dirt/земля, stone/камень, logs/брёвна, or a vanilla item/block ID.");
					return true;
				}
				orderArmyMine(server, spec, amount);
				return true;
			}
		if (tokens.size() < 2) {
			unknownCommand(server, joined);
			return true;
		}

		Order next;
		if (verb.equals("охраняйте") || verb.equals("охраняй") || verb.equals("охрана") || verb.equals("guard") || verb.equals("protect")) {
			next = Order.GUARD;
		} else if (verb.equals("убейте") || verb.equals("убей") || verb.equals("убить") || verb.equals("атакуйте") || verb.equals("атакуй")
			|| verb.equals("kill") || verb.equals("attack") || verb.equals("hit")) {
			next = Order.KILL;
		} else if (verb.equals("к") || verb.equals("to")) {
			next = Order.APPROACH;
		} else if (verb.equals("от") || verb.equals("from")) {
			next = Order.RETREAT;
		} else if (verb.equals("следуйте") || verb.equals("следуй") || verb.equals("follow") || verb.equals("за")) {
			next = Order.FOLLOW;
		} else {
			unknownCommand(server, joined);
			return true;
		}
		int targetFrom = 1;
		if (tokens.size() > 2 && (next == Order.FOLLOW || next == Order.GUARD)
			&& (tokens.get(1).equalsIgnoreCase("за") || tokens.get(1).equalsIgnoreCase("for"))) {
			// "следуйте за Nick" / "follow for Nick"
			targetFrom = 2;
		}
			String targetName = String.join(" ", tokens.subList(targetFrom, tokens.size()));
			ServerPlayer target = findOnlinePlayer(server, targetName);
		if (target == null) {
			commanderMessage(server, "Player '" + targetName + "' is not online.");
			return true;
		}
		if (target.getUUID().equals(ownerUuid)) {
			if (next == Order.KILL) {
				if (target.isCreative()) {
					commanderMessage(server, "NULL will not attack a player in creative mode.");
				} else {
					switchTo(server, Order.KILL, target);
					commanderMessage(server, "Order accepted: NULL will attack you. Use 'null stop' to cancel.");
				}
			} else if (next == Order.FOLLOW) {
				switchTo(server, Order.FOLLOW, target);
				commanderMessage(server, "Order accepted: NULL follows in rows behind the target while moving and forms a circle around the target when it stops.");
			} else {
				commanderMessage(server, "NULL never targets its own commander.");
			}
			return true;
		}
		if (next == Order.KILL && target.isCreative()) {
			commanderMessage(server, "NULL will not attack a player in creative mode.");
			return true;
		}
		switchTo(server, next, target);
		if (next == Order.APPROACH) {
			teleportCircle(server, target);
		}
		commanderMessage(server, "Order accepted: " + orderName(next) + " " + target.getName().getString() + ".");
		return true;
	}

	/** Non-operators may issue only a self-target order or a stop order for their own session. */
	public static boolean isOwnerSelfCommand(String raw) {
		String normalized = CommanderChat.joinLower(CommanderChat.tokenize(raw == null ? "" : raw.strip()), 0);
		return isOwnerAttackCommand(normalized) || normalized.equals("стоп") || normalized.equals("stop");
	}

	private static boolean isOwnerAttackCommand(String normalized) {
		return normalized.equals("убейте меня") || normalized.equals("убей меня")
			|| normalized.equals("атакуйте меня") || normalized.equals("атакуй меня")
			|| normalized.equals("kill me") || normalized.equals("attack me");
	}

	private void orderArmyMine(MinecraftServer server, MineSpec spec, Integer amount) {
		List<Bot> candidates = bots.stream()
			.filter(bot -> !bot.failed && bot.equipped && !bot.returnToMainTeamPending && onlineBot(server, bot) != null)
			.toList();
		if (candidates.isEmpty()) {
			commanderMessage(server, "No available soldiers can take the group mining order right now.");
			return;
		}

		int remaining = amount == null ? 0 : amount;
		int assigned = 0;
		int allocated = 0;
		int missingTool = 0;
		if (amount == null) {
			for (Bot bot : candidates) {
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null || bot.failed || !bot.equipped || bot.returnToMainTeamPending) continue;
				MiningTool tool = MiningCatalog.findMiningTool(soldier, spec);
				if (tool == null) {
					missingTool++;
					continue;
				}
				clearPersonalTask(server, bot, null);
				if (bot.returnToMainTeamPending) continue;
				stopBotOrders(server, bot, soldier);

				PersonalTask task = new PersonalTask(PersonalOrder.MINE, null, spec.displayName);
				task.mineSpec = spec;
					task.mineUntilToolBreak = true;
					task.mineToolSlot = tool.slot();
					task.mineToolItem = tool.item();
					task.mineTeam = "nc_m_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
					bot.personalTask = task;
					if (!assignBotTeam(task.mineTeam, bot.name)) {
						bot.personalTask = null;
						continue;
					}
					configureMovementTeam(server, soldier, task.mineTeam);
					assigned++;
				}
			if (assigned == 0) {
				commanderMessage(server, missingTool > 0
					? "No available soldier has the right tool for " + spec.displayName + "."
					: "Could not assign any soldiers to mine; VexBot mining teams may be unavailable.");
			} else {
				commanderMessage(server, "Group mining order issued to " + assigned + " soldier(s). Each will mine "
					+ spec.displayName + " until its suitable tool breaks or you order 'null stop'."
					+ (missingTool == 0 ? "" : " " + missingTool + " soldier(s) were skipped because they lack the right tool."));
			}
			return;
		}

		for (int i = 0; i < candidates.size() && remaining > 0; i++) {
			Bot bot = candidates.get(i);
			int share = (remaining + candidates.size() - i - 1) / (candidates.size() - i);
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null || bot.failed || !bot.equipped) continue;
			clearPersonalTask(server, bot, null);
			if (bot.returnToMainTeamPending) continue;
			stopBotOrders(server, bot, soldier);

			PersonalTask task = new PersonalTask(PersonalOrder.MINE, null, spec.displayName);
			task.mineSpec = spec;
			task.targetItemCount = MiningCatalog.countItems(soldier, spec.items) + share;
			task.mineTeam = "nc_m_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
			bot.personalTask = task;
			if (!assignBotTeam(task.mineTeam, bot.name)) {
				bot.personalTask = null;
				continue;
			}
			configureMovementTeam(server, soldier, task.mineTeam);
			remaining -= share;
			allocated += share;
			assigned++;
		}

		if (assigned == 0) {
			commanderMessage(server, "Could not assign any soldiers to mine; VexBot mining teams may be unavailable.");
		} else if (remaining > 0) {
			commanderMessage(server, "Group mining partially assigned: " + assigned + " soldier(s) will collect " + allocated
				+ " of " + amount + " requested " + spec.displayName + " item(s); " + remaining + " could not be assigned.");
		} else {
			commanderMessage(server, "Group mining order issued to " + assigned + " soldier(s): collect " + amount + " "
				+ spec.displayName + " item(s) total, divided across the assigned soldiers.");
		}
	}

	private static String orderName(Order order) {
	return switch (order) {
		case GUARD -> "guard";
		case KILL -> "kill";
		case APPROACH -> "to";
		case RETREAT -> "from";
		case FOLLOW -> "follow";
		case FORMATION -> "formation";
		case BOAT_FOLLOW -> "sail behind me";
		case NEUTRAL -> "neutral";
		case HUNT -> "destroy everyone";
		case HOLD -> "hold position";
	};
}

	/** Switches the order, drops stale targets and re-synchronises the VexBot target list on the next tick. */
	private void switchTo(MinecraftServer server, Order next, ServerPlayer target) {
		// Any new order cancels boat following: riders dismount and self-placed boats are removed.
		if (next == Order.BOAT_FOLLOW) {
			boatNextPrepTick = 0L;
			boatNoticeAt = 0L;
			boatPrepFailed = false;
			boatControlTicks.clear();
			boatPlaceTicks.clear();
			boatPlacedAtTicks.clear();
			boatDismountLogged.clear();
			boatRowSlots.clear();
			boatRowSlotTicks.clear();
		} else {
			stopBoatConvoy(server);
		}
		order = next;
		orderTarget = target == null ? null : target.getName().getString();
		orderTargetUuid = target == null ? null : target.getUUID();
			ownerTargetEnabled = next == Order.KILL && target != null && target.getUUID().equals(ownerUuid);
			for (Bot bot : bots) {
				bot.idleWanderTarget = null;
				bot.idleWanderPreviousTarget = null;
				bot.idleWanderDirection = null;
				bot.deliveryLastLeaderPosition = null;
			}
			botGotoPositions.clear();
			botGotoLastSentTicks.clear();
		retreatDirections.clear();
		retreatDirectionTargets.clear();
		hazardRecoveryUntil.clear();
		resetTrackedMovement(target);
		cancelFoodForaging(server);
		if (next == Order.HOLD) {
			for (Bot bot : bots) clearPersonalTask(server, bot, null);
		}
		if (next == Order.HOLD || next == Order.NEUTRAL || next == Order.FORMATION) {
			stopAll(server);
		}
		setTeamAmbientBehavior(server, next != Order.HOLD);
		lastTargetSyncTick = Long.MIN_VALUE;
		for (Bot bot : bots) {
			botLastOrder.put(bot.name, orderName(next) + (target == null ? "" : " " + target.getName().getString()));
		}
		NullCannon.LOG.info("[NULL Cannon] {} : order {} (target {})", ownerName, next, orderTarget);
	}

	/** Status report (idea 7): army summary + one acknowledgement line per soldier. */
	private void sendStatusReport(MinecraftServer server) {
		long now = server.getTickCount();
		if (lastStatusTick != Long.MIN_VALUE && now - lastStatusTick < 100L) {
			commanderMessage(server, "Статус запрашивался только что; подождите несколько секунд.");
			return;
		}
		lastStatusTick = now;
		int alive = 0;
		int ready = 0;
		StringBuilder lines = new StringBuilder();
		for (Bot bot : bots) {
			ServerPlayer soldier = onlineBot(server, bot);
			String state;
			if (bot.failed) {
				state = "выбыл";
			} else if (soldier == null || !bot.joined) {
				state = "нет в сети";
			} else if (!bot.equipped) {
				state = "экипируется";
			} else {
				alive++;
				ready++;
				String last = botLastOrder.getOrDefault(bot.name, orderName(order));
				String target = botAttackTargets.get(bot.name);
				if (bot.autoRetreating) {
					state = "автоотход (низкое здоровье) → к командиру";
				} else if (target != null) {
					state = "приказ: " + last + " → атака " + target;
				} else if (botFollowTargets.containsKey(bot.name)) {
					state = "приказ: " + last + " → цель " + botFollowTargets.get(bot.name);
				} else if (portalTransits.containsKey(bot.name)) {
					state = "идёт в портал";
				} else {
					state = "приказ: " + last;
				}
				if (bot.bridgeBlocksPlaced > 0) {
					state += ", мост: " + bot.bridgeBlocksPlaced;
				}
				double dist = soldier.distanceToSqr(owner(server) == null ? soldier : owner(server));
				state += String.format(java.util.Locale.ROOT, " (HP %.0f, %d м от вас)", soldier.getHealth(), (int) Math.sqrt(dist));
			}
			lines.append(bot.name).append(" [").append(bot.role).append("]: ").append(state).append('\n');
		}
		commanderMessage(server, "Армия: " + alive + "/" + bots.size() + " в строю, приказ — " + orderName(order)
			+ (orderTarget != null ? " (" + orderTarget + ")" : "") + ", пресет строя — " + formationPreset
			+ ".");
		for (String line : lines.toString().split("\n")) {
			if (!line.isBlank()) commanderMessage(server, line);
		}
		NullCannon.LOG.info("[NULL Cannon] status report sent to {}: {}/{} ready, order {}",
			ownerName, ready, bots.size(), order);
	}

	private void unknownCommand(MinecraftServer server, String command) {
		commanderMessage(server, "Unknown order: " + command + ".");
		sendHelp(server);
	}

	private void sendHelp(MinecraftServer server) {
		String[] lines = {
			"Orders (without slash):",
			"  null kill \"nick\" / нулл убейте «ник»",
			"  null attack me / нулл убейте меня - explicitly target yourself; null stop cancels",
			"  null guard \"nick\" / нулл охраняйте «ник»",
			"  null follow \"nick\" / нулл следуйте «ник» - rows behind the target while moving, circle around the target when stopped",
			"  null sail behind me / нулл плывите за мной - each NULL mines logs, crafts a crafting table and a boat, puts the boat on the water and sails behind you in rows (5 rows: width = ceil(army/5)); null stop cancels",
				"  null ranks <1-" + maxFormationWidth() + "> / нулл шеренга <число> - stable rows behind you; null stop cancels",
				"  null formation wedge/circle/column/rows / нулл строй клин/круг/колонна/шеренга - formation preset; null stop cancels",
				"  null status / нулл статус - per-soldier report: who is ready and executing which order",
				"  null all portal to me / нулл все в портал ко мне - recall every NULL through portals to you",
					"  null portal to \"nick\" / нулл портал к «ник» - one linked coordinate portal pair per available NULL",
					"  null mine/dig/harvest/chop down <item> [amount] / нулл вскопай/накопай/наруби <предмет> [количество] - amount optional",
				"  null to \"nick\" / нулл к «ник», null from \"nick\" / нулл от «ник»",
			"  null stop / нулл стоп - stop following and hold position",
			"  null neutral / нулл нейтрально - roam and hunt hostile mobs, ignore players until attacked",
			"  null free / нулл свободны - resume independent roaming while remaining neutral to players",
				"  null destroy everyone / нулл уничтожьте всех",
				"  null here we build a civilization / нулл здесь строим цивилизацию - start MIT templates on terrain (civilization mode only)",
				"  null hold position / нулл стойте смирно",
			"  null thanks / нулл спасибо - withdraw the army"
		};
			for (String line : lines) {
				commanderMessage(server, line);
			}
		}

	private void pruneDeathLoot(long now) {
		deathLootByPlayer.entrySet().removeIf(entry -> now - entry.getValue().deathTick > DEATH_LOOT_TTL_TICKS);
	}

	private void recordDeathLoot(ServerPlayer dead, MinecraftServer server) {
		if (!(dead.level() instanceof ServerLevel level)) return;
		List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, dead.getBoundingBox().inflate(2.5),
			item -> !item.isRemoved() && !item.getItem().isEmpty() && item.getAge() <= 1
				&& item.distanceToSqr(dead) <= 12.25);
		if (drops.isEmpty()) return;
		for (ItemEntity drop : drops) drop.setPickUpDelay(DEATH_LOOT_TTL_TICKS);

		DeathLootRecord record = new DeathLootRecord(dead.getUUID(), dead.getName().getString(),
			level.dimension(), dead.position(), server.getTickCount(), new ArrayList<>(drops));
		deathLootByPlayer.put(dead.getUUID(), record);
		while (deathLootByPlayer.size() > MAX_DEATH_LOOT_RECORDS) {
			UUID oldest = deathLootByPlayer.values().stream()
				.min(java.util.Comparator.comparingLong(candidate -> candidate.deathTick))
				.map(candidate -> candidate.playerUuid).orElse(null);
			if (oldest == null) break;
			deathLootByPlayer.remove(oldest);
		}
		NullCannon.LOG.debug("[NULL Cannon] recorded {} fresh death-drop stack(s) for {}", drops.size(), dead.getName().getString());
	}

	/** Assigns fresh death drops to a nearby free soldier, then lets that soldier carry them to the leader. */
	private void tickDeathLootDelivery(MinecraftServer server, long now) {
		if (order == Order.HOLD) return;
		if (lastDeathLootDeliveryTick != Long.MIN_VALUE && now - lastDeathLootDeliveryTick < 10L) return;
		lastDeathLootDeliveryTick = now;
		ServerPlayer leader = owner(server);
		if (leader == null) return;

		for (DeathLootRecord record : new ArrayList<>(deathLootByPlayer.values())) {
			ServerLevel level = server.getLevel(record.dimension);
			if (level == null || leader.level() != level || record.drops.isEmpty()) continue;

			Bot courier = null;
			ServerPlayer courierPlayer = null;
			double closest = Double.MAX_VALUE;
			for (Bot bot : bots) {
				if (bot.failed || !bot.equipped || bot.personalTask != null || bot.returnToMainTeamPending
					|| !bot.deliveryCargo.isEmpty() || bot.foodForaging || botFollowTargets.containsKey(bot.name)
					|| botAttackTargets.containsKey(bot.name) || now < bot.deliveryRetryAfter) continue;
				ServerPlayer candidate = onlineBot(server, bot);
				if (candidate == null || candidate.level() != level) continue;
				double distance = candidate.position().distanceToSqr(record.deathPosition);
				if (distance < closest) {
					closest = distance;
					courier = bot;
					courierPlayer = candidate;
				}
			}
			if (courier == null || courierPlayer == null) continue;

			int collected = 0;
			for (ItemEntity drop : new ArrayList<>(record.drops)) {
				if (drop.isRemoved() || drop.level() != level || drop.getItem().isEmpty()) {
					record.drops.remove(drop);
					continue;
				}
				ItemStack offered = drop.getItem().copy();
				int before = offered.getCount();
				ItemStack remainder = offered.copy();
				courierPlayer.getInventory().add(remainder);
				int moved = before - remainder.getCount();
				if (moved <= 0) continue;

				ItemStack cargo = offered.copy();
				cargo.setCount(moved);
				courier.deliveryCargo.add(cargo);
				collected += moved;
				if (remainder.isEmpty()) {
					drop.discard();
					record.drops.remove(drop);
				} else {
					drop.setItem(remainder);
				}
			}
			if (collected > 0) {
				courier.deliverySource = record.playerName;
				courier.deliveryNextTick = now;
				courier.deliveryLastLeaderPosition = null;
				courier.deliveryLastCommandTick = Long.MIN_VALUE;
				courier.deliveryRetryAfter = 0L;
				courier.idleWanderTarget = null;
				commanderMessage(server, courier.name + " collected " + collected + " item(s) from " + record.playerName
					+ " and is bringing them to you.");
			} else if (!record.drops.isEmpty()) {
				courier.deliveryRetryAfter = now + 20L;
			}
			if (record.drops.isEmpty()) deathLootByPlayer.remove(record.playerUuid);
		}
	}

	private void tickCourierTasks(MinecraftServer server, long now) {
		if (order == Order.HOLD) return;
		ServerPlayer leader = owner(server);
		if (leader == null) return;
		for (Bot bot : bots) {
			if (bot.failed || bot.deliveryCargo.isEmpty() || now < bot.deliveryNextTick
				|| portalTransits.containsKey(bot.name)) continue;
			ServerPlayer courier = onlineBot(server, bot);
			if (courier == null || courier.level() != leader.level() || !(courier.level() instanceof ServerLevel level)) {
				bot.deliveryLastLeaderPosition = null;
				continue;
			}
			if (courier.distanceToSqr(leader) <= 6.25) {
				Map<String, String> vars = baseVars(Config.get(), ownerName, bot.name, level, courier.position());
				CommandRunner.run(server, level, courier.position(), vars, Config.get().commands.stopGoTo);
				int thrown = throwDeathLoot(level, bot, courier, leader);
				if (bot.deliveryCargo.isEmpty()) {
					commanderMessage(server, bot.name + " threw " + thrown + " item(s) from " + bot.deliverySource + " to you.");
					bot.deliverySource = null;
					bot.deliveryLastLeaderPosition = null;
					lastTargetSyncTick = Long.MIN_VALUE;
				} else {
					bot.deliveryNextTick = now + 20L;
				}
				continue;
			}

			boolean routeChanged = bot.deliveryLastLeaderPosition == null
				|| bot.deliveryLastLeaderPosition.distanceToSqr(leader.position()) >= 4.0
				|| now - bot.deliveryLastCommandTick >= 40L;
			if (routeChanged) {
				Map<String, String> vars = baseVars(Config.get(), ownerName, bot.name, level, courier.position());
				vars.put("x", CommandRunner.coord(leader.getX()));
				vars.put("y", CommandRunner.coord(leader.getY()));
				vars.put("z", CommandRunner.coord(leader.getZ()));
				int result = CommandRunner.run(server, level, courier.position(), vars, Config.get().commands.goToPosition);
				if (result > 0) {
					bot.deliveryLastLeaderPosition = leader.position();
					bot.deliveryLastCommandTick = now;
				} else {
					NullCannon.LOG.warn("[NULL Cannon] courier {} could not route to leader (goto returned {})", bot.name, result);
				}
			}
			bot.deliveryNextTick = now + 10L;
		}
	}

	/** Removes only the captured cargo from the soldier and throws it toward the leader, who alone may pick it up. */
	private int throwDeathLoot(ServerLevel level, Bot bot, ServerPlayer courier, ServerPlayer leader) {
		Inventory inventory = courier.getInventory();
		List<ItemStack> remainingCargo = new ArrayList<>();
		int thrownCount = 0;
		for (ItemStack cargo : bot.deliveryCargo) {
			int remaining = cargo.getCount();
			for (int slot = 0; slot < inventory.getContainerSize() && remaining > 0; slot++) {
				ItemStack held = inventory.getItem(slot);
				if (held.isEmpty() || !ItemStack.isSameItemSameComponents(held, cargo)) continue;
				int count = Math.min(remaining, held.getCount());
				ItemStack stack = held.split(count);
				if (held.isEmpty()) inventory.setItem(slot, ItemStack.EMPTY);
				Vec3 direction = leader.position().subtract(courier.position()).normalize();
				ItemEntity thrown = new ItemEntity(level, courier.getX(), courier.getY() + 0.8, courier.getZ(), stack,
					direction.x * 0.38, 0.16 + direction.y * 0.18, direction.z * 0.38);
				thrown.setThrower(courier);
				thrown.setTarget(leader.getUUID());
				thrown.setPickUpDelay(4);
				if (level.addFreshEntity(thrown)) {
					remaining -= count;
					thrownCount += count;
				} else {
					inventory.add(stack);
				}
			}
			if (remaining > 0) {
				ItemStack stillHeld = cargo.copy();
				stillHeld.setCount(remaining);
				remainingCargo.add(stillHeld);
			}
		}
		bot.deliveryCargo.clear();
		bot.deliveryCargo.addAll(remainingCargo);
		return thrownCount;
	}

		private static String stripQuotes(String value) {
		if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
			|| (value.startsWith("«") && value.endsWith("»")))) {
			return value.substring(1, value.length() - 1).trim();
		}
		return value;
	}

	/**
	 * A player who damages the commander or a session soldier first becomes hostile: from then on the army
	 * treats them as a target even in neutral mode. Players who never attack stay ignored.
	 */
	public void onDamage(LivingEntity victim, DamageSource source) {
		if (!victim.getUUID().equals(ownerUuid) && !isSessionBot(victim)) return;
		if (!(source.getEntity() instanceof ServerPlayer attacker)) return;
		if (attacker.getUUID().equals(ownerUuid) || isSessionBot(attacker) || attacker.isSpectator() || attacker.isCreative()) return;
		String name = attacker.getName().getString();
		boolean first = !hostilePlayers.containsKey(attacker.getUUID());
		hostilePlayers.put(attacker.getUUID(), name);
		lastTargetSyncTick = Long.MIN_VALUE;
		if (first) {
			NullCannon.LOG.info("[NULL Cannon] {} attacked the army of {} - now hostile", name, ownerName);
			MinecraftServer server = attacker.level().getServer();
			if (server != null) {
				commanderMessage(server, name + " attacked the army. Retaliation engaged against " + name + ".");
				if (order == Order.HOLD) {
					commanderMessage(server, "NULL stays on hold; send null neutral to fight back.");
				}
			}
		}
	}

	private void commanderMessage(MinecraftServer server, String text) {
		ServerPlayer commander = owner(server);
		if (commander != null) commander.sendSystemMessage(Component.literal("[NULL] " + text));
	}

	private void stopAll(MinecraftServer server) {
		stopBoatConvoy(server);
		Config cfg = Config.get();
		ServerPlayer commandSource = null;
		for (Bot bot : bots) {
			bot.foodForaging = false;
			bot.idleWanderTarget = null;
			bot.deliveryLastLeaderPosition = null;
			ServerPlayer p = onlineBot(server, bot);
			if (p == null) continue;
			if (commandSource == null) commandSource = p;
			ServerLevel level = (ServerLevel) p.level();
			Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, p.position());
			CommandRunner.run(server, level, p.position(), vars, cfg.commands.stopGoTo);
			CommandRunner.run(server, level, p.position(), vars, cfg.commands.stopAttack);
		}
		botAttackTargets.clear();
		botFollowTargets.clear();
		botGotoPositions.clear();
		botGotoLastSentTicks.clear();
		retreatDirections.clear();
		retreatDirectionTargets.clear();
		if (commandSource != null && !targetedPlayers.isEmpty()) {
			ServerLevel level = (ServerLevel) commandSource.level();
			Map<String, String> vars = baseVars(cfg, ownerName, "", level, commandSource.position());
			for (String target : new HashSet<>(targetedPlayers)) {
				vars.put("target", target);
				CommandRunner.run(server, level, commandSource.position(), vars,
					"vexbot team {team} targets remove {target}");
			}
		}
		targetedPlayers.clear();
	}

	private void setTeamAmbientBehavior(MinecraftServer server, boolean enabled) {
		Config cfg = Config.get();
		ServerPlayer commandSource = null;
		for (Bot bot : bots) {
			if (!bot.failed) {
				commandSource = onlineBot(server, bot);
				if (commandSource != null) break;
			}
		}
		if (commandSource == null) return;
		ServerLevel level = (ServerLevel) commandSource.level();
		Map<String, String> vars = baseVars(cfg, ownerName, "", level, commandSource.position());
			// Keep mob targeting available when active, while custom independent waypoints replace VexBot's random wander.
			vars.put("value", Boolean.toString(enabled));
			int mobs = CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.teamTargetMobs);
			int players = CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.teamTargetPlayers);
			int autoTarget = CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.teamAutoTarget);
			vars.put("value", "false");
			int wander = CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.teamWanderWhenIdle);
			if (mobs < 0 || players < 0 || autoTarget < 0 || wander < 0) {
				NullCannon.LOG.warn("[NULL Cannon] could not set ambient behavior for team '{}' (targetmobs={}, targetplayers={}, autotarget={}, wanderwhenidle={})",
					cfg.team, mobs, players, autoTarget, wander);
		}
	}

	private void cancelFoodForaging(MinecraftServer server) {
		Config cfg = Config.get();
		for (Bot bot : bots) {
			if (!bot.foodForaging) continue;
			ServerPlayer player = onlineBot(server, bot);
			if (player != null) {
				ServerLevel level = (ServerLevel) player.level();
				Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, player.position());
				CommandRunner.run(server, level, player.position(), vars, cfg.commands.stopGoTo);
			}
			bot.foodForaging = false;
			bot.foodForageNextAt = server.getTickCount();
		}
	}

	private void teleportCircle(MinecraftServer server, ServerPlayer center) {
		Config cfg = Config.get();
		List<Bot> group = bots.stream()
			.filter(bot -> !bot.failed && bot.equipped && bot.personalTask == null && !bot.returnToMainTeamPending && onlineBot(server, bot) != null)
			.toList();
		for (Bot bot : group) {
			ServerPlayer p = onlineBot(server, bot);
			if (p == null) continue;
			Vec3 pos = circlePosition(center, bot, group, cfg.ringRadius);
			ServerLevel level = (ServerLevel) p.level();
			Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, pos);
			CommandRunner.run(server, level, p.position(), vars, cfg.commands.teleport);
		}
	}

	// ------------------------------------------------------------------ control totem / completion

	/**
	 * Boat follow ("нулл плывите за мной"): every sailor first mines logs,
	 * crafts planks and a crafting table, crafts a boat of the matching wood
	 * and only then puts the boat on the water and sails behind the leader.
	 * No boats are spawned or handed out: the boat item comes from real
	 * crafting (RecipeManager) after real mining (TeamMine), and the boat
	 * entity is placed by the bot itself with its own boat item. The army
	 * sails in 5 rows, so bots per row = ceil(army / 5) (25 -> 5, 50 -> 10);
	 * one bot per boat (each bot crafts its own boat).
	 */
	private void tickBoatFollow(MinecraftServer server, long now) {
		if (phase != Phase.ACTIVE) return;
		ServerPlayer leader = orderTargetUuid == null ? null : server.getPlayerList().getPlayer(orderTargetUuid);
		if (leader == null || !(leader.level() instanceof ServerLevel level)) return;
		// Preparation (mining/crafting) runs on its own cadence; sailing control below runs every tick.
		if (now >= boatNextPrepTick) {
			boatNextPrepTick = now + 20L;
			tickBoatPreparation(server, leader, level, now);
		}
		tickBoatSailing(server, leader, level, now);
	}

	/**
	 * Boat preparation stage: a sailor without a boat item either already has
	 * logs/planks/table (craft now) or is sent to mine logs with the regular
	 * personal mining machinery. Bots that are already in their own boat are
	 * left to the sailing stage.
	 */
	private void tickBoatPreparation(MinecraftServer server, ServerPlayer leader, ServerLevel level, long now) {
		if (boatPrepFailed) return;
		MineSpec logSpec = MiningCatalog.resolveMineSpec("дерево");
		if (logSpec == null) {
			boatPrepFailed = true;
			commanderMessage(server, "NULL не могут добыть дерево для лодок (не найдены бревна). Подведите NULL к деревьям и повторите приказ «нулл плывите за мной».");
			return;
		}
		int sailors = 0;
		int ready = 0;
		int mining = 0;
		for (Bot bot : bots) {
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null || bot.failed || !bot.equipped || soldier.level() != leader.level()
				|| portalTransits.containsKey(bot.name) || bot.returnToMainTeamPending
				|| !bot.deliveryCargo.isEmpty()) {
				continue;
			}
			sailors++;
			if (soldier.getVehicle() instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat) {
				// A mounted sailor must not keep a personal mining task: VexBot would
				// keep steering it toward the mine target and fight the boat steering.
				if (bot.personalTask != null) {
					clearPersonalTask(server, bot, null);
				}
				suppressSailorGroundMovement(server, soldier, bot);
				ready++;
				continue;
			}
			// Dismounted next to its own placed boat (VexBot sometimes drops the
			// rider): re-seat before any mining/crafting, otherwise the sailor
			// walks away and the empty boat is stranded on the water.
			if (tryMountNearbyBoat(server, soldier, level, bot, now)) {
				if (bot.personalTask != null) clearPersonalTask(server, bot, null);
				suppressSailorGroundMovement(server, soldier, bot);
				ready++;
				continue;
			}
			// Rescue: a sailor without a boat item must never mine from the
			// water. TeamMine targets are unreachable while swimming, so a bot
			// that fell/walked into the lake loops forever ("mining logs"
			// counted, zero logs gained). First send it to dry land near the
			// leader (or the nearest shore), then mining resumes from there.
			boolean boatReady = findBoatItemSlot(soldier) >= 0 || hasBoatMaterials(soldier, level);
			if (!boatReady && soldier.isInWater() && !soldier.onGround()) {
				if (bot.boatWaterStuckSince == 0L) bot.boatWaterStuckSince = now;
				if (now - bot.boatWaterStuckSince >= 40L) {
					if (bot.personalTask != null) clearPersonalTask(server, bot, null);
					Vec3 shore = bot.boatShoreTarget;
					if (shore == null || shore.distanceToSqr(soldier.position()) < 4.0) {
						shore = nearestDryLandPoint(level, soldier.position(), leader.position(), 48.0);
						bot.boatShoreTarget = shore;
					}
					if (shore != null) {
						sendBoatGoto(server, soldier, bot, shore, now, level);
					}
					continue;
				}
				// Brief splash only: let the personal task keep working.
				if (bot.personalTask != null && bot.personalTask.order == PersonalOrder.MINE) mining++;
				continue;
			}
			bot.boatWaterStuckSince = 0L;
			bot.boatShoreTarget = null;
			if (bot.personalTask != null) {
				if (bot.personalTask.order == PersonalOrder.MINE) mining++;
				continue;
			}
			if (findBoatItemSlot(soldier) >= 0) {
				// Holds a boat item already: never send it back to mine. It only
				// needs water nearby to place the boat (sailing stage handles that).
				ready++;
				continue;
			}
			// Craft from what the bot already carries before sending it to the forest.
			if (craftBoatSupplies(soldier, level)) {
				ready++;
				continue;
			}
			// Has enough materials (5+ planks of one wood and a table item or a
			// nearby table) but placement just failed (e.g. standing in shallow
			// water / leaves): do NOT send it back to mine more logs. The
			// sailing stage walks it toward water/dry ground and the next prep
			// tick retries placement from a better spot. Mining again only
			// refills the inventory with hundreds of planks and never crafts.
			if (hasBoatMaterials(soldier, level)) {
				ready++;
				continue;
			}
			// Still short: mine logs. Need 9 planks total (4 table + 5 boat);
			// a placed/carried table saves 4 planks, so then only 5 planks (2 logs) are needed.
			int held = MiningCatalog.countItems(soldier, logSpec.items);
			int planks = countPlanks(soldier);
			boolean hasTable = MiningCatalog.countItems(soldier, Set.of(Items.CRAFTING_TABLE)) > 0
				|| nearbyCraftingTable(level, soldier.blockPosition());
			int planksNeeded = hasTable ? 5 : 9;
			int planksFromHeldLogs = held * 4;
			int missingPlanks = Math.max(0, planksNeeded - planks - planksFromHeldLogs);
			int neededLogs = Math.max(1, (missingPlanks + 3) / 4);
			assignLogMining(server, bot, soldier, logSpec, held + neededLogs, now);
		}
		if (now - boatNoticeAt >= 600L && sailors > 0 && mining > 0) {
			boatNoticeAt = now;
			NullCannon.LOG.info("[NULL Cannon] boat preparation for {}: {} sailing/ready, {} mining logs", ownerName, ready, mining);
		}
	}

	/** Assigns one sailor a personal log-mining task (same machinery as «нулл добудьте»), without per-bot chat notices. */
	private void assignLogMining(MinecraftServer server, Bot bot, ServerPlayer soldier, MineSpec logSpec, int targetCount, long now) {
		clearPersonalTask(server, bot, null);
		if (bot.returnToMainTeamPending) return;
		stopBotOrders(server, bot, soldier);
		PersonalTask task = new PersonalTask(PersonalOrder.MINE, null, "logs");
		task.mineSpec = logSpec;
		task.targetItemCount = Math.max(1, targetCount);
		task.suppressCompletionNotice = true;
		task.mineTeam = "nc_m_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
		bot.personalTask = task;
		if (!assignBotTeam(task.mineTeam, bot.name)) {
			bot.personalTask = null;
			return;
		}
		configureMovementTeam(server, soldier, task.mineTeam);
		NullCannon.LOG.info("[NULL Cannon] {} mines logs for a boat (target {} logs)", bot.name, task.targetItemCount);
	}

	/** Counts all plank items (any wood) in a soldier's inventory. */
	private static int countPlanks(ServerPlayer soldier) {
		int total = 0;
		Inventory inventory = soldier.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()) != null
				&& BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_planks")) {
				total += stack.getCount();
			}
		}
		return total;
	}

	private static int findBoatItemSlot(ServerPlayer soldier) {
		Inventory inventory = soldier.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			if (inventory.getItem(i).getItem() instanceof net.minecraft.world.item.BoatItem) return i;
		}
		return -1;
	}

	/**
	 * Real crafting from the bot's own inventory: logs -> planks (2x2), planks
	 * -> crafting table (2x2), then the bot places its table and crafts a boat
	 * of the matching wood (3x3). Ingredients are consumed by the vanilla
	 * recipe system; nothing is created out of thin air. Returns true when the
	 * bot now holds a boat item.
	 */
	private boolean craftBoatSupplies(ServerPlayer soldier, ServerLevel level) {
		if (findBoatItemSlot(soldier) >= 0) return true;
		// Logs -> planks of the same wood (shapeless 1 -> 4), as many as needed for table + boat.
		for (String wood : WOOD_TYPES) {
			Item logItem = itemOf(wood + "_log");
			Item plankItem = itemOf(wood + "_planks");
			if (logItem == null || plankItem == null) continue;
			while (countItems(soldier, plankItem) < 9 && MiningCatalog.countItems(soldier, Set.of(logItem)) > 0) {
				if (!craftOnce(soldier, level, List.of(logItem), 1, plankItem)) break;
			}
		}
		int planks = countPlanks(soldier);
		if (planks < 5) return false;
		// Planks -> crafting table (2x2) when the bot has none and no table stands next to it.
		boolean hasTable = MiningCatalog.countItems(soldier, Set.of(Items.CRAFTING_TABLE)) > 0
			|| nearbyCraftingTable(level, soldier.blockPosition());
		if (!hasTable && planks >= 4) {
			Item anyPlanks = firstPlankItem(soldier);
			if (anyPlanks != null) {
				craftOnce(soldier, level, List.of(anyPlanks, anyPlanks, anyPlanks, anyPlanks), 2, Items.CRAFTING_TABLE);
				hasTable = true;
			}
		}
		if (!hasTable) return false;
		// Boat of a wood the bot has at least 5 planks of (placed table required by the recipe shape).
		for (String wood : WOOD_TYPES) {
			Item plankItem = itemOf(wood + "_planks");
			Item boatItem = itemOf(wood + "_boat");
			if (plankItem == null || boatItem == null) continue;
			if (countItems(soldier, plankItem) < 5) continue;
			if (!placeCraftingTableIfNeeded(soldier, level)) continue;
			// Boat shape is "# #"/"###": five planks with an empty middle-top cell (null = empty).
			List<Item> boatGrid = new ArrayList<>();
			boatGrid.add(plankItem); boatGrid.add(null); boatGrid.add(plankItem);
			boatGrid.add(plankItem); boatGrid.add(plankItem); boatGrid.add(plankItem);
			boatGrid.add(null); boatGrid.add(null); boatGrid.add(null);
			if (craftOnce(soldier, level, boatGrid, 3, boatItem)) {
				NullCannon.LOG.info("[NULL Cannon] {} crafted a {} boat from its own planks", soldier.getName().getString(), wood);
				return true;
			}
		}
		return findBoatItemSlot(soldier) >= 0;
	}

	/** True when the bot already carries everything for a boat except the placed table. */
	private boolean hasBoatMaterials(ServerPlayer soldier, ServerLevel level) {
		boolean hasTable = MiningCatalog.countItems(soldier, Set.of(Items.CRAFTING_TABLE)) > 0
			|| nearbyCraftingTable(level, soldier.blockPosition());
		if (!hasTable) return false;
		for (String wood : WOOD_TYPES) {
			Item plankItem = itemOf(wood + "_planks");
			if (plankItem != null && countItems(soldier, plankItem) >= 5) return true;
		}
		return false;
	}

	private static final List<String> WOOD_TYPES = List.of(
		"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak", "bamboo");

	private static Item itemOf(String path) {
		return BuiltInRegistries.ITEM.getOptional(Identifier.parse("minecraft:" + path)).orElse(null);
	}

	private static int countItems(ServerPlayer soldier, Item item) {
		return MiningCatalog.countItems(soldier, Set.of(item));
	}

	private static Item firstPlankItem(ServerPlayer soldier) {
		Inventory inventory = soldier.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()) != null
				&& BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_planks")) {
				return stack.getItem();
			}
		}
		return null;
	}

	private static boolean nearbyCraftingTable(ServerLevel level, BlockPos around) {
		for (int dx = -2; dx <= 2; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -2; dz <= 2; dz++) {
					BlockPos pos = around.offset(dx, dy, dz);
					if (level.hasChunkAt(pos) && level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) return true;
				}
			}
		}
		return false;
	}

	/**
	 * Places the bot's own crafting table on a free solid-adjacent cell near
	 * the bot (bot's own item-on-block interaction, like bridge building).
	 * The search walks a small dry box around the bot (radius 2 horizontally,
	 * feet-1..feet+1 vertically): a bot that just mined on the shore often
	 * stands in shallow water or under leaves, where all four immediate
	 * neighbours are water/leaves and the old feet-level air-only search
	 * never placed anything (live test11: 220 planks + table in inventory,
	 * 0 tables placed). Targets must be air or replaceable (leaves, tall
	 * grass, water surface cell is rejected via the solid-support check on
	 * the cell below) with a sturdy support below; the interaction itself
	 * is still the bot's own item use. Returns true when a table stands
	 * within the search box afterwards.
	 */
	private boolean placeCraftingTableIfNeeded(ServerPlayer soldier, ServerLevel level) {
		if (nearbyCraftingTable(level, soldier.blockPosition())) return true;
		Inventory inventory = soldier.getInventory();
		int slot = -1;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			if (inventory.getItem(i).is(Items.CRAFTING_TABLE)) { slot = i; break; }
		}
		if (slot < 0) return false;
		BlockPos feet = soldier.blockPosition();
		// Candidate targets sorted by distance from the bot: immediate
		// neighbours first, then the rest of the radius-2 dry box.
		List<BlockPos> candidates = new ArrayList<>();
		for (int dx = -2; dx <= 2; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -2; dz <= 2; dz++) {
					if (dx == 0 && dz == 0 && dy == 0) continue;
					candidates.add(feet.offset(dx, dy, dz));
				}
			}
		}
		candidates.sort(java.util.Comparator.comparingDouble(
			p -> Vec3.atCenterOf(p).distanceToSqr(soldier.position())));
		for (BlockPos target : candidates) {
			BlockPos support = target.below();
			if (!level.hasChunkAt(target) || !level.hasChunkAt(support)) continue;
			BlockState targetState = level.getBlockState(target);
			// Replaceable targets only: air, leaves, grass-like plants. Water
			// cells are skipped (the table would float/replace water oddly and
			// the support below a water surface cell is usually water too).
			if (!(targetState.isAir() || targetState.canBeReplaced()
				|| targetState.is(net.minecraft.tags.BlockTags.LEAVES))) continue;
			if (level.getFluidState(target).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
			BlockState supportState = level.getBlockState(support);
			if (!supportState.isSolid() && !supportState.isFaceSturdy(level, support, Direction.UP)) continue;
			if (level.getFluidState(support).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) return false;
			ItemStack previous = soldier.getMainHandItem().copy();
			soldier.setItemInHand(InteractionHand.MAIN_HAND, stack);
			try {
				Vec3 hitPos = Vec3.atCenterOf(support).add(0.0, 0.5, 0.0);
				BlockHitResult hit = new BlockHitResult(hitPos, Direction.UP, support, false);
				var result = soldier.gameMode.useItemOn(soldier, level, stack, InteractionHand.MAIN_HAND, hit);
				if (!(result instanceof net.minecraft.world.InteractionResult.Fail)
					&& level.getBlockState(target).is(Blocks.CRAFTING_TABLE)) {
					NullCannon.LOG.info("[NULL Cannon] {} placed its crafting table at {}", soldier.getName().getString(), target);
					return true;
				}
			} finally {
				soldier.setItemInHand(InteractionHand.MAIN_HAND, previous);
			}
		}
		return nearbyCraftingTable(level, soldier.blockPosition());
	}

	/**
	 * Crafts one result through the vanilla RecipeManager: builds a
	 * CraftingInput from the given ingredient items, matches the recipe and
	 * consumes one of each ingredient from the bot's real inventory. Returns
	 * true when the result was added to the inventory.
	 */
	private boolean craftOnce(ServerPlayer soldier, ServerLevel level, List<Item> grid, int width, Item resultItem) {
		int height = Math.max(1, (grid.size() + width - 1) / width);
		// CraftingInput.of expects the full width*height list (empty cells included).
		// The boat shape "# #"/"###" needs explicit empty cells in a 3x3 grid.
		List<ItemStack> stacks = new ArrayList<>();
		for (int i = 0; i < width * height; i++) {
			Item cell = i < grid.size() ? grid.get(i) : null;
			stacks.add(cell == null ? ItemStack.EMPTY : new ItemStack(cell));
		}
		net.minecraft.world.item.crafting.CraftingInput input =
			net.minecraft.world.item.crafting.CraftingInput.of(width, height, stacks);
		var recipe = level.recipeAccess().getRecipeFor(
			net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level);
		if (recipe.isEmpty() || !recipe.get().value().assemble(input).is(resultItem)) return false;
		for (Item item : new HashSet<>(grid)) {
			if (item == null) continue;
			int need = 0;
			for (Item cell : grid) if (cell == item) need++;
			if (!consumeItems(soldier, item, need)) return false;
		}
		ItemStack result = recipe.get().value().assemble(input);
		if (!soldier.getInventory().add(result)) {
			// Inventory full: drop the result at the bot's feet instead of voiding it.
			net.minecraft.world.entity.item.ItemEntity drop = new net.minecraft.world.entity.item.ItemEntity(
				level, soldier.getX(), soldier.getY() + 0.5, soldier.getZ(), result);
			level.addFreshEntity(drop);
		}
		return true;
	}

	private static boolean consumeItems(ServerPlayer soldier, Item item, int count) {
		Inventory inventory = soldier.getInventory();
		int remaining = count;
		for (int i = 0; i < inventory.getContainerSize() && remaining > 0; i++) {
			ItemStack stack = inventory.getItem(i);
			if (!stack.isEmpty() && stack.is(item)) {
				int take = Math.min(remaining, stack.getCount());
				stack.shrink(take);
				remaining -= take;
			}
		}
		return remaining <= 0;
	}

	/**
	 * Sailing stage: bots that hold a boat item and stand on water (or in the
	 * shallows) place their own boat, mount it and sail to their row slot
	 * behind the leader. Steering is done through the bot's own movement
	 * input (the same channel VexBot's boat driver uses), so the boat turns
	 * and accelerates like a player-driven boat. Bots without water yet walk
	 * toward the leader's shore position with a plain goto.
	 */
	private void tickBoatSailing(MinecraftServer server, ServerPlayer leader, ServerLevel level, long now) {
		updateTrackedMovement(leader);
		List<Bot> sailors = new ArrayList<>();
		for (Bot bot : bots) {
			ServerPlayer soldier = onlineBot(server, bot);
			boolean hasOwnBoat = false;
			for (String owner : boatPlacedByBot.values()) {
				if (bot.name.equals(owner)) { hasOwnBoat = true; break; }
			}
			if (soldier == null || bot.failed || !bot.equipped || soldier.level() != leader.level()
				|| portalTransits.containsKey(bot.name)
				|| (bot.personalTask != null
					&& !hasOwnBoat
					&& !(soldier.getVehicle() instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat))
				|| bot.returnToMainTeamPending || !bot.deliveryCargo.isEmpty()) {
				continue;
			}
			sailors.add(bot);
		}
		int botsPerRow = Math.max(1, (Math.max(1, sailors.size()) + 4) / 5);
		for (Bot bot : sailors) {
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null) continue;
			Vec3 slot = boatRowSlot(leader, bot, sailors, botsPerRow);
			if (soldier.getVehicle() instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat boat) {
				steerBoatToward(server, soldier, boat, slot, now);
				continue;
			}
			// A sailor with its own placed boat but no vehicle was dismounted:
			// re-seat immediately (before the item branches below) instead of
			// walking away to mine or place a second boat. tryMountNearbyBoat
			// only claims boats this bot placed itself.
			boolean hasOwnBoat = false;
			for (String owner : boatPlacedByBot.values()) {
				if (bot.name.equals(owner)) { hasOwnBoat = true; break; }
			}
			if (hasOwnBoat && soldier.getVehicle() == null && boatDismountLogged.add(bot.name)) {
				NullCannon.LOG.info("[NULL Cannon] {} lost its boat seat (vehicle=null shift={})",
					bot.name, soldier.isShiftKeyDown());
			}
			if (hasOwnBoat && tryMountNearbyBoat(server, soldier, level, bot, now)) {
				continue;
			}
			if (findBoatItemSlot(soldier) < 0) {
				// No boat item: maybe a boat it placed earlier still waits nearby
				// (placed but not mounted yet) - mount that instead of re-mining.
				if (tryMountNearbyBoat(server, soldier, level, bot, now)) continue;
				// Its own boat may have drifted just outside the mount box while
				// the bot was dismounted: goto the shore cell next to the boat
				// instead of sending the sailor to mine a second boat. The boat
				// itself floats on water, so the goto target is the nearest dry
				// cell to it (VexBot goto cannot path into open water).
				Vec3 ownBoat = nearestOwnBoatPoint(level, bot, soldier);
				if (ownBoat != null) {
					Vec3 shore = nearestDryShorePoint(level, ownBoat, 8.0);
					sendBoatGoto(server, soldier, bot, shore != null ? shore : ownBoat, now, level);
					continue;
				}
				continue;
			}
			// Holds a boat item but also has its own placed boat nearby (it was
			// dismounted and re-crafted): mount the placed boat, don't place a
			// second one and lose track of the first.
			if (tryMountNearbyBoat(server, soldier, level, bot, now)) continue;
			// Not mounted yet: place the boat only when water is within reach.
			// Placing on dry land drops the boat item as an entity and the bot
			// loses it (it then swims/mines forever). So first get to the water.
			// setMovement alone does NOT move a VexBot bot on land (live test12:
			// holder stood still for minutes 11 blocks from water) - movement
			// to the shore must go through VexBot goto to a dry shore cell.
			// Placement uses useItem (not useItemOn) after verifying by clip
			// that the eye ray hits open water 2-4 blocks away with a clear
			// boat spawn box (see tryPlaceBoat / findBoatPlacement).
			BlockPos waterPos = findBoatPlacement(level, soldier);
			Vec3 water = waterPos == null ? null : boatSurfacePoint(level, waterPos);
			if (waterPos != null) {
				if (tryPlaceBoat(server, soldier, level, bot, waterPos, now)) continue;
				if (tryMountNearbyBoat(server, soldier, level, bot, now)) continue;
			}
			// No water in reach (or placement just failed): goto the nearest
			// dry shore cell next to water near the leader, not into the
			// open-water row slot - VexBot goto cannot path into water and
			// the bot would stall at the shore forever holding its boat.
			// The shore cell must be one from which the water is actually
			// within placement reach (8 blocks): a "shore" cell 6 blocks from
			// the water leaves the holder standing forever (live test16: bot
			// frozen at (91.6,63,-7.6), water at x85, shore search returned
			// its own cell because water was within 4 cells of the column
			// search but placement needs the bot next to the water block).
			Vec3 shore = nearestDryShorePoint(level, soldier.position(), 24.0);
			if (shore == null) {
				shore = nearestDryShorePoint(level, leader.position(), 32.0);
			}
			if (shore != null) {
				// Standing on the shore cell but placement just failed (or
				// water is beyond reach from here): retry placement next tick
				// and, importantly, clear the goto throttle so the next
				// different shore cell is sent immediately instead of being
				// suppressed for 100 ticks.
				if (soldier.position().distanceToSqr(shore) < 4.0) {
					if (water != null) faceToward(soldier, water, 30.0f);
					botGotoPositions.remove(bot.name);
					botGotoLastSentTicks.remove(bot.name);
					continue;
				}
				sendBoatGoto(server, soldier, bot, shore, now, level);
			} else {
				sendBoatGoto(server, soldier, bot, slot, now, level);
			}
		}
		boatPlacedByBot.keySet().retainAll(java.util.stream.Stream.of(boatPlacedByBot.keySet().toArray(new UUID[0]))
			.filter(java.util.function.Predicate.not(java.util.function.Predicate.isEqual(null)))
			.filter(uuid -> {
				for (Bot b : bots) {
					ServerPlayer s = onlineBot(server, b);
					if (s != null && s.level() instanceof ServerLevel l
						&& l.getEntity(uuid) != null && l.getEntity(uuid).isAlive()) return true;
				}
				return false;
			}).collect(java.util.stream.Collectors.toSet()));
	}

	/** Row slot behind the leader on the water: 5 rows, ceil(army/5) bots per row, 3.0 spacing. */
	private Vec3 boatRowSlot(ServerPlayer leader, Bot bot, List<Bot> sailors, int botsPerRow) {
		int index = Math.max(0, sailors.indexOf(bot));
		int row = index / botsPerRow;
		int column = index % botsPerRow;
		int inRow = Math.min(botsPerRow, Math.max(1, sailors.size() - row * botsPerRow));
		double lateral = (column - (inRow - 1) / 2.0) * 3.0;
		Vec3 forward = trackedMoveDirection;
		Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
		Vec3 raw = leader.position()
			.add(forward.scale(-(8.0 + row * 3.0)))
			.add(right.scale(lateral));
		// Rows must sit on open water, not on whatever land happens to be
		// behind the leader (live test27: default heading south put every slot
		// on a dry hill, boats rammed the shore and never reached a slot).
		// Snap the slot to the nearest water surface cell within 12 blocks;
		// cache it per bot and only recompute when the leader moved >2 blocks
		// or 5 seconds passed, so rows do not jitter cell to cell.
		Vec3 cached = boatRowSlots.get(bot.name);
		long cachedAt = boatRowSlotTicks.getOrDefault(bot.name, Long.MIN_VALUE);
		ServerLevel level = (ServerLevel) leader.level();
		if (cached != null && cachedAt != Long.MIN_VALUE
			&& cached.distanceToSqr(raw) < 100.0) {
			return cached;
		}
		Vec3 snapped = snapToWater(level, raw, 12);
		Vec3 slot = snapped != null ? snapped : raw;
		boatRowSlots.put(bot.name, slot);
		boatRowSlotTicks.put(bot.name, leader.level().getServer() != null
			? leader.level().getServer().getTickCount() : 0L);
		return slot;
	}

	/**
	 * Nearest water surface point (cell centre at the fluid surface) within
	 * radius cells of the given point, or null when no water is in reach.
	 * Expanding-ring search so a slot just off the shore snaps cheaply.
	 */
	private static Vec3 snapToWater(ServerLevel level, Vec3 around, int radius) {
		BlockPos center = BlockPos.containing(around.x, around.y, around.z);
		Vec3 best = null;
		double bestSq = Double.MAX_VALUE;
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				if (!level.hasChunkAt(x, z)) continue;
				for (int y = center.getY() + 6; y >= center.getY() - 12; y--) {
					BlockPos pos = new BlockPos(x, y, z);
					if (!level.getFluidState(pos).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					if (level.getFluidState(pos.above()).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					Vec3 point = boatSurfacePoint(level, pos);
					double distSq = point.distanceToSqr(around);
					if (distSq < bestSq) { bestSq = distSq; best = point; }
					break;
				}
			}
		}
		return best;
	}

	/**
	 * Places the bot's own boat item on the given water surface cell: aims
	 * yaw+pitch straight at the surface point and uses the boat item like a
	 * player (only when a verified placement cell exists, so the item is not
	 * wasted on dry land), then mounts the fresh boat. Vanilla BoatItem.use
	 * (verified by bytecode) raycasts along the view vector with ANY fluid
	 * up to 5 blocks and spawns the boat at the hit location; it is triggered
	 * by useItem, NOT by useItemOn (useItemOn with a synthetic BlockHitResult
	 * on water does nothing for this item - live test17). Aiming at the
	 * centre of the nearest water cell returned Fail in live tests19/20
	 * (noCollision: boat AABB at the hit point overlapped shore/bottom/the
	 * bot column), so the caller now passes a cell chosen by
	 * findBoatPlacement: 2-4 blocks away, eye ray first-hits that water
	 * column, and the boat box at the surface point is collision-free.
	 * Placement attempts are throttled; the mount itself is retried on later
	 * ticks because the boat entity may not be mountable in the same tick.
	 */
	private boolean tryPlaceBoat(MinecraftServer server, ServerPlayer soldier, ServerLevel level, Bot bot, BlockPos waterPos, long now) {
		int slot = findBoatItemSlot(soldier);
		if (slot < 0) return false;
		long last = boatPlaceTicks.getOrDefault(bot.name, Long.MIN_VALUE);
		if (last != Long.MIN_VALUE && now - last < 10L) return false;
		boatPlaceTicks.put(bot.name, now);
		Inventory inventory = soldier.getInventory();
		ItemStack stack = inventory.getItem(slot);
		ItemStack previousMain = soldier.getMainHandItem().copy();
		float previousPitch = soldier.getXRot();
		float previousYaw = soldier.getYRot();
		boolean offhand = slot == 40;
		InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
		// Aim slightly below the surface so the 5-block view ray enters the
		// water cell (a ray ending exactly on the surface can miss the cell);
		// the boat still spawns at the surface hit location.
		Vec3 water = boatSurfacePoint(level, waterPos).add(0.0, -0.25, 0.0);
		java.util.Set<UUID> boatsBefore = new java.util.HashSet<>();
		for (net.minecraft.world.entity.vehicle.boat.AbstractBoat existing
			: level.getEntitiesOfClass(net.minecraft.world.entity.vehicle.boat.AbstractBoat.class,
				soldier.getBoundingBox().inflate(6.0), c -> c.isAlive())) {
			boatsBefore.add(existing.getUUID());
		}
		try {
			if (!offhand) {
				soldier.setItemInHand(InteractionHand.MAIN_HAND, stack);
				inventory.setSelectedSlot(Math.min(8, slot));
			}
			aimAt(soldier, water);
			var result = soldier.gameMode.useItem(soldier, level, stack, hand);
			boolean placed = !(result instanceof net.minecraft.world.InteractionResult.Fail)
				&& !(result instanceof net.minecraft.world.InteractionResult.Pass);
			// Register the fresh boat (diff against pre-use snapshot) so later
			// re-mounts after a dismount only ever claim this bot's own boat.
			for (net.minecraft.world.entity.vehicle.boat.AbstractBoat fresh
				: level.getEntitiesOfClass(net.minecraft.world.entity.vehicle.boat.AbstractBoat.class,
					soldier.getBoundingBox().inflate(6.0), c -> c.isAlive() && !boatsBefore.contains(c.getUUID()))) {
				boatPlacedByBot.put(fresh.getUUID(), bot.name);
				placed = true;
				NullCannon.LOG.info("[NULL Cannon] {} placed its boat at {} (useItem {})",
					bot.name, fresh.position(), result);
			}
			if (!placed) return false;
			boatPlacedAtTicks.put(bot.name, now);
			// Mount right away if possible; otherwise tickBoatSailing retries
			// via tryMountNearbyBoat while the fresh boat is still nearby.
			return tryMountNearbyBoat(server, soldier, level, bot, now);
		} finally {
			if (!offhand) soldier.setItemInHand(InteractionHand.MAIN_HAND, previousMain);
			soldier.setYRot(previousYaw);
			soldier.setXRot(previousPitch);
		}
	}

	/**
	 * Mounts a nearby empty boat this bot placed itself (registered in
	 * boatPlacedByBot, or freshly placed and not yet registered). Keeps the
	 * place -> mount split robust: if mounting failed in the placement tick,
	 * the next ticks retry while the boat is still next to the bot.
	 */
	private boolean tryMountNearbyBoat(MinecraftServer server, ServerPlayer soldier, ServerLevel level, Bot bot, long now) {
		// Wider box than the placement tick: VexBot's idle reset dismounts the
		// rider and scuttles/leaves the boat a few blocks away (live test23/24),
		// so a dismounted sailor must re-seat into its OWN registered boat even
		// after drifting several blocks. Only boats this bot placed itself
		// (boatPlacedByBot) are claimed here; unregistered boats are accepted
		// only in the placement tick window, as before.
		AABB box = soldier.getBoundingBox().inflate(6.0);
		for (net.minecraft.world.entity.vehicle.boat.AbstractBoat boat
			: level.getEntitiesOfClass(net.minecraft.world.entity.vehicle.boat.AbstractBoat.class, box,
				candidate -> candidate.isAlive() && candidate.getPassengers().isEmpty())) {
			String owner = boatPlacedByBot.get(boat.getUUID());
			if (owner != null && !owner.equals(bot.name)) continue;
			// Only mount boats this bot placed itself once the registry knows
			// boats; an unregistered boat in the box is accepted only in the
			// placement tick window (boatPlacedAtTicks) to avoid stealing boats.
			if (owner == null && !boatPlacedByBot.isEmpty() && !boatPlacedAtTicks.containsKey(bot.name)) continue;
			if (soldier.startRiding(boat, true, true)) {
				boatPlacedByBot.put(boat.getUUID(), bot.name);
				boatPlacedAtTicks.remove(bot.name);
				NullCannon.LOG.info("[NULL Cannon] {} placed its boat and mounted it", bot.name);
				// A fresh rider must not keep driving its old foot path: VexBot's
				// path follower keeps ticking for fake players and its edge-crouch
				// sneak (setShiftKeyDown(true)) ejects riders from boats. Drop the
				// residual mining task/path and force the sneak key up right away.
				if (bot.personalTask != null) clearPersonalTask(server, bot, null);
				// Kill any residual VexBot goto goal even without a personal task:
				// its per-tick chase otherwise overwrites the boat input below.
				stopBotOrders(server, bot, soldier);
				suppressSailorGroundMovement(server, soldier, bot);
				soldier.setShiftKeyDown(false);
				boatDismountLogged.remove(bot.name);
				return true;
			}
		}
		return false;
	}

	/**
	 * Drops any residual on-foot navigation a sailor still carries (VexBot
	 * BotPathing path follower from a goto or TeamMine chase): clears the path
	 * follower, zeroes the action-pack movement and forgets the mod-side goto /
	 * follow state so bridge-assist and stuck recovery cannot fight the boat.
	 * Called only for mounted (or just-mounted) BOAT_FOLLOW sailors.
	 */
	private void suppressSailorGroundMovement(MinecraftServer server, ServerPlayer soldier, Bot bot) {
		// Reflection only: VexBot is a soft dependency of the mod.
		try {
			Class<?> botPlayer = null;
			for (Class<?> c = soldier.getClass(); c != null; c = c.getSuperclass()) {
				if ("vexbot.fakeplayer.bot.BotPlayer".equals(c.getName())) { botPlayer = c; break; }
			}
			if (botPlayer != null) {
				Object follower = botPlayer.getMethod("getPathFollower").invoke(soldier);
				if (follower != null) {
					botPlayer.getMethod("clearPathFollower").invoke(soldier);
				}
			}
		} catch (ReflectiveOperationException | LinkageError ignored) {
		}
		try {
			Class<?> botCommands = Class.forName("vexbot.util.BotCommands");
			botCommands.getMethod("stopMoving", MinecraftServer.class, String.class)
				.invoke(null, server, bot.name);
		} catch (ReflectiveOperationException | LinkageError ignored) {
		}
		botGotoPositions.remove(bot.name);
		botGotoLastSentTicks.remove(bot.name);
		botFollowTargets.remove(bot.name);
	}

	/**
	 * Nearest boat this bot placed itself (registered), or null. The sailor
	 * position is the reference so the *nearest* own boat wins; a dismounted
	 * sailor walks back to it instead of mining a second boat.
	 */
	private Vec3 nearestOwnBoatPoint(ServerLevel level, Bot bot, ServerPlayer soldier) {
		Vec3 best = null;
		double bestSq = Double.MAX_VALUE;
		for (Map.Entry<UUID, String> entry : boatPlacedByBot.entrySet()) {
			if (!bot.name.equals(entry.getValue())) continue;
			Entity entity = level.getEntity(entry.getKey());
			if (entity == null || !entity.isAlive()) continue;
			Vec3 candidate = entity.position();
			double distSq = soldier == null ? 0.0 : candidate.distanceToSqr(soldier.position());
			if (best == null || distSq < bestSq) { bestSq = distSq; best = candidate; }
		}
		return best;
	}

	/** Backward-compatible overload (nearest own boat to the bot's last known spot is unknown here). */
	private Vec3 nearestOwnBoatPoint(ServerLevel level, Bot bot) {
		return nearestOwnBoatPoint(level, bot, null);
	}

	private static Vec3 nearestWaterPoint(ServerLevel level, Vec3 around, double radius) {
		BlockPos center = BlockPos.containing(around.x, around.y, around.z);
		int r = (int) Math.ceil(radius);
		Vec3 best = null;
		double bestSq = Double.MAX_VALUE;
		for (int dx = -r; dx <= r; dx++) {
			for (int dy = -2; dy <= 2; dy++) {
				for (int dz = -r; dz <= r; dz++) {
					BlockPos pos = center.offset(dx, dy, dz);
					if (!level.hasChunkAt(pos)) continue;
					if (!level.getFluidState(pos).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					Vec3 candidate = Vec3.atCenterOf(pos);
					double distSq = candidate.distanceToSqr(around);
					if (distSq < bestSq) { bestSq = distSq; best = candidate; }
				}
			}
		}
		return best;
	}

	/**
	 * Surface point of a water cell: centre of the cell, at the water
	 * surface height (top of the fluid, about y+0.875 for a full cell).
	 * BoatItem spawns the boat at the ray hit location, so aiming at the
	 * surface (not the cell centre, which can be a deep cell whose centre
	 * is inside the bottom/shore collision) is what places the boat on
	 * open water.
	 */
	private static Vec3 boatSurfacePoint(ServerLevel level, BlockPos waterPos) {
		double surfaceY = waterPos.getY() + 1.0;
		var fluid = level.getFluidState(waterPos);
		if (!fluid.isEmpty()) {
			surfaceY = waterPos.getY() + fluid.getHeight(level, waterPos);
		}
		return new Vec3(waterPos.getX() + 0.5, surfaceY, waterPos.getZ() + 0.5);
	}

	/**
	 * Finds a verified boat placement cell for this bot, or null. Candidates
	 * are water surface cells 2-4 blocks away horizontally (Manhattan),
	 * at most 3 below eye level, sorted by distance. A candidate passes
	 * only when (a) a clip from the bot's eye to its surface point with
	 * ANY fluid first hits that same water column (so BoatItem's own
	 * raycast lands there, not on shore/bottom first), and (b) the boat
	 * AABB at the surface point is collision-free (the exact noCollision
	 * check BoatItem.use performs, minus the bot itself). The bot's own
	 * column and 1-block neighbours are excluded: live tests19/20 aimed at
	 * (90,62,-9) from (91,63,-9) and got Fail every time because the boat
	 * box overlapped the shore column the bot stands on.
	 */
	private static BlockPos findBoatPlacement(ServerLevel level, ServerPlayer soldier) {
		BlockPos center = soldier.blockPosition();
		Vec3 eye = soldier.getEyePosition();
		List<BlockPos> candidates = new ArrayList<>();
		for (int dx = -4; dx <= 4; dx++) {
			for (int dz = -4; dz <= 4; dz++) {
				int manhattan = Math.abs(dx) + Math.abs(dz);
				if (manhattan < 2 || manhattan > 4) continue;
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				if (!level.hasChunkAt(x, z)) continue;
				// Topmost water cell of this column (scan down from eye+4).
				for (int y = center.getY() + 4; y >= center.getY() - 12; y--) {
					BlockPos pos = new BlockPos(x, y, z);
					if (!level.getFluidState(pos).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					if (level.getFluidState(pos.above()).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					candidates.add(pos);
					break;
				}
			}
		}
		candidates.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(soldier.position())));
		StringBuilder why = new StringBuilder();
		for (BlockPos pos : candidates) {
			Vec3 target = boatSurfacePoint(level, pos);
			if (target.y < eye.y - 4.0) { why.append(" low:").append(pos); continue; }
			// Extend the probe 1 block past the surface along the eye->target
			// direction: a clip ending exactly ON the surface reports MISS
			// (live test22: every candidate "miss"), while BoatItem's own
			// 5-block raycast passes through the surface into the cell.
			Vec3 dir = target.subtract(eye).normalize();
			Vec3 probe = target.add(dir.scale(1.0));
			ClipContext clip = new ClipContext(eye, probe,
				ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, soldier);
			BlockHitResult hit = level.clip(clip);
			if (hit.getType() != HitResult.Type.BLOCK) { why.append(" miss:").append(pos); continue; }
			if (!hit.getBlockPos().equals(pos)) { why.append(" hitOther:").append(hit.getBlockPos()).append(" want:").append(pos); continue; }
			// Boat box at the hit location must be collision-free, exactly
			// like BoatItem.use checks (boat is 1.375 wide, 0.5625 high).
			// BoatItem spawns at the hit location on the surface, so the box
			// bottom sits at the surface height, not at the cell centre.
			AABB boatBox = new AABB(
				target.x - 0.6875, target.y, target.z - 0.6875,
				target.x + 0.6875, target.y + 0.5625, target.z + 0.6875);
			if (boatBox.intersects(soldier.getBoundingBox())) { why.append(" botBox:").append(pos); continue; }
			if (!level.noCollision(boatBox)) { why.append(" collide:").append(pos); continue; }
			return pos;
		}
		NullCannon.LOG.info("[NULL Cannon] boat placement search bot={} at {} eye={} cand={} why={}",
			soldier.getName().getString(), soldier.position(), eye, candidates, why);
		return null;
	}

	/**
	 * Nearest water block cell (as BlockPos) within radius, or null. Kept
	 * for shore/goto helpers; placement itself uses findBoatPlacement.
	 * The cell directly under the bot's feet is excluded (live test19: bot
	 * at (91,63,-9), nearest water (90,62,-9) - BoatItem raycast hit the
	 * cell under/next to the bot and use() returned Fail on the
	 * noCollision check for the boat spawning inside the bot's own
	 * bounding box / shore blocks). Prefer a neighbour water cell 1-3
	 * blocks away horizontally whose surface cell has no solid block
	 * above it, so the boat spawns beside the bot in open water. Falls
	 * back to any water cell in radius.
	 */
	private static BlockPos nearestWaterBlock(ServerLevel level, Vec3 around, double radius) {
		BlockPos center = BlockPos.containing(around.x, around.y, around.z);
		int r = (int) Math.ceil(radius);
		BlockPos best = null;
		double bestSq = Double.MAX_VALUE;
		BlockPos fallback = null;
		double fallbackSq = Double.MAX_VALUE;
		for (int dx = -r; dx <= r; dx++) {
			for (int dy = -2; dy <= 2; dy++) {
				for (int dz = -r; dz <= r; dz++) {
					BlockPos pos = center.offset(dx, dy, dz);
					if (!level.hasChunkAt(pos)) continue;
					if (!level.getFluidState(pos).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					double distSq = Vec3.atCenterOf(pos).distanceToSqr(around);
					if (distSq < fallbackSq) { fallbackSq = distSq; fallback = pos; }
					// Placement cell: not the bot's own column, 1-3 away
					// horizontally, and clear above the water surface so the
					// boat AABB does not collide with shore blocks.
					if (dx == 0 && dz == 0) continue;
					if (Math.abs(dx) + Math.abs(dz) > 3) continue;
					BlockPos above = pos.above();
					if (level.hasChunkAt(above) && level.getBlockState(above).isSolid()) continue;
					if (distSq < bestSq) { bestSq = distSq; best = pos; }
				}
			}
		}
		return best != null ? best : fallback;
	}

	/**
	 * Nearest dry shore point: the standing cell (air above a solid top) of
	 * a land column from which a water block is within placement reach
	 * (horizontal distance <= 3 cells to a water cell whose top is at most
	 * 6 below the land top). The search is column-based (top solid cell of
	 * each XZ column), not same-height adjacency: on a slope the water next
	 * to the shore sits several blocks below the land top (live test13 map:
	 * dry strip y66-70 at x90, water y62 at x84-88), and a same-height side
	 * check never matches there. VexBot goto can path to dry land but not
	 * into open water, so boat holders walk to this cell and place the boat
	 * from the shore. Returns feet position or null.
	 */
	private static Vec3 nearestDryShorePoint(ServerLevel level, Vec3 around, double radius) {
		BlockPos center = BlockPos.containing(around.x, around.y, around.z);
		int r = (int) Math.ceil(radius);
		Vec3 best = null;
		double bestSq = Double.MAX_VALUE;
		for (int dx = -r; dx <= r; dx++) {
			for (int dz = -r; dz <= r; dz++) {
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				if (!level.hasChunkAt(x, z)) continue;
				// Top solid cell of this column (scan down from around.y+8).
				int topY = Integer.MIN_VALUE;
				for (int y = center.getY() + 8; y >= center.getY() - 16; y--) {
					BlockPos pos = new BlockPos(x, y, z);
					BlockState state = level.getBlockState(pos);
					if (level.getFluidState(pos).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					if (!state.isSolid() && !state.isFaceSturdy(level, pos, Direction.UP)) continue;
					BlockPos above = pos.above();
					if (!level.getBlockState(above).isAir()) continue;
					if (level.getFluidState(above).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					topY = y;
					break;
				}
				if (topY == Integer.MIN_VALUE) continue;
				// Water within 3 horizontal cells and not above the land top,
				// so a bot standing here can actually place the boat.
				boolean nearWater = false;
				for (int wx = x - 3; wx <= x + 3 && !nearWater; wx++) {
					for (int wz = z - 3; wz <= z + 3; wz++) {
						if (Math.abs(wx - x) + Math.abs(wz - z) > 3) continue;
						if (!level.hasChunkAt(wx, wz)) continue;
						for (int wy = topY - 1; wy >= topY - 6; wy--) {
							BlockPos wpos = new BlockPos(wx, wy, wz);
							if (level.getFluidState(wpos).is(net.minecraft.world.level.material.Fluids.WATER)) {
								nearWater = true; break;
							}
						}
						if (nearWater) break;
					}
				}
				if (!nearWater) continue;
				Vec3 candidate = new Vec3(x + 0.5, topY + 1.0, z + 0.5);
				double distSq = candidate.distanceToSqr(around);
				if (distSq < bestSq) { bestSq = distSq; best = candidate; }
			}
		}
		return best;
	}

	/**
	 * Dry (non-submerged) stand point for a swimmer that must get back to
	 * land before it can mine. Prefers solid ground close to the leader
	 * (the bots were summoned there, so trees are reachable), falling back
	 * to the closest shore column to the swimmer itself.
	 */
	private static Vec3 nearestDryLandPoint(ServerLevel level, Vec3 swimmer, Vec3 leaderPos, double radius) {
		Vec3 nearLeader = nearestSolidPoint(level, leaderPos, radius);
		if (nearLeader != null) return nearLeader;
		return nearestSolidPoint(level, swimmer, radius);
	}

	/** Closest column whose top is solid, air above and no water at feet level. */
	private static Vec3 nearestSolidPoint(ServerLevel level, Vec3 around, double radius) {
		BlockPos center = BlockPos.containing(around.x, around.y, around.z);
		int r = (int) Math.ceil(radius);
		Vec3 best = null;
		double bestSq = Double.MAX_VALUE;
		for (int dx = -r; dx <= r; dx++) {
			for (int dz = -r; dz <= r; dz++) {
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				if (!level.hasChunkAt(x, z)) continue;
				for (int y = center.getY() + 8; y >= center.getY() - 16; y--) {
					BlockPos pos = new BlockPos(x, y, z);
					BlockState state = level.getBlockState(pos);
					if (level.getFluidState(pos).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					if (!state.isSolid() && !state.isFaceSturdy(level, pos, Direction.UP)) continue;
					BlockPos above = pos.above();
					if (!level.getBlockState(above).isAir()) continue;
					if (level.getFluidState(above).is(net.minecraft.world.level.material.Fluids.WATER)) continue;
					Vec3 candidate = new Vec3(x + 0.5, y + 1.0, z + 0.5);
					double distSq = candidate.distanceToSqr(around);
					if (distSq < bestSq) { bestSq = distSq; best = candidate; }
					break;
				}
			}
		}
		return best;
	}

	private static void faceToward(ServerPlayer soldier, Vec3 target, float maxStep) {
		double dx = target.x - soldier.getX();
		double dz = target.z - soldier.getZ();
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float current = soldier.getYRot();
		float delta = net.minecraft.util.Mth.wrapDegrees(yaw - current);
		float step = Math.max(-maxStep, Math.min(maxStep, delta));
		soldier.setYRot(current + step);
	}

	/** Aims yaw and pitch directly at a point (BoatItem raycasts along the view vector). */
	private static void aimAt(ServerPlayer soldier, Vec3 target) {
		double dx = target.x - soldier.getX();
		double dy = target.y - soldier.getEyeY();
		double dz = target.z - soldier.getZ();
		double horiz = Math.hypot(dx, dz);
		soldier.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
		soldier.setXRot((float) Math.toDegrees(Math.atan2(-dy, Math.max(0.1, horiz))));
	}

	/**
	 * Steers a mounted bot toward its row slot through its own movement input:
	 * forward input plus strafe from the heading error, exactly the channel
	 * VexBot's AbstractBoatMixin reads for player-driven boats. Slow down when
	 * close so the row settles instead of orbiting the slot.
	 */
	private void steerBoatToward(MinecraftServer server, ServerPlayer soldier,
		net.minecraft.world.entity.vehicle.boat.AbstractBoat boat, Vec3 slot, long now) {
		// Keep the rider mounted: VexBot's own navigation (no combat target in
		// BOAT_FOLLOW) otherwise dismounts/moves the bot on foot and the boat
		// is left empty. Re-seat defensively if the vehicle was dropped.
		if (soldier.getVehicle() != boat) {
			soldier.startRiding(boat, true, true);
		}
		// Residual on-foot pathing (goto / TeamMine chase) keeps ticking for
		// fake players while mounted and its edge-crouch sneak ejects the
		// rider. Clear it before writing boat input so the movement command
		// below is the only thing driving the ActionPack this tick.
		Bot sailorBot = null;
		for (Bot candidate : bots) {
			if (candidate.name.equals(soldier.getName().getString())) { sailorBot = candidate; break; }
		}
		if (sailorBot != null) {
			if (sailorBot.personalTask != null) clearPersonalTask(server, sailorBot, null);
			suppressSailorGroundMovement(server, soldier, sailorBot);
		}
		soldier.setShiftKeyDown(false);
		double dx = slot.x - boat.getX();
		double dz = slot.z - boat.getZ();
		double dist = Math.hypot(dx, dz);
		float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float error = net.minecraft.util.Mth.wrapDegrees(desiredYaw - boat.getYRot());
		float strafe = error < -5.0f ? 1.0f : error > 5.0f ? -1.0f : 0.0f;
		float forwardInput = dist < 3.0 ? 0.0f : 1.0f;
		try {
			Class<?> botCommands = Class.forName("vexbot.util.BotCommands");
			botCommands.getMethod("setMovement", MinecraftServer.class, String.class, float.class, float.class)
				.invoke(null, server, soldier.getName().getString(), forwardInput, strafe);
		} catch (ReflectiveOperationException | LinkageError e) {
			// VexBot unavailable: direct control below still drives the boat.
		}
		// Direct boat control every tick. The movement input above is written at
		// END_SERVER_TICK, but VexBot's own AI tick (also END_SERVER_TICK, later
		// registration) overwrites the ActionPack before the boat's entity tick
		// reads it, so input-only steering stalls or drives straight. Setting
		// yaw and horizontal velocity here cannot be overwritten by VexBot.
		float turn = Math.max(-3.0f, Math.min(3.0f, error));
		boat.setYRot(boat.getYRot() + turn);
		double speed = dist < 3.0 ? 0.0 : dist < 10.0 ? 0.15 : 0.35;
		Vec3 current = boat.getDeltaMovement();
		if (speed > 0.0 && dist > 0.01) {
			double headingYaw = Math.toRadians(boat.getYRot());
			double vx = -Math.sin(headingYaw) * speed;
			double vz = Math.cos(headingYaw) * speed;
			boat.setDeltaMovement(new Vec3(
				current.x * 0.7 + vx * 0.3, current.y, current.z * 0.7 + vz * 0.3));
		} else {
			boat.setDeltaMovement(new Vec3(current.x * 0.8, current.y, current.z * 0.8));
		}
		faceToward(soldier, slot, 10.0f);
		boatControlTicks.put(soldier.getName().getString(), now);
	}

	/**
	 * Walks a bot holding a boat item toward the given water point with direct
	 * movement input (face the water + forward). VexBot goto cannot path into
	 * water and stalls at the shore, so the last meters to the water are done
	 * on foot here; placement then happens from the shore/water edge.
	 */
	private void walkBoatToWater(MinecraftServer server, ServerPlayer soldier, Vec3 water, long now) {
		double dx = water.x - soldier.getX();
		double dz = water.z - soldier.getZ();
		double dist = Math.hypot(dx, dz);
		float forwardInput = dist < 1.5 ? 0.0f : 1.0f;
		float strafe = 0.0f;
		try {
			Class<?> botCommands = Class.forName("vexbot.util.BotCommands");
			botCommands.getMethod("setMovement", MinecraftServer.class, String.class, float.class, float.class)
				.invoke(null, server, soldier.getName().getString(), forwardInput, strafe);
		} catch (ReflectiveOperationException | LinkageError ignored) {
		}
		faceToward(soldier, water, 30.0f);
		boatControlTicks.put(soldier.getName().getString(), now);
	}

	private void sendBoatGoto(MinecraftServer server, ServerPlayer soldier, Bot bot, Vec3 slot, long now, ServerLevel level) {
		Vec3 previous = botGotoPositions.get(bot.name);
		boolean changed = previous == null || slot.subtract(previous).lengthSqr() >= 9.0;
		long lastSent = botGotoLastSentTicks.getOrDefault(bot.name, Long.MIN_VALUE);
		if (!changed && lastSent != Long.MIN_VALUE && now - lastSent < 100L) return;
		Config cfg = Config.get();
		Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
		vars.put("x", CommandRunner.coord(slot.x));
		vars.put("y", CommandRunner.coord(slot.y));
		vars.put("z", CommandRunner.coord(slot.z));
		int result = CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.goToPosition);
		if (result > 0) {
			botGotoPositions.put(bot.name, slot);
			botGotoLastSentTicks.put(bot.name, now);
			botFollowTargets.put(bot.name, orderTarget);
		}
	}

	/** Stops boat following: zeroes boat input, dismounts riders and removes boats the bots placed themselves. */
	private void stopBoatConvoy(MinecraftServer server) {
		boatNextPrepTick = 0L;
		boatPrepFailed = false;
		boatControlTicks.clear();
		boatPlaceTicks.clear();
		boatPlacedAtTicks.clear();
		boatDismountLogged.clear();
		boatRowSlots.clear();
		boatRowSlotTicks.clear();
		if (server == null) {
			boatPlacedByBot.clear();
			return;
		}
		for (Bot bot : bots) {
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null) continue;
			try {
				Class<?> botCommands = Class.forName("vexbot.util.BotCommands");
				botCommands.getMethod("setMovement", MinecraftServer.class, String.class, float.class, float.class)
					.invoke(null, server, bot.name, 0.0f, 0.0f);
			} catch (ReflectiveOperationException | LinkageError ignored) {
			}
			if (soldier.getVehicle() instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat) {
				soldier.stopRiding();
			}
		}
		for (UUID boatId : new ArrayList<>(boatPlacedByBot.keySet())) {
			for (Bot bot : bots) {
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null || !(soldier.level() instanceof ServerLevel level)) continue;
				Entity entity = level.getEntity(boatId);
				if (entity != null && entity.isAlive()) entity.discard();
				break;
			}
		}
		boatPlacedByBot.clear();
	}

	private void tickTargeting(MinecraftServer server, long now) {
		// VexBot has no command-level visibility/loaded-chunk filter. Keep its
		// specific target list synchronized with the server's actual player view.
		// Boat follow is driven by the boat stages above instead: mining tasks,
		// crafting and sailing are handled in tickBoatFollow, so the normal
		// target synchronizer must not fight them with goto/attack orders.
		// During SPAWNING the army is still joining and bots are being added to
		// this session one by one. Do not issue player targets until every bot is
		// present and the session is ACTIVE, otherwise VexBot can see an already
		// joined NULL as an ordinary player and make soldiers attack one another.
		if (phase == Phase.SPAWNING) {
			return;
		}
		if (order == Order.BOAT_FOLLOW) {
			tickBoatFollow(server, now);
			return;
		}
		if (lastTargetSyncTick != Long.MIN_VALUE && now - lastTargetSyncTick < 10L) {
			return;
		}
		lastTargetSyncTick = now;

		Config cfg = Config.get();
		ServerPlayer commandSource = null;
		Set<String> eligible = new HashSet<>();
		Map<Bot, List<ServerPlayer>> candidatesByBot = new HashMap<>();
		for (Bot bot : bots) {
			ServerPlayer botPlayer = onlineBot(server, bot);
			if (botPlayer == null || bot.failed || !bot.equipped || portalTransits.containsKey(bot.name)
				|| now < hazardRecoveryUntil.getOrDefault(bot.name, Long.MIN_VALUE)
				|| bot.autoRetreating
				|| (bot.personalTask != null && !bot.emergencyCombat) || bot.returnToMainTeamPending
				|| !bot.deliveryCargo.isEmpty()) {
				continue;
			}
				if (commandSource == null) {
					commandSource = botPlayer;
				}
				List<ServerPlayer> botCandidates = new ArrayList<>();
				for (ServerPlayer target : server.getPlayerList().getPlayers()) {
					boolean eligibleTarget = isEligibleTarget(target, botPlayer, cfg);
					boolean followOwner = (order == Order.FOLLOW || order == Order.FORMATION)
						&& target.getUUID().equals(ownerUuid) && target.level() == botPlayer.level()
						&& botPlayer.level().hasChunkAt(target.blockPosition());
					if ((!eligibleTarget && !followOwner) || !mayTarget(target)) continue;
					botCandidates.add(target);
					// In FOLLOW/FORMATION/GUARD/APPROACH the squad must only move via
					// explicit goto orders. Adding any player to the VexBot team target
					// list makes the bots chase and attack that player on their own:
					// it fights the goto destination (circling around the commander)
					// and, under GUARD, gets the guarded player killed by his own guards.
					boolean positionalOrder = order == Order.FOLLOW || order == Order.FORMATION
						|| order == Order.GUARD || order == Order.APPROACH;
					if (eligibleTarget && !positionalOrder) eligible.add(target.getName().getString());
				}
				candidatesByBot.put(bot, botCandidates);
			}
			if (commandSource == null) {
				return;
			}

			ServerLevel level = (ServerLevel) commandSource.level();
			if (order == Order.FOLLOW || order == Order.FORMATION) {
				ServerPlayer trackedTarget = orderTargetUuid == null ? null : server.getPlayerList().getPlayer(orderTargetUuid);
				if (trackedTarget != null) updateTrackedMovement(trackedTarget);
				else resetTrackedMovement(null);
			} else {
				resetTrackedMovement(null);
			}
		Map<String, ServerPlayer> desiredByBot = order == Order.HUNT
			? assignBalancedHuntTargets(candidatesByBot)
			: assignNearestTargets(server, candidatesByBot);
		// FORMATION/FOLLOW fallback: a bot that lost sight of the commander (chunk
		// unloaded, out of visibility range) has no candidate at all, so nothing
		// re-issues its goto and it just stands where it was. If the order target
		// is online and in the bot's dimension, target it directly anyway.
		if ((order == Order.FOLLOW || order == Order.FORMATION) && orderTargetUuid != null) {
			ServerPlayer orderTarget = server.getPlayerList().getPlayer(orderTargetUuid);
			if (orderTarget != null) {
				for (Bot bot : bots) {
					if (desiredByBot.containsKey(bot.name)) continue;
				ServerPlayer botPlayer = onlineBot(server, bot);
				if (botPlayer == null || bot.failed || !bot.equipped
					|| portalTransits.containsKey(bot.name)
					|| now < hazardRecoveryUntil.getOrDefault(bot.name, Long.MIN_VALUE)
					|| bot.autoRetreating
					|| (bot.personalTask != null && !bot.emergencyCombat)
					|| bot.returnToMainTeamPending || !bot.deliveryCargo.isEmpty()) {
					continue;
				}
					if (orderTarget.level() == botPlayer.level()) {
						desiredByBot.put(bot.name, orderTarget);
					}
				}
			}
		}
		if (order == Order.FOLLOW && orderTargetUuid != null) {
			ServerPlayer followTarget = server.getPlayerList().getPlayer(orderTargetUuid);
			if (followTarget != null) {
				for (Map.Entry<Bot, List<ServerPlayer>> entry : candidatesByBot.entrySet()) {
					Bot bot = entry.getKey();
					ServerPlayer selected = desiredByBot.get(bot.name);
					boolean canFollowOwner = entry.getValue().stream()
						.anyMatch(candidate -> candidate.getUUID().equals(followTarget.getUUID()));
					if (canFollowOwner && (selected == null || !attacksTarget(selected))) {
						desiredByBot.put(bot.name, followTarget);
					}
				}
			}
		}
		syncMainTeamBuildMovement(server, commandSource, desiredByBot, now);
					Map<UUID, List<Bot>> botsByTarget = new HashMap<>();
					for (Bot bot : bots) {
						ServerPlayer selected = desiredByBot.get(bot.name);
						if (selected != null) botsByTarget.computeIfAbsent(selected.getUUID(), ignored -> new ArrayList<>()).add(bot);
					}
						for (Bot bot : bots) {
							if (portalTransits.containsKey(bot.name) || (bot.personalTask != null && !bot.emergencyCombat)
								|| bot.autoRetreating
								|| bot.returnToMainTeamPending || !bot.deliveryCargo.isEmpty()) {
								continue;
						}
					String oldTarget = botAttackTargets.get(bot.name);
					String oldFollowTarget = botFollowTargets.get(bot.name);
						ServerPlayer selectedTarget = desiredByBot.get(bot.name);
						String newTarget = selectedTarget == null ? null : selectedTarget.getName().getString();
						boolean attack = selectedTarget != null && attacksTarget(selectedTarget);
						if (oldTarget != null && (!oldTarget.equalsIgnoreCase(newTarget == null ? "" : newTarget) || !attack)) {
					Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, commandSource.position());
					CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.stopAttack);
					botAttackTargets.remove(bot.name);
				}
				if (oldFollowTarget != null && !oldFollowTarget.equalsIgnoreCase(newTarget == null ? "" : newTarget)) {
					Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, commandSource.position());
					CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.stopGoTo);
					botFollowTargets.remove(bot.name);
					botGotoPositions.remove(bot.name);
					botGotoLastSentTicks.remove(bot.name);
				}
						if (newTarget != null) {
							Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, commandSource.position());
								vars.put("target", newTarget);
								Vec3 destination = selectedTarget.position();
								List<Bot> targetGroup = botsByTarget.getOrDefault(selectedTarget.getUUID(), List.of(bot));
								if (bot.superDivision == SuperDivision.ARTILLERY && attack) {
									destination = standableFormationDestination(selectedTarget,
										circlePosition(selectedTarget, bot, targetGroup, 24.0));
								}
								if (selectedTarget.getUUID().equals(orderTargetUuid)
								&& (order == Order.FOLLOW || order == Order.FORMATION)) {
									destination = order == Order.FORMATION
										? formationPosition(selectedTarget, bot, targetGroup)
										: followingPosition(selectedTarget, bot, targetGroup);
									destination = standableFormationDestination(selectedTarget, destination);
									} else if ((order == Order.APPROACH || order == Order.GUARD) && !attack) {
										double radius = order == Order.APPROACH ? cfg.ringRadius
											: civilizationMode
												? Math.max(4.0, targetGroup.size() * 2.5 / (2.0 * Math.PI))
												: Math.max(4.0, Math.min(10.0, targetGroup.size() * 0.4));
										destination = nearestCirclePosition(selectedTarget, bot, targetGroup, radius);
										destination = standableFormationDestination(selectedTarget, destination);
								}
								if (order == Order.RETREAT && !attack) {
								ServerPlayer botPlayer = onlineBot(server, bot);
								if (botPlayer != null) {
									if (!selectedTarget.getUUID().equals(retreatDirectionTargets.get(bot.name))) {
										Vec3 away = new Vec3(botPlayer.getX() - selectedTarget.getX(), 0.0,
											botPlayer.getZ() - selectedTarget.getZ());
										if (away.lengthSqr() < 1.0E-4) {
											Vec3 look = selectedTarget.getLookAngle();
											away = new Vec3(-look.x, 0.0, -look.z);
										}
										retreatDirections.put(bot.name, horizontalUnit(away, new Vec3(0.0, 0.0, 1.0)));
										retreatDirectionTargets.put(bot.name, selectedTarget.getUUID());
									}
									Vec3 direction = retreatDirections.getOrDefault(bot.name, new Vec3(0.0, 0.0, 1.0));
									destination = selectedTarget.position().add(direction.scale(16.0));
									}
								}
								if (!attack && selectedTarget.getUUID().equals(orderTargetUuid)
									&& (order == Order.FOLLOW || order == Order.FORMATION)) {
									ServerPlayer mover = onlineBot(server, bot);
									if (mover != null && RareSituationPolicy.needsRejoin(mover.position().distanceTo(destination))) {
										destination = rejoinPosition(selectedTarget, bot, targetGroup);
										botLastOrder.put(bot.name, "возвращение в строй");
									}
								}
								vars.put("x", CommandRunner.coord(destination.x));
							vars.put("y", CommandRunner.coord(destination.y));
							vars.put("z", CommandRunner.coord(destination.z));
								Vec3 previousDestination = botGotoPositions.get(bot.name);
								boolean targetChanged = oldFollowTarget == null || !oldFollowTarget.equalsIgnoreCase(newTarget);
								boolean stablePositioningMove = (order == Order.FOLLOW || order == Order.FORMATION
									|| ((order == Order.APPROACH || order == Order.GUARD) && !attack))
									&& selectedTarget.getUUID().equals(orderTargetUuid);
								double updateThreshold = stablePositioningMove ? 2.25 : 0.64;
								boolean destinationChanged = previousDestination == null
									|| destination.subtract(previousDestination).lengthSqr() >= updateThreshold;
								long lastGotoTick = botGotoLastSentTicks.getOrDefault(bot.name, Long.MIN_VALUE);
								boolean gotoCooldownPassed = lastGotoTick == Long.MIN_VALUE || now - lastGotoTick >= 20L;
								boolean largeCorrection = previousDestination == null
									|| destination.subtract(previousDestination).lengthSqr() >= 400.0;
										boolean sendMove = targetChanged || (destinationChanged
											&& (!stablePositioningMove || gotoCooldownPassed || largeCorrection));
										if (sendMove && !attack && bot.superDivision != SuperDivision.FLYER) {
											ServerPlayer mover = onlineBot(server, bot);
											if (mover != null && mover.level() == level) {
												RareSituationPolicy.RouteState routeState = terrainRouteState(level,
													mover.position(), destination);
												if (routeState != RareSituationPolicy.RouteState.CLEAR
													&& routeState != RareSituationPolicy.RouteState.JUMP) {
													Vec3 detour = nearestSafeRouteWaypoint(level, mover.position(), destination);
													if (detour != null) {
														destination = detour;
														vars.put("x", CommandRunner.coord(destination.x));
														vars.put("y", CommandRunner.coord(destination.y));
														vars.put("z", CommandRunner.coord(destination.z));
														NullCannon.LOG.debug("[NULL Cannon] {} route state {} -> waypoint {} {} {}",
															bot.name, routeState, CommandRunner.coord(destination.x),
															CommandRunner.coord(destination.y), CommandRunner.coord(destination.z));
													}
												}
											}
										}
										int moveResult = 1;
									// FOLLOW keeps the ring around the leader: skip only when the bot
									// already stands essentially on its ring slot, so a stationary
									// ring does not shuffle in place but a misplaced bot still walks
									// to its slot on the circle.
									if (order == Order.FOLLOW && !attack
										&& selectedTarget.getUUID().equals(orderTargetUuid)) {
										ServerPlayer self = onlineBot(server, bot);
										if (self != null && self.position().distanceToSqr(destination) <= 1.0) {
											sendMove = false;
										}
									}
										if (sendMove && bot.superDivision != SuperDivision.FLYER) {
											moveResult = CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.goToPosition);
									if (moveResult > 0) {
										botGotoPositions.put(bot.name, destination);
										botGotoLastSentTicks.put(bot.name, now);
									}
								}
							if (moveResult > 0) {
								botFollowTargets.put(bot.name, newTarget);
							} else {
								NullCannon.LOG.warn("[NULL Cannon] goto position for {} -> {} returned {}", bot.name, newTarget, moveResult);
							}
							// VexBot may accept an attack command during fake-player warmup
							// without starting combat. Re-send it on every sync tick while
							// the target remains selected instead of issuing it only once.
								int attackResult = attack
									? CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.attack) : 1;
								if (attack && attackResult > 0) {
									botAttackTargets.put(bot.name, newTarget);
							} else if (attack) {
								NullCannon.LOG.warn("[NULL Cannon] attack for {} -> {} returned {}", bot.name, newTarget, attackResult);
							} else {
								botAttackTargets.remove(bot.name);
							}
							if (!newTarget.equalsIgnoreCase(oldTarget == null ? "" : oldTarget)) {
								NullCannon.LOG.info("[NULL Cannon] {} selected target {} (goto={}, attack={})", bot.name, newTarget, moveResult, attackResult);
							}
						}
				}
			Set<String> removed = new HashSet<>(targetedPlayers);
		removed.removeAll(eligible);
		for (String target : removed) {
			Map<String, String> vars = baseVars(cfg, ownerName, "", level, commandSource.position());
			vars.put("target", target);
			int result = CommandRunner.run(server, level, commandSource.position(), vars,
				"vexbot team {team} targets remove {target}");
			if (result >= 0) {
				targetedPlayers.remove(target);
			}
		}
		Set<String> added = new HashSet<>(eligible);
		added.removeAll(targetedPlayers);
		for (String target : added) {
			Map<String, String> vars = baseVars(cfg, ownerName, "", level, commandSource.position());
			vars.put("target", target);
				int result = CommandRunner.run(server, level, commandSource.position(), vars,
					"vexbot team {team} targets add {target}");
				if (result > 0) {
					targetedPlayers.add(target);
				}
				}
			}

		private void syncMainTeamBuildMovement(MinecraftServer server, ServerPlayer commandSource,
			Map<String, ServerPlayer> desiredByBot, long now) {
			boolean workInProgress = !desiredByBot.isEmpty();
			if (!workInProgress) {
				for (Bot bot : bots) {
					if (bot.personalTask != null || bot.returnToMainTeamPending || bot.foodForaging
						|| !bot.deliveryCargo.isEmpty()) {
						workInProgress = true;
						break;
						}
						ServerPlayer soldier = onlineBot(server, bot);
						Entity lastHurt = soldier == null ? null : soldier.getLastHurtMob();
						if ((lastHurt != null && lastHurt.isAlive() && soldier.distanceToSqr(lastHurt) < 1024.0)
							|| (soldier != null && order != Order.HOLD && hasNearbyHostileMob(bot, soldier, now))) {
							workInProgress = true;
							break;
					}
				}
			}
			workInProgress |= allowIdleBuildWindow(now, workInProgress);
			if (mainTeamBuildMovementEnabled != null && mainTeamBuildMovementEnabled == workInProgress) return;

			Config cfg = Config.get();
			ServerLevel level = (ServerLevel) commandSource.level();
			Map<String, String> vars = baseVars(cfg, ownerName, "", level, commandSource.position());
			vars.put("value", Boolean.toString(workInProgress));
			int result = CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.teamPlaceBlocksMoving);
			if (result >= 0) {
				mainTeamBuildMovementEnabled = workInProgress;
			} else {
				NullCannon.LOG.warn("[NULL Cannon] could not set main-team placeblocksmoving={} ({})", workInProgress, result);
			}
		}

		private boolean allowIdleBuildWindow(long now, boolean workInProgress) {
			boolean freeRoaming = phase == Phase.ACTIVE && (order == Order.NEUTRAL || order == Order.HUNT);
			if (!freeRoaming) {
				idleBuildWindowUntil = 0L;
				nextIdleBuildWindowAt = Long.MIN_VALUE;
				return false;
			}
			if (workInProgress) {
				if (idleBuildWindowUntil > now || nextIdleBuildWindowAt == Long.MIN_VALUE || nextIdleBuildWindowAt <= now) {
					idleBuildWindowUntil = 0L;
					nextIdleBuildWindowAt = now + ThreadLocalRandom.current().nextLong(6000L, 12001L);
				}
				return false;
			}
			if (nextIdleBuildWindowAt == Long.MIN_VALUE) {
				nextIdleBuildWindowAt = now + ThreadLocalRandom.current().nextLong(3000L, 6001L);
			}
			if (idleBuildWindowUntil > now) return true;
			if (now >= nextIdleBuildWindowAt) {
				idleBuildWindowUntil = now + IDLE_BUILD_WINDOW_TICKS;
				nextIdleBuildWindowAt = idleBuildWindowUntil + ThreadLocalRandom.current().nextLong(6000L, 12001L);
				return true;
			}
			return false;
		}

		private Map<String, ServerPlayer> assignNearestTargets(MinecraftServer server,
			Map<Bot, List<ServerPlayer>> candidatesByBot) {
			Map<String, ServerPlayer> assignments = new HashMap<>();
			for (Bot bot : bots) {
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null) continue;
				ServerPlayer closest = null;
				double closestDistance = Double.MAX_VALUE;
				for (ServerPlayer target : candidatesByBot.getOrDefault(bot, List.of())) {
					double distance = soldier.distanceToSqr(target);
					if (distance < closestDistance) {
						closest = target;
						closestDistance = distance;
					}
				}
				if (closest != null) assignments.put(bot.name, closest);
			}
			return assignments;
		}

		/** Splits destroy-everyone squads as evenly as possible and gives the two officers separate targets. */
		private Map<String, ServerPlayer> assignBalancedHuntTargets(Map<Bot, List<ServerPlayer>> candidatesByBot) {
			Map<String, ServerPlayer> assignments = new HashMap<>();
			Map<UUID, Integer> targetLoads = new HashMap<>();
			Set<UUID> officerTargets = new HashSet<>();

			for (BotRole officerRole : List.of(BotRole.COMMANDER, BotRole.COLONEL)) {
				for (Bot bot : bots) {
					if (bot.role != officerRole) continue;
					List<ServerPlayer> candidates = candidatesByBot.getOrDefault(bot, List.of());
					ServerPlayer target = leastLoadedTarget(candidates, targetLoads, officerTargets, officerTargets);
					if (target == null) target = leastLoadedTarget(candidates, targetLoads, Set.of(), officerTargets);
					if (target == null) continue;
					assignments.put(bot.name, target);
					targetLoads.merge(target.getUUID(), 1, Integer::sum);
					officerTargets.add(target.getUUID());
				}
			}

			for (Bot bot : bots) {
				if (bot.role != BotRole.SOLDIER) continue;
				ServerPlayer target = leastLoadedTarget(candidatesByBot.getOrDefault(bot, List.of()), targetLoads,
					Set.of(), officerTargets);
				if (target == null) continue;
				assignments.put(bot.name, target);
				targetLoads.merge(target.getUUID(), 1, Integer::sum);
			}
			return assignments;
		}

		private static ServerPlayer leastLoadedTarget(List<ServerPlayer> candidates,
			Map<UUID, Integer> targetLoads, Set<UUID> excluded, Set<UUID> officerTargets) {
			ServerPlayer leastLoaded = null;
			int lowestLoad = Integer.MAX_VALUE;
			for (ServerPlayer candidate : candidates) {
				if (excluded.contains(candidate.getUUID())) continue;
				int load = targetLoads.getOrDefault(candidate.getUUID(), 0);
				boolean candidateIsUnled = !officerTargets.contains(candidate.getUUID());
				boolean selectedIsUnled = leastLoaded != null && !officerTargets.contains(leastLoaded.getUUID());
				if (load < lowestLoad || (load == lowestLoad && candidateIsUnled && !selectedIsUnled)) {
					leastLoaded = candidate;
					lowestLoad = load;
				}
			}
			return leastLoaded;
		}

		private void tickPersonalTasks(MinecraftServer server, long now) {
		if (phase != Phase.ACTIVE) return;
		for (Bot bot : bots) {
			if (bot.returnToMainTeamPending) {
				if (now >= bot.teamRestoreRetryAt) {
					if (assignBotTeam(Config.get().team, bot.name)) {
						bot.returnToMainTeamPending = false;
						bot.teamRestoreRetryAt = 0L;
						lastTargetSyncTick = Long.MIN_VALUE;
						if (bot.returnTeamNotice != null) commanderMessage(server, bot.returnTeamNotice);
						bot.returnTeamNotice = null;
					} else {
						bot.teamRestoreRetryAt = now + 20L;
						NullCannon.LOG.warn("[NULL Cannon] retrying return of {} to main team '{}'", bot.name, Config.get().team);
					}
				}
				continue;
			}
			PersonalTask task = bot.personalTask;
			if (task == null || bot.failed || !bot.equipped) continue;
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null) continue;
			boolean threatened = hasNearbyHostileMob(bot, soldier, now);
			if (threatened) {
				if (!bot.emergencyCombat) {
					if (task.order == PersonalOrder.MINE) {
						stopTeamMine(task.mineTeam);
						releaseMineBlockClaim(task);
						stopBotOrders(server, bot, soldier);
						if (!assignBotTeam(Config.get().team, bot.name)) {
							NullCannon.LOG.warn("[NULL Cannon] could not yield miner {} to emergency combat; will retry", bot.name);
							continue;
						}
					} else {
						stopBotOrders(server, bot, soldier);
					}
					bot.emergencyCombat = true;
					bot.idleCombatYield = true;
					lastTargetSyncTick = Long.MIN_VALUE;
				}
				continue;
			}
			if (bot.emergencyCombat) {
				stopBotOrders(server, bot, soldier);
				if (task.order == PersonalOrder.MINE) {
					if (!assignBotTeam(task.mineTeam, bot.name)) {
						NullCannon.LOG.warn("[NULL Cannon] could not resume miner {} in team {}; will retry", bot.name, task.mineTeam);
						continue;
					}
					configureMovementTeam(server, soldier, task.mineTeam);
				}
				bot.emergencyCombat = false;
				bot.idleCombatYield = false;
				lastTargetSyncTick = Long.MIN_VALUE;
			}
			if (task.order == PersonalOrder.MINE) {
				tickMineTask(server, bot, soldier, task, now);
			} else if (now >= task.nextUpdateTick) {
				tickPlayerTask(server, bot, soldier, task, now);
			}
		}
	}

		/**
		 * HUNT is deliberately handled by the normal target synchronizer and VexBot combat.
		 * Do not call LivingEntity#kill here: that would make every target disappear in one
		 * server tick instead of being attacked by the NULL army.
		 */
		private void tickDestroyEveryone(MinecraftServer server) {
			if (phase != Phase.ACTIVE || order != Order.HUNT) return;
			Config cfg = Config.get();
			for (Bot bot : bots) {
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null || bot.failed || !bot.equipped || bot.personalTask != null
					|| portalTransits.containsKey(bot.name) || bot.returnToMainTeamPending || !bot.deliveryCargo.isEmpty()
					|| botAttackTargets.containsKey(bot.name)) continue;

				LivingEntity target = nearestHuntEntity(soldier);
				if (target == null) {
					huntEntityTargets.remove(bot.name);
					continue;
				}
				UUID oldTarget = huntEntityTargets.put(bot.name, target.getUUID());
				ServerLevel level = (ServerLevel) soldier.level();
				Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
				vars.put("x", CommandRunner.coord(target.getX()));
				vars.put("y", CommandRunner.coord(target.getY()));
				vars.put("z", CommandRunner.coord(target.getZ()));
				Vec3 destination = target.position();
				Vec3 previous = botGotoPositions.get(bot.name);
				long lastGoto = botGotoLastSentTicks.getOrDefault(bot.name, Long.MIN_VALUE);
				boolean changed = oldTarget == null || !oldTarget.equals(target.getUUID());
				boolean moved = previous == null || destination.subtract(previous).lengthSqr() >= 1.0;
				if (changed || (moved && (lastGoto == Long.MIN_VALUE || server.getTickCount() - lastGoto >= 10L))) {
					int result = CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.goToPosition);
					if (result > 0) {
						botGotoPositions.put(bot.name, destination);
						botGotoLastSentTicks.put(bot.name, (long) server.getTickCount());
					}
				}
					if (soldier.level() == target.level() && soldier.distanceToSqr(target) <= 20.25) {
						soldier.attack(target);
					}
			}
		}

		/**
		 * VexBot cannot damage a player that is also registered as its team member.
		 * Keep the workaround deliberately narrow: it is enabled only after the
		 * commander explicitly says "null kill me", applies only to non-artillery
		 * soldiers, and still requires a live same-dimension target plus geometric
		 * line of sight. The damage source is the soldier, so armor and kill credit
		 * remain vanilla while the VexBot team-member friendly-fire check is avoided.
		 */
		private void tickOwnerTargetCombat(MinecraftServer server, long now) {
			if (phase != Phase.ACTIVE || order != Order.KILL || !ownerTargetEnabled || orderTargetUuid == null) return;
			ServerPlayer target = server.getPlayerList().getPlayer(orderTargetUuid);
			if (target == null || !target.isAlive() || target.isCreative() || target.isSpectator()) return;
			for (Bot bot : bots) {
				if (bot.failed || !bot.equipped || bot.superDivision == SuperDivision.ARTILLERY
					|| bot.personalTask != null || bot.returnToMainTeamPending || bot.autoRetreating
					|| !bot.deliveryCargo.isEmpty() || portalTransits.containsKey(bot.name)) continue;
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null || soldier.level() != target.level() || !soldier.isAlive()
					|| soldier.distanceToSqr(target) > 9.0 || !hasGeometricLineOfSight(soldier, target)) continue;
					long last = lastOwnerAttackTicks.getOrDefault(bot.name, Long.MIN_VALUE);
					if (last != Long.MIN_VALUE && now - last < 10L) continue;
					target.hurtServer((ServerLevel) target.level(), soldier.damageSources().playerAttack(soldier), 1.0F);
				lastOwnerAttackTicks.put(bot.name, now);
			}
		}

		private void tickSpecializedCombat(MinecraftServer server, long now) {
			if (phase != Phase.ACTIVE) return;
			for (Bot bot : bots) {
				if (bot.failed || !bot.equipped || bot.personalTask != null) continue;
				if (!allowsSpecialDivision(bot.role)) {
					if (bot.superDivision != SuperDivision.NONE) {
						NullCannon.LOG.warn("[NULL Cannon] refusing specialized division {} for regular bot '{}'", bot.superDivision, bot.name);
					}
					continue;
				}
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null) continue;
				LivingEntity target = specializedTarget(server, bot, soldier);
				if (target == null || target.level() != soldier.level() || !target.isAlive()) continue;
				if (bot.superDivision == SuperDivision.ARTILLERY) {
					double distance = soldier.distanceTo(target);
					if (distance >= 16.0 && distance <= 34.0
						&& (!lastArtilleryShotTicks.containsKey(bot.name) || now - lastArtilleryShotTicks.get(bot.name) >= 20L)) {
						ServerLevel level = (ServerLevel) soldier.level();
						Map<String, String> vars = baseVars(Config.get(), ownerName, bot.name, level, soldier.position());
						syncArtilleryWeapon(server, level, soldier, bot, true, vars);
						if (fireArtilleryShot(soldier, target)) {
							NullCannon.LOG.info("[NULL Cannon] artillery {} fired {} at {} (dist {})",
								bot.name, soldier.getMainHandItem().getItem(), target.getName().getString(),
								String.format(java.util.Locale.ROOT, "%.1f", distance));
							lastArtilleryShotTicks.put(bot.name, now);
						}
					}
				} else if (bot.superDivision == SuperDivision.FLYER) {
					tickFlyerCombat(soldier, target, now, bot);
				}
			}
		}

		private LivingEntity specializedTarget(MinecraftServer server, Bot bot, ServerPlayer soldier) {
			String playerName = botAttackTargets.get(bot.name);
			if (playerName != null) {
				ServerPlayer target = server.getPlayerList().getPlayerByName(playerName);
				if (target != null && target.level() == soldier.level() && attacksTarget(target)) return target;
			}
			UUID entityUuid = huntEntityTargets.get(bot.name);
			if (entityUuid != null) {
				Entity target = soldier.level().getEntity(entityUuid);
				if (target instanceof LivingEntity living && living.isAlive()) return living;
			}
			return null;
		}

		private boolean fireArtilleryShot(ServerPlayer shooter, LivingEntity target) {
			if (shooter.level().isClientSide()) return false;
			shooter.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
			ItemStack stack = shooter.getMainHandItem();
			if (stack.getItem() instanceof BowItem bow) {
				// releaseUsing with 0 charge ticks never fires: a bow needs a near-full
				// draw. Drive the use ticks like a player holding the draw, then release.
				shooter.startUsingItem(InteractionHand.MAIN_HAND);
				for (int i = 0; i < 20; i++) {
					bow.onUseTick(shooter.level(), shooter, stack, i);
				}
				boolean fired = bow.releaseUsing(stack, shooter.level(), shooter, 20);
				shooter.stopUsingItem();
				return fired;
			}
			if (stack.getItem() instanceof CrossbowItem crossbow) {
				if (!CrossbowItem.isCharged(stack)) {
					shooter.startUsingItem(InteractionHand.MAIN_HAND);
					int chargeTicks = CrossbowItem.getChargeDuration(stack, shooter);
					for (int i = 0; i < chargeTicks; i++) {
						crossbow.onUseTick(shooter.level(), shooter, stack, i);
					}
					shooter.stopUsingItem();
				}
				if (CrossbowItem.isCharged(stack)) {
					crossbow.performShooting(shooter.level(), shooter, InteractionHand.MAIN_HAND, stack, 3.15F, 1.0F, target);
					return true;
				}
			}
			return false;
		}

		private void tickFlyerCombat(ServerPlayer flyer, LivingEntity target, long now, Bot bot) {
			// This path injects vertical velocity directly. Keep an independent
			// runtime guard in addition to spawn-time division assignment so stale
			// or malformed bot state cannot make a regular bot fly without elytra.
			if (!allowsSpecialDivision(bot.role) || bot.superDivision != SuperDivision.FLYER || !hasElytra(flyer)) {
				if (!hasElytra(flyer) && (!lastFlyerActionTicks.containsKey(bot.name)
					|| now - lastFlyerActionTicks.get(bot.name) >= 40L)) {
					NullCannon.LOG.warn("[NULL Cannon] refusing flyer movement for {}: flyer division requires an elytra", bot.name);
					lastFlyerActionTicks.put(bot.name, now);
				}
				return;
			}
			flyer.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
			Vec3 direction = target.getEyePosition().subtract(flyer.getEyePosition()).normalize();
			double distance = flyer.distanceTo(target);
			if (distance > 5.0) {
				flyer.startFallFlying();
				flyer.setDeltaMovement(direction.scale(0.65).add(0.0, 0.08, 0.0));
				if (distance <= 30.0 && (!lastFlyerActionTicks.containsKey(bot.name) || now - lastFlyerActionTicks.get(bot.name) >= 30L)) {
					Inventory inventory = flyer.getInventory();
					for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
						ItemStack stack = inventory.getItem(slot);
						if (stack.is(Items.WIND_CHARGE)) {
							stack.shrink(1);
							ServerLevel level = (ServerLevel) flyer.level();
							WindCharge charge = new WindCharge(flyer, level, flyer.getX(), flyer.getEyePosition().y, flyer.getZ());
							charge.setDeltaMovement(direction.scale(1.35));
							level.addFreshEntity(charge);
							lastFlyerActionTicks.put(bot.name, now);
							break;
						}
					}
				}
			} else if ((!lastFlyerActionTicks.containsKey(bot.name) || now - lastFlyerActionTicks.get(bot.name) >= 10L)) {
				flyer.attack(target);
				lastFlyerActionTicks.put(bot.name, now);
			}
		}

		private static boolean hasElytra(ServerPlayer player) {
			// Custom flyer movement is valid only when Minecraft can actually
			// start fall-flying. An elytra in the inventory is not wearable and
			// must never authorize direct vertical-velocity injection.
			return player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
		}

		private LivingEntity nearestHuntEntity(ServerPlayer soldier) {
			ServerLevel level = (ServerLevel) soldier.level();
			return level.getEntitiesOfClass(LivingEntity.class, soldier.getBoundingBox().inflate(70.0), entity -> {
				if (!entity.isAlive() || entity.getUUID().equals(ownerUuid) || isSessionBot(entity)) return false;
				if (entity instanceof ServerPlayer player) {
					return !player.isCreative() && !player.isSpectator() && !eliminated.contains(player.getUUID());
				}
				return true;
			}).stream().min(Comparator.comparingDouble(soldier::distanceToSqr)).orElse(null);
		}

		private void tickFoodForaging(MinecraftServer server, long now) {
		if (phase != Phase.ACTIVE) return;
		boolean idleHuntMode = order == Order.NEUTRAL || order == Order.HUNT;
		Config cfg = Config.get();
			for (Bot bot : bots) {
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null || bot.failed || !bot.equipped) continue;
				if (portalTransits.containsKey(bot.name)) continue;
				boolean needsFood = soldier.getFoodData().getFoodLevel() <= 6 && !hasEdibleFood(soldier);
				if (!idleHuntMode || bot.personalTask != null || bot.returnToMainTeamPending || !bot.deliveryCargo.isEmpty()
				|| botAttackTargets.containsKey(bot.name) || !needsFood) {
				stopFoodForaging(server, bot, soldier);
				continue;
			}
			if (now < bot.foodForageNextAt) continue;
			ServerLevel level = (ServerLevel) soldier.level();
			Animal animal = nearestFoodAnimal(level, soldier);
			if (animal == null) {
				stopFoodForaging(server, bot, soldier);
				bot.foodForageNextAt = now + 100L;
				continue;
			}
			bot.foodForaging = true;
			if (soldier.distanceToSqr(animal) <= 9.0) {
				Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
				CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.stopGoTo);
				soldier.attack(animal);
				bot.foodForageNextAt = now + 10L;
			} else {
				Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
				vars.put("x", CommandRunner.coord(animal.getX()));
				vars.put("y", CommandRunner.coord(animal.getY()));
				vars.put("z", CommandRunner.coord(animal.getZ()));
				int result = CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.goToPosition);
				if (result < 0) {
					NullCannon.LOG.warn("[NULL Cannon] {} could not forage for food (goto returned {})", bot.name, result);
				}
				bot.foodForageNextAt = now + 10L;
			}
		}
	}

		private int setCivilizationBuildersCreative(MinecraftServer server) {
			int changed = 0;
			for (Bot bot : bots) {
				ServerPlayer player = onlineBot(server, bot);
				if (player == null || bot.failed) continue;
				player.setGameMode(GameType.CREATIVE);
				if (!player.isCreative()) {
					ServerLevel level = (ServerLevel) player.level();
					Map<String, String> vars = baseVars(Config.get(), ownerName, bot.name, level, player.position());
					CommandRunner.run(server, level, player.position(), vars, "gamemode creative {name}");
				}
				if (player.isCreative()) changed++;
			}
			NullCannon.LOG.info("[NULL Cannon] creative civilization test mode enabled for {} bot(s)", changed);
			return changed;
		}

		private List<String> runtimeBuilderNames(MinecraftServer server) {
			List<String> names = new ArrayList<>();
			for (Bot bot : bots) {
				if (bot.failed || !bot.equipped || onlineBot(server, bot) == null) continue;
				names.add(bot.name);
			}
			return names;
		}

		/** Keeps idle soldiers moving on independent, long, irregular routes instead of short loops around the leader. */
		private void tickIdleWander(MinecraftServer server, long now) {
			if (phase != Phase.ACTIVE || (order != Order.NEUTRAL && order != Order.HUNT)) return;
			ServerPlayer leader = owner(server);
			if (!civilizationMode && (leader == null || !(leader.level() instanceof ServerLevel))) return;
			ServerLevel leaderLevel = leader == null ? null : (ServerLevel) leader.level();
			if (leaderLevel != null) tickCommanderSparring(server, leaderLevel, now);
			for (Bot bot : bots) {
				if (bot.failed || !bot.equipped || portalTransits.containsKey(bot.name)
					|| bot.personalTask != null || bot.returnToMainTeamPending
					|| bot.foodForaging || !bot.deliveryCargo.isEmpty() || botAttackTargets.containsKey(bot.name)
					|| botFollowTargets.containsKey(bot.name)) continue;
				ServerPlayer soldier = onlineBot(server, bot);
					if (soldier == null || (!civilizationMode && soldier.level() != leaderLevel)) {
						bot.idleWanderTarget = null;
						continue;
					}
					ServerLevel soldierLevel = (ServerLevel) soldier.level();
				Entity lastHurt = soldier.getLastHurtMob();
				boolean recentCombat = lastHurt != null && lastHurt.isAlive() && soldier.distanceToSqr(lastHurt) < 1024.0;
				if (hasNearbyHostileMob(bot, soldier, now) || recentCombat) {
					if (!bot.idleCombatYield) {
						if (bot.idleWanderTarget != null) {
								Map<String, String> stopVars = baseVars(Config.get(), ownerName, bot.name, soldierLevel, soldier.position());
								CommandRunner.run(server, soldierLevel, soldier.position(), stopVars, Config.get().commands.stopGoTo);
						}
						bot.idleWanderPreviousTarget = bot.idleWanderTarget;
						bot.idleWanderDirection = null;
						bot.idleWanderTarget = null;
						bot.idleWanderLastPosition = null;
						bot.idleWanderNoProgressTicks = 0;
						bot.idleCombatYield = true;
					}
					continue;
				}
				bot.idleCombatYield = false;
				soldier.setSprinting(false);
			if (now < bot.idleWanderNextCheckTick) continue;
			bot.idleWanderNextCheckTick = now + IDLE_WANDER_CHECK_TICKS;

			if (bot.idleWanderTarget != null) {
				boolean arrived = soldier.position().distanceToSqr(bot.idleWanderTarget) <= 4.0;
					boolean outsideRoamingArea = !civilizationMode && leader != null
						&& bot.idleWanderTarget.distanceToSqr(leader.position())
						> (IDLE_WANDER_RADIUS + 8.0) * (IDLE_WANDER_RADIUS + 8.0);
				if (arrived || outsideRoamingArea) {
					bot.idleWanderPreviousTarget = bot.idleWanderTarget;
					bot.idleWanderTarget = null;
				} else if (bot.idleWanderLastPosition != null
					&& soldier.position().distanceToSqr(bot.idleWanderLastPosition) < 0.04) {
					bot.idleWanderNoProgressTicks += IDLE_WANDER_CHECK_TICKS;
					if (bot.idleWanderNoProgressTicks >= 300) {
						bot.idleWanderPreviousTarget = bot.idleWanderTarget;
						bot.idleWanderTarget = null;
						bot.idleWanderDirection = null;
					}
				} else {
					bot.idleWanderNoProgressTicks = 0;
				}
			}
			bot.idleWanderLastPosition = soldier.position();
			if (bot.idleWanderTarget != null) continue;

				Vec3 destination = chooseIdleWanderTarget(soldierLevel, leader, soldier, bot);
			if (destination == null) {
					Map<String, String> stopVars = baseVars(Config.get(), ownerName, bot.name, soldierLevel, soldier.position());
					CommandRunner.run(server, soldierLevel, soldier.position(), stopVars, Config.get().commands.stopGoTo);
				bot.idleWanderNextCheckTick = now + 100L;
				continue;
			}
			Map<String, String> vars = baseVars(Config.get(), ownerName, bot.name, soldierLevel, soldier.position());
			vars.put("x", CommandRunner.coord(destination.x));
			vars.put("y", CommandRunner.coord(destination.y));
			vars.put("z", CommandRunner.coord(destination.z));
				int result = CommandRunner.run(server, soldierLevel, soldier.position(), vars, Config.get().commands.goToPosition);
			if (result > 0) {
				bot.idleWanderTarget = destination;
				bot.idleWanderNoProgressTicks = 0;
				Vec3 direction = destination.subtract(soldier.position());
				if (direction.lengthSqr() > 1.0E-4) bot.idleWanderDirection = direction.normalize();
			} else {
				NullCannon.LOG.debug("[NULL Cannon] idle waypoint for {} returned {}; retrying", bot.name, result);
				bot.idleWanderNextCheckTick = now + 20L;
			}
		}
	}

		private Vec3 chooseIdleWanderTarget(ServerLevel level, ServerPlayer leader, ServerPlayer soldier, Bot bot) {
			ThreadLocalRandom random = ThreadLocalRandom.current();
			double heading = bot.idleWanderDirection == null
				? random.nextDouble(0.0, Math.PI * 2.0)
				: Math.atan2(bot.idleWanderDirection.z, bot.idleWanderDirection.x);
			Vec3 fallback = null;
			Vec3 best = null;
			double bestSeparation = -1.0;
			for (int attempt = 0; attempt < 32; attempt++) {
				double angle = bot.idleWanderDirection != null && random.nextDouble() < 0.6
					? heading + random.nextDouble(-Math.PI * 0.7, Math.PI * 0.7)
					: random.nextDouble(0.0, Math.PI * 2.0);
				double hop = random.nextDouble(IDLE_WANDER_MIN_HOP, IDLE_WANDER_MAX_HOP);
				double x = soldier.getX() + Math.cos(angle) * hop;
				double z = soldier.getZ() + Math.sin(angle) * hop;
				double fromLeaderX = leader == null ? 0.0 : x - leader.getX();
				double fromLeaderZ = leader == null ? 0.0 : z - leader.getZ();
				if (!civilizationMode && leader != null
					&& fromLeaderX * fromLeaderX + fromLeaderZ * fromLeaderZ > IDLE_WANDER_RADIUS * IDLE_WANDER_RADIUS) {
					double towardLeader = Math.atan2(leader.getZ() - soldier.getZ(), leader.getX() - soldier.getX());
					angle = towardLeader + random.nextDouble(-Math.PI / 3.0, Math.PI / 3.0);
					x = soldier.getX() + Math.cos(angle) * hop;
					z = soldier.getZ() + Math.sin(angle) * hop;
					fromLeaderX = x - leader.getX();
					fromLeaderZ = z - leader.getZ();
					double distanceFromLeader = Math.sqrt(fromLeaderX * fromLeaderX + fromLeaderZ * fromLeaderZ);
					if (distanceFromLeader > IDLE_WANDER_RADIUS) {
						double scale = IDLE_WANDER_RADIUS / distanceFromLeader;
						x = leader.getX() + fromLeaderX * scale;
						z = leader.getZ() + fromLeaderZ * scale;
					}
				}
				BlockPos hint = BlockPos.containing(x, soldier.getY(), z);
				if (!level.hasChunkAt(hint)) continue;
				Vec3 candidate = WorldUtil.standable(level, x, soldier.getY(), z);
				if (!WorldUtil.isSafeDryStandingPosition(level, candidate)
					|| !WorldUtil.isDryIdleRoute(level, soldier.position(), candidate)) continue;
				if (candidate.distanceToSqr(soldier.position()) < IDLE_WANDER_MIN_HOP * IDLE_WANDER_MIN_HOP * 0.64) continue;
				if (!civilizationMode && leader != null
					&& candidate.distanceToSqr(leader.position()) > IDLE_WANDER_RADIUS * IDLE_WANDER_RADIUS) continue;
				if (fallback == null) fallback = candidate;
				if (bot.idleWanderPreviousTarget != null
					&& candidate.distanceToSqr(bot.idleWanderPreviousTarget) < IDLE_WANDER_MIN_HOP * IDLE_WANDER_MIN_HOP) continue;
				double nearestRoute = Double.MAX_VALUE;
				for (Bot other : bots) {
					if (other != bot && other.idleWanderTarget != null) {
						nearestRoute = Math.min(nearestRoute, other.idleWanderTarget.distanceToSqr(candidate));
					}
				}
				if (nearestRoute >= 100.0) return candidate;
				if (nearestRoute > bestSeparation) {
					best = candidate;
					bestSeparation = nearestRoute;
				}
			}
			return best != null ? best : fallback;
		}

		/** A very rare single mace strike from the Commander to an ordinary soldier during neutral roaming. */
		private void tickCommanderSparring(MinecraftServer server, ServerLevel level, long now) {
			if (order != Order.NEUTRAL || now < commanderSparReadyAt || now < commanderSparCheckAt) return;
			commanderSparCheckAt = now + 20L;
			if (ThreadLocalRandom.current().nextInt(300) != 0) return;
			Bot commanderBot = bots.stream().filter(bot -> bot.role == BotRole.COMMANDER && !bot.failed && bot.equipped
				&& bot.personalTask == null && !bot.returnToMainTeamPending && !bot.foodForaging
				&& bot.deliveryCargo.isEmpty() && !botAttackTargets.containsKey(bot.name)
				&& !botFollowTargets.containsKey(bot.name)).findFirst().orElse(null);
			if (commanderBot == null) return;
			ServerPlayer commander = onlineBot(server, commanderBot);
			if (commander == null || commander.level() != level || !commander.getMainHandItem().is(Items.MACE)
				|| hasNearbyHostileMob(commanderBot, commander, now)) return;
			Entity commanderLastHurt = commander.getLastHurtMob();
			if (commanderLastHurt != null && commanderLastHurt.isAlive()
				&& commander.distanceToSqr(commanderLastHurt) < 1024.0) return;

			List<Bot> nearbySoldiers = new ArrayList<>();
			for (Bot bot : bots) {
				if (bot.role != BotRole.SOLDIER || bot.failed || !bot.equipped || bot.personalTask != null
					|| bot.returnToMainTeamPending || bot.foodForaging || !bot.deliveryCargo.isEmpty()
					|| botAttackTargets.containsKey(bot.name) || botFollowTargets.containsKey(bot.name)) continue;
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier == null) continue;
				Entity soldierLastHurt = soldier.getLastHurtMob();
				if (soldierLastHurt != null && soldierLastHurt.isAlive()
					&& soldier.distanceToSqr(soldierLastHurt) < 1024.0) continue;
				if (!soldier.isAlive() || soldier.level() != level
					|| soldier.getHealth() < soldier.getMaxHealth() * 0.5F
					|| soldier.distanceToSqr(commander) > 6.25 || hasNearbyHostileMob(bot, soldier, now)) continue;
				nearbySoldiers.add(bot);
			}
			if (nearbySoldiers.isEmpty()) return;
			Bot targetBot = nearbySoldiers.get(ThreadLocalRandom.current().nextInt(nearbySoldiers.size()));
			ServerPlayer target = onlineBot(server, targetBot);
			if (target == null) return;
			commander.attack(target);
			commanderSparReadyAt = now + 12000L;
			NullCannon.LOG.info("[NULL Cannon] Commander sparred once with ordinary soldier {}", targetBot.name);
		}

		private void stopFoodForaging(MinecraftServer server, Bot bot, ServerPlayer soldier) {
		if (!bot.foodForaging) return;
		Config cfg = Config.get();
		ServerLevel level = (ServerLevel) soldier.level();
		Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
		CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.stopGoTo);
		bot.foodForaging = false;
		bot.foodForageNextAt = server.getTickCount() + 40L;
	}

	private static boolean hasEdibleFood(ServerPlayer player) {
		Inventory inventory = player.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (!stack.isEmpty() && stack.get(DataComponents.FOOD) != null) return true;
		}
		return false;
	}

	private static Animal nearestFoodAnimal(ServerLevel level, ServerPlayer soldier) {
		List<Animal> nearby = level.getEntitiesOfClass(Animal.class, soldier.getBoundingBox().inflate(24.0), animal ->
			animal.isAlive() && !animal.isBaby() && isMeatAnimal(animal));
		Animal closest = null;
		double closestDistance = Double.MAX_VALUE;
		for (Animal animal : nearby) {
			double distance = soldier.distanceToSqr(animal);
			if (distance < closestDistance) {
				closestDistance = distance;
				closest = animal;
			}
		}
		return closest;
	}

	private static boolean isMeatAnimal(Animal animal) {
		Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(animal.getType());
		if (id == null) return false;
		return switch (id.getPath()) {
			case "cow", "mooshroom", "pig", "chicken", "sheep", "rabbit" -> true;
			default -> false;
		};
	}

	private void tickPlayerTask(MinecraftServer server, Bot bot, ServerPlayer soldier, PersonalTask task, long now) {
		task.nextUpdateTick = now + 10L;
		ServerPlayer target = server.getPlayerList().getPlayer(task.targetUuid);
			if (target == null || !target.isAlive()) {
				clearPersonalTask(server, bot, bot.name + " completed the individual order; target " + task.targetName + " is no longer online/alive.");
				return;
			}
			if (task.order == PersonalOrder.KILL && target.isCreative()) {
				clearPersonalTask(server, bot, bot.name + " stopped: target " + task.targetName + " is in creative mode.");
				return;
			}
			if (target.level() != soldier.level()) {
			clearPersonalTask(server, bot, bot.name + " stopped: target " + task.targetName + " moved to another dimension.");
			return;
		}
		if (task.order == PersonalOrder.FIND && soldier.distanceToSqr(target) <= 4.0) {
			clearPersonalTask(server, bot, bot.name + " found " + task.targetName + ".");
			return;
		}
		Config cfg = Config.get();
		ServerLevel level = (ServerLevel) soldier.level();
		Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
		vars.put("target", target.getName().getString());
		Vec3 destination = target.position();
		vars.put("x", CommandRunner.coord(destination.x));
		vars.put("y", CommandRunner.coord(destination.y));
		vars.put("z", CommandRunner.coord(destination.z));
		Vec3 previousDestination = botGotoPositions.get(bot.name);
		if (previousDestination == null || destination.subtract(previousDestination).lengthSqr() >= 0.64) {
			if (CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.goToPosition) > 0) {
				botGotoPositions.put(bot.name, destination);
			}
		}
		if (task.order == PersonalOrder.KILL) {
			CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.attack);
		}
	}

	private void tickMineTask(MinecraftServer server, Bot bot, ServerPlayer soldier, PersonalTask task, long now) {
		if (task.mineUntilToolBreak && miningToolBroke(soldier, task)) {
			clearPersonalTask(server, bot, bot.name + "'s mining tool broke; mining stopped.");
			return;
		}
		if (!task.mineUntilToolBreak && MiningCatalog.countItems(soldier, task.mineSpec.items) >= task.targetItemCount) {
			clearPersonalTask(server, bot, task.suppressCompletionNotice ? null
				: bot.name + " collected the requested " + task.mineSpec.displayName + " amount.");
			return;
		}
		if (now < task.nextUpdateTick) return;
		if (task.currentBlock != null) {
			if (teamMineActive(task.mineTeam)) {
				if (now - task.currentBlockStartedAt < MINE_ATTEMPT_TIMEOUT_TICKS) return;
				stopTeamMine(task.mineTeam);
				NullCannon.LOG.warn("[NULL Cannon] mining attempt timed out for {} at {}", bot.name, task.currentBlock);
			}
			releaseMineBlockClaim(task);
		}
		ServerLevel level = (ServerLevel) soldier.level();
		if (!task.scanInitialized) {
			BlockPos center = soldier.blockPosition();
			task.scanMinX = center.getX() - MINE_HORIZONTAL_RADIUS;
			task.scanMinZ = center.getZ() - MINE_HORIZONTAL_RADIUS;
			task.scanMinY = Math.max(level.getMinY(), center.getY() - MINE_VERTICAL_RADIUS);
			task.scanMaxY = Math.min(level.getMaxY() - 1, center.getY() + MINE_VERTICAL_RADIUS);
			task.scanWidth = MINE_HORIZONTAL_RADIUS * 2 + 1;
			task.scanDepth = MINE_HORIZONTAL_RADIUS * 2 + 1;
			task.scanHeight = task.scanMaxY - task.scanMinY + 1;
			task.scanVolume = task.scanWidth * task.scanDepth * task.scanHeight;
			task.scanInitialized = true;
		}
		// Pick the matching block NEAREST to the soldier, not the first one the linear
		// scan happens to reach: the old scan walked the volume corner-first, so a bot
		// standing in stone would be sent to a far corner of the radius-16 box and then
		// mine a 12-block job box around that far corner. Sorting only one tick's
		// budget was not enough: the 33x33x65 volume holds ~71k cells while the budget
		// is 1024, so the first slice is always the far corner layer. Scan the whole
		// volume (spread over ticks via the cursor), keep the globally nearest
		// matching block, and start TeamMine around it once the pass completes.
		// Starting TeamMine mid-pass is wrong for the same reason: an early slice
		// only knows far-corner candidates. Wait for a complete pass first.
		boolean logsOnly = task.mineSpec != null && "logs".equals(task.mineSpec.displayName);
		BlockPos origin = soldier.blockPosition();
		for (int checked = 0; checked < MINE_SCAN_BUDGET_PER_TICK && task.scanCursor < task.scanVolume; checked++) {
			int cursor = task.scanCursor++;
			int x = task.scanMinX + cursor % task.scanWidth;
			int z = task.scanMinZ + (cursor / task.scanWidth) % task.scanDepth;
			int y = task.scanMinY + cursor / (task.scanWidth * task.scanDepth);
			BlockPos pos = new BlockPos(x, y, z);
			if (!level.hasChunkAt(pos) || task.attemptedBlocks.contains(pos.asLong())) continue;
			if (!task.mineSpec.blocks.contains(level.getBlockState(pos).getBlock())) continue;
			// Log orders (boat prep and «нулл добудьте дерево»): prefer trunk
			// blocks the bot can actually reach from its feet. Upper canopy
			// logs on a slope are 40+ blocks above the bot and TeamMine never
			// reaches them; the lower trunk of the same tree is what matters.
			// First pass: only logs at/below feet+1. Later passes: any log.
			if (logsOnly && task.scanPasses == 0 && pos.getY() > origin.getY() + MINE_LOG_REACHABLE_ABOVE_FEET) continue;
			// A floating canopy remnant (air below, no log below) is never a
			// reachable trunk: TeamMine times out on it forever. Require the
			// block below to be solid or another log, so only trunk bases and
			// supported trunk segments are chosen in every pass.
			if (logsOnly && !isSupportedLog(level, pos)) continue;
			// Strict reachable box in every pass: supported logs no more than
			// +6 above the feet and 12 blocks away horizontally. Anything
			// farther/higher (hilltop canopy seen from the shore) makes
			// TeamMine climb and time out without collecting a single log;
			// with no reachable log the task ends with the usual notice and
			// the boat prep re-assigns after the bot moves with the leader.
			if (logsOnly && (pos.getY() > origin.getY() + MINE_LOG_MAX_ABOVE_FEET
				|| Math.abs(pos.getX() - origin.getX()) > MINE_LOG_MAX_HORIZONTAL
				|| Math.abs(pos.getZ() - origin.getZ()) > MINE_LOG_MAX_HORIZONTAL)) continue;
			task.attemptedBlocks.add(pos.asLong());
			double distanceSq = pos.distSqr(origin);
			if (distanceSq < task.scanBestDistanceSq) {
				task.scanBestDistanceSq = distanceSq;
				task.scanBestBlock = pos;
			}
		}
		if (task.scanCursor >= task.scanVolume && task.scanBestBlock != null) {
			MineBlockKey claim = new MineBlockKey(level.dimension(), task.scanBestBlock.asLong());
			if (claimedMineBlocks.add(claim)) {
				if (startTeamMine(task, level, task.scanBestBlock, now)) return;
				claimedMineBlocks.remove(claim);
			}
			// The nearest block is already claimed by another miner: keep scanning
			// this pass for the next-nearest unclaimed one instead of walking away.
			task.scanBestBlock = null;
			task.scanBestDistanceSq = Double.MAX_VALUE;
		}
		if (task.scanCursor >= task.scanVolume) {
			if (task.scanPasses++ == 0) {
				task.scanCursor = 0;
				task.attemptedBlocks.clear();
				task.scanBestBlock = null;
				task.scanBestDistanceSq = Double.MAX_VALUE;
				return;
			}
			if (task.mineUntilToolBreak) {
				task.scanCursor = 0;
				task.scanPasses = 0;
				task.scanInitialized = false;
				task.attemptedBlocks.clear();
				task.scanBestBlock = null;
				task.scanBestDistanceSq = Double.MAX_VALUE;
				task.nextUpdateTick = now + 100L;
				return;
			}
			clearPersonalTask(server, bot, "No matching " + task.mineSpec.displayName + " blocks were found in loaded chunks near " + bot.name + ". Move the soldier closer and retry.");
		}
	}

	/**
	 * True when a log block is supported: another log directly below, or a
	 * solid/sturdy block below (trunk base on grass/dirt/stone). Floating
	 * canopy remnants with air below are rejected - VexBot TeamMine cannot
	 * stand under them and times out without collecting anything.
	 */
	private static boolean isSupportedLog(ServerLevel level, BlockPos pos) {
		BlockPos below = pos.below();
		if (!level.hasChunkAt(below)) return false;
		BlockState belowState = level.getBlockState(below);
		if (belowState.isAir()) return false;
		Identifier belowId = BuiltInRegistries.BLOCK.getKey(belowState.getBlock());
		if (belowId != null && (belowId.getPath().endsWith("_log") || belowId.getPath().endsWith("_wood")
			|| belowId.getPath().endsWith("_stem") || belowId.getPath().endsWith("_hyphae"))) return true;
		return belowState.isSolid() || belowState.isFaceSturdy(level, below, Direction.UP);
	}

	private static boolean miningToolBroke(ServerPlayer soldier, PersonalTask task) {
		if (task.mineToolSlot < 0 || task.mineToolSlot >= soldier.getInventory().getContainerSize()) return true;
		ItemStack stack = soldier.getInventory().getItem(task.mineToolSlot);
		return stack.isEmpty() || stack.getItem() != task.mineToolItem;
	}

	private boolean startTeamMine(PersonalTask task, ServerLevel level, BlockPos pos, long now) {
		try {
			Class<?> teamMine = Class.forName("vexbot.march.TeamMine");
			Method start = teamMine.getMethod("startFiltered", String.class, ServerLevel.class, BlockPos.class,
				BlockPos.class, BiPredicate.class);
			BiPredicate<ServerLevel, BlockPos> filter = (candidateLevel, candidatePos) ->
				task.mineSpec.blocks.contains(candidateLevel.getBlockState(candidatePos).getBlock());
			BlockPos min = new BlockPos(
				pos.getX() - MINE_JOB_HORIZONTAL_RADIUS,
				Math.max(level.getMinY(), pos.getY() - MINE_JOB_VERTICAL_RADIUS),
				pos.getZ() - MINE_JOB_HORIZONTAL_RADIUS);
			BlockPos max = new BlockPos(
				pos.getX() + MINE_JOB_HORIZONTAL_RADIUS,
				Math.min(level.getMaxY() - 1, pos.getY() + MINE_JOB_VERTICAL_RADIUS),
				pos.getZ() + MINE_JOB_HORIZONTAL_RADIUS);
			Object job = start.invoke(null, task.mineTeam, level, min, max, filter);
			if (job == null) return false;
			task.currentBlock = pos;
			task.currentBlockDimension = level.dimension();
			task.currentBlockStartedAt = now;
			return true;
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.error("[NULL Cannon] could not start VexBot TeamMine for team {}", task.mineTeam, e);
			return false;
		}
	}

	private void releaseMineBlockClaim(PersonalTask task) {
		if (task.currentBlock != null && task.currentBlockDimension != null) {
			claimedMineBlocks.remove(new MineBlockKey(task.currentBlockDimension, task.currentBlock.asLong()));
		}
		task.currentBlock = null;
		task.currentBlockDimension = null;
	}

	private static boolean teamMineActive(String team) {
		try {
			Class<?> teamMine = Class.forName("vexbot.march.TeamMine");
			return teamMine.getMethod("get", String.class).invoke(null, team) != null;
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.error("[NULL Cannon] could not inspect VexBot TeamMine state for {}", team, e);
			return false;
		}
	}

	private static void stopTeamMine(String team) {
		try {
			Class<?> teamMine = Class.forName("vexbot.march.TeamMine");
			teamMine.getMethod("stop", String.class).invoke(null, team);
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.warn("[NULL Cannon] could not stop VexBot TeamMine for {}: {}", team, e.toString());
		}
	}

	private static boolean assignBotTeam(String team, String botName) {
		try {
			Class<?> teamManager = Class.forName("vexbot.team.TeamManager");
			Object result = teamManager.getMethod("addBotsToTeam", String.class, java.util.Collection.class)
				.invoke(null, team, List.of(botName));
			if (result instanceof Number number && number.intValue() > 0) return true;
			// addBotsToTeam returns the team-size delta, so re-adding a bot that
			// is already in the target team reports 0 even though the move
			// effectively succeeded. Verify actual membership instead.
			Object current = teamManager.getMethod("getTeamForBot", String.class).invoke(null, botName);
			if (current == null) return false;
			Object currentName = current.getClass().getMethod("getName").invoke(current);
			return currentName instanceof String name && name.equalsIgnoreCase(team);
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.error("[NULL Cannon] could not move {} into VexBot team {}", botName, team, e);
			return false;
		}
	}

	private void configureMovementTeam(MinecraftServer server, ServerPlayer player, String team) {
		Config cfg = Config.get();
		ServerLevel level = (ServerLevel) player.level();
		Map<String, String> vars = baseVars(cfg, ownerName, player.getName().getString(), level, player.position());
		vars.put("team", team);
		for (String template : cfg.commands.movementTeamSetup) {
			int result = CommandRunner.run(server, level, player.position(), vars, template);
			if (result <= 0) {
				NullCannon.LOG.warn("[NULL Cannon] movement team setup '{}' failed ({})", CommandRunner.apply(template, vars), result);
			}
		}
	}

	private void stopBotOrders(MinecraftServer server, Bot bot, ServerPlayer player) {
		PortalTransit transit = portalTransits.remove(bot.name);
		if (transit != null) completePortalOrder(server, transit.order, false);
		Config cfg = Config.get();
		ServerLevel level = (ServerLevel) player.level();
		Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, player.position());
		CommandRunner.run(server, level, player.position(), vars, cfg.commands.stopAttack);
		CommandRunner.run(server, level, player.position(), vars, cfg.commands.stopGoTo);
			botAttackTargets.remove(bot.name);
			botFollowTargets.remove(bot.name);
			botGotoPositions.remove(bot.name);
			botGotoLastSentTicks.remove(bot.name);
			retreatDirections.remove(bot.name);
		retreatDirectionTargets.remove(bot.name);
	}

	private void clearPersonalTask(MinecraftServer server, Bot bot, String notice) {
		PersonalTask task = bot.personalTask;
		if (task == null) return;
		if (task.order == PersonalOrder.MINE) {
			stopTeamMine(task.mineTeam);
			releaseMineBlockClaim(task);
			if (!assignBotTeam(Config.get().team, bot.name)) {
				bot.returnToMainTeamPending = true;
				bot.teamRestoreRetryAt = server.getTickCount() + 20L;
				bot.returnTeamNotice = notice;
				NullCannon.LOG.warn("[NULL Cannon] return of {} to main team '{}' failed; retry scheduled", bot.name, Config.get().team);
			} else {
				bot.returnToMainTeamPending = false;
				bot.teamRestoreRetryAt = 0L;
				bot.returnTeamNotice = null;
			}
		}
		ServerPlayer soldier = onlineBot(server, bot);
		if (soldier != null) stopBotOrders(server, bot, soldier);
		bot.personalTask = null;
		bot.emergencyCombat = false;
		bot.idleCombatYield = false;
		lastTargetSyncTick = Long.MIN_VALUE;
		if (notice != null && !bot.returnToMainTeamPending) commanderMessage(server, notice);
	}

	private static ServerPlayer findOnlinePlayer(MinecraftServer server, String requestedName) {
		if (requestedName == null || requestedName.isBlank()) return null;
		ServerPlayer exact = server.getPlayerList().getPlayerByName(requestedName);
		if (exact != null) return exact;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (CommandAliases.namesMatch(player.getName().getString(), requestedName)) return player;
		}
		return null;
	}


	/** A visible, loaded, still-eligible player; owner qualifies only after an explicit self-target order. */
	private boolean isEligibleTarget(ServerPlayer target, ServerPlayer botPlayer, Config cfg) {
		double range = cfg.targetVisibilityRange;
		return (!target.getUUID().equals(ownerUuid) || ownerTargetEnabled) && !isSessionBot(target) && !target.isSpectator() && !target.isCreative()
			&& !eliminated.contains(target.getUUID()) && target.level() == botPlayer.level()
			&& botPlayer.level().hasChunkAt(target.blockPosition())
			&& botPlayer.distanceToSqr(target) <= range * range;
	}

	/** Whether the current order lets NULL consider this player at all. */
	private boolean mayTarget(ServerPlayer player) {
		boolean hostile = hostilePlayers.containsKey(player.getUUID());
		return switch (order) {
			case HOLD -> false;
			case NEUTRAL -> hostile;
			case HUNT -> true;
			case FORMATION -> orderTargetUuid != null && orderTargetUuid.equals(player.getUUID());
			case KILL, GUARD, FOLLOW, APPROACH, RETREAT, BOAT_FOLLOW ->
				hostile || (orderTargetUuid != null && orderTargetUuid.equals(player.getUUID()));
		};
	}

	private void resetTrackedMovement(ServerPlayer target) {
		boolean sameTarget = target != null && target.getUUID().equals(trackedMoveTargetUuid)
			&& target.level().dimension().equals(trackedMoveTargetDimension);
		if (!sameTarget) {
			trackedMoveDirection = new Vec3(0.0, 0.0, 1.0);
			trackedMoveHeadingInitialized = false;
		}
		trackedMoveTargetUuid = target == null ? null : target.getUUID();
		trackedMoveTargetDimension = target == null ? null : target.level().dimension();
			lastTrackedMovePosition = target == null ? null : target.position();
			trackedMoveAnchorPosition = target == null ? null : target.position();
			trackedMoveStillSamples = 0;
			trackedMoveMovingSamples = 0;
			trackedMoveIsMoving = false;
		}

		private void updateTrackedMovement(ServerPlayer target) {
			if (lastTrackedMovePosition == null || !target.getUUID().equals(trackedMoveTargetUuid)
				|| !target.level().dimension().equals(trackedMoveTargetDimension)) {
				resetTrackedMovement(target);
				return;
			}
			Vec3 current = target.position();
			Vec3 sampleDelta = new Vec3(current.x - lastTrackedMovePosition.x, 0.0, current.z - lastTrackedMovePosition.z);
			Vec3 travel = new Vec3(current.x - trackedMoveAnchorPosition.x, 0.0, current.z - trackedMoveAnchorPosition.z);
			lastTrackedMovePosition = current;
			// Hysteresis + dwell: rough terrain makes the leader zigzag, climb and
			// pause mid-step, so a single sample must neither start nor stop the
			// moving state. Moving needs 4 consecutive samples with >= 0.35 blocks
			// of travel from the anchor; stopping needs 10 samples (2 seconds at
			// the 10-tick sync cadence) below 0.05 blocks per sample. The heading
			// only turns a few degrees per sample toward long-baseline travel, so
			// rows behind the leader do not swing with every sidestep.
			if (travel.lengthSqr() >= 0.1225) {
				Vec3 candidate = travel.normalize();
				if (!trackedMoveHeadingInitialized) {
					trackedMoveDirection = candidate;
					trackedMoveHeadingInitialized = true;
				} else {
					trackedMoveDirection = turnHeadingToward(trackedMoveDirection, candidate, Math.toRadians(6.0));
				}
				if (travel.lengthSqr() >= 1.0) {
					trackedMoveAnchorPosition = current;
				}
				trackedMoveMovingSamples++;
				trackedMoveStillSamples = 0;
				if (trackedMoveMovingSamples >= 4) {
					trackedMoveIsMoving = true;
				}
			} else if (trackedMoveIsMoving) {
				if (sampleDelta.lengthSqr() >= 0.0025) {
					trackedMoveMovingSamples++;
					trackedMoveStillSamples = 0;
				} else if (++trackedMoveStillSamples >= 10) {
					trackedMoveIsMoving = false;
					trackedMoveMovingSamples = 0;
					trackedMoveStillSamples = 0;
					trackedMoveAnchorPosition = current;
				}
			}
		}

	private static Vec3 turnHeadingToward(Vec3 current, Vec3 desired, double maxTurnRadians) {
		double from = Math.atan2(current.z, current.x);
		double to = Math.atan2(desired.z, desired.x);
		double delta = Math.atan2(Math.sin(to - from), Math.cos(to - from));
		double step = Math.max(-maxTurnRadians, Math.min(maxTurnRadians, delta));
		double angle = from + step;
		return new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
	}

	private static Vec3 horizontalUnit(Vec3 vector, Vec3 fallback) {
		Vec3 horizontal = new Vec3(vector.x, 0.0, vector.z);
		return horizontal.lengthSqr() < 1.0E-6 ? fallback.normalize() : horizontal.normalize();
	}

		private static Vec3 circlePosition(ServerPlayer center, Bot bot, List<Bot> group, double radius) {
			int index = Math.max(0, group.indexOf(bot));
			int count = Math.max(1, group.size());
			double angle = -Math.PI / 2.0 + 2.0 * Math.PI * index / count;
			return center.position().add(Math.cos(angle) * radius, 0.0, Math.sin(angle) * radius);
		}

		/**
		 * Circle slot for a bot: fixed evenly spaced slots by roster index.
		 * Slots must never depend on the bots' current angles: on rough terrain
		 * bots constantly shuffle around obstacles, and angle-based dealing
		 * re-deals every slot on every sync tick, so the whole ring churns and
		 * bots pace back and forth instead of settling. A fixed index keeps
		 * each bot's target perfectly still while the leader stands still;
		 * when the roster changes, some bots walk to a neighbouring slot once
		 * instead of everyone reshuffling forever.
		 */
		private Vec3 nearestCirclePosition(ServerPlayer center, Bot bot, List<Bot> group, double radius) {
			return circlePosition(center, bot, group, radius);
		}

		/**
		 * FOLLOW destination: hybrid formation around the followed player.
		 * While the leader moves, bots trail behind him in centered rows (like
		 * ranks) so the squad streams along without circling; once he stops,
		 * they settle into a full circle around him with the leader in the
		 * center. Circle slots are dealt evenly by current angle, so the ring
		 * fills uniformly without bots crossing the whole circle.
		 */
		private Vec3 followingPosition(ServerPlayer target, Bot bot, List<Bot> group) {
			if (!trackedMoveIsMoving) {
				double radius = Math.max(4.0, group.size() * 2.5 / (2.0 * Math.PI));
				return nearestCirclePosition(target, bot, group, radius);
			}
			Vec3 forward = trackedMoveDirection;
			Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
			List<Bot> soldiers = group.stream().filter(candidate -> candidate.role == BotRole.SOLDIER).toList();
			if (bot.role == BotRole.COMMANDER) return target.position().add(forward.scale(-2.75));
			if (bot.role == BotRole.COLONEL) return target.position().add(forward.scale(-5.0));
			int soldierIndex = Math.max(0, soldiers.indexOf(bot));
			int soldierCount = Math.max(1, soldiers.size());
			int row = soldierIndex / formationWidth;
			int column = soldierIndex % formationWidth;
			int soldiersInRow = Math.min(formationWidth, Math.max(1, soldierCount - row * formationWidth));
			double lateralOffset = (column - (soldiersInRow - 1) / 2.0) * 2.25;
			return target.position()
				.add(forward.scale(-(7.25 + row * 2.25)))
				.add(right.scale(lateralOffset));
		}

		private Vec3 rejoinPosition(ServerPlayer target, Bot bot, List<Bot> group) {
			Vec3 forward = trackedMoveDirection;
			Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
			List<Bot> soldiers = group.stream().filter(candidate -> candidate.role == BotRole.SOLDIER).toList();
			int index = Math.max(0, soldiers.indexOf(bot));
			int width = Math.max(1, Math.min(formationWidth, soldiers.size()));
			double lateral = (index % width - (width - 1) / 2.0) * 2.0;
			return target.position().add(forward.scale(-10.0)).add(right.scale(lateral));
		}

	private static Vec3 standableFormationDestination(ServerPlayer target, Vec3 destination) {
		if (!(target.level() instanceof ServerLevel level)) return destination;
		BlockPos hint = BlockPos.containing(destination.x, destination.y, destination.z);
		if (!level.hasChunkAt(hint)) return destination;
		return WorldUtil.standable(level, destination.x, destination.y, destination.z);
	}

	/** Classifies a short route using Borya's jump/drop/water/fire terrain rules. */
	private static RareSituationPolicy.RouteState terrainRouteState(ServerLevel level, Vec3 from, Vec3 to) {
		double horizontal = Math.hypot(to.x - from.x, to.z - from.z);
		int steps = Math.max(1, Math.min(12, (int) Math.ceil(horizontal / 2.0)));
		double previousY = from.y;
		for (int i = 1; i <= steps; i++) {
			double fraction = (double) i / steps;
			double x = from.x + (to.x - from.x) * fraction;
			double z = from.z + (to.z - from.z) * fraction;
			int y = (int) Math.floor(from.y + (to.y - from.y) * fraction);
			BlockPos feet = BlockPos.containing(x, y, z);
			if (!level.hasChunkAt(feet)) return RareSituationPolicy.RouteState.BLOCKED;
			boolean water = level.getFluidState(feet).is(FluidTags.WATER)
				|| level.getFluidState(feet.above()).is(FluidTags.WATER);
			boolean flowingWater = water && (!level.getFluidState(feet).isSource()
				|| !level.getFluidState(feet.above()).isSource());
			boolean lava = level.getFluidState(feet).is(FluidTags.LAVA)
				|| level.getFluidState(feet.above()).is(FluidTags.LAVA);
			BlockState state = level.getBlockState(feet);
			boolean fire = state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
				|| state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
				|| state.is(Blocks.MAGMA_BLOCK);
			Vec3 standable = WorldUtil.standable(level, x, y, z);
			boolean safe = WorldUtil.isSafeDryStandingPosition(level, standable);
			boolean gap = level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty();
			boolean blocked = !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
				|| !level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty();
			if (!safe || water || lava || fire) {
				return RareSituationPolicy.classify(standable.y - previousY, gap, water,
					flowingWater, lava, fire, blocked);
			}
			double delta = standable.y - previousY;
			if (delta < -1.5) return RareSituationPolicy.RouteState.DROP;
			if (delta > 1.25) return RareSituationPolicy.RouteState.BLOCKED;
			previousY = standable.y;
		}
		return RareSituationPolicy.RouteState.CLEAR;
	}

	private static Vec3 nearestSafeRouteWaypoint(ServerLevel level, Vec3 from, Vec3 goal) {
		for (int radius = 2; radius <= 8; radius++) {
			Vec3 best = null;
			double bestDistance = Double.MAX_VALUE;
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
					Vec3 candidate = WorldUtil.standable(level, goal.x + dx, goal.y, goal.z + dz);
					if (!WorldUtil.isSafeDryStandingPosition(level, candidate)
						|| terrainRouteState(level, from, candidate) != RareSituationPolicy.RouteState.CLEAR) continue;
					double distance = candidate.distanceToSqr(goal);
					if (distance < bestDistance) {
						best = candidate;
						bestDistance = distance;
					}
				}
			}
			if (best != null) return best;
		}
		return null;
	}

	/**
	 * Rare-situation recovery adapted from Borya's hazard layer. It is deliberately
	 * local and bounded: VexBot still owns navigation, while NULL cancels combat
	 * and sends the bot to a verified dry footing when the current cell is lethal.
	 */
	private void tickRareSituationRecovery(MinecraftServer server, long now) {
		if (phase != Phase.ACTIVE || order == Order.BOAT_FOLLOW) return;
		Config cfg = Config.get();
		for (Bot bot : bots) {
			if (bot.failed || !bot.equipped || bot.superDivision == SuperDivision.FLYER
				|| bot.personalTask != null || bot.returnToMainTeamPending
				|| !bot.deliveryCargo.isEmpty() || portalTransits.containsKey(bot.name)) continue;
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null || !(soldier.level() instanceof ServerLevel level)) continue;
			long heldUntil = hazardRecoveryUntil.getOrDefault(bot.name, Long.MIN_VALUE);
			if (now < heldUntil) continue;
			BlockPos feet = soldier.blockPosition();
			boolean inLava = level.getFluidState(feet).is(FluidTags.LAVA)
				|| level.getFluidState(feet.above()).is(FluidTags.LAVA);
			boolean fallingIntoVoid = !soldier.onGround()
				&& soldier.getDeltaMovement().y < -0.55
				&& soldier.getY() <= level.getMinY() + 8.0;
			RareSituationPolicy.Response response = RareSituationPolicy.decide(
				inLava, soldier.isOnFire(), false, fallingIntoVoid, false);
			if (response != RareSituationPolicy.Response.EVACUATE) continue;
			Vec3 safe = nearestDryHazardExit(level, soldier.position());
			if (safe == null) {
				ServerPlayer commander = owner(server);
				if (commander != null && commander.level() == level
					&& WorldUtil.isSafeDryStandingPosition(level, commander.position())) {
					safe = commander.position();
				}
			}
			if (safe == null) continue;
			Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
			CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.stopAttack);
			CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.stopGoTo);
			vars.put("x", CommandRunner.coord(safe.x));
			vars.put("y", CommandRunner.coord(safe.y));
			vars.put("z", CommandRunner.coord(safe.z));
			int result = CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.goToPosition);
			soldier.setSprinting(false);
			hazardRecoveryUntil.put(bot.name, now + 100L);
			botAttackTargets.remove(bot.name);
			botFollowTargets.remove(bot.name);
			if (result > 0) {
				botGotoPositions.put(bot.name, safe);
				botGotoLastSentTicks.put(bot.name, now);
				NullCannon.LOG.warn("[NULL Cannon] {} hazard recovery -> dry footing at {} {} {}",
					bot.name, CommandRunner.coord(safe.x), CommandRunner.coord(safe.y), CommandRunner.coord(safe.z));
			}
		}
	}

	private static Vec3 nearestDryHazardExit(ServerLevel level, Vec3 origin) {
		for (int radius = 2; radius <= 8; radius++) {
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
					Vec3 candidate = WorldUtil.standable(level, origin.x + dx, origin.y, origin.z + dz);
					if (WorldUtil.isSafeDryStandingPosition(level, candidate)) return candidate;
				}
			}
		}
		return null;
	}

	/**
	 * Applies Borya's distance-based walk/run choice without replacing VexBot's
	 * path executor. Sprint is suppressed for terrain and task states where a
	 * speed change would make navigation or combat less predictable.
	 */
	private void tickMovementPolicy(MinecraftServer server, long now) {
		if (phase != Phase.ACTIVE || order == Order.BOAT_FOLLOW) return;
		for (Bot bot : bots) {
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null) continue;
			boolean specialMovement = bot.failed || !bot.equipped
				|| bot.superDivision == SuperDivision.FLYER
				|| portalTransits.containsKey(bot.name)
				|| soldier.getVehicle() != null
				|| bot.personalTask != null || bot.returnToMainTeamPending
				|| !bot.deliveryCargo.isEmpty() || bot.foodForaging
				|| now < hazardRecoveryUntil.getOrDefault(bot.name, Long.MIN_VALUE);
			Vec3 destination = botGotoPositions.get(bot.name);
			boolean realCombat = botAttackTargets.containsKey(bot.name)
				&& (order == Order.KILL || order == Order.HUNT
					|| orderTarget == null
					|| !botAttackTargets.get(bot.name).equalsIgnoreCase(orderTarget));
			if (specialMovement || realCombat) {
				soldier.setSprinting(false);
				continue;
			}
			double distance = destination == null ? 0.0 : soldier.position().distanceTo(destination);
			boolean terrainAllowsSprint = soldier.onGround() && !soldier.isInWater()
				&& !soldier.isFallFlying() && !soldier.onClimbable();
			MovementPolicy.Mode mode = MovementPolicy.decide(distance, destination != null,
				true, terrainAllowsSprint, false);
			soldier.setSprinting(mode == MovementPolicy.Mode.RUN);
		}
	}

	/**
	 * Stuck detection/recovery (idea 2). A bot that has an active goto destination
	 * far away but barely moves for ~5 seconds is wedged against terrain or a
	 * doorway. Nudge it sideways and re-issue the goto; combat, portal transit,
	 * personal tasks and delivery jobs are left alone.
	 */
		private void tickStuckRecovery(MinecraftServer server, long now) {
			if (phase != Phase.ACTIVE) return;
			// Boat convoy movement is owned by VexBot; per-bot goto nudges would fight it.
			if (order == Order.BOAT_FOLLOW) return;
			Config cfg = Config.get();
			for (Bot bot : bots) {
				if (bot.failed || !bot.equipped || bot.superDivision == SuperDivision.FLYER) continue;
				// A bot wedged in a box under FOLLOW/FORMATION/GUARD/APPROACH has an
				// attack entry for the order target (attacksTarget is true for the
				// guarded/followed player in those orders), which used to exempt it
				// from stuck recovery forever. Only a real fight counts as combat:
				// KILL/HUNT orders, or an attack target that is not the order target
				// under a positional order.
				boolean positionalOrder = order == Order.FOLLOW || order == Order.FORMATION
					|| order == Order.GUARD || order == Order.APPROACH;
				String attackTarget = botAttackTargets.get(bot.name);
				boolean realCombat = attackTarget != null
					&& (!positionalOrder || orderTarget == null
						|| !attackTarget.equalsIgnoreCase(orderTarget));
				if (portalTransits.containsKey(bot.name) || bot.personalTask != null
					|| bot.returnToMainTeamPending || !bot.deliveryCargo.isEmpty()
					|| realCombat) {
					stuckNoProgress.remove(bot.name);
					stuckLastDistance.remove(bot.name);
					continue;
				}
			// Goal for progress purposes: the recorded goto destination when one
			// exists, otherwise the order target's position. FOLLOW with a
			// stationary commander deliberately sends no goto to bots already
			// near him, so a missing goto must not blind stuck detection for a
			// bot that is far away and wedged.
			Vec3 destination = botGotoPositions.get(bot.name);
			// A goto older than the sampling window is stale: a bot holding
			// position near a stationary commander has an old goto somewhere
			// else and must not be treated as wedged. Only a goto sent within
			// the current window counts as an active travel goal.
			long gotoSentAt = botGotoLastSentTicks.getOrDefault(bot.name, Long.MIN_VALUE);
			boolean gotoFresh = gotoSentAt != Long.MIN_VALUE && now - gotoSentAt <= 200L;
			if (destination == null || !gotoFresh) {
				stuckNoProgress.remove(bot.name);
				stuckLastDistance.remove(bot.name);
				stuckLastPosition.remove(bot.name);
				continue;
			}
			if (destination == null && orderTargetUuid != null) {
				ServerPlayer orderPlayer = server.getPlayerList().getPlayer(orderTargetUuid);
				if (orderPlayer != null && orderPlayer.isAlive()) {
					destination = orderPlayer.position();
				}
			}
			if (destination == null || !botFollowTargets.containsKey(bot.name)) {
				stuckNoProgress.remove(bot.name);
				stuckLastDistance.remove(bot.name);
				stuckLastPosition.remove(bot.name);
				continue;
			}
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null || !(soldier.level() instanceof ServerLevel level)) continue;
			if (soldier.position().distanceToSqr(destination) <= 9.0) {
				stuckNoProgress.remove(bot.name);
				stuckLastPosition.put(bot.name, soldier.position());
				stuckLastTick.put(bot.name, now);
				continue;
			}
			Vec3 last = stuckLastPosition.get(bot.name);
			Long lastTick = stuckLastTick.get(bot.name);
			// Sample once per 200-tick window. The window start must NOT be
			// refreshed while waiting, otherwise the window never elapses and
			// the progress check below is never reached.
			if (last == null || lastTick == null) {
				stuckLastPosition.put(bot.name, soldier.position());
				stuckLastTick.put(bot.name, now);
				stuckLastDistance.put(bot.name, Math.sqrt(soldier.position().distanceToSqr(destination)));
				continue;
			}
			if (now - lastTick < 200L) {
				continue;
			}
			double moved = soldier.position().distanceToSqr(last);
			stuckLastPosition.put(bot.name, soldier.position());
			stuckLastTick.put(bot.name, now);
			// Net progress over a 200-tick window matters, not raw movement: a
			// wedged bot paces/jumps inside its trap and its distance to the
			// destination oscillates, so per-sample "got closer" checks flap.
			// Only a real net approach (at least 2 blocks over the window) or a
			// large displacement counts as progress.
			double distNow = Math.sqrt(soldier.position().distanceToSqr(destination));
			Double prevDist = stuckLastDistance.get(bot.name);
			stuckLastDistance.put(bot.name, distNow);
			boolean noProgress = moved < 25.0 || prevDist == null || distNow > prevDist - 2.0;
			if (!noProgress) {
				stuckNoProgress.remove(bot.name);
				stuckLastDistance.remove(bot.name);
				continue;
			}
			int streak = stuckNoProgress.merge(bot.name, 1, Integer::sum);
			if (now < stuckCooldownUntil.getOrDefault(bot.name, Long.MIN_VALUE)) continue;
			// Wedged: step sideways (alternating side per streak) and re-issue goto.
			Vec3 toDest = new Vec3(destination.x - soldier.getX(), 0.0, destination.z - soldier.getZ());
			Vec3 side = toDest.lengthSqr() < 1.0E-4
				? new Vec3(1.0, 0.0, 0.0)
				: new Vec3(-toDest.z, 0.0, toDest.x).normalize();
			double sign = (streak % 2 == 0) ? 1.0 : -1.0;
			Vec3 nudge = soldier.position().add(side.scale(3.0 * sign)).add(0.0, 1.0, 0.0);
			nudge = standableFormationDestination(soldier, nudge);
			Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
			vars.put("x", CommandRunner.coord(nudge.x));
			vars.put("y", CommandRunner.coord(nudge.y));
			vars.put("z", CommandRunner.coord(nudge.z));
			int result = CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.goToPosition);
			stuckCooldownUntil.put(bot.name, now + 200L);
			NullCannon.LOG.info("[NULL Cannon] {} stuck (no progress {}x, moved {}); nudging aside, goto={}",
				bot.name, streak, Math.sqrt(moved), result);
			if (result > 0) {
				// The bot must actually travel to the nudge point; afterwards the
				// targeting tick re-issues the real destination once it moved.
				botGotoPositions.put(bot.name, nudge);
				botGotoLastSentTicks.put(bot.name, now);
			}
		}
	}

	/**
	 * Auto-retreat (idea): a bot whose health drops to {@code autoRetreatHealth}
	 * or below breaks off combat, stops attacking, and falls back to a point
	 * near the commander. It stays in retreat until healed to
	 * {@code autoRetreatRecoverHealth} (hysteresis), then resumes its order.
	 * Bots in portal transit, on personal tasks, delivering cargo, or returning
	 * to the main team are left alone; flyers cannot fall back on foot.
	 */
	private void tickAutoRetreat(MinecraftServer server, long now) {
		if (phase != Phase.ACTIVE) return;
		Config cfg = Config.get();
		if (cfg.autoRetreatHealth <= 0.0F) return;
		ServerPlayer commander = owner(server);
		if (commander == null || !commander.isAlive()) return;
		for (Bot bot : bots) {
			if (bot.failed || !bot.equipped || bot.superDivision == SuperDivision.FLYER) continue;
			long lastCheck = autoRetreatLastCheck.getOrDefault(bot.name, Long.MIN_VALUE);
			if (lastCheck != Long.MIN_VALUE && now - lastCheck < 10L) continue;
			autoRetreatLastCheck.put(bot.name, now);
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null || !soldier.isAlive()) continue;
			if (portalTransits.containsKey(bot.name) || bot.personalTask != null
				|| bot.returnToMainTeamPending || !bot.deliveryCargo.isEmpty()) {
				continue;
			}
			float health = soldier.getHealth();
			if (!bot.autoRetreating) {
				if (health > cfg.autoRetreatHealth) continue;
				// Only a bot actually fighting (or ordered to fight) breaks off;
				// a healthy idle bot with low HP from a fall simply holds.
			boolean fighting = botAttackTargets.containsKey(bot.name) || bot.emergencyCombat
				|| order == Order.KILL || order == Order.HUNT;
			if (!fighting && soldier.distanceToSqr(commander) > 64.0) continue;
			bot.autoRetreating = true;
			bot.autoRetreatStartedAt = now;
			botLastOrder.put(bot.name, "автоотход");
			// Drop stale combat/goto bookkeeping so targeting (which runs
			// before this method) cannot immediately re-acquire the enemy
			// and drag the bot back into the fight.
			botAttackTargets.remove(bot.name);
			botFollowTargets.remove(bot.name);
			botGotoPositions.remove(bot.name);
			botGotoLastSentTicks.remove(bot.name);
			NullCannon.LOG.info("[NULL Cannon] {} auto-retreat (HP {} <= {}); falling back to commander",
				bot.name, health, cfg.autoRetreatHealth);
		} else if (health >= cfg.autoRetreatRecoverHealth
			&& (soldier.distanceToSqr(commander) <= 36.0
				|| now - bot.autoRetreatStartedAt >= 600L)) {
			// Recovered only once back near the commander (or after 30s
			// regardless): healing mid-fight must not bounce the bot
			// straight back into combat.
			bot.autoRetreating = false;
			botLastOrder.put(bot.name, orderName(order));
			NullCannon.LOG.info("[NULL Cannon] {} auto-retreat recovered (HP {}); resuming order {}",
				bot.name, health, order);
			lastTargetSyncTick = Long.MIN_VALUE;
			continue;
		}
			// Falling back: stop any attack, then goto a point at the preferred
			// distance from the commander on the bot's own side.
			if (botAttackTargets.containsKey(bot.name)) {
				ServerLevel level = (ServerLevel) soldier.level();
				Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
				CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.stopAttack);
				botAttackTargets.remove(bot.name);
			}
			if (soldier.level() != commander.level()) continue;
			Vec3 away = new Vec3(soldier.getX() - commander.getX(), 0.0, soldier.getZ() - commander.getZ());
			if (away.lengthSqr() < 1.0E-4) {
				away = new Vec3(0.0, 0.0, 1.0);
			}
			away = away.normalize();
			Vec3 fallback = commander.position().add(away.scale(cfg.autoRetreatDistance));
			fallback = standableFormationDestination(commander, fallback);
			if (soldier.position().distanceToSqr(fallback) <= 4.0) continue;
			long lastGoto = botGotoLastSentTicks.getOrDefault(bot.name, Long.MIN_VALUE);
			if (lastGoto != Long.MIN_VALUE && now - lastGoto < 40L) continue;
			Vec3 prev = botGotoPositions.get(bot.name);
			if (prev != null && prev.distanceToSqr(fallback) < 4.0 && lastGoto != Long.MIN_VALUE && now - lastGoto < 200L) continue;
			ServerLevel level = (ServerLevel) soldier.level();
			Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, soldier.position());
			vars.put("x", CommandRunner.coord(fallback.x));
			vars.put("y", CommandRunner.coord(fallback.y));
			vars.put("z", CommandRunner.coord(fallback.z));
			int result = CommandRunner.run(server, level, soldier.position(), vars, cfg.commands.goToPosition);
			if (result > 0) {
				botGotoPositions.put(bot.name, fallback);
				botGotoLastSentTicks.put(bot.name, now);
				botFollowTargets.put(bot.name, commander.getName().getString());
			}
		}
	}

	/**
	 * Bridge assist (idea): when a bot's active goto route crosses a gap (air
	 * or liquid below the deck level ahead of it), lay inventory blocks as a
	 * deck so VexBot can walk across. Protected portal cells, block entities,
	 * fluids and unbreakable blocks are never touched; placement uses the same
	 * server-side player interaction as portal route assist. Bots in combat,
	 * portal transit, personal tasks or delivery are skipped.
	 */
	private void tickBridgeAssist(MinecraftServer server, long now) {
		if (phase != Phase.ACTIVE) return;
		Config cfg = Config.get();
		if (!cfg.bridgeAssistEnabled || cfg.bridgeMaxBlocksPerBot <= 0) return;
		for (Bot bot : bots) {
			if (bot.failed || !bot.equipped || bot.superDivision == SuperDivision.FLYER) continue;
			if (bot.autoRetreating || bot.personalTask != null || bot.returnToMainTeamPending
				|| !bot.deliveryCargo.isEmpty() || portalTransits.containsKey(bot.name)
				|| botAttackTargets.containsKey(bot.name) || bot.emergencyCombat) {
				continue;
			}
			if (now < bot.bridgeNextTick) continue;
			Vec3 destination = botGotoPositions.get(bot.name);
			if (destination == null) continue;
			ServerPlayer soldier = onlineBot(server, bot);
			if (soldier == null || !(soldier.level() instanceof ServerLevel level)) continue;
			if (!level.hasChunkAt(soldier.blockPosition())) continue;
			Vec3 toDest = new Vec3(destination.x - soldier.getX(), 0.0, destination.z - soldier.getZ());
			if (toDest.lengthSqr() < 4.0) continue;
			Direction forward = Direction.fromYRot((float) Math.toDegrees(Math.atan2(-toDest.x, toDest.z)));
			if (forward == null) continue;
			BlockPos feet = soldier.blockPosition();
			// Scan the next few columns ahead at deck level: a gap is air or
			// liquid where the footing block should be.
			for (int step = 1; step <= 3; step++) {
				BlockPos column = feet.relative(forward, step);
				if (!level.hasChunkAt(column)) break;
				BlockPos footing = column.below();
				if (!level.hasChunkAt(footing)) break;
				BlockState footingState = level.getBlockState(footing);
				boolean gap = footingState.isAir() || footingState.getFluidState().isEmpty() == false;
				if (!gap) {
					// Solid ground ahead at deck level: no bridge needed here.
					if (step == 1 && footingState.isSolid()) break;
					continue;
				}
				// Measure the gap ahead so we never bridge a chasm.
				int gapLength = 0;
				BlockPos probe = column;
				while (gapLength < cfg.bridgeMaxGap + 1) {
					BlockPos p = probe.below();
					if (!level.hasChunkAt(p)) { gapLength = cfg.bridgeMaxGap + 1; break; }
					BlockState s = level.getBlockState(p);
					if (!(s.isAir() || s.getFluidState().isEmpty() == false)) break;
					gapLength++;
					probe = probe.relative(forward);
				}
				if (gapLength > cfg.bridgeMaxGap) break;
				if (bot.bridgeBlocksPlaced >= cfg.bridgeMaxBlocksPerBot) break;
				MineBlockKey key = new MineBlockKey(level.dimension(), new BlockPos(footing.getX(), footing.getY(), footing.getZ()).asLong());
				if (bridgedCells.contains(key)) continue;
				BlockPos support = footing.below();
				if (!level.hasChunkAt(support)) break;
				BlockState supportState = level.getBlockState(support);
				boolean supportGap = supportState.isAir() || supportState.getFluidState().isEmpty() == false;
				// Bridging over liquid/air: place on the side face of the last
				// solid block behind the gap when there is no support below.
				BlockPos facePos = supportGap ? feet.relative(forward, step - 1) : support;
				Direction faceDir = supportGap ? forward.getOpposite() : Direction.UP;
				if (supportGap && !level.hasChunkAt(facePos)) break;
				if (level.getBlockState(facePos).isAir() && !supportGap) break;
				Inventory inventory = soldier.getInventory();
				boolean placed = false;
				for (int slot = 0; slot < inventory.getContainerSize() && !placed; slot++) {
					ItemStack stack = inventory.getItem(slot);
					if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)
						|| !blockItem.getBlock().defaultBlockState().isSolid()) continue;
					ItemStack previous = soldier.getMainHandItem().copy();
					soldier.setItemInHand(InteractionHand.MAIN_HAND, stack);
					try {
						Vec3 hitPos = Vec3.atCenterOf(facePos);
						if (faceDir == Direction.UP) hitPos = hitPos.add(0.0, 0.5, 0.0);
						else if (faceDir == Direction.NORTH) hitPos = hitPos.add(0.0, 0.0, -0.5);
						else if (faceDir == Direction.SOUTH) hitPos = hitPos.add(0.0, 0.0, 0.5);
						else if (faceDir == Direction.WEST) hitPos = hitPos.add(-0.5, 0.0, 0.0);
						else if (faceDir == Direction.EAST) hitPos = hitPos.add(0.5, 0.0, 0.0);
						BlockHitResult hit = new BlockHitResult(hitPos, faceDir, facePos, false);
						var result = soldier.gameMode.useItemOn(soldier, level, stack, InteractionHand.MAIN_HAND, hit);
						if (!(result instanceof net.minecraft.world.InteractionResult.Fail)
							&& !level.getBlockState(footing).isAir()) {
							bridgedCells.add(key);
							bot.bridgeBlocksPlaced++;
							bot.bridgeNextTick = now + 10L;
							placed = true;
							NullCannon.LOG.info("[NULL Cannon] {} bridged gap at {} ({} of {})",
								bot.name, footing, bot.bridgeBlocksPlaced, cfg.bridgeMaxBlocksPerBot);
						}
					} finally {
						soldier.setItemInHand(InteractionHand.MAIN_HAND, previous);
					}
				}
				break;
			}
		}
	}

	private boolean hasNearbyHostileMob(Bot bot, ServerPlayer soldier, long now) {
		if (now >= bot.hostileMobScanAt) {
			// Only hand over movement when a hostile is close enough to be an immediate fight.
			// A distant mob anywhere in the 64-block auto-target radius must not freeze patrol routes.
			AABB scan = soldier.getBoundingBox().inflate(12.0);
			bot.hostileMobNearby = !soldier.level().getEntitiesOfClass(Mob.class, scan,
				mob -> mob.isAlive() && mob instanceof Enemy && mob.distanceToSqr(soldier) <= 144.0).isEmpty();
			bot.hostileMobScanAt = now + 10L;
		}
		return bot.hostileMobNearby;
	}

	/** Formation slots for the active preset; heading follows actual travel and stays fixed while the commander is stopped. */
	private Vec3 formationPosition(ServerPlayer commander, Bot bot, List<Bot> group) {
		Vec3 forward = trackedMoveDirection;
		Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
		if (formationPreset == FormationPreset.CIRCLE) {
			double radius = Math.max(4.0, group.size() * 2.5 / (2.0 * Math.PI));
			return nearestCirclePosition(commander, bot, group, radius);
		}
		if (formationPreset == FormationPreset.COLUMN) {
			int slot = Math.max(0, group.indexOf(bot));
			int columns = group.size() > 6 ? 2 : 1;
			int row = slot / columns;
			int column = slot % columns;
			double lateral = columns == 1 ? 0.0 : (column == 0 ? -1.4 : 1.4);
			return commander.position()
				.add(forward.scale(-(3.0 + row * 2.5)))
				.add(right.scale(lateral));
		}
		if (bot.role == BotRole.COMMANDER) return commander.position().add(forward.scale(-2.75));
		if (bot.role == BotRole.COLONEL) return commander.position().add(forward.scale(-5.0));
		List<Bot> soldiers = group.stream().filter(candidate -> candidate.role == BotRole.SOLDIER).toList();
		int soldierIndex = Math.max(0, soldiers.indexOf(bot));
		int soldierCount = Math.max(1, soldiers.size());
		if (formationPreset == FormationPreset.WEDGE) {
			// Rows of 1, 3, 5, ... behind the commander bot: a widening wedge.
			int remaining = soldierIndex;
			int row = 0;
			int widthInRow = 1;
			while (remaining >= widthInRow) {
				remaining -= widthInRow;
				row++;
				widthInRow += 2;
			}
			int soldiersInRow = Math.min(widthInRow, Math.max(1, soldierCount - (widthInRow * widthInRow - 1) / 4));
			double lateralOffset = (remaining - (soldiersInRow - 1) / 2.0) * 2.25;
			return commander.position()
				.add(forward.scale(-(7.25 + row * 2.25)))
				.add(right.scale(lateralOffset));
		}
		int row = soldierIndex / formationWidth;
		int column = soldierIndex % formationWidth;
		int soldiersInRow = Math.min(formationWidth, Math.max(1, soldierCount - row * formationWidth));
		double lateralOffset = (column - (soldiersInRow - 1) / 2.0) * 2.25;
		return commander.position()
			.add(forward.scale(-(7.25 + row * 2.25)))
			.add(right.scale(lateralOffset));
	}

	/** Whether NULL may hit this player: everyone under "kill"/"destroy everyone", hostiles always. */
	private boolean attacksTarget(ServerPlayer player) {
		if (order == Order.KILL || order == Order.HUNT) {
			return true;
		}
		return hostilePlayers.containsKey(player.getUUID());
	}

	private static boolean hasGeometricLineOfSight(ServerPlayer bot, ServerPlayer target) {
		// Fake players can be one block above/below the standable surface while
		// joining or settling. Test more than the eye-to-eye ray so a harmless
		// floor intersection does not make an otherwise visible player invisible.
		// A pearl can land on the target's block, making the two fake players
		// overlap. A ray starting inside that collider reports a block hit even
		// though there is no obstruction between the combatants.
		double horizontalDistanceSquared = bot.getX() - target.getX();
		horizontalDistanceSquared = horizontalDistanceSquared * horizontalDistanceSquared;
		double dz = bot.getZ() - target.getZ();
		horizontalDistanceSquared += dz * dz;
		if (bot.getBoundingBox().intersects(target.getBoundingBox())
			|| bot.distanceToSqr(target) < 4.0
			|| (horizontalDistanceSquared <= 4.0 && Math.abs(bot.getY() - target.getY()) <= 3.0)) {
			return true;
		}
		Vec3[] from = {
			bot.getEyePosition(),
			bot.position().add(0.0, bot.getBbHeight() * 0.5, 0.0),
			bot.position().add(0.0, 0.15, 0.0)
		};
		Vec3[] to = {
			target.getEyePosition(),
			target.position().add(0.0, target.getBbHeight() * 0.5, 0.0),
			target.position().add(0.0, 0.15, 0.0)
		};
		for (int i = 0; i < from.length; i++) {
			if (bot.level().clip(new ClipContext(from[i], to[i], ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, bot)).getType() == HitResult.Type.MISS) {
				return true;
			}
		}
		return false;
	}

	private void tickControl(MinecraftServer server, long now) {
		Config cfg = Config.get();
		ServerPlayer owner = owner(server);
		if (owner == null) {
			if (cfg.abortIfOwnerOffline) {
				finish(server, "owner left the server", now);
			} else if (cfg.sessionTimeoutTicks > 0 && now - startedAt > cfg.sessionTimeoutTicks) {
				finish(server, "session timeout", now);
			}
			return;
		}
	}

	private void tickCompletion(MinecraftServer server, long now) {
		Config cfg = Config.get();
			if (phase == Phase.SPAWNING) {
				boolean settled = pearls.isEmpty() && spawnQueue.isEmpty()
					&& bots.stream().allMatch(b -> b.failed || (b.joined && b.equipped));
				if (settled) {
					int ok = aliveBots();
					if (ok == 0) {
						enter(Phase.ACTIVE, now);
						finish(server, "no soldier could be spawned", now);
						return;
					}
						applyTeamPlayStyle(server, cfg);
						setTeamAmbientBehavior(server, true);
						enter(Phase.ACTIVE, now);
					message(server, Component.literal(ok + (ok == 1 ? " soldier is" : " soldiers are") + " on the ground.").withStyle(ChatFormatting.DARK_PURPLE));
			}
			return;
		}
		long elapsed = now - phaseSince;
			if (test) {
				if (cfg.testAutoFinishTicks > 0 && elapsed >= cfg.testAutoFinishTicks) {
					finish(server, "test timeout", now);
				}
				return;
			}
			if (cfg.sessionTimeoutTicks > 0 && now - startedAt > cfg.sessionTimeoutTicks) {
				finish(server, "session timeout", now);
			}
		}

		private void applyTeamPlayStyle(MinecraftServer server, Config cfg) {
			for (Bot bot : bots) {
				ServerPlayer player = onlineBot(server, bot);
				if (player == null || bot.failed || !bot.equipped) {
					continue;
				}
				ServerLevel level = (ServerLevel) player.level();
				Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, player.position());
				int result = CommandRunner.run(server, level, player.position(), vars, cfg.commands.teamPlayStyle);
				if (result <= 0) {
					NullCannon.LOG.warn("[NULL Cannon] team playstyle command '{}' returned {}", CommandRunner.apply(cfg.commands.teamPlayStyle, vars), result);
				} else {
					NullCannon.LOG.info("[NULL Cannon] VexBot applied aggressive playstyle to {} soldier(s) in team '{}'", result, cfg.team);
				}
				return;
			}
		}

		private int aliveBots() {
		int n = 0;
		for (Bot bot : bots) {
			if (!bot.failed && bot.joined) {
				n++;
			}
		}
		return n;
	}

	private List<ServerPlayer> aliveTargets(MinecraftServer server) {
		List<ServerPlayer> out = new ArrayList<>();
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (p.getUUID().equals(ownerUuid) || isSessionBot(p) || p.isSpectator() || eliminated.contains(p.getUUID())) {
				continue;
			}
			out.add(p);
		}
		return out;
	}

	public boolean isSessionBot(ServerPlayer player) {
		return isSessionBot((LivingEntity) player);
	}

	private boolean isSessionBot(LivingEntity player) {
		for (Bot bot : bots) {
			if (bot.uuid != null && bot.uuid.equals(player.getUUID())) {
				return true;
			}
			if (bot.name.equalsIgnoreCase(player.getName().getString())) {
				return true;
			}
		}
		return false;
	}

		public boolean canCaptureDeathLoot(ServerPlayer dead) {
			return !test && (phase == Phase.SPAWNING || phase == Phase.ACTIVE)
				&& !dead.getUUID().equals(ownerUuid) && !isSessionBot(dead);
		}

		public double deathLootDistance(ServerPlayer dead, MinecraftServer server) {
			if (!canCaptureDeathLoot(dead)) return Double.MAX_VALUE;
			double closest = Double.MAX_VALUE;
			ServerPlayer leader = owner(server);
			if (leader != null && leader.level() == dead.level()) closest = leader.distanceToSqr(dead);
			for (Bot bot : bots) {
				ServerPlayer soldier = onlineBot(server, bot);
				if (soldier != null && soldier.level() == dead.level()) {
					closest = Math.min(closest, soldier.distanceToSqr(dead));
				}
			}
			return closest;
		}

		/** Called for every death from the server event; only the selected session captures its fresh drops. */
		public void onDeath(ServerPlayer dead, MinecraftServer server, boolean captureLoot) {
			if (dead.getUUID().equals(ownerUuid) || isSessionBot(dead)) {
				return;
			}
			eliminated.add(dead.getUUID());
			if (captureLoot) recordDeathLoot(dead, server);
			NullCannon.LOG.info("[NULL Cannon] target {} was destroyed", dead.getName().getString());
			if (!targetDoneSent) {
				targetDoneSent = true;
				ServerPlayer commander = owner(server);
			if (commander != null) {
				Config cfg = Config.get();
				ServerLevel level = (ServerLevel) commander.level();
				Map<String, String> vars = baseVars(cfg, ownerName, "", level, commander.position());
				int r = CommandRunner.run(server, level, commander.position(), vars, cfg.commands.done);
				NullCannon.LOG.info("[NULL Cannon] sent done to commander after target death ({})", r);
			}
		}
	}

	// ------------------------------------------------------------------ finish

		public void finish(MinecraftServer server, String reason, long now) {
			if (phase == Phase.FINISHING || phase == Phase.DONE) {
				return;
			}
		CivilizationExecutor.cancel(ownerUuid.toString());
			if (phase == Phase.ARMED) {
			cancelArmed(server, reason);
			return;
		}
		stopBoatConvoy(server);
		for (Bot bot : bots) {
			clearPersonalTask(server, bot, null);
		}
		enter(Phase.FINISHING, now);
		finishStep = 0;
		finishNextAt = now;
		NullCannon.LOG.info("[NULL Cannon] session of {} finishing: {}", ownerName, reason);
		message(server, Component.literal("Cleanup started: " + reason + ".").withStyle(ChatFormatting.GRAY));
	}

	private void tickFinish(MinecraftServer server, long now) {
		if (now < finishNextAt) {
			return;
		}
		Config cfg = Config.get();
		switch (finishStep) {
			case 0 -> {
				// 1) empty the inventory and gear of every soldier of this session, delete what dropped
				for (Bot bot : bots) {
					ServerPlayer p = onlineBot(server, bot);
					if (p == null) {
						continue;
					}
					if (p.isUsingItem() && p.getUseItem().is(Items.SHIELD)) p.stopUsingItem();
					ServerLevel level = (ServerLevel) p.level();
					Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, p.position());
					int r = CommandRunner.run(server, level, p.position(), vars, cfg.commands.clear);
					WorldUtil.sweepItems(level, p.position(), cfg.lootSweepRadius);
					NullCannon.LOG.info("[NULL Cannon] cleared soldier {} ({})", bot.name, r);
				}
			}
			case 1 -> {
				// 2) teleport every active soldier to the retreat point, 3) call VexBot's remove command right away
				for (Bot bot : bots) {
					ServerPlayer p = onlineBot(server, bot);
					if (p == null) {
						continue;
					}
					ServerLevel level = (ServerLevel) p.level();
					Map<String, String> vars = retreatVars(cfg, bot.name, level);
					CommandRunner.run(server, level, p.position(), vars, cfg.commands.stopGoTo);
					int r = CommandRunner.run(server, level, p.position(), vars, cfg.commands.teleport);
					NullCannon.LOG.info("[NULL Cannon] teleported soldier {} ({})", bot.name, r);
				}
				boolean anySoldierLeft = false;
				for (Bot bot : bots) {
					ServerPlayer p = onlineBot(server, bot);
					if (p == null) {
						continue;
					}
					ServerLevel level = (ServerLevel) p.level();
					Map<String, String> vars = retreatVars(cfg, bot.name, level);
					int r = CommandRunner.run(server, level, p.position(), vars, cfg.commands.remove);
					NullCannon.LOG.info("[NULL Cannon] removed soldier {} ({})", bot.name, r);
						if (r > 0) {
							ServerPlayer leader = owner(server);
							if (leader != null) {
								leader.sendSystemMessage(Component.translatable("multiplayer.player.left", Component.literal(bot.name)).withStyle(ChatFormatting.YELLOW));
							}
							anySoldierLeft = true;
						}
				}
				if (anySoldierLeft) {
					commanderMessage(server, "Вся армия NULL покинула игру.");
				}
			}
			case 2 -> {
				// 4) wipe tracked pearls, stray drops and the whole session state
				for (Pearl pearl : pearls) {
					if (!pearl.entity.isRemoved()) {
						pearl.entity.discard();
					}
				}
				pearls.clear();
				spawnQueue.clear();
				ServerLevel retreatLevel = retreatLevel(server, cfg);
				if (retreatLevel != null) {
					WorldUtil.sweepItems(retreatLevel, new Vec3(cfg.retreat.x, cfg.retreat.y, cfg.retreat.z), cfg.lootSweepRadius);
				}
				// restore the VexBot globals that the setup changed (see "teardown" in config/nullcannon.json)
				if (!test) {
					ServerLevel anyLevel = retreatLevel != null ? retreatLevel : server.overworld();
					Vec3 at = new Vec3(0.0, 0.0, 0.0);
					Map<String, String> vars = baseVars(cfg, ownerName, "", anyLevel, at);
					for (String template : cfg.commands.teardown) {
						int r = CommandRunner.run(server, anyLevel, at, vars, template);
						NullCannon.LOG.info("[NULL Cannon] teardown '{}' ({})", CommandRunner.apply(template, vars), r);
					}
				}
				bots.clear();
				eliminated.clear();
				targetedPlayers.clear();
				hostilePlayers.clear();
				botAttackTargets.clear();
				botFollowTargets.clear();
			}
			case 3 -> {
				// 5) strictly the last step: the owner tells himself "done"
				ServerPlayer owner = owner(server);
				if (owner != null) {
					ServerLevel level = (ServerLevel) owner.level();
					Map<String, String> vars = baseVars(cfg, ownerName, "", level, owner.position());
					int r = CommandRunner.run(server, level, owner.position(), vars, cfg.commands.done);
					NullCannon.LOG.info("[NULL Cannon] session of {} closed with done ({})", ownerName, r);
				}
				phase = Phase.DONE;
				CannonManager.remove(this);
				return;
			}
			default -> {
				return;
			}
		}
		finishStep++;
		finishNextAt = now + 1L;
	}

	/** Called when the server stops: drops tracked pearls and best-effort restores isolated miners. */
	public void shutdown() {
		for (Bot bot : bots) {
			PersonalTask task = bot.personalTask;
			if (task != null && task.order == PersonalOrder.MINE) {
				stopTeamMine(task.mineTeam);
			}
			if (bot.returnToMainTeamPending || (task != null && task.order == PersonalOrder.MINE)) {
				if (!assignBotTeam(Config.get().team, bot.name)) {
					NullCannon.LOG.warn("[NULL Cannon] could not restore {} to main team '{}' during shutdown", bot.name, Config.get().team);
				}
			}
			bot.personalTask = null;
		}
		for (Pearl pearl : pearls) {
			if (!pearl.entity.isRemoved()) {
				pearl.entity.discard();
			}
		}
		pearls.clear();
		spawnQueue.clear();
		phase = Phase.DONE;
	}

	// ------------------------------------------------------------------ helpers

	private ServerPlayer owner(MinecraftServer server) {
		return server.getPlayerList().getPlayer(ownerUuid);
	}

	private ServerPlayer onlineBot(MinecraftServer server, Bot bot) {
		return bot.failed ? null : server.getPlayerList().getPlayerByName(bot.name);
	}

	private ServerLevel retreatLevel(MinecraftServer server, Config cfg) {
		try {
			return server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(cfg.retreat.dimension)));
		} catch (Throwable t) {
			return null;
		}
	}

	private boolean hasMarked(ServerPlayer player, String kind) {
		Inventory inv = player.getInventory();
		return inv.contains(stack -> NullItems.matchesSession(stack, kind, sessionId));
	}

	private void consumeRod(ServerPlayer player) {
		Inventory inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack stack = inv.getItem(i);
			if (NullItems.matchesSession(stack, NullItems.KIND_ROD, sessionId)) {
				inv.removeItem(i, 1);
				return;
			}
		}
	}

	private Map<String, String> baseVars(Config cfg, String owner, String name, ServerLevel level, Vec3 pos) {
		Map<String, String> vars = new HashMap<>();
		vars.put("owner", owner);
		vars.put("team", cfg.team);
		vars.put("name", name);
		vars.put("x", CommandRunner.coord(pos.x));
		vars.put("y", CommandRunner.coord(pos.y));
		vars.put("z", CommandRunner.coord(pos.z));
		vars.put("dim", level.dimension().identifier().toString());
		return vars;
	}

	private Map<String, String> retreatVars(Config cfg, String name, ServerLevel level) {
		Map<String, String> vars = new HashMap<>();
		vars.put("owner", ownerName);
		vars.put("team", cfg.team);
		vars.put("name", name);
		vars.put("x", CommandRunner.coord(cfg.retreat.x));
		vars.put("y", CommandRunner.coord(cfg.retreat.y));
		vars.put("z", CommandRunner.coord(cfg.retreat.z));
		vars.put("dim", level.dimension().identifier().toString());
		return vars;
	}

	private void message(MinecraftServer server, Component text) {
		ServerPlayer owner = owner(server);
		if (owner != null) {
			owner.sendSystemMessage(Component.literal(PREFIX).withStyle(ChatFormatting.DARK_PURPLE).append(text));
		}
	}

	public void setOwnerName(String name) {
		if (name != null && !name.isBlank()) {
			ownerName = name;
		}
	}
}
