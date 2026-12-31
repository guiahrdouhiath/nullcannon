package dev.nullcannon.architect;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;

/** Deterministic high-level design sampler. Diversity retries have a strict finite bound. */
public final class BuildingConceptGenerator {
	private static final long RETRY_STEP = 0x9E3779B97F4A7C15L;

	private BuildingConceptGenerator() { }

	public static BuildingConcept generate(Request request) {
		if (request == null) throw new IllegalArgumentException("request is required");
		ArchitectureStyle style = request.style() == null ? styleForBiome(request.biome(), request.seed()) : request.style();
		Set<String> history = request.recentSignatures() == null ? Set.of() : request.recentSignatures();
		BuildingConcept selected = null;
		for (int attempt = 0; attempt < 6; attempt++) {
			BuildingConcept candidate = sample(style, request.biome(), request.seed() + RETRY_STEP * attempt, request.availableMaterials());
			selected = candidate;
			if (!history.contains(candidate.diversitySignature())) return candidate;
		}
		return selected;
	}

	private static BuildingConcept sample(ArchitectureStyle style, String biome, long seed, Set<String> available) {
		SplittableRandom random = new SplittableRandom(seed ^ ((long) style.ordinal() << 48));
		int mainWidth = random.nextInt(9, 15);
		int mainDepth = random.nextInt(8, 14);
		List<String> forms = switch (style) {
			case MEDIEVAL -> List.of("rectangular", "l-wing", "cross-wing", "courtyard");
			case ALPINE -> List.of("l-wing", "l-wing", "t-wing", "rectangular");
			case NORDIC -> List.of("rectangular", "cross-wing", "l-wing");
			case FANTASY -> List.of("towered", "l-wing", "cross-wing", "courtyard");
			case VILLAGE -> List.of("rectangular", "l-wing", "rectangular", "courtyard");
			case MODERN -> List.of("t-wing", "cross-wing", "courtyard", "rectangular");
		};
		String composition = forms.get(random.nextInt(forms.size()));
		if (composition.equals("t-wing")) mainWidth = Math.min(12, mainWidth);
		if (composition.equals("courtyard")) mainWidth = Math.max(11, mainWidth);
		int wingWidth = composition.equals("courtyard") ? random.nextInt(2, 4)
			: composition.equals("t-wing") ? random.nextInt(3, 6)
			: (composition.equals("l-wing") || composition.equals("cross-wing") ? random.nextInt(4, 7) : 0);
		int wingDepth = composition.equals("t-wing") ? random.nextInt(4, Math.max(5, mainDepth - 2))
			: (composition.equals("cross-wing") || composition.equals("courtyard") ? random.nextInt(4, 8) : 0);
		int width = mainWidth + (composition.equals("towered") ? 3 : 2)
			+ (composition.equals("l-wing") || composition.equals("cross-wing") ? wingWidth
			: composition.equals("t-wing") ? wingWidth * 2 : 0);
		int depth = 4 + mainDepth + wingDepth;
		int storyLimit = style == ArchitectureStyle.FANTASY || style == ArchitectureStyle.MEDIEVAL ? 3 : 2;
		int stories = random.nextInt(1, storyLimit + 1);
		if (style == ArchitectureStyle.MODERN && random.nextInt(4) == 0) stories = 1;
		boolean porch = random.nextInt(100) < (style == ArchitectureStyle.ALPINE || style == ArchitectureStyle.VILLAGE ? 82 : 58);
		boolean tower = style == ArchitectureStyle.FANTASY ? random.nextInt(100) < 72 : style == ArchitectureStyle.MEDIEVAL && random.nextInt(100) < 28;
		boolean balcony = stories > 1 && (style == ArchitectureStyle.ALPINE || style == ArchitectureStyle.MODERN || random.nextInt(4) == 0);
		RoofType roof = switch (style) {
			case ALPINE -> random.nextInt(5) == 0 ? RoofType.CROSS_GABLE : RoofType.GABLE;
			case MEDIEVAL -> random.nextInt(4) == 0 ? RoofType.TOWERED : RoofType.GABLE;
			case NORDIC -> random.nextInt(5) == 0 ? RoofType.HIP : RoofType.GABLE;
			case FANTASY -> switch (random.nextInt(4)) {
				case 0 -> RoofType.TOWERED;
				case 1 -> RoofType.MANSARD;
				case 2 -> RoofType.CROSS_GABLE;
				default -> RoofType.HIP;
			};
			case VILLAGE -> random.nextInt(4) == 0 ? RoofType.HIP : RoofType.GABLE;
			case MODERN -> random.nextBoolean() ? RoofType.FLAT_PARAPET : RoofType.MANSARD;
		};
		int pitch = style == ArchitectureStyle.ALPINE ? random.nextInt(3, 6) : random.nextInt(1, style == ArchitectureStyle.FANTASY ? 5 : 4);
		int rhythm = random.nextInt(2, 6);
		MaterialPalette palette = PaletteResolver.resolve(style, biome, available, seed);
		String signature = style.id() + ':' + composition + ':' + roof.name().toLowerCase(Locale.ROOT) + ':'
			+ width + 'x' + depth + ':' + stories + ':' + pitch + ':' + porch + ':' + tower + ':' + balcony + ':' + rhythm + ':' + palette.key();
		return new BuildingConcept(style, biome, "home", seed, width, depth, mainWidth, mainDepth, wingWidth, wingDepth,
			stories, composition, roof, pitch, porch, tower, balcony, rhythm, palette, signature);
	}

	private static ArchitectureStyle styleForBiome(String biome, long seed) {
		String value = biome == null ? "" : biome.toLowerCase(Locale.ROOT);
		if (value.contains("snow") || value.contains("ice") || value.contains("frozen") || value.contains("taiga")) return ArchitectureStyle.NORDIC;
		if (value.contains("mountain") || value.contains("grove") || value.contains("peak") || value.contains("meadow")) return ArchitectureStyle.ALPINE;
		if (value.contains("desert") || value.contains("savanna") || value.contains("plains")) return ArchitectureStyle.VILLAGE;
		return ArchitectureStyle.values()[new SplittableRandom(seed).nextInt(ArchitectureStyle.values().length)];
	}

	public record Request(ArchitectureStyle style, String biome, long seed, Set<String> availableMaterials, Set<String> recentSignatures) {
		public Request {
			availableMaterials = availableMaterials == null ? PaletteResolver.defaultVanillaMaterials() : Set.copyOf(availableMaterials);
			recentSignatures = recentSignatures == null ? Set.of() : Set.copyOf(recentSignatures);
		}
	}
}
