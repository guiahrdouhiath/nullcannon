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
		"0234jkska029kz", "0s2j1192sj1", "120sia0i2n21k3", "1u29sj12sjki3",
		"193uand3dahjhci2", "2139xa92u9a", "219s21hns12k", "2198sj9oap23kmjn",
		"2489uahnij2jmz", "8u2498qyhaeuhd", "903dkfasda9j2", "913hajndiu29e8az",
		"9ooi3q9c4muqi", "j2oiuqadhfj08nf", "kjfiu398ajnf", "0is123js12ns",
		"27uqwyaisuhd", "289uqwa98syhfi", "29hjs2921js", "298waysiufhfjh",
		"298uqy98weasfh", "298yawis7yh", "2u908waysiufh", "2uiwyasiufhal20",
		"2uqw9a8syfij290", "2y9qahw9ausfoiuh", "92iu0qusdfouh", "b2uqwao8sy",
		"d128s12uw1nsok", "j280qywafh", "oi12uqwayshfiu", "wjaso8y2a0ifx92",
		"SIswgy0", "SPF2UroSG", "TTdqynHN2", "18HWfxtDL2", "Ytihw9CkvO42l"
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
			String name = cfg.namePrefix + hex;
			if (used.contains(name) || server.getPlayerList().getPlayerByName(name) != null) {
				continue;
			}
			return name;
		}
		// Practically unreachable: fall back to a timestamp based hash.
		return cfg.namePrefix + Long.toHexString(System.nanoTime()).toUpperCase(java.util.Locale.ROOT).substring(0, digits);
	}
}
