package dev.nullcannon.architect;

/** Immutable brief passed from concept selection to geometry planning. */
public record BuildingConcept(
	ArchitectureStyle style,
	String biome,
	String purpose,
	long seed,
	int width,
	int depth,
	int mainWidth,
	int mainDepth,
	int wingWidth,
	int wingDepth,
	int stories,
	String composition,
	RoofType roofType,
	int roofPitch,
	boolean porch,
	boolean tower,
	boolean balcony,
	int facadeRhythm,
	MaterialPalette palette,
	String diversitySignature
) {
	public BuildingConcept {
		if (style == null || roofType == null || palette == null) throw new IllegalArgumentException("Concept requires style, roof and palette");
		biome = biome == null || biome.isBlank() ? "plains" : biome.toLowerCase(java.util.Locale.ROOT);
		purpose = purpose == null || purpose.isBlank() ? "home" : purpose;
		composition = composition == null ? "rectangular" : composition;
		if (width < 7 || width > 24 || depth < 7 || depth > 24 || mainWidth < 7 || mainWidth > width
			|| mainDepth < 7 || mainDepth > depth || stories < 1 || stories > 3) {
			throw new IllegalArgumentException("Concept dimensions outside safe bounds");
		}
		if (roofPitch < 1 || roofPitch > 5) throw new IllegalArgumentException("Invalid roof pitch");
		if (facadeRhythm < 2 || facadeRhythm > 5) throw new IllegalArgumentException("Invalid facade rhythm");
	}
}
