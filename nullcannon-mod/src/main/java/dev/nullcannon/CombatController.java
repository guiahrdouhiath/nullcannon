package dev.nullcannon;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/** Pure target policy; combat command dispatch and hostile state remain session-owned. */
final class CombatController {
	private CombatController() {
	}

	static boolean isEligibleTarget(ServerPlayer target, ServerPlayer botPlayer, Config cfg,
		UUID ownerUuid, boolean ownerTargetEnabled, boolean sessionBot, boolean eliminated) {
		double range = cfg.targetVisibilityRange;
		return (!target.getUUID().equals(ownerUuid) || ownerTargetEnabled) && !sessionBot
			&& !target.isSpectator() && !target.isCreative() && !eliminated
			&& target.level() == botPlayer.level()
			&& botPlayer.level().hasChunkAt(target.blockPosition())
			&& botPlayer.distanceToSqr(target) <= range * range;
	}

	static boolean mayTarget(CannonSession.Order order, UUID orderTargetUuid,
		boolean hostile, UUID playerUuid) {
		return switch (order) {
			case HOLD -> false;
			case NEUTRAL -> hostile;
			case HUNT -> true;
			case FORMATION -> orderTargetUuid != null && orderTargetUuid.equals(playerUuid);
			case KILL, GUARD, FOLLOW, APPROACH, RETREAT, BOAT_FOLLOW ->
				hostile || (orderTargetUuid != null && orderTargetUuid.equals(playerUuid));
		};
	}

	static boolean hasWearableElytra(ServerPlayer player) {
		return player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(Items.ELYTRA);
	}
}
