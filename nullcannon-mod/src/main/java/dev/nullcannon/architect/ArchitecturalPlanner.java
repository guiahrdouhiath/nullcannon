package dev.nullcannon.architect;

import java.util.ArrayList;
import java.util.List;

/** Orchestrates pure geometry phases over a connected multi-volume building composition. */
public final class ArchitecturalPlanner {
	public static final int MAX_BLOCKS = 16_000;

	private ArchitecturalPlanner() { }

	public static BuildManifest generate(BuildingConcept concept) {
		return generate(concept, MAX_BLOCKS);
	}

	public static BuildManifest generate(BuildingConcept concept, int maxBlocks) {
		ArchitecturalPlan plan = plan(concept);
		int maxStories = plan.sections().stream().filter(s -> !s.role().equals("porch")).mapToInt(ArchitecturalPlan.Section::stories).max().orElse(concept.stories());
		int height = maxStories * 4 + Math.max(4, concept.roofPitch()) + 7;
		if (maxBlocks < 1) throw new IllegalArgumentException("maxBlocks must be positive");
		StructureBuilder out = new StructureBuilder(concept.width(), height, concept.depth(), Math.min(MAX_BLOCKS, maxBlocks));
		FloorPlanGenerator.FloorPlan floorPlan = FloorPlanGenerator.generate(plan, out);
		FacadeGenerator.generate(plan, out);
		List<String> features = new ArrayList<>(floorPlan.features());
		features.addAll(RoofGenerator.generate(plan, out));
		features.addAll(DetailGenerator.generate(plan, out));
		features.add("composition:" + concept.composition());
		features.add("roof:" + concept.roofType().name().toLowerCase(java.util.Locale.ROOT));
		features.add("style:" + concept.style().id());
		int roofBase = plan.sections().stream().filter(s -> !s.role().equals("porch")).mapToInt(s -> s.stories() * 4).max().orElse(4);
		GridPos entry = new GridPos(plan.entryX(), 1, plan.entryZ());
		return new BuildManifest(null, null, concept.style(), concept.biome(), concept.seed(), concept.composition(),
			concept.roofType(), concept.palette(), concept.width(), height, concept.depth(), entry, roofBase,
			concept.diversitySignature(), null, out.snapshot(), floorPlan.rooms(), features);
	}

	/** Generates attached L/T/cross/courtyard forms instead of resizing a single rectangle. */
	public static ArchitecturalPlan plan(BuildingConcept concept) {
		List<ArchitecturalPlan.Section> sections = new ArrayList<>();
		int x0 = 1;
		int z0 = 2;
		int wx = Math.max(3, concept.wingWidth());
		int wd = Math.max(4, concept.wingDepth());
		int stories = concept.stories();
		int mainX = x0;
		int mainZ = z0;
		int mainW = concept.mainWidth();
		int mainD = concept.mainDepth();
		boolean courtyard = concept.composition().equals("courtyard");

		switch (concept.composition()) {
			case "l-wing" -> {
				sections.add(new ArchitecturalPlan.Section(x0, z0, mainW, mainD, stories, "main", false));
				sections.add(new ArchitecturalPlan.Section(x0 + mainW, z0 + Math.max(1, mainD / 2 - wd / 2), wx, wd, Math.max(1, stories - 1), "wing", false));
			}
			case "cross-wing" -> {
				sections.add(new ArchitecturalPlan.Section(x0, z0, mainW, mainD, stories, "main", false));
				sections.add(new ArchitecturalPlan.Section(x0 + mainW, z0 + Math.max(1, mainD / 2 - wd / 2), wx, wd, Math.max(1, stories - 1), "wing", false));
				sections.add(new ArchitecturalPlan.Section(x0 + Math.max(2, mainW / 2 - wx / 2), z0 + mainD, wx, wd, 1, "rear-wing", false));
			}
			case "t-wing" -> {
				mainX = x0 + wx;
				sections.add(new ArchitecturalPlan.Section(mainX, z0, mainW, mainD, stories, "main", false));
				sections.add(new ArchitecturalPlan.Section(x0, z0 + Math.max(1, mainD / 2 - wd / 2), wx, wd, 1, "wing", false));
				sections.add(new ArchitecturalPlan.Section(mainX + mainW, z0 + Math.max(1, mainD / 2 - wd / 2), wx, wd, 1, "wing", false));
			}
				case "courtyard" -> {
				int side = Math.max(2, Math.min(wx, (mainW - 5) / 2));
				int rearDepth = Math.max(5, mainD);
				sections.add(new ArchitecturalPlan.Section(x0 + side, z0 + wd, mainW - side * 2, rearDepth, stories, "main", false));
				sections.add(new ArchitecturalPlan.Section(x0, z0, side, wd + rearDepth, Math.max(1, stories - 1), "wing", false));
				sections.add(new ArchitecturalPlan.Section(x0 + mainW - side, z0, side, wd + rearDepth, Math.max(1, stories - 1), "wing", false));
				mainX = x0 + side;
				mainZ = z0 + wd;
				mainW = concept.mainWidth() - side * 2;
					mainD = rearDepth;
				}
				case "towered" -> {
					sections.add(new ArchitecturalPlan.Section(x0, z0, mainW, mainD, stories, "main", false));
				int towerX = x0 + mainW - 2;
					int towerZ = z0 + Math.max(1, mainD / 2 - 1);
					sections.add(new ArchitecturalPlan.Section(towerX, towerZ, 3, 3, stories, "tower", false));
				}
				default -> sections.add(new ArchitecturalPlan.Section(x0, z0, mainW, mainD, stories, "main", false));
		}

		if (concept.porch() && !courtyard && !concept.composition().equals("t-wing")) {
			int porchX = x0 + Math.max(1, concept.mainWidth() / 2 - 1);
			sections.add(new ArchitecturalPlan.Section(porchX, 0, 3, 2, 1, "porch", true));
		} else if (concept.porch() && concept.composition().equals("t-wing")) {
			sections.add(new ArchitecturalPlan.Section(mainX + Math.max(1, mainW / 2 - 1), 0, 3, 2, 1, "porch", true));
		}

		int entryX = mainX + mainW / 2;
		return new ArchitecturalPlan(concept, sections, entryX, mainZ, stories * 4);
	}
}
