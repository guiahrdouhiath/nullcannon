package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Blocks;

/** Pure portal-world predicates; queue/transit ownership remains in CannonSession. */
final class PortalController {
	private PortalController() {
	}

	static boolean isPortalEndIntact(ServerLevel level, BlockPos anchor, Direction movementDirection) {
		Direction width = PortalRouteTarget.portalWidthDirection(movementDirection);
		Direction.Axis axis = movementDirection.getAxis() == Direction.Axis.Z
			? Direction.Axis.X : Direction.Axis.Z;
		if (!level.hasChunkAt(anchor)
			|| !level.hasChunkAt(anchor.offset(width.getStepX(), 2, width.getStepZ()))) {
			return true;
		}
		for (int w = 0; w < 2; w++) {
			for (int h = 0; h < 3; h++) {
				BlockPos cell = anchor.offset(width.getStepX() * w, h, width.getStepZ() * w);
				var state = level.getBlockState(cell);
				if (!state.is(Blocks.NETHER_PORTAL)
					|| state.getValue(NetherPortalBlock.AXIS) != axis) {
					return false;
				}
			}
		}
		return true;
	}

	static boolean isInPortalBox(BlockPos anchor, BlockPos pos) {
		int dx = pos.getX() - anchor.getX();
		int dz = pos.getZ() - anchor.getZ();
		int dy = pos.getY() - anchor.getY();
		if (dy < -1 || dy > 3) return false;
		return dx >= -1 && dx <= 2 && dz >= -1 && dz <= 2;
	}

	static Direction inferMovementDirection(ServerLevel level, BlockPos anchor) {
		var state = level.getBlockState(anchor);
		if (!state.is(Blocks.NETHER_PORTAL)) return null;
		Direction.Axis portalAxis = state.getValue(NetherPortalBlock.AXIS);
		return portalAxis == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
	}
}
