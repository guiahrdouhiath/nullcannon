package dev.nullcannon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class PortalRouteTargetTest {
	@Test
	void gotoWaypointIsCenteredAndAtTheStandableFeetHeight() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		assertEquals(new Vec3(103.5, 70.0, 201.5),
			PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
	}

	@Test
	void lineupIsThreeBlocksBeforeTheSamePortalCellAtTheSameHeight() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		assertEquals(new Vec3(97.5, 70.0, 201.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(103.5, 70.0, 201.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(101.5, 70.0, 197.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.SOUTH));
		assertEquals(new Vec3(101.5, 70.0, 203.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.NORTH));
		assertEquals(new Vec3(103.5, 70.0, 201.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.WEST));
	}

	@Test
	void routeWaypointKeepsTheExpectedCrossingSideForAllCardinalDirections() {
		BlockPos sourceAnchor = new BlockPos(-3, 80, 7);

		assertEquals(new Vec3(0.5, 80.0, 8.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(-5.5, 80.0, 8.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.WEST));
		assertEquals(new Vec3(-1.5, 80.0, 10.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.SOUTH));
		assertEquals(new Vec3(-1.5, 80.0, 4.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.NORTH));
	}

	@Test
	void movementAwayFromWaypointDoesNotCountAsProgress() {
		assertEquals(false, PortalRouteProgress.distanceImproved(5.0, 15.0));
	}

	@Test
	void onlyMeaningfulDistanceReductionCountsAsProgress() {
		assertEquals(true, PortalRouteProgress.distanceImproved(5.0, 4.4));
		assertEquals(false, PortalRouteProgress.distanceImproved(5.0, 4.8));
	}
}
