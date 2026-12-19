package dev.nullcannon;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Parses commander orders typed as plain chat, without a slash: {@code null "command"} or
 * {@code нулл «команда»}.
 *
 * <p>The primary entry point is the raw chat packet mixin ({@code ServerGamePacketListenerImpl#handleChat}).
 * It sees exactly what the player typed, before chat decorators, chat format mods or chat filters of other
 * mods can rewrite, prefix or drop the message. The Fabric {@code CHAT_MESSAGE} event is kept as a fallback
 * for messages that reach the broadcast step without passing through {@code handleChat}; a short de-duplication
 * window makes sure a message handled from the raw packet is not handled a second time by the event.
 */
public final class CommanderChat {
	private static final String[] PREFIXES = {"нулл", "null"};
	private static final String LEADING_SEPARATORS = ",:.!;—- \t";

	/** Last message that the raw chat hook already dispatched, used to skip the duplicate event callback. */
	private static UUID lastRawSender;
	private static long lastRawTick = Long.MIN_VALUE;
	private static String lastRawText;

	private CommanderChat() {
	}

	/** Called from the raw chat packet hook (mixin) for every message a player types in chat. */
	public static void onRawChat(ServerPlayer sender, String text) {
		if (sender == null || text == null) {
			return;
		}
		MinecraftServer server = sender.level().getServer();
		if (server == null) {
			return;
		}
		lastRawSender = sender.getUUID();
		lastRawText = text;
		lastRawTick = server.getTickCount();
		dispatch(server, sender, text);
	}

	/** Called from {@code ServerMessageEvents.CHAT_MESSAGE} as a fallback. */
	public static void onBroadcastChat(ServerPlayer sender, String text) {
		if (sender == null || text == null) {
			return;
		}
		MinecraftServer server = sender.level().getServer();
		if (server == null) {
			return;
		}
		long now = server.getTickCount();
		if (sender.getUUID().equals(lastRawSender) && now - lastRawTick <= 2L && text.equals(lastRawText)) {
			// Already handled from the raw packet; do not run the order twice.
			return;
		}
		dispatch(server, sender, text);
	}

	private static void dispatch(MinecraftServer server, ServerPlayer sender, String text) {
		String command = extractCommand(text);
		if (command == null) {
			return;
		}
		Runnable task = () -> {
			try {
				CannonManager.handleCommanderChat(server, sender, command);
			} catch (Throwable t) {
				NullCannon.LOG.error("[NULL Cannon] commander chat command '{}' from {} failed", command, sender.getName().getString(), t);
			}
		};
		if (server.isSameThread()) {
			task.run();
		} else {
			server.execute(task);
		}
	}

	/**
	 * Returns the text after the {@code null} / {@code нулл} prefix, or {@code null} when the message is not
	 * an order (different word, e.g. {@code nullify}, or nothing after the prefix).
	 */
	public static String extractCommand(String text) {
		if (text == null) {
			return null;
		}
		String trimmed = text.strip();
		for (String prefix : PREFIXES) {
			if (trimmed.length() < prefix.length() || !trimmed.regionMatches(true, 0, prefix, 0, prefix.length())) {
				continue;
			}
			String rest = trimmed.substring(prefix.length());
			if (!rest.isEmpty() && (Character.isLetterOrDigit(rest.charAt(0)) || rest.charAt(0) == '_')) {
				// "nullify", "нулловый" - an ordinary word, not an order.
				continue;
			}
			rest = rest.strip();
			while (!rest.isEmpty() && LEADING_SEPARATORS.indexOf(rest.charAt(0)) >= 0) {
				rest = rest.substring(1).strip();
			}
			return rest.isEmpty() ? null : rest;
		}
		return null;
	}

	/**
	 * Splits an order into words. Double quotes {@code "..."}, guillemets {@code «...»} and curly quotes
	 * {@code “...”} group words together; a group that still contains spaces is split again, so
	 * {@code «убейте «Nick»} and {@code "kill Nick"} both give {@code [убейте, Nick]}.
	 */
	public static List<String> tokenize(String text) {
		List<String> tokens = new ArrayList<>();
		if (text == null) {
			return tokens;
		}
		StringBuilder current = new StringBuilder();
		char closing = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (closing != 0) {
				if (c == closing) {
					closing = 0;
				} else {
					current.append(c);
				}
				continue;
			}
			switch (c) {
				case '"' -> closing = '"';
				case '«' -> closing = '»';
				case '“' -> closing = '”';
				case '„' -> closing = '“';
				default -> {
					if (Character.isWhitespace(c)) {
						if (current.length() > 0) {
							tokens.add(current.toString());
							current.setLength(0);
						}
					} else {
						current.append(c);
					}
				}
			}
		}
		if (current.length() > 0) {
			tokens.add(current.toString());
		}
		if (tokens.size() == 1 && tokens.get(0).indexOf(' ') >= 0) {
			return tokenize(tokens.get(0));
		}
		return tokens;
	}

	public static String joinLower(List<String> tokens, int from) {
		StringBuilder sb = new StringBuilder();
		for (int i = from; i < tokens.size(); i++) {
			if (sb.length() > 0) {
				sb.append(' ');
			}
			sb.append(tokens.get(i));
		}
		return sb.toString().toLowerCase(Locale.ROOT);
	}
}
