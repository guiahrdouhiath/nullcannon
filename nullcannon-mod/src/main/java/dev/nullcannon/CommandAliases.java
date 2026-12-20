package dev.nullcannon;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Shared matching rules for natural-language mining orders and Cyrillic spellings of bot names. */
public final class CommandAliases {
	private static final Set<String> MINING_VERBS = Set.of(
		"копай", "копайте", "вскопай", "вскопайте", "вскопать", "накопай", "накопайте", "накопать",
		"добыть", "добудь", "добудьте", "добывай", "добывайте", "добывать",
		"выкопай", "выкопайте", "выкопать", "раскопай", "раскопайте", "раскопать", "подкопай", "подкопайте", "копни",
		"наруби", "нарубите", "нарубить", "руби", "рубите", "сруби", "срубите", "срубить", "выруби", "вырубите", "вырубить",
		"собери", "соберите", "собирать",
		"mine", "dig", "excavate", "harvest", "gather", "collect", "chop", "cut", "fell", "break");
	private static final Set<String> TWO_WORD_MINING_VERBS = Set.of(
		"chop down", "cut down", "dig up", "dig out", "mine out", "gather up", "collect up", "break down");
	private static final List<String> COURTESY_PREFIXES = List.of(
		"i need you to", "i want you to", "я хочу чтобы", "не мог бы ты", "не могли бы вы",
		"could you", "can you", "would you", "можешь ли ты", "можете ли вы",
		"please", "пожалуйста", "можешь", "можете", "сможешь", "сможете", "помоги", "помогите", "давай", "давайте", "можно");

	private CommandAliases() {
	}

	/** Returns the first mining-verb token after optional courtesy words, or {@code -1}. */
	public static int findMiningVerbStart(List<String> tokens) {
		int index = 0;
		boolean skipped;
		do {
			skipped = false;
			for (String prefix : COURTESY_PREFIXES) {
				String[] words = prefix.split(" ");
				if (index + words.length > tokens.size()) continue;
				boolean match = true;
				for (int j = 0; j < words.length; j++) {
					if (!clean(tokens.get(index + j)).equalsIgnoreCase(words[j])) {
						match = false;
						break;
					}
				}
				if (match) {
					index += words.length;
					skipped = true;
					break;
				}
			}
		} while (skipped && index < tokens.size());

		return miningVerbLength(tokens, index) > 0 ? index : -1;
	}

	/** Returns how many tokens form a mining verb at {@code start}, or zero if it is not a mining verb. */
	public static int miningVerbLength(List<String> tokens, int start) {
		if (start < 0 || start >= tokens.size()) return 0;
		if (start + 1 < tokens.size()) {
			String pair = clean(tokens.get(start)) + " " + clean(tokens.get(start + 1));
			if (TWO_WORD_MINING_VERBS.contains(pair.toLowerCase(Locale.ROOT))) return 2;
		}
		return MINING_VERBS.contains(clean(tokens.get(start)).toLowerCase(Locale.ROOT)) ? 1 : 0;
	}

	/** Matches names exactly after converting Russian Cyrillic to the user's Latin-style spelling. */
	public static boolean namesMatch(String left, String right) {
		return left != null && right != null && !left.isBlank() && !right.isBlank()
			&& nameKey(left).equals(nameKey(right));
	}

	private static String nameKey(String value) {
		String normalized = Normalizer.normalize(value.strip(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
		StringBuilder result = new StringBuilder(normalized.length());
		for (int i = 0; i < normalized.length(); i++) {
			char c = normalized.charAt(i);
			String latin = switch (c) {
				case 'а' -> "a";
				case 'б' -> "b";
				case 'в' -> "w";
				case 'г' -> "g";
				case 'д' -> "d";
				case 'е', 'ё', 'э' -> "e";
				case 'ж' -> "zh";
				case 'з' -> "z";
				case 'и' -> "i";
				case 'й' -> "y";
				case 'к' -> "k";
				case 'л' -> "l";
				case 'м' -> "m";
				case 'н' -> "n";
				case 'о' -> "o";
				case 'п' -> "p";
				case 'р' -> "r";
				case 'с' -> "s";
				case 'т' -> "t";
				case 'у' -> "u";
				case 'ф' -> "f";
				case 'х' -> "h";
				case 'ц' -> "c";
				case 'ч' -> "ch";
				case 'ш' -> "sh";
				case 'щ' -> "shch";
				case 'ы' -> "y";
				case 'ю' -> "yu";
				case 'я' -> "ya";
				case 'ъ', 'ь' -> "";
				default -> String.valueOf(c);
			};
			result.append(latin);
		}
		return result.toString();
	}

	private static String clean(String token) {
		return token.strip().replaceAll("^[,.:;!?]+|[,.:;!?]+$", "");
	}
}
