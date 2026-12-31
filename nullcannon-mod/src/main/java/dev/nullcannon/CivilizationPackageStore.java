package dev.nullcannon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Bounded, lazy reader for offline litematic2wp output.
 *
 * The store validates manifests and package sizes but deliberately does not place
 * blocks. A later executor consumes one validated package at a time on the server
 * thread, keeping the full civilization out of memory.
 */
public final class CivilizationPackageStore {
	private static final int MAX_MANIFEST_BYTES = 4 * 1024 * 1024;
	private static final int MAX_PACKAGE_BYTES = 64 * 1024 * 1024;
	public static final String DEFAULT_HOUSE_ID = "default_house";
	private static final String DEFAULT_HOUSE_RESOURCE = "/data/nullcannon/civilizations/default_house/";
	private static final List<String> DEFAULT_HOUSE_FILES = List.of("manifest.json", "wp_00000.json");
	private static final Map<String, Manifest> MANIFESTS = new LinkedHashMap<>();
	private static Path root;

	private CivilizationPackageStore() {
	}

	public static synchronized void reload() {
		root = FabricLoader.getInstance().getConfigDir().resolve("nullcannon").resolve("civilizations");
		MANIFESTS.clear();
		try {
			Files.createDirectories(root);
			installDefaultHouse();
		}
		catch (IOException e) {
			NullCannon.LOG.warn("[NULL Cannon] could not initialize runtime structure directory {}: {}", root, e.toString());
		}
		try (var stream = Files.list(root)) {
			stream.filter(Files::isDirectory).sorted().forEach(CivilizationPackageStore::loadManifestSafely);
		} catch (IOException e) {
			NullCannon.LOG.warn("[NULL Cannon] could not scan civilizations: {}", e.toString());
		}
		NullCannon.LOG.info("[NULL Cannon] loaded {} civilization manifest(s)", MANIFESTS.size());
	}

	private static void installDefaultHouse() throws IOException {
		Path directory = root.resolve(DEFAULT_HOUSE_ID);
		if (Files.isRegularFile(directory.resolve("manifest.json"))) return;
		Files.createDirectories(directory);
		for (String fileName : DEFAULT_HOUSE_FILES) {
			Path destination = directory.resolve(fileName);
			if (Files.exists(destination)) continue;
			try (InputStream input = CivilizationPackageStore.class.getResourceAsStream(DEFAULT_HOUSE_RESOURCE + fileName)) {
				if (input == null) throw new IOException("missing bundled house resource " + fileName);
				Files.copy(input, destination);
			}
		}
	}

	public static synchronized List<Manifest> manifests() {
		return List.copyOf(MANIFESTS.values());
	}

	public static synchronized List<Manifest> civilizationManifests() {
		return MANIFESTS.values().stream().filter(manifest -> !DEFAULT_HOUSE_ID.equals(manifest.id())).toList();
	}

	public static synchronized Manifest manifest(String id) {
		return MANIFESTS.get(id);
	}

	public static synchronized Manifest civilizationManifest(String id) {
		return DEFAULT_HOUSE_ID.equals(id) ? null : MANIFESTS.get(id);
	}

	/** Reads exactly one package and validates its bounded sparse shape. */
	public static synchronized WorkPackage readPackage(String id, String packageName) throws IOException {
		Manifest manifest = MANIFESTS.get(id);
		if (manifest == null) throw new IOException("unknown civilization: " + id);
		if (!manifest.packages().contains(packageName)) throw new IOException("package is not listed by manifest: " + packageName);
		Path file = safeChild(manifest.directory(), packageName);
		if (!Files.isRegularFile(file)) throw new IOException("package does not exist: " + packageName);
		if (Files.size(file) > MAX_PACKAGE_BYTES) throw new IOException("package exceeds " + MAX_PACKAGE_BYTES + " bytes: " + packageName);
		JsonObject root = parseObject(Files.readString(file, StandardCharsets.UTF_8), "package " + packageName);
		JsonArray blocks = requireArray(root, "blocks");
		if (blocks.size() > Config.get().civilization.maxWorkPackageBlocks) {
			throw new IOException("package exceeds configured block limit: " + packageName);
		}
		List<BlockEntry> entries = new ArrayList<>(blocks.size());
		for (JsonElement element : blocks) {
			if (!element.isJsonObject()) throw new IOException("block entry is not an object: " + packageName);
			JsonObject block = element.getAsJsonObject();
			JsonArray position = requireArray(block, "p");
			if (position.size() != 3 || !block.has("s") || !block.get("s").isJsonPrimitive()) {
				throw new IOException("invalid sparse block entry: " + packageName);
			}
			entries.add(new BlockEntry(position.get(0).getAsInt(), position.get(1).getAsInt(), position.get(2).getAsInt(), block.get("s").getAsString()));
		}
		return new WorkPackage(id, packageName, List.copyOf(entries));
	}

	private static void loadManifestSafely(Path directory) {
		try {
			Manifest manifest = readManifest(directory);
			Manifest existing = MANIFESTS.get(manifest.id());
			if (existing != null) {
				NullCannon.LOG.warn("[NULL Cannon] skipped duplicate civilization id {} at {}; already loaded from {}",
					manifest.id(), directory, existing.directory());
				return;
			}
			MANIFESTS.put(manifest.id(), manifest);
		} catch (Exception e) {
			NullCannon.LOG.warn("[NULL Cannon] skipped invalid civilization manifest {}: {}", directory, e.toString());
		}
	}

	/** Registers a previously validated AI project using the same on-disk manifest contract as imported packages. */
	public static synchronized Manifest registerGeneratedManifest(Path directory) throws IOException {
		Manifest manifest = readManifest(directory);
		if (!"ai_architect".equals(manifest.source())) throw new IOException("manifest is not an AI Architect project");
		validateGeneratedPackages(manifest);
		Manifest existing = MANIFESTS.get(manifest.id());
		if (existing != null && (!"ai_architect".equals(existing.source())
			|| !existing.directory().toAbsolutePath().normalize().equals(manifest.directory().toAbsolutePath().normalize()))) {
			throw new IOException("generated civilization ID collides with an existing manifest: " + manifest.id());
		}
		MANIFESTS.put(manifest.id(), manifest);
		return manifest;
	}

	/** Deep but bounded integrity check used only for generated projects before runtime registration. */
	private static void validateGeneratedPackages(Manifest manifest) throws IOException {
		if (manifest.packages().isEmpty() || manifest.packages().size() > 512) throw new IOException("generated project has an invalid package count");
		Map<dev.nullcannon.architect.GridPos, String> geometry = new LinkedHashMap<>();
		for (String packageName : manifest.packages()) {
			Path file = safeChild(manifest.directory(), packageName);
			if (!Files.isRegularFile(file) || Files.size(file) > MAX_PACKAGE_BYTES) throw new IOException("generated work package is missing or oversized: " + packageName);
			JsonObject packageJson = parseObject(Files.readString(file, StandardCharsets.UTF_8), "generated package " + packageName);
			JsonArray entries = requireArray(packageJson, "blocks");
			if (entries.isEmpty() || entries.size() > Config.get().civilization.maxWorkPackageBlocks) {
				throw new IOException("generated work package has an invalid block count: " + packageName);
			}
			for (JsonElement element : entries) {
				if (!element.isJsonObject()) throw new IOException("generated sparse block is not an object: " + packageName);
				JsonObject block = element.getAsJsonObject();
				JsonArray position = requireArray(block, "p");
				if (position.size() != 3 || !block.has("s") || !block.get("s").isJsonPrimitive()) {
					throw new IOException("invalid generated sparse block record: " + packageName);
				}
				int x = readCoordinate(position.get(0), packageName);
				int y = readCoordinate(position.get(1), packageName);
				int z = readCoordinate(position.get(2), packageName);
				String state = block.get("s").getAsString();
				if (!state.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IOException("invalid generated block state: " + state);
				Bounds bounds = manifest.bounds();
				if (bounds != null && (x < bounds.minX() || x > bounds.maxX() || y < bounds.minY() || y > bounds.maxY()
					|| z < bounds.minZ() || z > bounds.maxZ())) throw new IOException("generated block exceeds declared bounds: " + x + "," + y + "," + z);
				dev.nullcannon.architect.GridPos point = new dev.nullcannon.architect.GridPos(x, y, z);
				if (geometry.putIfAbsent(point, state) != null) throw new IOException("duplicate generated block coordinate: " + point);
				if (geometry.size() > dev.nullcannon.architect.ArchitecturalPlanner.MAX_BLOCKS) throw new IOException("generated project exceeds block count limit");
			}
		}
		if (manifest.totalNonAirBlocks() >= 0 && geometry.size() != manifest.totalNonAirBlocks()) {
			throw new IOException("generated manifest block count does not match its packages");
		}
		Path manifestFile = safeChild(manifest.directory(), "manifest.json");
		JsonObject json = parseObject(Files.readString(manifestFile, StandardCharsets.UTF_8), "generated manifest");
		if (json.has("geometry_fingerprint")
			&& !dev.nullcannon.architect.BuildManifest.fingerprint(geometry).equals(json.get("geometry_fingerprint").getAsString())) {
			throw new IOException("generated geometry checksum does not match its work packages");
		}
	}

	private static int readCoordinate(JsonElement element, String packageName) throws IOException {
		try {
			return element.getAsInt();
		} catch (RuntimeException e) {
			throw new IOException("invalid generated coordinate in " + packageName, e);
		}
	}

	private static Manifest readManifest(Path directory) throws IOException {
		Path file = safeChild(directory, "manifest.json");
		if (Files.size(file) > MAX_MANIFEST_BYTES) throw new IOException("manifest exceeds size limit");
		JsonObject json = parseObject(Files.readString(file, StandardCharsets.UTF_8), "manifest");
		String id = requireString(json, "id");
		if (!id.matches("[a-z0-9_.-]+")) throw new IOException("invalid civilization id: " + id);
		JsonArray packageArray = requireArray(json, "packages");
		List<String> packages = new ArrayList<>(packageArray.size());
		for (JsonElement element : packageArray) {
			if (!element.isJsonPrimitive()) throw new IOException("package name is not a string");
			String name = element.getAsString();
			if (!name.matches("wp_[0-9]{5}\\.json")) throw new IOException("unsafe package name: " + name);
			packages.add(name);
		}
		int count = json.has("total_non_air_blocks") ? json.get("total_non_air_blocks").getAsInt() : -1;
		Bounds bounds = readBounds(json);
		return new Manifest(id, json.has("display_name") ? json.get("display_name").getAsString() : id,
			directory, List.copyOf(packages), count, bounds,
			json.has("source") ? json.get("source").getAsString() : "imported",
			json.has("style") ? json.get("style").getAsString() : "",
			json.has("biome") ? json.get("biome").getAsString() : "",
			json.has("composition") ? json.get("composition").getAsString() : "",
			json.has("roof_type") ? json.get("roof_type").getAsString() : "",
			json.has("fingerprint") ? json.get("fingerprint").getAsString() : "",
			json.has("diversity_signature") ? json.get("diversity_signature").getAsString() : "");
	}

	private static Path safeChild(Path directory, String child) throws IOException {
		Path normalizedDirectory = directory.toAbsolutePath().normalize();
		Path candidate = normalizedDirectory.resolve(child).normalize();
		if (!candidate.startsWith(normalizedDirectory)) throw new IOException("path escapes civilization directory");
		return candidate;
	}

	private static JsonObject parseObject(String text, String label) throws IOException {
		try {
			JsonElement parsed = JsonParser.parseString(text);
			if (!parsed.isJsonObject()) throw new IOException(label + " is not an object");
			return parsed.getAsJsonObject();
		} catch (RuntimeException e) {
			throw new IOException("invalid JSON in " + label, e);
		}
	}

	private static JsonArray requireArray(JsonObject object, String key) throws IOException {
		if (!object.has(key) || !object.get(key).isJsonArray()) throw new IOException("missing array: " + key);
		return object.getAsJsonArray(key);
	}

	private static String requireString(JsonObject object, String key) throws IOException {
		if (!object.has(key) || !object.get(key).isJsonPrimitive()) throw new IOException("missing string: " + key);
		return object.get(key).getAsString();
	}

	private static Bounds readBounds(JsonObject manifest) throws IOException {
		if (!manifest.has("bounds")) return null;
		JsonObject object = manifest.getAsJsonObject("bounds");
		JsonArray min = requireArray(object, "min");
		JsonArray max = requireArray(object, "max");
		if (min.size() != 3 || max.size() != 3) throw new IOException("bounds min/max must each have three coordinates");
		int[] lower = {min.get(0).getAsInt(), min.get(1).getAsInt(), min.get(2).getAsInt()};
		int[] upper = {max.get(0).getAsInt(), max.get(1).getAsInt(), max.get(2).getAsInt()};
		for (int axis = 0; axis < 3; axis++) {
			if (lower[axis] > upper[axis]) throw new IOException("bounds min exceeds max");
		}
		return new Bounds(lower[0], lower[1], lower[2], upper[0], upper[1], upper[2]);
	}

	public record Manifest(String id, String displayName, Path directory, List<String> packages, int totalNonAirBlocks, Bounds bounds,
		String source, String style, String biome, String composition, String roofType, String fingerprint, String diversitySignature) {
		public Manifest(String id, String displayName, Path directory, List<String> packages, int totalNonAirBlocks, Bounds bounds) {
			this(id, displayName, directory, packages, totalNonAirBlocks, bounds, "imported", "", "", "", "", "", "");
		}

		public Manifest {
			packages = Collections.unmodifiableList(new ArrayList<>(packages));
		}
	}

	public record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
	}

	public record BlockEntry(int x, int y, int z, String state) {
	}

	public record WorkPackage(String civilizationId, String fileName, List<BlockEntry> blocks) {
		public WorkPackage {
			blocks = Collections.unmodifiableList(new ArrayList<>(blocks));
		}
	}
}
