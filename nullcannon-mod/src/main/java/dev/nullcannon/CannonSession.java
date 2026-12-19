package dev.nullcannon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * One orbital drop owned by one operator. Strict phases:
 * <pre>
 * ARMED     rod handed out, waiting for the bobber cast/reel
 * DROPPING  ender pearls are falling, every landing queues one VexBot soldier
 * SPAWNING  soldiers are joining the server one by one and getting gear
 * ACTIVE    soldiers hunt; session ends when every target is gone (or on stop/timeout)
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
	private static final int MAX_SPAWN_FAILURES = 30;
	private static final int MIN_TEST_TIMEOUT_TICKS = 1200;

	private final UUID ownerUuid;
	private String ownerName;
	private final boolean test;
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
		private final Set<UUID> eliminated = new HashSet<>();
		private final Set<String> targetedPlayers = new HashSet<>();
		/** Players who hit the commander or a NULL soldier first; they lose their neutral status. */
		private final Map<UUID, String> hostilePlayers = new java.util.LinkedHashMap<>();
		private final Map<String, String> botAttackTargets = new HashMap<>();
		private final Map<String, String> botFollowTargets = new HashMap<>();
		private int spawnFailures;
	private long lastTargetSyncTick = Long.MIN_VALUE;
	private Order order;
	private String orderTarget;
	private int formationWidth = 5;
			private UUID orderTargetUuid;
			private boolean targetDoneSent;

	private enum Order {
		/** Neutral: players are ignored until they attack the commander or a soldier. */
		NEUTRAL,
		/** Hunt every eligible player (null "destroy everyone"). */
		HUNT,
			GUARD, KILL, FOLLOW, FORMATION, APPROACH, RETREAT, HOLD
	}

	// FINISHING
	private int finishStep;
	private long finishNextAt;

	public CannonSession(UUID ownerUuid, String ownerName, boolean test, long now) {
		this.ownerUuid = ownerUuid;
		this.ownerName = ownerName;
		this.test = test;
		this.startedAt = now;
		this.phaseSince = now;
		this.order = Config.get().neutralUntilAttacked ? Order.NEUTRAL : Order.HUNT;
	}

	public UUID ownerUuid() {
		return ownerUuid;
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

	public int soldierCount() {
		return bots.size();
	}

	// ------------------------------------------------------------------ tick

	public void tick(MinecraftServer server) {
		long now = server.getTickCount();
		try {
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
					tickTargeting(server, now);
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
		if (!hasMarked(owner, NullItems.KIND_TOTEM)) {
			cancelArmed(server, "control totem lost");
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
		int n = test ? cfg.testPearlCount : cfg.pearlCount;
		message(server, Component.literal("Orbital drop launched: " + n + (n == 1 ? " pearl." : " pearls.")).withStyle(ChatFormatting.DARK_PURPLE));
		NullCannon.LOG.info("[NULL Cannon] {} fired at {} ({}, {}) with {} pearls", ownerName, level.dimension().identifier(), hookPos.x, hookPos.z, n);
	}

	private void launchPearls(ServerLevel level, ServerPlayer owner, Vec3 center) {
		Config cfg = Config.get();
		int n = test ? cfg.testPearlCount : cfg.pearlCount;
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
		for (int attempt = 0; attempt < 3; attempt++) {
			String name = NullNames.generate(server, cfg, used);
			if (name == null) {
				NullCannon.LOG.warn("[NULL Cannon] documented NULL name pool is exhausted; no random fallback will be used");
				return false;
			}
			Map<String, String> vars = baseVars(cfg, ownerName, name, landing.level, landing.pos);
			int result = CommandRunner.run(server, landing.level, landing.pos, vars, cfg.commands.spawn);
			if (result > 0) {
				bots.add(new Bot(name, now + cfg.botJoinTimeoutTicks));
				NullCannon.LOG.info("[NULL Cannon] soldier {} spawned at {} {} {}", name, landing.pos.x, landing.pos.y, landing.pos.z);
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
		for (String template : cfg.commands.effects) {
			int r = CommandRunner.run(server, level, player.position(), vars, template);
			if (r < 0) {
				NullCannon.LOG.warn("[NULL Cannon] effect '{}' failed ({})", CommandRunner.apply(template, vars), r);
			}
			}
			bot.equipped = true;
			NullCannon.LOG.info("[NULL Cannon] soldier {} is ready: team '{}', netherite sword, totem, 128 cobblestone blocks and buffs", bot.name, cfg.team);
	}

	public boolean handleCommanderCommand(MinecraftServer server, String raw) {
		java.util.List<String> tokens = CommanderChat.tokenize(stripQuotes(raw.strip()));
		if (tokens.isEmpty()) return false;
		String verb = tokens.get(0).toLowerCase(java.util.Locale.ROOT);
		String joined = CommanderChat.joinLower(tokens, 0);

		if (joined.equals("спасибо") || joined.equals("спс") || joined.equals("thanks") || joined.equals("thank you") || joined.equals("thx")) {
			server.getPlayerList().broadcastSystemMessage(Component.literal("[NULL] Commander dismissed the army."), false);
			finish(server, "commander thanks", server.getTickCount());
			return true;
		}
		if (verb.equals("строй") || verb.equals("стройся") || verb.equals("шеренга") || verb.equals("шеренгой")
			|| verb.equals("ряд") || verb.equals("ряды") || verb.equals("formation") || verb.equals("ranks") || verb.equals("line")) {
			int widthIndex = tokens.size() > 1 && tokens.get(1).equalsIgnoreCase("по") ? 2 : 1;
			if (tokens.size() != widthIndex + 1) {
				commanderMessage(server, "Use: null ranks <1-25> / нулл шеренга <число>.");
				return true;
			}
			int width;
			try {
				width = Integer.parseInt(tokens.get(widthIndex));
			} catch (NumberFormatException e) {
				commanderMessage(server, "Formation width must be a whole number from 1 to 25.");
				return true;
			}
			if (width < 1 || width > 25) {
				commanderMessage(server, "Formation width must be from 1 to 25 soldiers per row.");
				return true;
			}
			ServerPlayer commander = owner(server);
			if (commander == null) return false;
			formationWidth = width;
			switchTo(server, Order.FORMATION, commander);
			commanderMessage(server, "Order accepted: formation. NULL will follow you with " + width + " soldiers per row. Use 'null stop' to cancel.");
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
			commanderMessage(server, "Order accepted: neutral. NULL ignores players until one attacks the army or you.");
			return true;
		}
		if (joined.equals("никого не трогать") || joined.equals("никого") || joined.equals("стойте смирно") || joined.equals("стойте")
			|| joined.equals("стой") || joined.equals("hold position") || joined.equals("hold") || joined.equals("ignore everyone")) {
			switchTo(server, Order.HOLD, null);
			commanderMessage(server, "Order accepted: hold position. Players are ignored.");
			return true;
		}
		if (joined.equals("уничтожьте всех") || joined.equals("убейте всех") || joined.equals("атакуйте всех") || joined.equals("всех")
			|| joined.equals("destroy everyone") || joined.equals("kill everyone") || joined.equals("attack everyone") || joined.equals("kill all")) {
			switchTo(server, Order.HUNT, null);
			commanderMessage(server, "Order accepted: destroy everyone.");
			return true;
		}
		if (joined.equals("следуйте за мной") || joined.equals("следуй за мной") || joined.equals("за мной")
			|| joined.equals("follow me") || joined.equals("follow")) {
			ServerPlayer commander = owner(server);
			if (commander == null) return false;
			switchTo(server, Order.FOLLOW, commander);
			commanderMessage(server, "Order accepted: follow me.");
			return true;
		}
		if (joined.equals("помощь") || joined.equals("команды") || joined.equals("help") || joined.equals("commands")) {
			sendHelp(server);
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
		ServerPlayer target = server.getPlayerList().getPlayerByName(targetName);
		if (target == null) {
			commanderMessage(server, "Player '" + targetName + "' is not online.");
			return true;
		}
		if (target.getUUID().equals(ownerUuid)) {
			if (next == Order.FOLLOW) {
				switchTo(server, Order.FOLLOW, target);
				commanderMessage(server, "Order accepted: follow me.");
			} else {
				commanderMessage(server, "NULL never targets its own commander.");
			}
			return true;
		}
		switchTo(server, next, target);
		if (next == Order.APPROACH) {
			teleportCircle(server, target);
		}
		commanderMessage(server, "Order accepted: " + orderName(next) + " " + target.getName().getString() + ".");
		return true;
	}

	private static String orderName(Order order) {
		return switch (order) {
			case GUARD -> "guard";
			case KILL -> "kill";
			case APPROACH -> "to";
			case RETREAT -> "from";
				case FOLLOW -> "follow";
				case FORMATION -> "formation";
				case NEUTRAL -> "neutral";
			case HUNT -> "destroy everyone";
			case HOLD -> "hold position";
		};
	}

	/** Switches the order, drops stale targets and re-synchronises the VexBot target list on the next tick. */
	private void switchTo(MinecraftServer server, Order next, ServerPlayer target) {
		order = next;
		orderTarget = target == null ? null : target.getName().getString();
		orderTargetUuid = target == null ? null : target.getUUID();
		if (next == Order.HOLD || next == Order.NEUTRAL || next == Order.FORMATION) {
			stopAll(server);
		}
		lastTargetSyncTick = Long.MIN_VALUE;
		NullCannon.LOG.info("[NULL Cannon] {} : order {} (target {})", ownerName, next, orderTarget);
	}

	private void unknownCommand(MinecraftServer server, String command) {
		commanderMessage(server, "Unknown order: " + command + ".");
		sendHelp(server);
	}

	private void sendHelp(MinecraftServer server) {
		String[] lines = {
			"Orders (without slash):",
			"  null kill \"nick\" / нулл убейте «ник»",
			"  null guard \"nick\" / нулл охраняйте «ник»",
			"  null follow \"nick\" / нулл следуйте «ник»",
			"  null ranks <1-25> / нулл шеренга <число> - follow you in rows; null stop cancels",
			"  null to \"nick\" / нулл к «ник», null from \"nick\" / нулл от «ник»",
			"  null stop / нулл стоп - stop following and hold position",
			"  null neutral / нулл нейтрально - ignore players until attacked",
			"  null destroy everyone / нулл уничтожьте всех",
			"  null hold position / нулл стойте смирно",
			"  null thanks / нулл спасибо - withdraw the army"
		};
		for (String line : lines) {
			commanderMessage(server, line);
		}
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
		if (attacker.getUUID().equals(ownerUuid) || isSessionBot(attacker) || attacker.isSpectator()) return;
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
		Config cfg = Config.get();
		for (Bot bot : bots) {
			ServerPlayer p = onlineBot(server, bot);
			if (p == null) continue;
			ServerLevel level = (ServerLevel) p.level();
			Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, p.position());
			CommandRunner.run(server, level, p.position(), vars, cfg.commands.stopGoTo);
			CommandRunner.run(server, level, p.position(), vars, cfg.commands.stopAttack);
		}
	}

	private void teleportCircle(MinecraftServer server, ServerPlayer center) {
		Config cfg = Config.get();
		int index = 0;
		for (Bot bot : bots) {
			ServerPlayer p = onlineBot(server, bot);
			if (p == null) continue;
			double angle = 2.0 * Math.PI * index++ / Math.max(1, bots.size());
			Vec3 pos = center.position().add(Math.cos(angle) * cfg.ringRadius, 0.0, Math.sin(angle) * cfg.ringRadius);
			ServerLevel level = (ServerLevel) p.level();
			Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, pos);
			CommandRunner.run(server, level, p.position(), vars, cfg.commands.teleport);
		}
	}

	// ------------------------------------------------------------------ control totem / completion

	private void tickTargeting(MinecraftServer server, long now) {
		// VexBot has no command-level visibility/loaded-chunk filter. Keep its
		// specific target list synchronized with the server's actual player view.
		if (lastTargetSyncTick != Long.MIN_VALUE && now - lastTargetSyncTick < 10L) {
			return;
		}
		lastTargetSyncTick = now;

		Config cfg = Config.get();
		ServerPlayer commandSource = null;
		Set<String> eligible = new HashSet<>();
		for (Bot bot : bots) {
			ServerPlayer botPlayer = onlineBot(server, bot);
			if (botPlayer == null || bot.failed || !bot.equipped) {
				continue;
			}
			if (commandSource == null) {
				commandSource = botPlayer;
			}
			for (ServerPlayer target : server.getPlayerList().getPlayers()) {
				if (isEligibleTarget(target, botPlayer, cfg) && mayTarget(target)) {
					eligible.add(target.getName().getString());
				}
			}
		}
		if (commandSource == null) {
			return;
		}

		ServerLevel level = (ServerLevel) commandSource.level();
		Map<String, ServerPlayer> desiredByBot = new HashMap<>();
		for (Bot bot : bots) {
			ServerPlayer botPlayer = onlineBot(server, bot);
			if (botPlayer == null || bot.failed || !bot.equipped) {
				continue;
			}
			ServerPlayer selected = null;
			double bestDistance = Double.MAX_VALUE;
				for (ServerPlayer target : server.getPlayerList().getPlayers()) {
					boolean followOwner = (order == Order.FOLLOW || order == Order.FORMATION) && target.getUUID().equals(ownerUuid)
						&& target.level() == botPlayer.level() && botPlayer.level().hasChunkAt(target.blockPosition());
					if ((!isEligibleTarget(target, botPlayer, cfg) && !followOwner) || !mayTarget(target)) {
						continue;
					}
				double distance = botPlayer.distanceToSqr(target);
				if (distance < bestDistance) {
					bestDistance = distance;
					selected = target;
				}
			}
			if (selected != null) {
				desiredByBot.put(bot.name, selected);
			}
		}
				for (Bot bot : bots) {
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
				}
					if (newTarget != null) {
						Map<String, String> vars = baseVars(cfg, ownerName, bot.name, level, commandSource.position());
						vars.put("target", newTarget);
						double destinationX = selectedTarget.getX();
						double destinationY = selectedTarget.getY();
						double destinationZ = selectedTarget.getZ();
						if (order == Order.FORMATION && selectedTarget.getUUID().equals(ownerUuid)) {
							Vec3 slot = formationPosition(selectedTarget, bot);
							destinationX = slot.x;
							destinationY = slot.y;
							destinationZ = slot.z;
						}
						if (order == Order.RETREAT && !attack) {
							ServerPlayer botPlayer = onlineBot(server, bot);
							if (botPlayer != null) {
								double dx = botPlayer.getX() - selectedTarget.getX();
								double dz = botPlayer.getZ() - selectedTarget.getZ();
								if (dx * dx + dz * dz < 0.0001) dx = 1.0;
								double length = Math.sqrt(dx * dx + dz * dz);
								destinationX = botPlayer.getX() + dx / length * 16.0;
								destinationY = botPlayer.getY();
								destinationZ = botPlayer.getZ() + dz / length * 16.0;
							}
						}
						vars.put("x", CommandRunner.coord(destinationX));
						vars.put("y", CommandRunner.coord(destinationY));
						vars.put("z", CommandRunner.coord(destinationZ));
						int moveResult = CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.goToPosition);
					if (moveResult > 0) {
						botFollowTargets.put(bot.name, newTarget);
						} else {
							NullCannon.LOG.warn("[NULL Cannon] goto position for {} -> {} returned {}", bot.name, newTarget, moveResult);
						}
							// VexBot may accept an attack command during fake-player warmup
							// without starting combat. Re-send it on every sync tick while
							// the target remains selected instead of issuing it only once.
								int attackResult = attack ? CommandRunner.run(server, level, commandSource.position(), vars, cfg.commands.attack) : 1;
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

	/** A visible, loaded, still-eligible player (owner, soldiers, spectators and dead players never qualify). */
	private boolean isEligibleTarget(ServerPlayer target, ServerPlayer botPlayer, Config cfg) {
		double range = cfg.targetVisibilityRange;
		return !target.getUUID().equals(ownerUuid) && !isSessionBot(target) && !target.isSpectator()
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
			case KILL, GUARD, FOLLOW, APPROACH, RETREAT ->
				hostile || (orderTargetUuid != null && orderTargetUuid.equals(player.getUUID()));
		};
	}

	/** Calculates a centered row slot behind the commander, with rows oriented to their look direction. */
	private Vec3 formationPosition(ServerPlayer commander, Bot bot) {
		int index = bots.indexOf(bot);
		if (index < 0) index = 0;
		int row = index / formationWidth;
		int column = index % formationWidth;
		int soldiersInRow = Math.min(formationWidth, bots.size() - row * formationWidth);
		double lateralOffset = (column - (soldiersInRow - 1) / 2.0) * 2.25;
		Vec3 forward = new Vec3(commander.getLookAngle().x, 0.0, commander.getLookAngle().z);
		if (forward.lengthSqr() < 1.0E-6) {
			forward = new Vec3(0.0, 0.0, 1.0);
		} else {
			forward = forward.normalize();
		}
		Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
		return commander.position()
			.add(forward.scale(-(3.0 + row * 2.25)))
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
			} else if (now - startedAt > cfg.sessionTimeoutTicks) {
				finish(server, "session timeout", now);
			}
			return;
		}
		if (!hasMarked(owner, NullItems.KIND_TOTEM)) {
			message(server, Component.literal("Control totem lost - emergency cleanup.").withStyle(ChatFormatting.RED));
			finish(server, "control totem lost", now);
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
					enter(Phase.ACTIVE, now);
					message(server, Component.literal(ok + (ok == 1 ? " soldier is" : " soldiers are") + " on the ground.").withStyle(ChatFormatting.DARK_PURPLE));
			}
			return;
		}
		long elapsed = now - phaseSince;
			if (test) {
				if (elapsed >= Math.max(cfg.testAutoFinishTicks, MIN_TEST_TIMEOUT_TICKS)) {
					finish(server, "test timeout", now);
				}
				return;
			}
			if (now - startedAt > cfg.sessionTimeoutTicks) {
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

	/** Called for every death from the server event; only real players other than the owner count as targets. */
	public void onDeath(ServerPlayer dead) {
		if (dead.getUUID().equals(ownerUuid) || isSessionBot(dead)) {
			return;
		}
		eliminated.add(dead.getUUID());
		NullCannon.LOG.info("[NULL Cannon] target {} was destroyed", dead.getName().getString());
		if (!targetDoneSent) {
			targetDoneSent = true;
			MinecraftServer server = dead.level().getServer();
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
		if (phase == Phase.ARMED) {
			cancelArmed(server, reason);
			return;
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
						server.getPlayerList().broadcastSystemMessage(
							Component.translatable("multiplayer.player.left", Component.literal(bot.name)).withStyle(ChatFormatting.YELLOW), false);
						anySoldierLeft = true;
					}
				}
				if (anySoldierLeft) {
					server.getPlayerList().broadcastSystemMessage(Component.literal("[NULL] Вся армия NULL покинула игру."), false);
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

	/** Called when the server stops: drops tracked pearls and forgets the session without running bot commands. */
	public void shutdown() {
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
		return inv.contains(stack -> NullItems.matches(stack, kind, ownerUuid));
	}

	private void consumeRod(ServerPlayer player) {
		Inventory inv = player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack stack = inv.getItem(i);
			if (NullItems.matches(stack, NullItems.KIND_ROD, ownerUuid)) {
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

	// ------------------------------------------------------------------ data

	private static final class Pearl {
		final Entity entity;
		final ServerLevel level;
		Vec3 last;
		int age;

		Pearl(Entity entity, ServerLevel level, Vec3 last) {
			this.entity = entity;
			this.level = level;
			this.last = last;
		}
	}

	private record Landing(ServerLevel level, Vec3 pos) {
	}

	private static final class Bot {
		final String name;
		UUID uuid;
		boolean joined;
		boolean equipped;
		boolean failed;
		long joinDeadline;
		long equipAt;

		Bot(String name, long joinDeadline) {
			this.name = name;
			this.joinDeadline = joinDeadline;
		}
	}
}
