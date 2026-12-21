package dev.nullcannon;

import java.security.SecureRandom;
import java.util.Set;
import net.minecraft.server.MinecraftServer;

/** Explicitly named NULL players documented by the Unstable Universe wiki. */
public final class NullNames {
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final String ROLE_NAME_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";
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

	/** The fixed NULL commander name requested by the server owner. */
	public static String commanderName(MinecraftServer server, Set<String> used) {
		String name = "___________";
		return available(server, used, name) ? name : null;
	}

	/** Returns a unique, randomized 4+2+4-character Colonel name with exactly two underscores. */
	public static String colonelName(MinecraftServer server, Set<String> used) {
		for (int attempt = 0; attempt < 1000; attempt++) {
			String name = randomRolePart(4) + "__" + randomRolePart(4);
			if (available(server, used, name)) {
				return name;
			}
		}
		return null;
	}

	private static String randomRolePart(int length) {
		StringBuilder out = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			out.append(ROLE_NAME_CHARS.charAt(RANDOM.nextInt(ROLE_NAME_CHARS.length())));
		}
		return out.toString();
	}

	/** Returns an unused documented NULL name, then a unique generated NULL name if the canonical pool is exhausted. */
	public static String generate(MinecraftServer server, Config cfg, Set<String> used) {
		for (int attempt = 0; attempt < CANONICAL_NAMES.length * 2; attempt++) {
			String name = CANONICAL_NAMES[RANDOM.nextInt(CANONICAL_NAMES.length)];
			if (available(server, used, name)) {
				return name;
			}
		}
		for (String name : CANONICAL_NAMES) {
			if (available(server, used, name)) {
				return name;
			}
		}
		for (int attempt = 0; attempt < 10000; attempt++) {
			String name = "NULL" + randomRolePart(12);
			if (available(server, used, name)) {
				return name;
			}
		}
		return null;
	}

	private static boolean available(MinecraftServer server, Set<String> used, String name) {
		for (String previous : used) {
			if (previous.equalsIgnoreCase(name)) {
				return false;
			}
		}
		for (var player : server.getPlayerList().getPlayers()) {
			if (player.getName().getString().equalsIgnoreCase(name)) {
				return false;
			}
		}
		return true;
	}
}
