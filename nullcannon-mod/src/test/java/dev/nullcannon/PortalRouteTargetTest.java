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
	void exitTargetIsThreeBlocksThroughPortalForAllCardinalDirections() {
		BlockPos sourceAnchor = new BlockPos(11, 72, -5);
		Direction[] directions = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};

		for (Direction direction : directions) {
			Vec3 interior = PortalRouteTarget.portalInterior(sourceAnchor, direction);
			Vec3 expected = interior.add(direction.getStepX() * 3.0, 0.0, direction.getStepZ() * 3.0);
			assertEquals(expected, PortalRouteTarget.portalExit(sourceAnchor, direction),
				"exit target must be three blocks through the portal for " + direction);
			Vec3 lineup = PortalRouteTarget.portalLineup(sourceAnchor, direction);
			assertEquals(interior.y, lineup.y);
			assertEquals(3.0, Math.abs(lineup.x - interior.x) + Math.abs(lineup.z - interior.z),
				"lineup must be three blocks before the portal cell for " + direction);
		}
	}

	@Test
	void portalWidthAlwaysExtendsSouthOrEastFromAnchor() {
		assertEquals(Direction.SOUTH, PortalRouteTarget.portalWidthDirection(Direction.EAST));
		assertEquals(Direction.SOUTH, PortalRouteTarget.portalWidthDirection(Direction.WEST));
		assertEquals(Direction.EAST, PortalRouteTarget.portalWidthDirection(Direction.NORTH));
		assertEquals(Direction.EAST, PortalRouteTarget.portalWidthDirection(Direction.SOUTH));
		BlockPos anchor = new BlockPos(11, 72, -5);
		assertEquals(new Vec3(11.5, 72.0, -3.5), PortalRouteTarget.portalInterior(anchor, Direction.WEST));
		assertEquals(new Vec3(12.5, 72.0, -4.5), PortalRouteTarget.portalInterior(anchor, Direction.NORTH));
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
