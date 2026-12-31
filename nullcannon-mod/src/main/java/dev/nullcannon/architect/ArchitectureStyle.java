package dev.nullcannon.architect;

import java.util.Locale;

/** Extensible architectural families; each style controls composition as well as materials. */
public enum ArchitectureStyle {
	MEDIEVAL,
	ALPINE,
	NORDIC,
	FANTASY,
	VILLAGE,
	MODERN;

	public static ArchitectureStyle parse(String value) {
		if (value == null || value.isBlank() || value.equalsIgnoreCase("auto")) return null;
		String normalized = value.strip().toLowerCase(Locale.ROOT);
		return switch (normalized) {
			case "medieval", "средневековый", "средневековая", "средневековое" -> MEDIEVAL;
			case "alpine", "альпийский", "альпийская", "шале" -> ALPINE;
			case "nordic", "северный", "северная", "скандинавский" -> NORDIC;
			case "fantasy", "фэнтези", "фантазия" -> FANTASY;
			case "village", "деревенский", "деревенская", "деревня" -> VILLAGE;
			case "modern", "современный", "современная", "современное" -> MODERN;
			default -> null;
		};
	}

	public String id() {
		return name().toLowerCase(Locale.ROOT);
	}
}
