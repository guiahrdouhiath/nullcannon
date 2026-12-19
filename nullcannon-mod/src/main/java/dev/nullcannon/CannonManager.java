package dev.nullcannon;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** Holds every live {@link CannonSession}, one per operator. */
public final class CannonManager {
	private static final Map<UUID, CannonSession> SESSIONS = new ConcurrentHashMap<>();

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

	public static void onDeath(ServerPlayer dead) {
		if (SESSIONS.isEmpty()) {
			return;
		}
		for (CannonSession session : List.copyOf(SESSIONS.values())) {
			session.onDeath(dead);
		}
	}

	public static boolean handleCommanderChat(MinecraftServer server, ServerPlayer sender, String message) {
		if (!server.getPlayerList().isOp(sender.nameAndId())) {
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
