package dev.nullcannon;

/** Progress policy for portal approaches; moving in any direction is not enough. */
final class PortalRouteProgress {
	private static final double MIN_DISTANCE_IMPROVEMENT = 0.5;

	private PortalRouteProgress() {
	}

	static boolean distanceImproved(double previousDistance, double currentDistance) {
		return currentDistance <= previousDistance - MIN_DISTANCE_IMPROVEMENT;
	}
}
