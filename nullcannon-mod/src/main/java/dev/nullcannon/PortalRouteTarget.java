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
	 * Width direction of the 2-wide portal area. Verified against the actual
	 * Null Portals 0.2 bytecode AND live block probes: {@code PortalEnd.hx()}
	 * is 1 only for axis X and {@code hz()} is 1 only for axis Z, so an X-axis
	 * portal extends +X (EAST) from the anchor and a Z-axis portal extends
	 * +Z (SOUTH). The portal axis itself is the axis PERPENDICULAR to the
	 * movement direction (see CannonSession.openPortalPair: the bot walks
	 * along Z through a portal whose width runs along X, or along X through
	 * a portal whose width runs along Z), so for movement along Z the width
	 * direction is EAST and for movement along X it is SOUTH.
	 *
	 * This was inverted until 2.0.53: the route geometry computed the second
	 * portal cell along the movement axis while the portal was actually
	 * built along the perpendicular axis, so the bot was teleported next to
	 * the portal plane instead of into a portal cell and the vanilla portal
	 * timer never started (live test server, 2.0.52: portal cells probed at
	 * x=3..4,z=0 while the bot stood at (2.5,-59,5.2)).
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
