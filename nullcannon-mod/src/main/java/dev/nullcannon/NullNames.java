package dev.nullcannon;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Set;
import net.minecraft.server.MinecraftServer;

/**
 * NULL-style soldier names: uppercase hex hash with a prefix, e.g. {@code NULL_4F2A9C1B}.
 * Minecraft names allow letters, digits and underscore only, max 16 characters.
 */
public final class NullNames {
	private static final SecureRandom RANDOM = new SecureRandom();

	private NullNames() {
	}

	public static String generate(MinecraftServer server, Config cfg, Set<String> used) {
		int digits = Math.max(4, Math.min(10, cfg.nameHexDigits));
		for (int attempt = 0; attempt < 128; attempt++) {
			long bits = RANDOM.nextLong();
			String hex = Long.toHexString(bits).toUpperCase(Locale.ROOT);
			if (hex.length() < digits) {
				StringBuilder pad = new StringBuilder();
				for (int i = hex.length(); i < digits; i++) {
					pad.append('0');
				}
				hex = pad + hex;
			} else if (hex.length() > digits) {
				hex = hex.substring(hex.length() - digits);
			}
			String name = cfg.namePrefix + hex;
			if (used.contains(name) || server.getPlayerList().getPlayerByName(name) != null) {
				continue;
			}
			return name;
		}
		// Practically unreachable: fall back to a timestamp based hash.
		return cfg.namePrefix + Long.toHexString(System.nanoTime()).toUpperCase(Locale.ROOT).substring(0, digits);
	}
}
