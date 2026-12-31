package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

/** Pure boat convoy geometry; entity ownership, steering and cleanup remain in CannonSession. */
final class BoatController {
	private BoatController() {
	}

	static Vec3 rowSlot(Vec3 leaderPosition, Vec3 forward, int index, int sailorCount, int botsPerRow) {
		int safeIndex = Math.max(0, index);
		int row = safeIndex / botsPerRow;
		int column = safeIndex % botsPerRow;
		int inRow = Math.min(botsPerRow, Math.max(1, sailorCount - row * botsPerRow));
		double lateral = (column - (inRow - 1) / 2.0) * 3.0;
		Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
		return leaderPosition
			.add(forward.scale(-(8.0 + row * 3.0)))
			.add(right.scale(lateral));
	}

	static Vec3 snapToWater(ServerLevel level, Vec3 around, int radius) {
		BlockPos center = BlockPos.containing(around.x, around.y, around.z);
		Vec3 best = null;
		double bestSq = Double.MAX_VALUE;
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				if (!level.hasChunkAt(x, z)) continue;
				for (int y = center.getY() + 6; y >= center.getY() - 12; y--) {
					BlockPos pos = new BlockPos(x, y, z);
					if (!level.getFluidState(pos).is(Fluids.WATER)) continue;
					if (level.getFluidState(pos.above()).is(Fluids.WATER)) continue;
					Vec3 point = boatSurfacePoint(level, pos);
					double distSq = point.distanceToSqr(around);
					if (distSq < bestSq) { bestSq = distSq; best = point; }
					break;
				}
			}
		}
		return best;
	}

	private static Vec3 boatSurfacePoint(ServerLevel level, BlockPos waterPos) {
		double surfaceY = waterPos.getY() + 1.0;
		var fluid = level.getFluidState(waterPos);
		if (!fluid.isEmpty()) surfaceY = waterPos.getY() + fluid.getHeight(level, waterPos);
		return new Vec3(waterPos.getX() + 0.5, surfaceY, waterPos.getZ() + 0.5);
	}
}
