package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Calculates exact world-space VexBot waypoints for entering one source portal. */
final class PortalRouteTarget {
	private static final int LINEUP_OFFSET_BLOCKS = 3;
	private static final double EXIT_TARGET_OFFSET_BLOCKS = 0.0;

	private PortalRouteTarget() {
	}

	static Vec3 portalInterior(BlockPos sourceAnchor, Direction movementDirection) {
		// PortalEnd.anchor() is the lower-left interior cell. Aim at the center of
		// the second purple cell with the bot's feet on the floor, one block below it.
		Direction widthDirection = movementDirection.getAxis() == Direction.Axis.X
			? Direction.SOUTH : Direction.EAST;
		return new Vec3(sourceAnchor.getX() + widthDirection.getStepX() + 0.5,
			sourceAnchor.getY(), sourceAnchor.getZ() + widthDirection.getStepZ() + 0.5);
	}

	static Vec3 portalLineup(BlockPos sourceAnchor, Direction movementDirection) {
		Vec3 interior = portalInterior(sourceAnchor, movementDirection);
		return interior.add(-movementDirection.getStepX() * LINEUP_OFFSET_BLOCKS, 0.0,
			-movementDirection.getStepZ() * LINEUP_OFFSET_BLOCKS);
	}

	static Vec3 portalExit(BlockPos sourceAnchor, Direction movementDirection) {
		// Runtime log 67a75a9 (2.0.43): with the target 1.5 blocks past the cell
		// center, VexBot stops ~1.12 blocks short of it, i.e. 0.38 blocks BEFORE
		// the center, right on the portal cell boundary; the bot's bounding box
		// then barely overlaps the portal block and most bots never teleport
		// (14/25 entered, 11 timed out standing on the boundary). Aim at the
		// cell center itself: the same stop point lands 1.12 blocks inside the
		// cell (0.38 past the center), so the bot stands in the portal block.
		Vec3 interior = portalInterior(sourceAnchor, movementDirection);
		return interior.add(movementDirection.getStepX() * EXIT_TARGET_OFFSET_BLOCKS, 0.0,
			movementDirection.getStepZ() * EXIT_TARGET_OFFSET_BLOCKS);
	}
}
