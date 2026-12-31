package dev.nullcannon;

/** Pure staged-cleanup timing policy; all side effects and ownership remain in CannonSession. */
final class CleanupPolicy {
	private CleanupPolicy() {
	}

	static boolean terminalPhase(CannonSession.Phase phase) {
		return phase == CannonSession.Phase.FINISHING || phase == CannonSession.Phase.DONE;
	}

	static int nextStep(int currentStep) {
		return currentStep + 1;
	}

	static long nextTick(long now) {
		return now + 1L;
	}
}
