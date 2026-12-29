package dev.nullcannon;

/** Deterministic decisions for the rare movement cases adapted from Borya. */
public final class RareSituationPolicy {
	private RareSituationPolicy() {
	}

	public enum Response {
		NORMAL,
		SLOW,
		EVACUATE
	}

	public enum RouteState {
		CLEAR,
		JUMP,
		DROP,
		GAP,
		WATER,
		FLOOD,
		LAVA,
		FIRE,
		BLOCKED
	}

	public static Response decide(boolean inLava, boolean onFire, boolean drowning,
		boolean fallingIntoVoid, boolean hazardAhead) {
		if (inLava || onFire || drowning || fallingIntoVoid) {
			return Response.EVACUATE;
		}
		return hazardAhead ? Response.SLOW : Response.NORMAL;
	}

	public static RouteState classify(double verticalDelta, boolean gap, boolean water,
		boolean flowingWater, boolean lava, boolean fire, boolean blocked) {
		if (lava) return RouteState.LAVA;
		if (fire) return RouteState.FIRE;
		if (flowingWater) return RouteState.FLOOD;
		if (water) return RouteState.WATER;
		if (gap) return RouteState.GAP;
		if (blocked) return RouteState.BLOCKED;
		if (verticalDelta > 0.6 && verticalDelta <= 1.25) return RouteState.JUMP;
		if (verticalDelta < -1.5) return RouteState.DROP;
		return RouteState.CLEAR;
	}

	public static boolean needsRejoin(double distanceFromSlot) {
		return distanceFromSlot > 20.0;
	}
}
