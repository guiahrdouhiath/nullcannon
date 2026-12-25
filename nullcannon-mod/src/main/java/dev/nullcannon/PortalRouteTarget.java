package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Calculates exact world-space VexBot waypoints for entering one source portal. */
final class PortalRouteTarget {
	private static final int LINEUP_OFFSET_BLOCKS = 3;
	private static final double EXIT_TARGET_OFFSET_BLOCKS = 1.5;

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
		// VexBot parses goto xyz as an exact world-space Vec3.
		// Its 1.6-block horizontal arrival radius means a target 1.5 blocks past
		// the portal-cell center stops the bot 0.1 blocks inside the portal cell.
		// Holding that position lets the portal cooldown complete instead of running through.
		Vec3 interior = portalInterior(sourceAnchor, movementDirection);
		return interior.add(movementDirection.getStepX() * EXIT_TARGET_OFFSET_BLOCKS, 0.0,
			movementDirection.getStepZ() * EXIT_TARGET_OFFSET_BLOCKS);
	}
}
