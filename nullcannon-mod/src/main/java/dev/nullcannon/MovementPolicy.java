package dev.nullcannon;

/**
 * Small, deterministic movement policy adapted from Borya's WalkerEntity.
 * It selects a sprint state; VexBot remains the component that executes goto.
 */
public final class MovementPolicy {
	public static final double RUN_FROM_BLOCKS = 10.0;
	public static final double ARRIVAL_BLOCKS = 0.45;
	public static final double BRAKE_FROM_BLOCKS = 0.9;

	private MovementPolicy() {
	}

	public enum Mode {
		WALK,
		RUN,
		STOP
	}

	/**
	 * Decide whether a normal ground bot should sprint toward its current goto.
	 * Combat, special movement and terrain-specific suppression are supplied by
	 * the caller so this class remains usable in an offline deterministic test.
	 */
	public static Mode decide(double distance, boolean hasGoal, boolean movingOrder,
		boolean terrainAllowsSprint, boolean specialMovement) {
		if (!hasGoal || distance <= ARRIVAL_BLOCKS || specialMovement) {
			return Mode.STOP;
		}
		if (!terrainAllowsSprint || distance <= BRAKE_FROM_BLOCKS || !movingOrder) {
			return Mode.WALK;
		}
		return distance > RUN_FROM_BLOCKS ? Mode.RUN : Mode.WALK;
	}
}
