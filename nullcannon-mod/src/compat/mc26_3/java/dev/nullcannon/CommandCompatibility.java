package dev.nullcannon;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;

/** Minecraft 26.3 command APIs; selected by the Gradle compatibility profile. */
final class CommandCompatibility {
	private CommandCompatibility() {
	}

	static ArgumentType<String> wordArgument() {
		return com.mojang.brigadier.arguments.StringArgumentType.word();
	}

	static ArgumentType<String> greedyStringArgument() {
		return com.mojang.brigadier.arguments.StringArgumentType.greedyString();
	}

	static String stringValue(CommandContext<?> context, String name) {
		return com.mojang.brigadier.arguments.StringArgumentType.getString(context, name);
	}

	static Predicate<CommandSourceStack> gamemasterPermission() {
		return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS);
	}

	static int execute(MinecraftServer server, CommandSourceStack source, String command) throws CommandSyntaxException {
		var dispatcher = CommandRunner.commandDispatcher();
		return dispatcher == null ? CommandRunner.PARSE_ERROR : dispatcher.execute(command, source);
	}
}
