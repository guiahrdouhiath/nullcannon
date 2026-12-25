package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Calculates a VexBot waypoint beyond one specific source portal. */
final class PortalRouteTarget {
	private static final int BLOCKS_BEYOND_PORTAL = 4;

	private PortalRouteTarget() {
	}

	static BlockPos beyondSource(BlockPos sourceAnchor, Direction movementDirection) {
		return sourceAnchor.relative(movementDirection, BLOCKS_BEYOND_PORTAL).below();
	}
}
