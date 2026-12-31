package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Bounded world-query helpers for movement route classification and detours. */
final class MovementRouteController {
	private MovementRouteController() {
	}

	static RareSituationPolicy.RouteState terrainRouteState(ServerLevel level, Vec3 from, Vec3 to) {
		double horizontal = Math.hypot(to.x - from.x, to.z - from.z);
		int steps = Math.max(1, Math.min(12, (int) Math.ceil(horizontal / 2.0)));
		double previousY = from.y;
		for (int i = 1; i <= steps; i++) {
			double fraction = (double) i / steps;
			double x = from.x + (to.x - from.x) * fraction;
			double z = from.z + (to.z - from.z) * fraction;
			int y = (int) Math.floor(from.y + (to.y - from.y) * fraction);
			BlockPos feet = BlockPos.containing(x, y, z);
			if (!level.hasChunkAt(feet)) return RareSituationPolicy.RouteState.BLOCKED;
			boolean water = level.getFluidState(feet).is(FluidTags.WATER)
				|| level.getFluidState(feet.above()).is(FluidTags.WATER);
			boolean flowingWater = water && (!level.getFluidState(feet).isSource()
				|| !level.getFluidState(feet.above()).isSource());
			boolean lava = level.getFluidState(feet).is(FluidTags.LAVA)
				|| level.getFluidState(feet.above()).is(FluidTags.LAVA);
			BlockState state = level.getBlockState(feet);
			boolean fire = state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
				|| state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
				|| state.is(Blocks.MAGMA_BLOCK);
			Vec3 standable = WorldUtil.standable(level, x, y, z);
			boolean safe = WorldUtil.isSafeDryStandingPosition(level, standable);
			boolean gap = level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty();
			boolean blocked = !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
				|| !level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty();
			if (!safe || water || lava || fire) {
				return RareSituationPolicy.classify(standable.y - previousY, gap, water,
					flowingWater, lava, fire, blocked);
			}
			double delta = standable.y - previousY;
			if (delta < -1.5) return RareSituationPolicy.RouteState.DROP;
			if (delta > 1.25) return RareSituationPolicy.RouteState.BLOCKED;
			previousY = standable.y;
		}
		return RareSituationPolicy.RouteState.CLEAR;
	}

	static Vec3 nearestSafeRouteWaypoint(ServerLevel level, Vec3 from, Vec3 goal) {
		for (int radius = 2; radius <= 8; radius++) {
			Vec3 best = null;
			double bestDistance = Double.MAX_VALUE;
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
					Vec3 candidate = WorldUtil.standable(level, goal.x + dx, goal.y, goal.z + dz);
					if (!WorldUtil.isSafeDryStandingPosition(level, candidate)
						|| terrainRouteState(level, from, candidate) != RareSituationPolicy.RouteState.CLEAR) continue;
					double distance = candidate.distanceToSqr(goal);
					if (distance < bestDistance) {
						best = candidate;
						bestDistance = distance;
					}
				}
			}
			if (best != null) return best;
		}
		return null;
	}

	static Vec3 nearestDryHazardExit(ServerLevel level, Vec3 origin) {
		for (int radius = 2; radius <= 8; radius++) {
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
					Vec3 candidate = WorldUtil.standable(level, origin.x + dx, origin.y, origin.z + dz);
					if (WorldUtil.isSafeDryStandingPosition(level, candidate)) return candidate;
				}
			}
		}
		return null;
	}
}
