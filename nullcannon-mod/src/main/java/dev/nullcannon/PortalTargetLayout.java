package dev.nullcannon;

import java.util.concurrent.ThreadLocalRandom;
import java.util.OptionalInt;

/** Random horizontal target anchors for a batch of NULL portals. */
final class PortalTargetLayout {
	static final double MIN_TARGET_DISTANCE = 16.0;
	static final double MAX_TARGET_DISTANCE = 64.0;
	static final double MIN_SITE_SEPARATION = 12.0;
	private static final double MIN_TARGET_RADIUS = 16.0;
	static final int MIN_SURFACE_CLEARANCE = 16;
	static final int MAX_SURFACE_CLEARANCE = 64;

	private PortalTargetLayout() {
	}

	/** Samples a random point uniformly by area in an annulus from one to four chunks. */
	static Offset randomOffset(double maxRadius) {
		if (!Double.isFinite(maxRadius) || maxRadius < MIN_TARGET_RADIUS || maxRadius > MAX_TARGET_DISTANCE) {
			throw new IllegalArgumentException("Maximum portal radius must be between 16 and 64 blocks");
		}
		ThreadLocalRandom random = ThreadLocalRandom.current();
		double radius = Math.sqrt(MIN_TARGET_RADIUS * MIN_TARGET_RADIUS
			+ random.nextDouble() * (maxRadius * maxRadius - MIN_TARGET_RADIUS * MIN_TARGET_RADIUS));
		double angle = random.nextDouble(0.0, Math.PI * 2.0);
		return new Offset((int) Math.round(Math.cos(angle) * radius),
			(int) Math.round(Math.sin(angle) * radius));
	}

	/** Chooses a random anchor 16–64 blocks above the surface block, or empty if it cannot fit. */
	static OptionalInt randomTargetY(int surfaceBlockY, int maxY) {
		int lowestY = surfaceBlockY + MIN_SURFACE_CLEARANCE;
		int highestY = Math.min(surfaceBlockY + MAX_SURFACE_CLEARANCE, maxY - 4);
		if (highestY < lowestY) {
			return OptionalInt.empty();
		}
		return OptionalInt.of(ThreadLocalRandom.current().nextInt(lowestY, highestY + 1));
	}

	record Offset(int x, int z) {
	}
}
