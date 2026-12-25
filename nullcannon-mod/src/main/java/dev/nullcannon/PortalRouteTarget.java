package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Calculates VexBot waypoints for entering one source portal. */
final class PortalRouteTarget {
	private static final int EXIT_OFFSET_BLOCKS = 3;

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

	static BlockPos portalExit(BlockPos sourceAnchor, Direction movementDirection) {
		// VexBot 3.3.35 and 3.3.59 solo goto consider a target reached within 1.6
		// horizontal blocks. Put its goal beyond the portal plane so the arrival
		// radius overlaps the portal only after the bot has crossed it.
		return portalInterior(sourceAnchor, movementDirection).relative(movementDirection, EXIT_OFFSET_BLOCKS);
	}
}
