package dev.nullcannon;

import net.minecraft.world.phys.Vec3;

/** Pure movement decisions; server commands and per-bot state remain in CannonSession. */
final class MovementController {
	private MovementController() {
	}

	static boolean shouldSprint(double distance, boolean hasGoal, boolean specialMovement,
		boolean terrainAllowsSprint) {
		MovementPolicy.Mode mode = MovementPolicy.decide(distance, hasGoal, true,
			terrainAllowsSprint, specialMovement);
		return mode == MovementPolicy.Mode.RUN;
	}

	static Vec3 stuckNudge(Vec3 position, Vec3 destination, int streak) {
		Vec3 toDest = new Vec3(destination.x - position.x, 0.0, destination.z - position.z);
		Vec3 side = toDest.lengthSqr() < 1.0E-4
			? new Vec3(1.0, 0.0, 0.0)
			: new Vec3(-toDest.z, 0.0, toDest.x).normalize();
		double sign = (streak % 2 == 0) ? 1.0 : -1.0;
		return position.add(side.scale(3.0 * sign)).add(0.0, 1.0, 0.0);
	}
}
