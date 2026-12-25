package dev.nullcannon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

final class PortalRouteTargetTest {
	@Test
	void targetsTheSecondPurplePortalCellAtFloorLevel() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		BlockPos target = PortalRouteTarget.portalInterior(sourceAnchor, Direction.EAST);

		assertEquals(new BlockPos(100, 69, 201), target);
	}

	@Test
	void targetsPurpleInteriorAcrossPortalWidthForEachApproachDirection() {
		BlockPos sourceAnchor = new BlockPos(-3, 80, 7);

		assertEquals(new BlockPos(-2, 79, 7), PortalRouteTarget.portalInterior(sourceAnchor, Direction.SOUTH));
		assertEquals(new BlockPos(-3, 79, 8), PortalRouteTarget.portalInterior(sourceAnchor, Direction.WEST));
		assertEquals(new BlockPos(-2, 79, 7), PortalRouteTarget.portalInterior(sourceAnchor, Direction.NORTH));
		assertEquals(new BlockPos(-3, 79, 8), PortalRouteTarget.portalInterior(sourceAnchor, Direction.EAST));
	}

	@Test
	void routeTargetRequiresCrossingPortalPlaneBeyondVexBotArrivalRadius() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		assertEquals(new BlockPos(103, 69, 201), PortalRouteTarget.portalExit(sourceAnchor, Direction.EAST));
		assertEquals(new BlockPos(97, 69, 201), PortalRouteTarget.portalExit(sourceAnchor, Direction.WEST));
		assertEquals(new BlockPos(101, 69, 203), PortalRouteTarget.portalExit(sourceAnchor, Direction.SOUTH));
		assertEquals(new BlockPos(101, 69, 197), PortalRouteTarget.portalExit(sourceAnchor, Direction.NORTH));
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
