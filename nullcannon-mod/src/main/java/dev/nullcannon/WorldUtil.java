package dev.nullcannon;

import java.util.List;
import net.minecraft.core.BlockPos;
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
