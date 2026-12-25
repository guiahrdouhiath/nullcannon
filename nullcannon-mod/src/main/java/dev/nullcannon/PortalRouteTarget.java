package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Calculates exact world-space VexBot waypoints for entering one source portal. */
final class PortalRouteTarget {
	private static final int LINEUP_OFFSET_BLOCKS = 3;
	private static final double EXIT_TARGET_OFFSET_BLOCKS = 3.0;

	private PortalRouteTarget() {
	}

	/**
	 * Width direction of the 2-wide portal area. PortalEnd.anchor() is the
	 * lower-left interior cell and the area extends one cell in this fixed
	 * direction from the anchor, independently of which side the bot
	 * approaches from. Runtime logs 67a75a9/d5bb3f1 prove the extension is
	 * always SOUTH for X-axis movement and EAST for Z-axis movement: bots
	 * teleported to anchor+width in 2.0.44 stood in air next to the portal
	 * (0/24 entered), while bots walking through the plane in 2.0.43 entered.
	 */
	static Direction portalWidthDirection(Direction movementDirection) {
		return movementDirection.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
	}

	/** Center of the anchor (lower-left) portal cell, feet on the floor. */
	static Vec3 portalAnchorCell(BlockPos sourceAnchor) {
		return new Vec3(sourceAnchor.getX() + 0.5, sourceAnchor.getY(), sourceAnchor.getZ() + 0.5);
	}

	static Vec3 portalInterior(BlockPos sourceAnchor, Direction movementDirection) {
		Direction widthDirection = portalWidthDirection(movementDirection);
		return new Vec3(sourceAnchor.getX() + widthDirection.getStepX() + 0.5,
			sourceAnchor.getY(), sourceAnchor.getZ() + widthDirection.getStepZ() + 0.5);
	}

	static Vec3 portalLineup(BlockPos sourceAnchor, Direction movementDirection) {
		Vec3 interior = portalInterior(sourceAnchor, movementDirection);
		return interior.add(-movementDirection.getStepX() * LINEUP_OFFSET_BLOCKS, 0.0,
			-movementDirection.getStepZ() * LINEUP_OFFSET_BLOCKS);
	}

	static Vec3 portalExit(BlockPos sourceAnchor, Direction movementDirection) {
		// Aim THROUGH the portal plane, 3 blocks past the interior cell center.
		// VexBot stops ~1.12 blocks short of its target, so the bot walks
		// through both portal cells (anchor and anchor+width) instead of
		// stopping on the cell boundary as in 2.0.43/2.0.44. Walking through
		// the purple blocks is what actually triggers Null Portals transit.
		Vec3 interior = portalInterior(sourceAnchor, movementDirection);
		return interior.add(movementDirection.getStepX() * EXIT_TARGET_OFFSET_BLOCKS, 0.0,
			movementDirection.getStepZ() * EXIT_TARGET_OFFSET_BLOCKS);
	}
}
