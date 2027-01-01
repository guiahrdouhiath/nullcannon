package dev.nullcannon;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.server.MinecraftServer;

/** Minecraft 26.4+ serializable command APIs; selected by the Gradle compatibility profile. */
final class CommandCompatibility {
	private CommandCompatibility() {
	}

	static ArgumentType<String> wordArgument() {
		return StringArgument.word();
	}

	static ArgumentType<String> greedyStringArgument() {
		return StringArgument.greedyString();
	}

	static String stringValue(CommandContext<?> context, String name) {
		return StringArgument.getString(context, name);
	}

	static Predicate<CommandSourceStack> gamemasterPermission() {
		return Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS);
	}

	static int execute(MinecraftServer server, CommandSourceStack source, String command) throws CommandSyntaxException {
		AtomicInteger result = new AtomicInteger(CommandRunner.PARSE_ERROR);
		CommandSourceStack callbackSource = source.withCallback((successful, value) ->
			result.set(successful ? value : CommandRunner.PARSE_ERROR));
		server.getCommands().performPrefixedCommand(callbackSource, command);
		return result.get();
	}
}
