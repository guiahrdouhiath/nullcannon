package dev.nullcannon.architect;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Persistent catalog for validated AI designs; imported manifests remain separate, untouched assets. */
public final class StructureLibrary {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final int MAX_CATALOG_SCAN = 512;

	private StructureLibrary() { }

	public static Set<String> recentDiversitySignatures(Path civilizationRoot, int requestedLimit) throws IOException {
		if (civilizationRoot == null || !Files.isDirectory(civilizationRoot)) return Set.of();
		int limit = Math.max(0, Math.min(MAX_CATALOG_SCAN, requestedLimit));
		if (limit == 0) return Set.of();
		List<Path> projects;
		try (var stream = Files.list(civilizationRoot)) {
			projects = stream.filter(path -> path.getFileName().toString().startsWith("architect_"))
				.filter(Files::isDirectory).sorted(java.util.Comparator
					.comparingLong((Path path) -> path.toFile().lastModified()).reversed()
					.thenComparing(path -> path.getFileName().toString()))
				.limit(MAX_CATALOG_SCAN).toList();
		}
		LinkedHashSet<String> signatures = new LinkedHashSet<>();
		for (Path project : projects) {
			Path manifest = project.resolve("manifest.json");
			if (!Files.isRegularFile(manifest) || Files.size(manifest) > 1_000_000) continue;
			try {
				JsonObject json = GSON.fromJson(Files.readString(manifest, StandardCharsets.UTF_8), JsonObject.class);
				if (json != null && json.has("diversity_signature")) signatures.add(json.get("diversity_signature").getAsString());
			} catch (RuntimeException ignored) {
				// A corrupt catalog entry is skipped; it remains visible to the runtime manifest validator.
			}
			if (signatures.size() >= limit) break;
		}
		return Set.copyOf(signatures);
	}

	/** Uses the dominant style of recent generated buildings; the newest style wins a frequency tie. */
	public static ArchitectureStyle preferredStyle(Path civilizationRoot) throws IOException {
		if (civilizationRoot == null || !Files.isDirectory(civilizationRoot)) return null;
		List<Path> projects;
		try (var stream = Files.list(civilizationRoot)) {
			projects = stream.filter(path -> path.getFileName().toString().startsWith("architect_"))
				.filter(Files::isDirectory).sorted(java.util.Comparator
					.comparingLong((Path path) -> path.toFile().lastModified()).reversed()
					.thenComparing(path -> path.getFileName().toString()))
				.limit(MAX_CATALOG_SCAN).toList();
		}
		Map<ArchitectureStyle, Integer> frequency = new HashMap<>();
		ArchitectureStyle preferred = null;
		int bestFrequency = 0;
		int accepted = 0;
		for (Path project : projects) {
			Path manifest = project.resolve("manifest.json");
			if (!Files.isRegularFile(manifest) || Files.size(manifest) > 1_000_000) continue;
			try {
				JsonObject json = GSON.fromJson(Files.readString(manifest, StandardCharsets.UTF_8), JsonObject.class);
				if (json == null || !json.has("source") || !json.get("source").getAsString().equals("ai_architect") || !json.has("style")) continue;
				ArchitectureStyle style = ArchitectureStyle.parse(json.get("style").getAsString());
				if (style == null) continue;
				int count = frequency.merge(style, 1, Integer::sum);
				if (count > bestFrequency) { preferred = style; bestFrequency = count; }
				if (++accepted >= 24) break;
			} catch (RuntimeException ignored) {
				// A corrupt generated entry cannot change the civilization's preferred style.
			}
		}
		return preferred;
	}

	/** Saves one complete project via staging directory and atomic rename; identical geometry uses the same ID. */
	public static SavedProject save(Path civilizationRoot, BuildManifest project, int packageBlockLimit) throws IOException {
		if (civilizationRoot == null || project == null) throw new IOException("catalog root and project are required");
		if (!project.id().matches("architect_[a-f0-9]{16}")) throw new IOException("unsafe generated project ID");
		Files.createDirectories(civilizationRoot);
		List<StructureRenderer.WorkPackage> workPackages;
		try {
			workPackages = StructureRenderer.toWorkPackages(project, packageBlockLimit);
		} catch (IllegalArgumentException e) {
			throw new IOException("could not partition generated project", e);
		}
		Path destination = civilizationRoot.resolve(project.id()).normalize();
		if (!destination.getParent().equals(civilizationRoot.toAbsolutePath().normalize())
			&& !destination.getParent().equals(civilizationRoot.normalize())) throw new IOException("generated path escapes civilization root");
		if (Files.exists(destination)) {
			List<StructureRenderer.WorkPackage> storedPackages = validateExistingProject(destination, project);
			Path stagedManifest = Files.createTempFile(destination, ".manifest-", ".tmp");
			try {
				writeManifest(stagedManifest, project, storedPackages);
				try {
					Files.move(stagedManifest, destination.resolve("manifest.json"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				} catch (AtomicMoveNotSupportedException e) {
					Files.move(stagedManifest, destination.resolve("manifest.json"), StandardCopyOption.REPLACE_EXISTING);
				}
				Files.setLastModifiedTime(destination, FileTime.fromMillis(System.currentTimeMillis()));
			} finally {
				Files.deleteIfExists(stagedManifest);
			}
			return new SavedProject(project.id(), destination, storedPackages.stream().map(StructureRenderer.WorkPackage::fileName).toList(), project.blocks().size());
		}
		long count;
		try (var stream = Files.list(civilizationRoot)) {
			count = stream.filter(path -> path.getFileName().toString().startsWith("architect_")).filter(Files::isDirectory).count();
		}
		if (count >= MAX_CATALOG_SCAN) throw new IOException("architect library reached its bounded 512-project catalog limit");
		Path staging = civilizationRoot.resolve("." + project.id() + ".tmp");
		if (Files.exists(staging)) throw new IOException("staging path already exists; refusing to overwrite it: " + staging.getFileName());
		Files.createDirectory(staging);
		try {
			writeManifest(staging.resolve("manifest.json"), project, workPackages);
			for (StructureRenderer.WorkPackage workPackage : workPackages) writePackage(staging.resolve(workPackage.fileName()), workPackage);
			try {
				Files.move(staging, destination, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(staging, destination);
			}
		} catch (IOException | RuntimeException e) {
			// The staging directory is owned by this exact generated project; incomplete output is never registered.
			try (var stream = Files.walk(staging)) {
				for (Path path : stream.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList()) Files.deleteIfExists(path);
			} catch (IOException cleanup) {
				e.addSuppressed(cleanup);
			}
			throw e;
		}
		return new SavedProject(project.id(), destination, workPackages.stream().map(StructureRenderer.WorkPackage::fileName).toList(), project.blocks().size());
	}

	private static List<StructureRenderer.WorkPackage> validateExistingProject(Path directory, BuildManifest project) throws IOException {
		Path manifestPath = directory.resolve("manifest.json");
		if (!Files.isRegularFile(manifestPath) || Files.size(manifestPath) > 4 * 1024 * 1024) {
			throw new IOException("stored generated manifest is missing or oversized");
		}
		try {
			JsonObject json = GSON.fromJson(Files.readString(manifestPath, StandardCharsets.UTF_8), JsonObject.class);
			if (json == null || !json.has("id") || !project.id().equals(json.get("id").getAsString())
				|| !json.has("source") || !"ai_architect".equals(json.get("source").getAsString())) {
				throw new IOException("stored generated manifest has an unexpected identity or source");
			}
			if (!json.has("packages") || !json.get("packages").isJsonArray()) throw new IOException("stored generated manifest has no package list");
			JsonArray names = json.getAsJsonArray("packages");
			if (names.isEmpty() || names.size() > 512) throw new IOException("stored generated project has an invalid package count");
			Map<GridPos, String> actualGeometry = new java.util.TreeMap<>();
			List<StructureRenderer.WorkPackage> packages = new ArrayList<>();
			for (JsonElement nameElement : names) {
				if (!nameElement.isJsonPrimitive()) throw new IOException("stored package name is not a string");
				String name = nameElement.getAsString();
				if (!name.matches("wp_[0-9]{5}\\.json")) throw new IOException("unsafe stored package name: " + name);
				Path file = directory.resolve(name).normalize();
				if (!file.getParent().equals(directory.toAbsolutePath().normalize())
					&& !file.getParent().equals(directory.normalize())) throw new IOException("stored package escapes project directory");
				if (!Files.isRegularFile(file) || Files.size(file) > 64L * 1024 * 1024) throw new IOException("stored work package is missing or oversized: " + name);
				JsonObject packageJson = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
				if (packageJson == null || !packageJson.has("blocks") || !packageJson.get("blocks").isJsonArray()) throw new IOException("stored work package has no block array: " + name);
				JsonArray blockArray = packageJson.getAsJsonArray("blocks");
				if (blockArray.isEmpty() || blockArray.size() > 250_000) throw new IOException("stored work package has an invalid block count: " + name);
				List<StructureRenderer.BlockEntry> entries = new ArrayList<>(blockArray.size());
				for (JsonElement blockElement : blockArray) {
					if (!blockElement.isJsonObject()) throw new IOException("stored sparse block is not an object: " + name);
					JsonObject block = blockElement.getAsJsonObject();
					if (!block.has("p") || !block.get("p").isJsonArray() || !block.has("s") || !block.get("s").isJsonPrimitive()) {
						throw new IOException("stored sparse block record is invalid: " + name);
					}
					JsonArray position = block.getAsJsonArray("p");
					if (position.size() != 3) throw new IOException("stored sparse coordinate must have three values: " + name);
					GridPos point = new GridPos(position.get(0).getAsInt(), position.get(1).getAsInt(), position.get(2).getAsInt());
					String state = block.get("s").getAsString();
					if (!state.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || actualGeometry.putIfAbsent(point, state) != null) {
						throw new IOException("stored generated geometry has an invalid state or duplicate coordinate: " + point);
					}
					entries.add(new StructureRenderer.BlockEntry(point.x(), point.y(), point.z(), state));
				}
				packages.add(new StructureRenderer.WorkPackage(name, entries));
			}
			if (!actualGeometry.equals(project.blocks())) throw new IOException("stored work packages are corrupt or do not match the generated geometry");
			String geometryFingerprint = BuildManifest.fingerprint(actualGeometry);
			if (json.has("geometry_fingerprint") && !geometryFingerprint.equals(json.get("geometry_fingerprint").getAsString())) {
				throw new IOException("stored geometry checksum does not match its work packages");
			}
			if (!geometryFingerprint.equals(project.geometryFingerprint())) throw new IOException("stored geometry fingerprint differs from requested project");
			return List.copyOf(packages);
		} catch (RuntimeException e) {
			throw new IOException("stored generated project is invalid", e);
		}
	}

	private static void writeManifest(Path path, BuildManifest project, List<StructureRenderer.WorkPackage> packages) throws IOException {
		JsonObject json = new JsonObject();
		json.addProperty("id", project.id());
		json.addProperty("display_name", project.displayName());
		json.addProperty("source", "ai_architect");
		json.addProperty("license", "NULL Cannon generated");
		json.addProperty("style", project.style().id());
		json.addProperty("biome", project.biome());
		json.addProperty("seed", project.seed());
		json.addProperty("composition", project.composition());
		json.addProperty("roof_type", project.roofType().name().toLowerCase(java.util.Locale.ROOT));
		json.addProperty("fingerprint", project.fingerprint());
		json.addProperty("geometry_fingerprint", project.geometryFingerprint());
		json.addProperty("diversity_signature", project.diversitySignature());
		JsonObject palette = new JsonObject();
		palette.addProperty("foundation", project.palette().foundation());
		palette.addProperty("wall", project.palette().wall());
		palette.addProperty("timber", project.palette().timber());
		palette.addProperty("roof", project.palette().roof());
		palette.addProperty("accent", project.palette().accent());
		palette.addProperty("glass", project.palette().glass());
		json.add("palette", palette);
		json.add("size", ints(project.width(), project.height(), project.depth()));
		JsonObject bounds = new JsonObject();
		bounds.add("min", ints(0, 0, 0));
		bounds.add("max", ints(project.width() - 1, project.height() - 1, project.depth() - 1));
		json.add("bounds", bounds);
		json.addProperty("total_non_air_blocks", project.blocks().size());
		JsonObject entry = new JsonObject();
		entry.add("p", ints(project.entry().x(), project.entry().y(), project.entry().z()));
		json.add("entry", entry);
		JsonArray rooms = new JsonArray();
		for (BuildManifest.Room room : project.rooms()) {
			JsonObject object = new JsonObject();
			object.addProperty("id", room.id()); object.addProperty("floor", room.floor());
			object.add("min", ints(room.minX(), room.floor() * 4, room.minZ()));
			object.add("max", ints(room.maxX(), room.floor() * 4 + 3, room.maxZ()));
			object.addProperty("function", room.function());
			JsonArray connections = new JsonArray(); room.connections().forEach(connections::add); object.add("connections", connections);
			rooms.add(object);
		}
		json.add("rooms", rooms);
		JsonArray features = new JsonArray(); project.features().forEach(features::add); json.add("features", features);
		JsonArray names = new JsonArray(); packages.forEach(workPackage -> names.add(workPackage.fileName())); json.add("packages", names);
		Files.writeString(path, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
	}

	private static JsonArray ints(int... values) {
		JsonArray array = new JsonArray();
		for (int value : values) array.add(value);
		return array;
	}

	private static void writePackage(Path path, StructureRenderer.WorkPackage workPackage) throws IOException {
		JsonObject json = new JsonObject();
		JsonArray blocks = new JsonArray();
		for (StructureRenderer.BlockEntry block : workPackage.blocks()) {
			JsonObject item = new JsonObject();
			item.add("p", ints(block.x(), block.y(), block.z()));
			item.addProperty("s", block.state());
			blocks.add(item);
		}
		json.add("blocks", blocks);
		Files.writeString(path, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
	}

	public record SavedProject(String id, Path directory, List<String> packages, int totalNonAirBlocks) {
		public SavedProject { packages = List.copyOf(packages); }
	}
}
