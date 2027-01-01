package dev.nullcannon.architect;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Builds connected floor plates, traversable partitions, room metadata and bounded stair flights. */
public final class FloorPlanGenerator {
	private FloorPlanGenerator() { }

	public static FloorPlan generate(ArchitecturalPlan plan, StructureBuilder out) {
		BuildingConcept concept = plan.concept();
		MaterialPalette palette = concept.palette();
		List<BuildManifest.Room> rooms = new ArrayList<>();
		List<String> features = new ArrayList<>();
		SplittableRandom random = new SplittableRandom(concept.seed() ^ 0xF100A11L);
		int sectionIndex = 0;
		for (ArchitecturalPlan.Section section : plan.sections()) {
			if (section.role().equals("porch")) {
				for (int x = section.x(); x <= section.maxX(); x++) for (int z = section.z(); z <= section.maxZ(); z++) out.put(x, 0, z, palette.foundation());
				features.add("open-entry-porch");
				continue;
			}
			for (int floor = 0; floor < section.stories(); floor++) {
				int y = floor * 4;
				for (int x = section.x(); x <= section.maxX(); x++) {
					for (int z = section.z(); z <= section.maxZ(); z++) out.put(x, y, z, y == 0 ? palette.foundation() : palette.wall());
				}
				String connector = "hall_" + floor + "_" + sectionIndex;
				if (section.width() >= 8 && section.depth() >= 8) {
					int middleZ = section.z() + section.depth() / 2;
					int middleX = section.x() + section.width() / 2;
					for (int x = section.x() + 1; x < section.maxX(); x++) {
						if (Math.abs(x - middleX) <= 1) continue; // 3-wide internal door aligned to the entrance corridor.
						for (int dy = 1; dy <= 3; dy++) out.put(x, y + dy, middleZ, palette.timber());
					}
					String first = roomFunction(concept.style(), floor, random.nextInt(4));
					String second = floor == 0 ? "kitchen" : "bedroom";
					rooms.add(room("room_" + floor + "_" + sectionIndex + "a", floor, section.x() + 1, section.z() + 1,
						section.maxX() - 1, middleZ - 1, first, connector));
					rooms.add(room("room_" + floor + "_" + sectionIndex + "b", floor, section.x() + 1, middleZ + 1,
						section.maxX() - 1, section.maxZ() - 1, second, connector));
				} else {
					rooms.add(room("room_" + floor + "_" + sectionIndex, floor, section.x() + 1, section.z() + 1,
						section.maxX() - 1, section.maxZ() - 1, floor == 0 ? "living" : "bedroom", connector));
				}
				rooms.add(room(connector, floor, section.x() + 1, section.z() + 1, section.maxX() - 1,
					section.maxZ() - 1, "hallway", floor == 0 ? "entry" : "stairs"));
			}
			sectionIndex++;
		}
		addStairFlights(plan, out, features);
		return new FloorPlan(rooms, features);
	}

	/** Places a full-block stair flight for every adjacent pair, alternating lanes inside the existing doorway. */
	private static void addStairFlights(ArchitecturalPlan plan, StructureBuilder out, List<String> features) {
		ArchitecturalPlan.Section main = plan.sections().stream().filter(section -> section.role().equals("main")).findFirst().orElse(null);
		if (main == null || main.stories() <= 1) return;
		// Two side-by-side lanes keep the upper flight out of the lower flight's two-block headroom.
		boolean alongX = main.depth() < 7 && main.width() >= 7;
		int axisMin = alongX ? main.x() : main.z();
		int axisMax = alongX ? main.maxX() : main.maxZ();
		int interiorMin = axisMin + 1;
		int interiorMax = axisMax - 1;
		if (interiorMax - interiorMin + 1 < 5) {
			throw new IllegalStateException("main section cannot fit a bounded multi-floor stairwell");
		}
		int doorwayCenter = alongX ? main.z() + main.depth() / 2 : main.x() + main.width() / 2;
		int startAxis = interiorMin + 1;
		for (int floor = 0; floor < main.stories() - 1; floor++) {
			int crossAxis = doorwayCenter + (floor % 2 == 0 ? -1 : 1);
			int startX = alongX ? startAxis : crossAxis;
			int startZ = alongX ? crossAxis : startAxis;
			int stepX = alongX ? 1 : 0;
			int stepZ = alongX ? 0 : 1;
			int baseY = floor * 4;
			for (int step = 1; step < 4; step++) {
				int x = startX + stepX * step;
				int z = startZ + stepZ * step;
				out.remove(x, baseY + 4, z); // Open the upper floor over the rising steps.
			}
			for (int step = 0; step < 4; step++) {
				int x = startX + stepX * step;
				int z = startZ + stepZ * step;
				for (int y = 1; y <= step + 1; y++) out.put(x, baseY + y, z, plan.concept().palette().timber());
			}
			features.add("stair-transition:" + floor + ":" + startX + "," + startZ + ":" + stepX + ":" + stepZ);
		}
		features.add("full-block-stepped-stair-flight");
	}

	private static BuildManifest.Room room(String id, int floor, int minX, int minZ, int maxX, int maxZ, String purpose, String connection) {
		return new BuildManifest.Room(id, floor, minX, minZ, maxX, maxZ, purpose, List.of(connection));
	}

	private static String roomFunction(ArchitectureStyle style, int floor, int variant) {
		if (floor > 0) return variant == 0 ? "bedroom" : "study";
		return switch (style) {
			case MEDIEVAL -> variant == 0 ? "hearth" : "living";
			case ALPINE -> variant == 0 ? "living" : "workroom";
			case NORDIC -> variant == 0 ? "hearth" : "dining";
			case FANTASY -> variant == 0 ? "study" : "hall";
			case VILLAGE -> variant == 0 ? "living" : "kitchen";
			case MODERN -> variant == 0 ? "living" : "studio";
		};
	}

	public record FloorPlan(List<BuildManifest.Room> rooms, List<String> features) {
		public FloorPlan { rooms = List.copyOf(rooms); features = List.copyOf(features); }
	}
}
