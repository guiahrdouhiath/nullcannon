package dev.nullcannon.architect;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;

/** Resolves a consistent palette from registry-checked full-block candidates, never random unrelated colors. */
public final class PaletteResolver {
	private static final List<String> STONE = List.of("minecraft:stone_bricks", "minecraft:cobblestone", "minecraft:andesite", "minecraft:cobbled_deepslate");
	private static final List<String> DARK_STONE = List.of("minecraft:deepslate_bricks", "minecraft:deepslate_tiles", "minecraft:polished_blackstone_bricks", "minecraft:stone_bricks");
	private static final List<String> LIGHT_STONE = List.of("minecraft:stone_bricks", "minecraft:calcite", "minecraft:quartz_block", "minecraft:andesite");
	private static final List<String> TIMBER = List.of("minecraft:oak_planks", "minecraft:spruce_planks", "minecraft:dark_oak_planks", "minecraft:birch_planks");
	private static final List<String> ROOF_WOOD = List.of("minecraft:spruce_planks", "minecraft:dark_oak_planks", "minecraft:oak_planks", "minecraft:deepslate_tiles");
	private static final List<String> CONTRAST = List.of("minecraft:dark_oak_planks", "minecraft:polished_andesite", "minecraft:stone_bricks", "minecraft:bricks");
	private static final List<String> GLASS = List.of("minecraft:glass", "minecraft:light_gray_stained_glass", "minecraft:white_stained_glass", "minecraft:cyan_stained_glass");

	private PaletteResolver() { }

	/** All choices are ordinary full block items; custom or unavailable choices are substituted, not emitted. */
	public static Set<String> defaultVanillaMaterials() {
		return Set.of(
			"minecraft:stone_bricks", "minecraft:cobblestone", "minecraft:andesite", "minecraft:cobbled_deepslate",
			"minecraft:deepslate_bricks", "minecraft:deepslate_tiles", "minecraft:polished_blackstone_bricks",
			"minecraft:calcite", "minecraft:quartz_block", "minecraft:oak_planks", "minecraft:spruce_planks",
			"minecraft:dark_oak_planks", "minecraft:birch_planks", "minecraft:polished_andesite", "minecraft:bricks",
			"minecraft:glass", "minecraft:light_gray_stained_glass", "minecraft:white_stained_glass", "minecraft:cyan_stained_glass");
	}

	public static MaterialPalette resolve(ArchitectureStyle style, String biome, Set<String> available, long seed) {
		if (style == null) throw new IllegalArgumentException("architecture style is required");
		Set<String> usable = available == null ? Set.of() : Set.copyOf(available);
		if (usable.isEmpty()) throw new IllegalArgumentException("at least one available material is required");
		String climate = biome == null ? "plains" : biome.toLowerCase(Locale.ROOT);
		SplittableRandom random = new SplittableRandom(seed ^ style.ordinal() * 0x9E3779B97F4A7C15L ^ climate.hashCode());
		List<String> stone = style == ArchitectureStyle.NORDIC || style == ArchitectureStyle.FANTASY ? DARK_STONE : STONE;
		List<String> walls = style == ArchitectureStyle.MODERN ? LIGHT_STONE : TIMBER;
		List<String> roofs = (style == ArchitectureStyle.ALPINE || style == ArchitectureStyle.NORDIC || style == ArchitectureStyle.MEDIEVAL)
			? ROOF_WOOD : (style == ArchitectureStyle.MODERN ? LIGHT_STONE : DARK_STONE);
		List<String> accent = style == ArchitectureStyle.MODERN ? LIGHT_STONE : CONTRAST;
		if (climate.contains("snow") || climate.contains("frozen") || climate.contains("taiga") || climate.contains("grove")) {
			walls = style == ArchitectureStyle.MODERN ? LIGHT_STONE : List.of("minecraft:spruce_planks", "minecraft:dark_oak_planks", "minecraft:oak_planks");
			roofs = List.of("minecraft:deepslate_tiles", "minecraft:spruce_planks", "minecraft:dark_oak_planks");
		}
		if (climate.contains("desert") || climate.contains("badlands") || climate.contains("savanna")) {
			stone = LIGHT_STONE;
			walls = style == ArchitectureStyle.MODERN ? LIGHT_STONE : List.of("minecraft:birch_planks", "minecraft:oak_planks", "minecraft:bricks");
			roofs = List.of("minecraft:bricks", "minecraft:dark_oak_planks", "minecraft:stone_bricks");
		}
		return new MaterialPalette(
			pick(stone, usable, random), pick(walls, usable, random), pick(TIMBER, usable, random),
			pick(roofs, usable, random), pick(accent, usable, random), pick(GLASS, usable, random));
	}

	private static String pick(List<String> candidates, Set<String> available, SplittableRandom random) {
		List<String> matches = candidates.stream().filter(available::contains).distinct().toList();
		if (!matches.isEmpty()) return matches.get(random.nextInt(matches.size()));
		for (String fallback : List.of("minecraft:stone_bricks", "minecraft:oak_planks", "minecraft:glass")) {
			if (available.contains(fallback)) return fallback;
		}
		throw new IllegalArgumentException("available materials contain no compatible palette candidate");
	}
}
