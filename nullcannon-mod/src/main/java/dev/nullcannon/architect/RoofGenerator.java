package dev.nullcannon.architect;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Procedural stepped gable, hip, mansard, tower and parapet roofs over actual section footprints. */
public final class RoofGenerator {
	private RoofGenerator() { }

	public static List<String> generate(ArchitecturalPlan plan, StructureBuilder out) {
		BuildingConcept concept = plan.concept();
		String roof = concept.palette().roof();
		List<String> features = new ArrayList<>();
		SplittableRandom random = new SplittableRandom(concept.seed() ^ 0xD04A3L);
		for (int index = 0; index < plan.sections().size(); index++) {
			ArchitecturalPlan.Section section = plan.sections().get(index);
			if (section.role().equals("porch")) continue;
			int baseY = section.stories() * 4;
			RoofType type = concept.roofType();
			if (type == RoofType.TOWERED) type = index == 0 ? RoofType.GABLE : RoofType.HIP;
			if (type == RoofType.CROSS_GABLE && index > 0) {
				gable(section, out, baseY, Math.max(1, concept.roofPitch() - 1), index % 2 == 0, roof);
			} else {
				switch (type) {
					case GABLE -> gable(section, out, baseY, concept.roofPitch(), false, roof);
					case HIP -> hip(section, out, baseY, concept.roofPitch(), roof);
					case MANSARD -> mansard(section, out, baseY, concept.roofPitch(), roof);
					case FLAT_PARAPET -> parapet(section, out, baseY, roof, concept.palette().accent());
					case TOWERED, CROSS_GABLE -> gable(section, out, baseY, concept.roofPitch(), false, roof);
				}
			}
			if (type != RoofType.FLAT_PARAPET && section.width() >= 7 && random.nextInt(3) != 0) {
				addDormer(section, out, baseY, concept.palette());
				features.add("front-dormer:" + index);
			}
		}
		return List.copyOf(features);
	}

	private static void addDormer(ArchitecturalPlan.Section section, StructureBuilder out, int baseY, MaterialPalette palette) {
		int centerX = section.x() + section.width() / 2;
		int frontZ = section.z() - 1;
		for (int dx = -1; dx <= 1; dx++) {
			out.put(centerX + dx, baseY + 1, frontZ, dx == 0 ? palette.glass() : palette.accent());
			out.put(centerX + dx, baseY + 2, frontZ, palette.roof());
		}
	}

	private static void gable(ArchitecturalPlan.Section s, StructureBuilder out, int base, int pitch, boolean rotate, String roof) {
		int minX = s.x() - 1, maxX = s.maxX() + 1, minZ = s.z() - 1, maxZ = s.maxZ() + 1;
		for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
			int across = rotate ? z - minZ : x - minX;
			int span = rotate ? maxZ - minZ : maxX - minX;
			int rise = Math.min(pitch, Math.min(across, span - across));
			for (int y = 0; y <= rise; y++) out.put(x, base + y, z, roof);
		}
	}

	private static void hip(ArchitecturalPlan.Section s, StructureBuilder out, int base, int pitch, String roof) {
		for (int x = s.x() - 1; x <= s.maxX() + 1; x++) for (int z = s.z() - 1; z <= s.maxZ() + 1; z++) {
			int dx = Math.min(x - (s.x() - 1), (s.maxX() + 1) - x);
			int dz = Math.min(z - (s.z() - 1), (s.maxZ() + 1) - z);
			int rise = Math.min(pitch, Math.max(0, Math.min(dx, dz)));
			for (int y = 0; y <= rise; y++) out.put(x, base + y, z, roof);
		}
	}

	private static void mansard(ArchitecturalPlan.Section s, StructureBuilder out, int base, int pitch, String roof) {
		int levels = Math.max(2, Math.min(4, pitch));
		for (int ring = 0; ring < levels; ring++) {
			int minX = s.x() - 1 + ring;
			int maxX = s.maxX() + 1 - ring;
			int minZ = s.z() - 1 + ring;
			int maxZ = s.maxZ() + 1 - ring;
			if (minX > maxX || minZ > maxZ) break;
			for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
				for (int y = 0; y <= ring + 1; y++) out.put(x, base + y, z, roof);
			}
		}
	}

	private static void parapet(ArchitecturalPlan.Section s, StructureBuilder out, int base, String roof, String trim) {
		for (int x = s.x() - 1; x <= s.maxX() + 1; x++) for (int z = s.z() - 1; z <= s.maxZ() + 1; z++) {
			out.put(x, base, z, roof);
			if (x == s.x() - 1 || x == s.maxX() + 1 || z == s.z() - 1 || z == s.maxZ() + 1) out.put(x, base + 1, z, trim);
		}
	}

	public static List<String> supportedRoofTypes() {
		return List.of("gable", "hip", "mansard", "cross_gable", "towered", "flat_parapet");
	}
}
