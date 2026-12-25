package dev.nullcannon;

/** Deterministic, horizontally spaced target-side anchors for a batch of NULL portals. */
final class PortalTargetLayout {
	private static final double INNER_RADIUS = 16.0;
	private static final double OUTER_RADIUS = 50.0;
	private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));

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

	record Offset(int x, int z) {
	}
}
