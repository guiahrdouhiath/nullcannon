package dev.nullcannon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

final class PortalRouteTargetTest {
	@Test
	void targetsBeyondOwnPortalInsteadOfAnAlreadyReachedAdjacentPoint() {
		BlockPos sourceAnchor = new BlockPos(100, 70, 200);

		BlockPos target = PortalRouteTarget.beyondSource(sourceAnchor, Direction.EAST);

		assertEquals(new BlockPos(104, 69, 200), target);
	}

	@Test
	void appliesMovementDirectionForEveryPortalOrientation() {
		BlockPos sourceAnchor = new BlockPos(-3, 80, 7);

		assertEquals(new BlockPos(-3, 79, 11), PortalRouteTarget.beyondSource(sourceAnchor, Direction.SOUTH));
		assertEquals(new BlockPos(-7, 79, 7), PortalRouteTarget.beyondSource(sourceAnchor, Direction.WEST));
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
