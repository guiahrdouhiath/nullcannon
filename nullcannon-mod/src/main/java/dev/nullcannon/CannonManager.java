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
		for (CannonSession session : List.copyOf(SESSIONS.values())) {
			if (session.ownerUuid().equals(sender.getUUID())) {
				handled |= session.handleCommanderCommand(server, message);
			}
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
