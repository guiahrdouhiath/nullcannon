package dev.nullcannon.architect;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Generated sparse structure plus provenance and design metadata; coordinates are relative to the build origin. */
public record BuildManifest(
	String id,
	String displayName,
	ArchitectureStyle style,
	String biome,
	long seed,
	String composition,
	RoofType roofType,
	MaterialPalette palette,
	int width,
	int height,
	int depth,
	GridPos entry,
	int roofBaseY,
	String diversitySignature,
	String fingerprint,
	Map<GridPos, String> blocks,
	List<Room> rooms,
	List<String> features
) {
	public BuildManifest {
		if (style == null || roofType == null || palette == null || entry == null) throw new IllegalArgumentException("manifest metadata is incomplete");
		if (width < 1 || height < 1 || depth < 1) throw new IllegalArgumentException("manifest dimensions must be positive");
		TreeMap<GridPos, String> sorted = new TreeMap<>(blocks == null ? Map.of() : blocks);
		blocks = Collections.unmodifiableMap(new LinkedHashMap<>(sorted));
		rooms = List.copyOf(rooms == null ? List.of() : rooms);
		features = List.copyOf(features == null ? List.of() : features);
		biome = biome == null ? "plains" : biome;
		composition = composition == null ? "rectangular" : composition;
		diversitySignature = diversitySignature == null ? "" : diversitySignature;
			String computed = fingerprint == null || fingerprint.isBlank()
				? fingerprint(style, biome, composition, roofType, palette, width, height, depth, entry, roofBaseY, diversitySignature, blocks, rooms, features)
				: fingerprint;
			fingerprint = computed;
		if (id == null || id.isBlank()) id = "architect_" + fingerprint(blocks).substring(0, 16);
		if (displayName == null || displayName.isBlank()) displayName = style.name() + " " + composition + " house";
	}

	/** Stable identity of the actual sparse geometry, independent of design/provenance metadata. */
	public String geometryFingerprint() {
		return fingerprint(blocks);
	}

	public BuildManifest withBlocks(Map<GridPos, String> replacement, List<String> notes) {
		return new BuildManifest(null, displayName, style, biome, seed, composition, roofType, palette, width, height, depth,
			entry, roofBaseY, diversitySignature, null, replacement, rooms, notes == null ? features : notes);
	}

	public static String fingerprint(Map<GridPos, String> blocks) {
		return hashCanonical(new TreeMap<>(blocks).entrySet().stream()
			.map(entry -> entry.getKey().x() + "," + entry.getKey().y() + "," + entry.getKey().z() + "=" + entry.getValue())
			.toList());
	}

	private static String fingerprint(ArchitectureStyle style, String biome, String composition, RoofType roofType,
		MaterialPalette palette, int width, int height, int depth, GridPos entry, int roofBaseY, String diversitySignature,
		Map<GridPos, String> blocks, List<Room> rooms, List<String> features) {
		List<String> canonical = new ArrayList<>();
		canonical.add("style=" + style.id());
		canonical.add("biome=" + biome);
		canonical.add("composition=" + composition);
		canonical.add("roof=" + roofType.name());
		canonical.add("palette=" + palette.key());
		canonical.add("size=" + width + "x" + height + "x" + depth);
		canonical.add("entry=" + entry.x() + "," + entry.y() + "," + entry.z());
		canonical.add("roofBase=" + roofBaseY);
		canonical.add("diversity=" + diversitySignature);
		new TreeMap<>(blocks).forEach((pos, state) -> canonical.add("block=" + pos.x() + "," + pos.y() + "," + pos.z() + "=" + state));
		rooms.stream().sorted(java.util.Comparator.comparing(Room::id)).forEach(room -> canonical.add("room=" + room.id() + ":" + room.floor()
			+ ":" + room.minX() + "," + room.minZ() + "," + room.maxX() + "," + room.maxZ() + ":" + room.function()
			+ ":" + room.connections().stream().sorted().toList()));
		features.stream().sorted().forEach(feature -> canonical.add("feature=" + feature));
		return hashCanonical(canonical);
	}

	private static String hashCanonical(List<String> canonical) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			canonical.forEach(value -> digest.update((value + "\n").getBytes(StandardCharsets.UTF_8)));
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", impossible);
		}
	}

	public record Room(String id, int floor, int minX, int minZ, int maxX, int maxZ, String function, List<String> connections) {
		public Room {
			id = id == null ? "room" : id;
			function = function == null ? "living" : function;
			connections = List.copyOf(connections == null ? List.of() : new ArrayList<>(connections));
		}
	}
}
