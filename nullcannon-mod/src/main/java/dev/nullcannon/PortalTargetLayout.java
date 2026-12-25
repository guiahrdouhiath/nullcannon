package dev.nullcannon;

/** Deterministic, horizontally spaced target-side anchors for a batch of NULL portals. */
final class PortalTargetLayout {
	private static final double INNER_RADIUS = 16.0;
	private static final double OUTER_RADIUS = 50.0;
	private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));
	private static final int MIN_TARGET_Y = 70;
	private static final int PORTALS_PER_HEIGHT_BAND = 3;
	private static final int HEIGHT_BAND_SIZE = 5;

	private PortalTargetLayout() {
	}

	static Offset offset(int index, int total) {
		if (total < 1 || index < 0 || index >= total) {
			throw new IllegalArgumentException("Portal index must be within a non-empty batch");
		}
		// Null Portals searches at most six blocks along each axis. Keeping planned
		// anchors 16..50 blocks away leaves room inside the requested 5..64 range.
		double fraction = (index + 0.5) / total;
		double radius = INNER_RADIUS + (OUTER_RADIUS - INNER_RADIUS) * Math.sqrt(fraction);
		double angle = index * GOLDEN_ANGLE;
		return new Offset((int) Math.round(Math.cos(angle) * radius),
			(int) Math.round(Math.sin(angle) * radius));
	}

	static int targetY(int index, int targetBlockY) {
		if (index < 0) {
			throw new IllegalArgumentException("Portal index cannot be negative");
		}
		int lowestInRange = Math.max(MIN_TARGET_Y, targetBlockY - 64);
		int firstBand = Math.max(MIN_TARGET_Y,
			Math.floorDiv(lowestInRange + HEIGHT_BAND_SIZE - 1, HEIGHT_BAND_SIZE) * HEIGHT_BAND_SIZE);
		int band = index / PORTALS_PER_HEIGHT_BAND;
		int slot = index % PORTALS_PER_HEIGHT_BAND;
		return firstBand + band * HEIGHT_BAND_SIZE + slot * 2;
	}

	record Offset(int x, int z) {
	}
}
