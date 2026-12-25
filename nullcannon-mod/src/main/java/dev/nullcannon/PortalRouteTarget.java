package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Calculates exact world-space VexBot waypoints for entering one source portal. */
final class PortalRouteTarget {
	private static final int ROUTE_OFFSET_BLOCKS = 3;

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
		return interior.add(-movementDirection.getStepX() * ROUTE_OFFSET_BLOCKS, 0.0,
			-movementDirection.getStepZ() * ROUTE_OFFSET_BLOCKS);
	}

	static Vec3 portalExit(BlockPos sourceAnchor, Direction movementDirection) {
		// VexBot parses goto xyz as an exact world-space Vec3, not a BlockPos.
		// Keep the target on the standable floor and place it three blocks past
		// the portal plane so the 1.6-block arrival radius overlaps only after entry.
		Vec3 interior = portalInterior(sourceAnchor, movementDirection);
		return interior.add(movementDirection.getStepX() * ROUTE_OFFSET_BLOCKS, 0.0,
			movementDirection.getStepZ() * ROUTE_OFFSET_BLOCKS);
	}
}
