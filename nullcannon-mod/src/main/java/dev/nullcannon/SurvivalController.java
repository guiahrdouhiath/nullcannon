package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Pure survival decisions; health, commands, cooldowns and goto state stay in the session. */
final class SurvivalController {
	private SurvivalController() {
	}

	static boolean shouldBeginRetreat(float health, float threshold, boolean fighting, double distanceSquared) {
		return health <= threshold && (fighting || distanceSquared <= 64.0);
	}

	static boolean shouldRecover(float health, float threshold, double distanceSquared, long retreatAge) {
		return health >= threshold && (distanceSquared <= 36.0 || retreatAge >= 600L);
	}

	static Vec3 fallbackPosition(Vec3 commanderPosition, Vec3 soldierPosition, double distance) {
		Vec3 away = new Vec3(soldierPosition.x - commanderPosition.x, 0.0,
			soldierPosition.z - commanderPosition.z);
		if (away.lengthSqr() < 1.0E-4) away = new Vec3(0.0, 0.0, 1.0);
		return commanderPosition.add(away.normalize().scale(distance));
	}

	static boolean needsFood(int foodLevel, boolean hasEdibleFood) {
		return foodLevel <= 6 && !hasEdibleFood;
	}

	static boolean isBridgeGap(ServerLevel level, BlockPos pos) {
		var state = level.getBlockState(pos);
		return state.isAir() || !state.getFluidState().isEmpty();
	}

	static int bridgeGapLength(ServerLevel level, BlockPos startColumn, Direction forward, int maxGap) {
		int gapLength = 0;
		BlockPos probe = startColumn;
		while (gapLength < maxGap + 1) {
			BlockPos footing = probe.below();
			if (!level.hasChunkAt(footing)) return maxGap + 1;
			if (!isBridgeGap(level, footing)) break;
			gapLength++;
			probe = probe.relative(forward);
		}
		return gapLength;
	}
}
