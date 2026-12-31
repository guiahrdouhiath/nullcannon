package dev.nullcannon.architect;

import java.util.List;

/** Semantic plan: connected building volumes before furnishing their block geometry. */
public record ArchitecturalPlan(BuildingConcept concept, List<Section> sections, int entryX, int entryZ, int roofBaseY) {
	public ArchitecturalPlan {
		sections = List.copyOf(sections);
	}

	public record Section(int x, int z, int width, int depth, int stories, String role, boolean openFront) {
		public Section {
			if (width < 2 || depth < 2 || stories < 1) throw new IllegalArgumentException("invalid section geometry");
			role = role == null ? "wing" : role;
		}
		int maxX() { return x + width - 1; }
		int maxZ() { return z + depth - 1; }
	}
}
