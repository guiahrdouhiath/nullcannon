package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Calculates a VexBot waypoint inside the purple portal blocks of one source portal. */
final class PortalRouteTarget {
	private PortalRouteTarget() {
	}

	static BlockPos portalInterior(BlockPos sourceAnchor, Direction movementDirection) {
		// PortalEnd.anchor() is the lower-left interior cell. Its width is two
		// blocks, so target the second purple cell at floor height, not the frame
		// or an arbitrary waypoint beyond the portal.
		Direction widthDirection = movementDirection.getAxis() == Direction.Axis.X
			? Direction.SOUTH : Direction.EAST;
		return sourceAnchor.relative(widthDirection).below();
	}
}
