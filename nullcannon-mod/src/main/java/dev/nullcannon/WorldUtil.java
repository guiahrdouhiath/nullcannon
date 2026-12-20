package dev.nullcannon;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Small world helpers (adapted from the ground probe used by VexBot's own NULL pearl drop). */
public final class WorldUtil {
	private WorldUtil() {
	}

	/**
	 * Finds the first standable Y near {@code y}: a solid block below and free space at the level.
	 * Searches 6 blocks up and down, exactly like the VexBot NULL pearl drop does.
	 */
	public static int ground(net.minecraft.server.level.ServerLevel level, int x, int y, int z) {
		for (int d = 0; d <= 6; d++) {
			for (int cy : new int[]{y - d, y + d}) {
				BlockPos at = new BlockPos(x, cy, z);
				BlockState below = level.getBlockState(at.below());
				boolean floorBelow = !below.getCollisionShape(level, at.below()).isEmpty();
				boolean roomHere = level.getBlockState(at).getCollisionShape(level, at).isEmpty();
				if (floorBelow && roomHere) {
					return cy;
				}
			}
		}
		return y;
	}

	/** Block centre on the ground under (x, z), using {@code y} as the height hint. */
	public static Vec3 standable(net.minecraft.server.level.ServerLevel level, double x, double y, double z) {
		int bx = (int) Math.floor(x);
		int bz = (int) Math.floor(z);
		int gy = ground(level, bx, (int) Math.floor(y + 0.01), bz);
		return new Vec3(bx + 0.5, gy, bz + 0.5);
	}

	/** True when a two-block-tall entity can stand here without occupying or standing on water/lava. */
	public static boolean isSafeDryStandingPosition(net.minecraft.server.level.ServerLevel level, Vec3 feetPosition) {
		BlockPos feet = BlockPos.containing(feetPosition.x, feetPosition.y, feetPosition.z);
		BlockPos head = feet.above();
		BlockPos floor = feet.below();
		if (!level.hasChunkAt(feet) || !level.hasChunkAt(head) || !level.hasChunkAt(floor)) return false;
		BlockState feetState = level.getBlockState(feet);
		BlockState headState = level.getBlockState(head);
		BlockState floorState = level.getBlockState(floor);
		return feetState.getCollisionShape(level, feet).isEmpty()
			&& headState.getCollisionShape(level, head).isEmpty()
			&& !floorState.getCollisionShape(level, floor).isEmpty()
			&& !containsWaterOrLava(level, feet)
			&& !containsWaterOrLava(level, head)
			&& !containsWaterOrLava(level, floor);
	}

	/**
	 * Conservatively checks the sampled ground corridor for an idle goto. Any unloaded, unsupported or wet
	 * sample rejects the route so the caller can choose another waypoint or wait and retry later.
	 */
	public static boolean isDryIdleRoute(net.minecraft.server.level.ServerLevel level, Vec3 from, Vec3 to) {
		double dx = to.x - from.x;
		double dz = to.z - from.z;
		double horizontalLength = Math.sqrt(dx * dx + dz * dz);
		int steps = Math.max(1, (int) Math.ceil(horizontalLength * 1.5));
		double perpendicularX = horizontalLength < 1.0E-6 ? 0.0 : -dz / horizontalLength * 0.35;
		double perpendicularZ = horizontalLength < 1.0E-6 ? 0.0 : dx / horizontalLength * 0.35;
		for (int i = 0; i <= steps; i++) {
			double fraction = (double) i / steps;
			double centerX = from.x + dx * fraction;
			double centerZ = from.z + dz * fraction;
			double hintY = from.y + (to.y - from.y) * fraction;
			for (int lane = -1; lane <= 1; lane++) {
				double x = centerX + perpendicularX * lane;
				double z = centerZ + perpendicularZ * lane;
				int bx = (int) Math.floor(x);
				int bz = (int) Math.floor(z);
				int by = (int) Math.floor(hintY);
				BlockPos column = new BlockPos(bx, by, bz);
				if (!level.hasChunkAt(column)) return false;
				int groundY = ground(level, bx, by, bz);
				Vec3 sample = new Vec3(x, groundY, z);
				if (i == 0 && isWetStandingPosition(level, sample)) continue;
				if (!isSafeDryStandingPosition(level, sample)) return false;
			}
		}
		return true;
	}

	private static boolean isWetStandingPosition(net.minecraft.server.level.ServerLevel level, Vec3 feetPosition) {
		BlockPos feet = BlockPos.containing(feetPosition.x, feetPosition.y, feetPosition.z);
		return containsWaterOrLava(level, feet) || containsWaterOrLava(level, feet.above())
			|| containsWaterOrLava(level, feet.below());
	}

	private static boolean containsWaterOrLava(net.minecraft.server.level.ServerLevel level, BlockPos pos) {
		return level.getFluidState(pos).is(FluidTags.WATER) || level.getFluidState(pos).is(FluidTags.LAVA);
	}

	/** Deletes dropped item entities inside a small box around {@code center}. Returns how many were removed. */
	public static int sweepItems(net.minecraft.server.level.ServerLevel level, Vec3 center, double radius) {
		AABB box = new AABB(center.x - radius, center.y - radius, center.z - radius,
			center.x + radius, center.y + radius, center.z + radius);
		List<ItemEntity> items = level.getEntities(EntityTypes.ITEM, box, e -> true);
		for (ItemEntity item : items) {
			item.discard();
		}
		return items.size();
	}
}
