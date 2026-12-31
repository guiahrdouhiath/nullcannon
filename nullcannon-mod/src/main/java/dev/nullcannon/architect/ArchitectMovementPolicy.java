package dev.nullcannon.architect;

/** Keeps session positioning from competing with the executor for Architect-reserved builders. */
public final class ArchitectMovementPolicy {
	private ArchitectMovementPolicy() { }

	/** Combat routing and non-positional orders retain their existing priority. */
	public static boolean shouldYieldSessionPositioning(boolean architectReserved, boolean positionalOrder,
		boolean combatTarget) {
		return architectReserved && positionalOrder && !combatTarget;
	}
}
