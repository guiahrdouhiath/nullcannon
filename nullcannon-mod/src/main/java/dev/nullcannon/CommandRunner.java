package dev.nullcannon;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Locale;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec3;

/** Expands a JSON command template ({name}, {x}, {y}, {z}, {owner}, {team}, {dim}) and runs it using the target command API. */
public final class CommandRunner {
	/** Returned when the command text could not be parsed. */
	public static final int PARSE_ERROR = -1;
	/** Returned when the command crashed while running. */
	public static final int CRASH = -2;

	private static volatile CommandDispatcher<CommandSourceStack> commandDispatcher;

	private CommandRunner() {
	}

	static void setCommandDispatcher(CommandDispatcher<CommandSourceStack> dispatcher) {
		commandDispatcher = dispatcher;
	}

	static CommandDispatcher<CommandSourceStack> commandDispatcher() {
		return commandDispatcher;
	}

	static boolean hasRootCommand(String root) {
		CommandDispatcher<CommandSourceStack> dispatcher = commandDispatcher;
		return dispatcher != null && dispatcher.getRoot().getChild(root) != null;
	}

	public static String apply(String template, Map<String, String> vars) {
		String out = template == null ? "" : template;
		for (Map.Entry<String, String> e : vars.entrySet()) {
			out = out.replace("{" + e.getKey() + "}", e.getValue());
		}
		return out.strip();
	}

	public static String coord(double v) {
		return String.format(Locale.ROOT, "%.2f", v);
	}

	/**
	 * Runs one command line with full permissions, from {@code level} at {@code pos}, with feedback suppressed.
	 *
	 * @return the command result (usually the count of affected things), {@link #PARSE_ERROR} or {@link #CRASH}
	 */
	public static int run(MinecraftServer server, ServerLevel level, Vec3 pos, Map<String, String> vars, String template) {
		String command = apply(template, vars);
		if (command.isEmpty()) {
			return 0;
		}
		if (command.startsWith("/")) {
			command = command.substring(1);
		}
		CommandSourceStack source = server.createCommandSourceStack()
			.withPermission(PermissionSet.ALL_PERMISSIONS)
			.withLevel(level)
			.withPosition(pos)
			.withSuppressedOutput();
		try {
			return CommandCompatibility.execute(server, source, command);
		} catch (CommandSyntaxException e) {
			NullCannon.LOG.warn("[NULL Cannon] command could not be parsed: '{}' ({})", command, e.getMessage());
			return PARSE_ERROR;
		} catch (Throwable t) {
			NullCannon.LOG.error("[NULL Cannon] command crashed: '{}'", command, t);
			return CRASH;
		}
	}
}
