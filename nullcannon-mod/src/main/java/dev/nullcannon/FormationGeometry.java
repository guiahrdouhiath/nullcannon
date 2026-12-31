package dev.nullcannon;

import net.minecraft.world.phys.Vec3;

/**
 * Pure geometry used by session formations. It deliberately owns no bots,
 * world state, commands, or mutable CannonSession bookkeeping.
 */
public final class FormationGeometry {
	private FormationGeometry() {
	}

	public static Vec3 circlePosition(Vec3 center, int index, int count, double radius) {
		int safeIndex = Math.max(0, index);
		int safeCount = Math.max(1, count);
		double angle = -Math.PI / 2.0 + 2.0 * Math.PI * safeIndex / safeCount;
		return center.add(Math.cos(angle) * radius, 0.0, Math.sin(angle) * radius);
	}

	public static Vec3 turnHeadingToward(Vec3 current, Vec3 desired, double maxTurnRadians) {
		double from = Math.atan2(current.z, current.x);
		double to = Math.atan2(desired.z, desired.x);
		double delta = Math.atan2(Math.sin(to - from), Math.cos(to - from));
		double step = Math.max(-maxTurnRadians, Math.min(maxTurnRadians, delta));
		double angle = from + step;
		return new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
	}

	public static Vec3 horizontalUnit(Vec3 vector, Vec3 fallback) {
		Vec3 horizontal = new Vec3(vector.x, 0.0, vector.z);
		return horizontal.lengthSqr() < 1.0E-6 ? fallback.normalize() : horizontal.normalize();
	}
}
