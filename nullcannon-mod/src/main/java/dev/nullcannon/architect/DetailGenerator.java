package dev.nullcannon.architect;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Finite, style-matched ornamentation. Every detail is composed from placeable full blocks. */
public final class DetailGenerator {
	private DetailGenerator() { }

	public static List<String> generate(ArchitecturalPlan plan, StructureBuilder out) {
		BuildingConcept c = plan.concept();
		List<String> features = new ArrayList<>();
		SplittableRandom random = new SplittableRandom(c.seed() ^ 0xD37A115L);
		ArchitecturalPlan.Section main = plan.sections().stream().filter(s -> s.role().equals("main")).findFirst().orElse(null);
		if (main == null) return List.of();
		if (c.tower()) {
			int x = main.maxX() - 3;
			int z = main.maxZ() - 3;
			int base = main.stories() * 4;
			for (int dx = 0; dx < 3; dx++) for (int dz = 0; dz < 3; dz++) {
				for (int y = 0; y <= 3; y++) out.put(x + dx, base + y, z + dz,
					(dx == 0 || dx == 2 || dz == 0 || dz == 2) ? c.palette().timber() : c.palette().wall());
			}
			for (int dx = -1; dx <= 3; dx++) for (int dz = -1; dz <= 3; dz++) out.put(x + dx, base + 4, z + dz, c.palette().roof());
			features.add("corner-tower");
		}
		int chimneyX = main.x() + main.width() / 2;
		int chimneyZ = main.z() + main.depth() / 2;
		int roofBase = main.stories() * 4;
		int chimneyTop = roofBase + Math.max(2, c.roofPitch()) + 2;
		for (int y = roofBase + 1; y <= chimneyTop; y++) out.put(chimneyX, y, chimneyZ, c.palette().foundation());
		features.add("chimney");
			if (c.balcony() && main.stories() > 1) {
				int deckY = 4;
				int z = main.z() - 1;
				int doorX = main.x() + main.width() / 2 - 1;
				for (int x = main.x() + 2; x <= main.maxX() - 2; x++) {
					out.put(x, deckY, z, c.palette().timber());
					if (x % 2 == 0 && (x < doorX || x > doorX + 1)) out.put(x, deckY + 1, z, c.palette().accent());
				}
				features.add("front-balcony");
				features.add("balcony-exit:" + doorX + "," + (deckY + 1) + "," + z);
			}
		// Restrained beam rhythm on selected elevations; bounded by one deterministic draw per bay.
		for (ArchitecturalPlan.Section section : plan.sections()) {
			if (section.role().equals("porch")) continue;
			for (int x = section.x() + 2; x < section.maxX() - 1; x += c.facadeRhythm()) {
				if (random.nextBoolean()) for (int y = 2; y < section.stories() * 4; y += 4) out.put(x, y, section.z(), c.palette().timber());
			}
		}
		return List.copyOf(features);
	}
}
