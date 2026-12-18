package dev.nullcannon;

import java.security.SecureRandom;
import java.util.Set;
import net.minecraft.server.MinecraftServer;

/**
 * Canonical NULL-style scrambled names used in the Unstable Universe, with a
 * generated fallback for unusually large volleys.
 * Minecraft names allow letters, digits and underscore only, max 16 characters.
 */
public final class NullNames {
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final String[] CANONICAL_NAMES = {
			"0234JKSKA029KZ", "0S2J1192SJ1", "120SIA0I2N21K3", "1U29SJ12SJKI3",
			"193UAND3DAHJHCI2", "2139XA92U9A", "219S21HNS12K", "2198SJ9OAP23KMJN",
			"2489UAHNIJ2JMZ", "8U2498QYHAEUHD", "903DKFASDA9J2", "913HAJNDIU29E8AZ",
			"9OOI3Q9C4MUQI", "J2OIUQADHFJ08NF", "KJFIU398AJNF", "0IS123JS12NS",
			"27UQWYAISUHD", "289UQWA98SYHFI", "29HJS2921JS", "298WAYSIUFHFJH",
			"298UQY98WEASFH", "298YAWIS7YH", "2U908WAYSIUFH", "2UIWYASIUFHAL20",
			"2UQW9A8SYFIJ290", "2Y9QAHW9AUSFOIUH", "92IU0QUSDFOUH", "B2UQWAO8SY",
			"D128S12UW1NSOK", "J280QYWAFH", "OI12UQWAYSHFIU", "WJASO8Y2A0IFX92",
			"SISWGY0", "SPF2UROSG", "TTDQYNHN2", "18HWFXTDL2", "YTIHW9CKVO42L"
	};

	private NullNames() {
	}

	public static String generate(MinecraftServer server, Config cfg, Set<String> used) {
		for (int attempt = 0; attempt < CANONICAL_NAMES.length * 2; attempt++) {
			String name = CANONICAL_NAMES[RANDOM.nextInt(CANONICAL_NAMES.length)];
			if (!used.contains(name) && server.getPlayerList().getPlayerByName(name) == null) {
				return name;
			}
		}

		int digits = Math.max(4, Math.min(10, cfg.nameHexDigits));
		for (int attempt = 0; attempt < 128; attempt++) {
			long bits = RANDOM.nextLong();
			String hex = Long.toHexString(bits).toUpperCase(java.util.Locale.ROOT);
			if (hex.length() < digits) {
				StringBuilder pad = new StringBuilder();
				for (int i = hex.length(); i < digits; i++) {
					pad.append('0');
				}
				hex = pad + hex;
			} else if (hex.length() > digits) {
				hex = hex.substring(hex.length() - digits);
			}
			String name = (cfg.namePrefix + hex).toUpperCase(java.util.Locale.ROOT);
			if (used.contains(name) || server.getPlayerList().getPlayerByName(name) != null) {
				continue;
			}
			return name;
		}
		// Practically unreachable: fall back to a timestamp based hash.
		return (cfg.namePrefix + Long.toHexString(System.nanoTime()).toUpperCase(java.util.Locale.ROOT).substring(0, digits))
			.toUpperCase(java.util.Locale.ROOT);
	}
}
