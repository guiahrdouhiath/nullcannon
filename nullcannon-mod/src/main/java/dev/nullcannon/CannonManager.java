package dev.nullcannon;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Holds every live {@link CannonSession}, one per operator. */
public final class CannonManager {
	private static final Map<UUID, CannonSession> SESSIONS = new ConcurrentHashMap<>();
	private static final Map<MinecraftServer, Integer> LAST_VEXBOT_COUNTS = new WeakHashMap<>();

	private CannonManager() {
	}

	public static void put(CannonSession session) {
		SESSIONS.put(session.ownerUuid(), session);
	}

	public static CannonSession get(UUID owner) {
		return SESSIONS.get(owner);
	}

	public static void remove(CannonSession session) {
		SESSIONS.remove(session.ownerUuid(), session);
	}

	public static Collection<CannonSession> all() {
		return SESSIONS.values();
	}

	public static int size() {
		return SESSIONS.size();
	}

	/** Ticks every session. Called from the server end-tick event, on the server thread. */
	public static void tick(MinecraftServer server) {
		if (SESSIONS.isEmpty()) {
			return;
		}
		for (CannonSession session : new ArrayList<>(SESSIONS.values())) {
			session.tick(server);
		}
	}

	/** Invalidates the cached server-list ping when VexBot fake players join or leave. */
	public static void refreshServerListStatus(MinecraftServer server) {
		int botCount = 0;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			for (Class<?> type = player.getClass(); type != null; type = type.getSuperclass()) {
				if (type.getName().equals("vexbot.fakeplayer.bot.BotPlayer")) {
					botCount++;
					break;
				}
			}
		}
		Integer previous = LAST_VEXBOT_COUNTS.put(server, botCount);
		if (previous == null || previous != botCount) {
			server.invalidateStatus();
			NullCannon.LOG.debug("[NULL Cannon] refreshed server-list status for {} VexBot player(s)", botCount);
		}
	}

	public static void onDeath(ServerPlayer dead, MinecraftServer server) {
		if (SESSIONS.isEmpty()) {
			return;
		}
		List<CannonSession> sessions = List.copyOf(SESSIONS.values());
		CannonSession lootReceiver = null;
		double closest = Double.MAX_VALUE;
		for (CannonSession session : sessions) {
			if (!session.canCaptureDeathLoot(dead)) continue;
			double distance = session.deathLootDistance(dead, server);
			if (distance < closest) {
				closest = distance;
				lootReceiver = session;
			}
		}
		if (lootReceiver == null) {
			lootReceiver = sessions.stream().filter(session -> session.canCaptureDeathLoot(dead)).findFirst().orElse(null);
		}
		for (CannonSession session : sessions) {
			session.onDeath(dead, server, session == lootReceiver);
		}
	}

	/** Ends only the session whose marked control totem was actually consumed by vanilla death protection. */
	public static void onMarkedControlTotemUsed(ItemStack consumedStack, LivingEntity user) {
		if (consumedStack.isEmpty() || !consumedStack.is(Items.TOTEM_OF_UNDYING)) return;
		if (!(user.level() instanceof ServerLevel level)) return;
		MinecraftServer server = level.getServer();
		if (server == null) return;
		for (CannonSession session : List.copyOf(SESSIONS.values())) {
			if (NullItems.matches(consumedStack, NullItems.KIND_TOTEM, session.ownerUuid())) {
				session.finish(server, "marked control totem activated", server.getTickCount());
				return;
			}
		}
	}

	public static boolean handleCommanderChat(MinecraftServer server, ServerPlayer sender, String message) {
		boolean operator = server.getPlayerList().isOp(sender.nameAndId());
		if (!operator && !CannonSession.isOwnerSelfCommand(message)) {
			return false;
		}
		boolean handled = false;
		boolean own = false;
		for (CannonSession session : List.copyOf(SESSIONS.values())) {
			if (session.ownerUuid().equals(sender.getUUID())) {
				own = true;
				CannonSession.Phase phase = session.phase();
				if (phase != CannonSession.Phase.DONE && phase != CannonSession.Phase.FINISHING) {
					handled |= session.handleCommanderCommand(server, message);
				}
			}
		}
		NullCannon.LOG.info("[NULL Cannon] chat order from {}: '{}' (handled={})", sender.getName().getString(), message, handled);
		if (!handled) {
			String reason = own
				? "The army is busy with the cleanup. Wait for 'done'."
				: "No active NULL army of yours. Run /nullcannon first, then cast the rod.";
			sender.sendSystemMessage(net.minecraft.network.chat.Component.literal("[NULL] ").withStyle(net.minecraft.ChatFormatting.DARK_PURPLE)
				.append(net.minecraft.network.chat.Component.literal(reason + " Commands: null kill \"nick\", null guard \"nick\", null follow \"nick\", null stop, null neutral, null thanks.").withStyle(net.minecraft.ChatFormatting.GRAY)));
		}
		return handled;
	}

	/** Routes an addressed /nullsay request only to the OP's own active army. */
	public static int handleNullSay(net.minecraft.commands.CommandSourceStack source, String botName, String request) {
		ServerPlayer sender = source.getPlayer();
		if (sender == null) {
			source.sendFailure(net.minecraft.network.chat.Component.literal("Only an online operator can address a NULL soldier."));
			return 0;
		}
		MinecraftServer server = source.getServer();
		if (!server.getPlayerList().isOp(sender.nameAndId())) {
			source.sendFailure(net.minecraft.network.chat.Component.literal("Only an operator can use /nullsay."));
			return 0;
		}
		CannonSession session = SESSIONS.get(sender.getUUID());
		if (session == null || session.phase() != CannonSession.Phase.ACTIVE) {
			sender.sendSystemMessage(net.minecraft.network.chat.Component.literal("[NULL] No active army of yours. Use /nullcannon first."));
			return 0;
		}
		return session.handleNullSay(server, botName, request) ? 1 : 0;
	}

	public static void onDamage(LivingEntity victim, DamageSource source) {
		if (SESSIONS.isEmpty()) {
			return;
		}
		for (CannonSession session : List.copyOf(SESSIONS.values())) {
			session.onDamage(victim, source);
		}
	}

	public static void shutdown() {
		for (CannonSession session : List.copyOf(SESSIONS.values())) {
			session.shutdown();
		}
		SESSIONS.clear();
	}
}
