package dev.nullcannon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class PortalRouteTargetTest {
	@Test
	void gotoWaypointIsCenteredAndAtTheStandableFeetHeight() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		assertEquals(new Vec3(102.0, 70.0, 201.5),
			PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
	}

	@Test
	void lineupIsThreeBlocksBeforeTheSamePortalCellAtTheSameHeight() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		assertEquals(new Vec3(97.5, 70.0, 201.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(102.0, 70.0, 201.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(101.5, 70.0, 197.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.SOUTH));
		assertEquals(new Vec3(101.5, 70.0, 203.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.NORTH));
		assertEquals(new Vec3(103.5, 70.0, 201.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.WEST));
	}

	@Test
	void routeWaypointKeepsTheExpectedCrossingSideForAllCardinalDirections() {
		BlockPos sourceAnchor = new BlockPos(-3, 80, 7);

		assertEquals(new Vec3(-1.0, 80.0, 8.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(-4.0, 80.0, 8.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.WEST));
		assertEquals(new Vec3(-1.5, 80.0, 9.0), PortalRouteTarget.portalExit(sourceAnchor, Direction.SOUTH));
		assertEquals(new Vec3(-1.5, 80.0, 6.0), PortalRouteTarget.portalExit(sourceAnchor, Direction.NORTH));
	}

	@Test
	void firstGotoArrivalPointRemainsInsidePortalForAllCardinalDirections() {
		BlockPos sourceAnchor = new BlockPos(11, 72, -5);
		Direction[] directions = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};
		double gotoArrivalRadius = 1.6;

		for (Direction direction : directions) {
			Vec3 interior = PortalRouteTarget.portalInterior(sourceAnchor, direction);
			Vec3 target = PortalRouteTarget.portalExit(sourceAnchor, direction);
			Vec3 firstArrival = target.add(-direction.getStepX() * gotoArrivalRadius, 0.0,
				-direction.getStepZ() * gotoArrivalRadius);

			assertTrue(Math.abs(firstArrival.x - interior.x) < 0.5,
				"first GOTO stop must overlap portal cell on X for " + direction);
			assertTrue(Math.abs(firstArrival.z - interior.z) < 0.5,
				"first GOTO stop must overlap portal cell on Z for " + direction);
			assertEquals(interior.y, firstArrival.y);
		}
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
