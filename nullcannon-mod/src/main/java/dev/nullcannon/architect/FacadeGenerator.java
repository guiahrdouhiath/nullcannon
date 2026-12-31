package dev.nullcannon.architect;

import java.util.List;
import java.util.SplittableRandom;

/** Style-aware elevations over the union of attached building volumes. */
public final class FacadeGenerator {
	private FacadeGenerator() { }

	public static void generate(ArchitecturalPlan plan, StructureBuilder out) {
		BuildingConcept concept = plan.concept();
		SplittableRandom random = new SplittableRandom(concept.seed() ^ 0xFACADE77L);
		List<ArchitecturalPlan.Section> sections = plan.sections();
		MaterialPalette palette = concept.palette();
		for (ArchitecturalPlan.Section section : sections) {
			if (section.role().equals("porch")) {
				for (int x : new int[]{section.x(), section.maxX()}) for (int z : new int[]{section.z(), section.maxZ()}) {
					for (int y = 1; y <= 3; y++) out.put(x, y, z, y == 1 ? palette.foundation() : palette.timber());
				}
				for (int x = section.x(); x <= section.maxX(); x++) for (int z = section.z(); z <= section.maxZ(); z++) out.put(x, 4, z, palette.roof());
				continue;
			}
				for (int floor = 0; floor < section.stories(); floor++) {
					int baseY = floor * 4;
					int balconyDoorX = section.x() + section.width() / 2 - 1;
					for (int x = section.x(); x <= section.maxX(); x++) {
						for (int z = section.z(); z <= section.maxZ(); z++) {
						if (hasNeighbor(sections, floor, x - 1, z) && hasNeighbor(sections, floor, x + 1, z)
							&& hasNeighbor(sections, floor, x, z - 1) && hasNeighbor(sections, floor, x, z + 1)) continue;
							for (int y = 1; y <= 3; y++) {
								boolean exteriorCell = isExteriorCell(sections, floor, x, z);
							if (!exteriorCell) continue;
							boolean entryGap = floor == 0 && z == plan.entryZ() && x == plan.entryX() && y <= 2;
							boolean balconyExit = concept.balcony() && floor == 1 && section.role().equals("main")
								&& z == section.z() && x >= balconyDoorX && x <= balconyDoorX + 1 && y <= 2;
							if (entryGap || balconyExit) continue;
							boolean corner = isCornerCell(sections, floor, x, z);
						String material = y == 1 ? palette.foundation() : (corner ? palette.timber() : palette.wall());
						out.put(x, baseY + y, z, material);
					}
					if (floor == 0 && z == plan.entryZ() && x == plan.entryX()) continue;
					int edgeOffset = Math.min(Math.min(x - section.x(), section.maxX() - x), Math.min(z - section.z(), section.maxZ() - z));
					int frontage = section.width() >= section.depth() ? z - section.z() : x - section.x();
					boolean windowBay = edgeOffset == 0 && frontage >= 2 && frontage <= (section.width() >= section.depth() ? section.depth() - 3 : section.width() - 3)
						&& Math.floorMod(frontage + concept.facadeRhythm() + random.nextInt(0, 2), concept.facadeRhythm() + 1) == 0;
						boolean balconyDoorColumn = concept.balcony() && floor == 1 && section.role().equals("main")
							&& z == section.z() && x >= balconyDoorX && x <= balconyDoorX + 1;
						if (windowBay && !balconyDoorColumn && !isCornerCell(sections, floor, x, z)) {
						out.put(x, baseY + 2, z, palette.glass());
						out.put(x, baseY + 3, z, palette.glass());
					}
				}
			}
		}
	}

	}

	private static boolean hasNeighbor(List<ArchitecturalPlan.Section> sections, int floor, int x, int z) {
		return sections.stream().anyMatch(s -> !s.role().equals("porch") && s.stories() > floor
			&& x >= s.x() && x <= s.maxX() && z >= s.z() && z <= s.maxZ());
	}

	private static boolean isExteriorCell(List<ArchitecturalPlan.Section> sections, int floor, int x, int z) {
		return !hasNeighbor(sections, floor, x - 1, z) || !hasNeighbor(sections, floor, x + 1, z)
			|| !hasNeighbor(sections, floor, x, z - 1) || !hasNeighbor(sections, floor, x, z + 1);
	}

	private static boolean isCornerCell(List<ArchitecturalPlan.Section> sections, int floor, int x, int z) {
		int missing = 0;
		if (!hasNeighbor(sections, floor, x - 1, z)) missing++;
		if (!hasNeighbor(sections, floor, x + 1, z)) missing++;
		if (!hasNeighbor(sections, floor, x, z - 1)) missing++;
		if (!hasNeighbor(sections, floor, x, z + 1)) missing++;
		return missing >= 2;
	}
}
