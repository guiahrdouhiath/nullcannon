package dev.nullcannon;

import net.minecraft.world.phys.Vec3;

/** Pure loot/courier timing policy; records, cargo and item transfer remain session-owned. */
final class DeathLootPolicy {
	private DeathLootPolicy() {
	}

	static boolean expired(long now, long deathTick, long ttlTicks) {
		return now - deathTick > ttlTicks;
	}

	static boolean arrivedAtLeader(double distanceSquared) {
		return distanceSquared <= 6.25;
	}

	static boolean shouldRefreshRoute(Vec3 lastLeaderPosition, Vec3 leaderPosition,
		long lastCommandTick, long now, long commandInterval) {
		return lastLeaderPosition == null
			|| lastLeaderPosition.distanceToSqr(leaderPosition) >= 4.0
			|| now - lastCommandTick >= commandInterval;
	}
}
