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

		assertEquals(new Vec3(100.5, 70.0, 201.5),
			PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
	}

	@Test
	void lineupIsThreeBlocksBeforeTheSamePortalCellAtTheSameHeight() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		assertEquals(new Vec3(97.5, 70.0, 201.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(100.5, 70.0, 201.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(101.5, 70.0, 197.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.SOUTH));
		assertEquals(new Vec3(101.5, 70.0, 203.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.NORTH));
		assertEquals(new Vec3(103.5, 70.0, 201.5), PortalRouteTarget.portalLineup(sourceAnchor, Direction.WEST));
	}

	@Test
	void routeWaypointKeepsTheExpectedCrossingSideForAllCardinalDirections() {
		BlockPos sourceAnchor = new BlockPos(-3, 80, 7);

		assertEquals(new Vec3(-2.5, 80.0, 8.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
		assertEquals(new Vec3(-2.5, 80.0, 8.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.WEST));
		assertEquals(new Vec3(-1.5, 80.0, 7.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.SOUTH));
		assertEquals(new Vec3(-1.5, 80.0, 7.5), PortalRouteTarget.portalExit(sourceAnchor, Direction.NORTH));
	}

	@Test
	void exitTargetIsPortalCellCenterForAllCardinalDirections() {
		BlockPos sourceAnchor = new BlockPos(11, 72, -5);
		Direction[] directions = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};

		for (Direction direction : directions) {
			Vec3 interior = PortalRouteTarget.portalInterior(sourceAnchor, direction);
			assertEquals(interior, PortalRouteTarget.portalExit(sourceAnchor, direction),
				"exit target must be the portal cell center for " + direction);
			Vec3 lineup = PortalRouteTarget.portalLineup(sourceAnchor, direction);
			assertEquals(interior.y, lineup.y);
			assertEquals(3.0, Math.abs(lineup.x - interior.x) + Math.abs(lineup.z - interior.z),
				"lineup must be three blocks before the portal cell for " + direction);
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
