package dev.nullcannon.architect;

/** One coherent, full-block palette that the existing item-on-block builder can place exactly. */
public record MaterialPalette(String foundation, String wall, String timber, String roof, String accent, String glass) {
	public MaterialPalette {
		foundation = normalize(foundation);
		wall = normalize(wall);
		timber = normalize(timber);
		roof = normalize(roof);
		accent = normalize(accent);
		glass = normalize(glass);
	}

	private static String normalize(String id) {
		if (id == null || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
			throw new IllegalArgumentException("Invalid namespaced block id: " + id);
		}
		return id;
	}

	public String key() {
		return foundation + '|' + wall + '|' + timber + '|' + roof + '|' + accent + '|' + glass;
	}
}
