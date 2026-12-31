package dev.nullcannon;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Explicit VexBot reflection boundary; session state and task lifecycle remain in CannonSession. */
final class TeamMineAdapter {
	private TeamMineAdapter() {
	}

	static boolean start(String team, ServerLevel level, BlockPos min, BlockPos max,
		BiPredicate<ServerLevel, BlockPos> filter) {
		try {
			Class<?> teamMine = Class.forName("vexbot.march.TeamMine");
			Method start = teamMine.getMethod("startFiltered", String.class, ServerLevel.class,
				BlockPos.class, BlockPos.class, BiPredicate.class);
			return start.invoke(null, team, level, min, max, filter) != null;
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.error("[NULL Cannon] could not start VexBot TeamMine for team {}", team, e);
			return false;
		}
	}

	static boolean isActive(String team) {
		try {
			Class<?> teamMine = Class.forName("vexbot.march.TeamMine");
			return teamMine.getMethod("get", String.class).invoke(null, team) != null;
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.error("[NULL Cannon] could not inspect VexBot TeamMine state for {}", team, e);
			return false;
		}
	}

	static void stop(String team) {
		try {
			Class<?> teamMine = Class.forName("vexbot.march.TeamMine");
			teamMine.getMethod("stop", String.class).invoke(null, team);
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.warn("[NULL Cannon] could not stop VexBot TeamMine for {}: {}", team, e.toString());
		}
	}

	static boolean assignBot(String team, String botName) {
		try {
			Class<?> teamManager = Class.forName("vexbot.team.TeamManager");
			Object result = teamManager.getMethod("addBotsToTeam", String.class, Collection.class)
				.invoke(null, team, List.of(botName));
			if (result instanceof Number number && number.intValue() > 0) return true;
			Object current = teamManager.getMethod("getTeamForBot", String.class).invoke(null, botName);
			if (current == null) return false;
			Object currentName = current.getClass().getMethod("getName").invoke(current);
			return currentName instanceof String name && name.equalsIgnoreCase(team);
		} catch (ReflectiveOperationException | LinkageError e) {
			NullCannon.LOG.error("[NULL Cannon] could not move {} into VexBot team {}", botName, team, e);
			return false;
		}
	}
}
