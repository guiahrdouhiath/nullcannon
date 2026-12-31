package dev.nullcannon.architect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Serializes pure geometry into the existing manifest/work-package coordinate convention. */
public final class StructureRenderer {
	private StructureRenderer() { }

	public static List<WorkPackage> toWorkPackages(BuildManifest manifest, int packageBlockLimit) {
		if (manifest == null || manifest.blocks().isEmpty()) throw new IllegalArgumentException("empty generated structure");
		int limit = Math.max(1024, Math.min(250_000, packageBlockLimit));
		List<WorkPackage> result = new ArrayList<>();
		List<BlockEntry> current = new ArrayList<>(Math.min(limit, manifest.blocks().size()));
		for (Map.Entry<GridPos, String> entry : manifest.blocks().entrySet()) {
			GridPos p = entry.getKey();
			current.add(new BlockEntry(p.x(), p.y(), p.z(), entry.getValue()));
			if (current.size() >= limit) {
				result.add(new WorkPackage(packageName(result.size()), current));
				current = new ArrayList<>(Math.min(limit, manifest.blocks().size() - result.size() * limit));
			}
		}
		if (!current.isEmpty()) result.add(new WorkPackage(packageName(result.size()), current));
		if (result.size() > 512) throw new IllegalArgumentException("generated structure exceeds work-package count limit");
		return List.copyOf(result);
	}

	private static String packageName(int index) {
		if (index > 99_999) throw new IllegalArgumentException("package index exceeds manifest filename contract");
		return "wp_%05d.json".formatted(index);
	}

	public record BlockEntry(int x, int y, int z, String state) { }
	public record WorkPackage(String fileName, List<BlockEntry> blocks) {
		public WorkPackage { blocks = List.copyOf(blocks); }
	}
}
