package dev.nullcannon;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Calculates formation destinations only. It does not issue commands and does
 * not own any per-session maps, timers, targets, or cleanup state.
 */
final class FormationController {
	private FormationController() {
	}

	static Vec3 followingPosition(ServerPlayer target, Bot bot, List<Bot> group,
		Vec3 trackedMoveDirection, boolean trackedMoveIsMoving, int formationWidth) {
		if (bot.role == BotRole.COMMANDER) {
			return target.position().add(trackedMoveDirection.scale(-2.75));
		}
		if (!trackedMoveIsMoving) {
			double radius = Math.max(4.0, group.size() * 2.5 / (2.0 * Math.PI));
			return FormationGeometry.circlePosition(target.position(), group.indexOf(bot), group.size(), radius);
		}
		Vec3 forward = trackedMoveDirection;
		Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
		List<Bot> soldiers = group.stream().filter(candidate -> candidate.role == BotRole.SOLDIER).toList();
		if (bot.role == BotRole.COMMANDER) return target.position().add(forward.scale(-2.75));
		if (bot.role == BotRole.COLONEL) return target.position().add(forward.scale(-5.0));
		int soldierIndex = Math.max(0, soldiers.indexOf(bot));
		int soldierCount = Math.max(1, soldiers.size());
		int row = soldierIndex / formationWidth;
		int column = soldierIndex % formationWidth;
		int soldiersInRow = Math.min(formationWidth, Math.max(1, soldierCount - row * formationWidth));
		double lateralOffset = (column - (soldiersInRow - 1) / 2.0) * 2.25;
		return target.position()
			.add(forward.scale(-(7.25 + row * 2.25)))
			.add(right.scale(lateralOffset));
	}

	static Vec3 rejoinPosition(ServerPlayer target, Bot bot, List<Bot> group, Vec3 trackedMoveDirection,
		int formationWidth) {
		Vec3 forward = trackedMoveDirection;
		Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
		List<Bot> soldiers = group.stream().filter(candidate -> candidate.role == BotRole.SOLDIER).toList();
		int index = Math.max(0, soldiers.indexOf(bot));
		int width = Math.max(1, Math.min(formationWidth, soldiers.size()));
		double lateral = (index % width - (width - 1) / 2.0) * 2.0;
		return target.position().add(forward.scale(-10.0)).add(right.scale(lateral));
	}

	static Vec3 formationPosition(ServerPlayer commander, Bot bot, List<Bot> group,
		Vec3 trackedMoveDirection, CannonSession.FormationPreset preset, int formationWidth) {
		Vec3 forward = trackedMoveDirection;
		Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
		if (bot.role == BotRole.COMMANDER) return commander.position().add(forward.scale(-2.75));
		if (preset == CannonSession.FormationPreset.CIRCLE) {
			double radius = Math.max(4.0, group.size() * 2.5 / (2.0 * Math.PI));
			return FormationGeometry.circlePosition(commander.position(), group.indexOf(bot), group.size(), radius);
		}
		if (preset == CannonSession.FormationPreset.COLUMN) {
			int slot = Math.max(0, group.indexOf(bot));
			int columns = group.size() > 6 ? 2 : 1;
			int row = slot / columns;
			int column = slot % columns;
			double lateral = columns == 1 ? 0.0 : (column == 0 ? -1.4 : 1.4);
			return commander.position()
				.add(forward.scale(-(3.0 + row * 2.5)))
				.add(right.scale(lateral));
		}
		if (bot.role == BotRole.COLONEL) return commander.position().add(forward.scale(-5.0));
		List<Bot> soldiers = group.stream().filter(candidate -> candidate.role == BotRole.SOLDIER).toList();
		int soldierIndex = Math.max(0, soldiers.indexOf(bot));
		int soldierCount = Math.max(1, soldiers.size());
		if (preset == CannonSession.FormationPreset.WEDGE) {
			int remaining = soldierIndex;
			int row = 0;
			int widthInRow = 1;
			while (remaining >= widthInRow) {
				remaining -= widthInRow;
				row++;
				widthInRow += 2;
			}
			int soldiersInRow = Math.min(widthInRow,
				Math.max(1, soldierCount - (widthInRow * widthInRow - 1) / 4));
			double lateralOffset = (remaining - (soldiersInRow - 1) / 2.0) * 2.25;
			return commander.position()
				.add(forward.scale(-(7.25 + row * 2.25)))
				.add(right.scale(lateralOffset));
		}
		int row = soldierIndex / formationWidth;
		int column = soldierIndex % formationWidth;
		int soldiersInRow = Math.min(formationWidth, Math.max(1, soldierCount - row * formationWidth));
		double lateralOffset = (column - (soldiersInRow - 1) / 2.0) * 2.25;
		return commander.position()
			.add(forward.scale(-(7.25 + row * 2.25)))
			.add(right.scale(lateralOffset));
	}

	static Vec3 standableDestination(ServerPlayer target, Vec3 destination) {
		if (!(target.level() instanceof ServerLevel level)) return destination;
		BlockPos hint = BlockPos.containing(destination.x, destination.y, destination.z);
		if (!level.hasChunkAt(hint)) return destination;
		return WorldUtil.standable(level, destination.x, destination.y, destination.z);
	}
}
