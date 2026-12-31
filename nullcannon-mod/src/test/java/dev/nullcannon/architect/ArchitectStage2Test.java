package dev.nullcannon.architect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchitectStage2Test {
	private static final MaterialPalette PALETTE = new MaterialPalette(
		"minecraft:stone_bricks", "minecraft:oak_planks", "minecraft:spruce_planks",
		"minecraft:deepslate_tiles", "minecraft:dark_oak_planks", "minecraft:glass");
	private static final StructureValidator.Limits LIMITS = StructureValidator.Limits.architectDefaults();

	@Test
	void architectBuildersYieldOnlyNonCombatPositionalMovement() {
		assertTrue(ArchitectMovementPolicy.shouldYieldSessionPositioning(true, true, false),
			"reserved builders must not receive FOLLOW/FORMATION-style goto updates");
		assertFalse(ArchitectMovementPolicy.shouldYieldSessionPositioning(true, true, true),
			"combat movement remains available to protect the team");
		assertFalse(ArchitectMovementPolicy.shouldYieldSessionPositioning(true, false, false),
			"non-positional movement policies retain their existing behavior");
		assertFalse(ArchitectMovementPolicy.shouldYieldSessionPositioning(false, true, false),
			"builders not reserved by Architect remain under session control");
	}

	@Test
	void allCompositionsAndRoofTypesGenerateBoundedValidatedProjects() {
		List<String> compositions = List.of("rectangular", "l-wing", "cross-wing", "t-wing", "courtyard", "towered");
		for (String composition : compositions) {
			for (RoofType roof : RoofType.values()) {
				BuildManifest project = ArchitecturalPlanner.generate(concept(composition, roof, 1, 1000L + roof.ordinal()));
				assertTrue(project.blocks().size() > 100, composition + "/" + roof + " should have nontrivial geometry");
				assertTrue(project.blocks().keySet().stream().allMatch(p -> p.x() >= 0 && p.x() < project.width()
					&& p.y() >= 0 && p.y() < project.height() && p.z() >= 0 && p.z() < project.depth()), composition + "/" + roof + " escaped bounds");
				StructureValidator.ValidationResult result = StructureValidator.validate(project, LIMITS);
				assertTrue(result.valid(), composition + "/" + roof + " rejected: " + result.errors());
			}
		}
	}

	@Test
	void seededConceptsAreDeterministicAndHistoryAvoidsImmediateDuplicate() {
		var request = new BuildingConceptGenerator.Request(ArchitectureStyle.ALPINE, "minecraft:grove", 90210L,
			PaletteResolver.defaultVanillaMaterials(), Set.of());
		BuildingConcept a = BuildingConceptGenerator.generate(request);
		BuildingConcept b = BuildingConceptGenerator.generate(request);
		assertEquals(a, b);
		BuildingConcept next = BuildingConceptGenerator.generate(new BuildingConceptGenerator.Request(
			request.style(), request.biome(), request.seed(), request.availableMaterials(), Set.of(a.diversitySignature())));
		assertNotEquals(a.diversitySignature(), next.diversitySignature());
		for (ArchitectureStyle style : ArchitectureStyle.values()) {
			BuildingConcept styled = BuildingConceptGenerator.generate(new BuildingConceptGenerator.Request(style, "plains", 7L, null, null));
			assertEquals(style, styled.style());
		}
	}

	@Test
	void paletteOnlyUsesAvailableMaterialsAndRejectsEmptyOrIncompatibleSets() {
		Set<String> available = Set.of("minecraft:stone_bricks", "minecraft:oak_planks", "minecraft:glass");
		MaterialPalette resolved = PaletteResolver.resolve(ArchitectureStyle.MEDIEVAL, "plains", available, 31L);
		assertTrue(List.of(resolved.foundation(), resolved.wall(), resolved.timber(), resolved.roof(), resolved.accent(), resolved.glass())
			.stream().allMatch(available::contains));
		assertThrows(IllegalArgumentException.class, () -> PaletteResolver.resolve(ArchitectureStyle.MEDIEVAL, "plains", Set.of(), 1L));
		assertThrows(IllegalArgumentException.class, () -> PaletteResolver.resolve(ArchitectureStyle.MEDIEVAL, "plains", Set.of("minecraft:bedrock"), 1L));
	}

	@Test
	void repairIsSinglePassAndRemovesOnlyInvalidOrOutOfBoundsCells() {
		BuildManifest valid = ArchitecturalPlanner.generate(concept("rectangular", RoofType.GABLE, 2, 77L));
		Map<GridPos, String> brokenBlocks = new LinkedHashMap<>(valid.blocks());
		GridPos invalid = new GridPos(2, 2, 3);
		brokenBlocks.put(invalid, "not_a_namespaced_id");
		GridPos outside = new GridPos(valid.width(), 1, 1);
		brokenBlocks.put(outside, "minecraft:stone_bricks");
		BuildManifest broken = valid.withBlocks(brokenBlocks, valid.features());
		StructureValidator.RepairResult repaired = StructureValidator.validateAndRepair(broken, LIMITS);
		assertEquals(1, repaired.repairPasses());
		assertFalse(repaired.actions().isEmpty());
		assertFalse(repaired.manifest().blocks().containsKey(outside));
		assertTrue(repaired.validation().valid(), repaired.validation().errors().toString());
		assertThrows(IllegalStateException.class, () -> ArchitecturalPlanner.generate(concept("rectangular", RoofType.GABLE, 1, 9L), 1));
		assertThrows(IllegalArgumentException.class, () -> ArchitecturalPlanner.generate(concept("rectangular", RoofType.GABLE, 1, 9L), 0));
	}

	@Test
	void validatorRejectsPhysicallyBlockedRoomsAndMissingStairFlight() {
		BuildManifest oneFloor = ArchitecturalPlanner.generate(concept("rectangular", RoofType.HIP, 1, 44L));
		Map<GridPos, String> blockedDoor = new LinkedHashMap<>(oneFloor.blocks());
		for (int x = 7; x <= 9; x++) for (int y = 1; y <= 3; y++) blockedDoor.put(new GridPos(x, y, 7), PALETTE.wall());
		StructureValidator.ValidationResult blocked = StructureValidator.validate(
			oneFloor.withBlocks(blockedDoor, oneFloor.features()), LIMITS);
		assertFalse(blocked.valid());
		assertTrue(blocked.errors().stream().anyMatch(error -> error.contains("room_0_0b") && error.contains("voxel-level")), blocked.errors().toString());

		BuildManifest twoFloors = ArchitecturalPlanner.generate(concept("rectangular", RoofType.GABLE, 2, 45L));
		Map<GridPos, String> missingStairs = new LinkedHashMap<>(twoFloors.blocks());
		int stairX = 6;
		int stairZ = 9;
		for (int step = 0; step < 4; step++) for (int y = 1; y <= step + 1; y++) missingStairs.remove(new GridPos(stairX + step, y, stairZ));
		StructureValidator.ValidationResult upstairs = StructureValidator.validate(
			twoFloors.withBlocks(missingStairs, twoFloors.features()), LIMITS);
		assertFalse(upstairs.valid());
		assertTrue(upstairs.errors().stream().anyMatch(error -> error.contains("room_1_0") && error.contains("voxel-level")), upstairs.errors().toString());
	}

	@Test
	void balconyDeckHasAnOpenReachableUpperFloorExit() {
		BuildManifest balcony = ArchitecturalPlanner.generate(new BuildingConcept(ArchitectureStyle.ALPINE, "plains", "home", 47L,
			16, 16, 14, 10, 0, 0, 2, "rectangular", RoofType.GABLE, 3,
			false, false, true, 3, PALETTE, "accessible-balcony"));
		String exitFeature = balcony.features().stream().filter(feature -> feature.startsWith("balcony-exit:")).findFirst().orElseThrow();
		String[] coordinates = exitFeature.substring("balcony-exit:".length()).split(",");
		GridPos exit = new GridPos(Integer.parseInt(coordinates[0]), Integer.parseInt(coordinates[1]), Integer.parseInt(coordinates[2]));
		assertTrue(balcony.blocks().containsKey(new GridPos(exit.x(), exit.y() - 1, exit.z())), "balcony deck must support the exit cell");
		assertFalse(balcony.blocks().containsKey(exit), "balcony doorway/rail must be clear at player feet");
		assertTrue(StructureValidator.validate(balcony, LIMITS).valid(), "accessible balcony rejected");

		Map<GridPos, String> blocked = new LinkedHashMap<>(balcony.blocks());
		blocked.put(exit, PALETTE.wall());
		StructureValidator.ValidationResult invalid = StructureValidator.validate(balcony.withBlocks(blocked, balcony.features()), LIMITS);
		assertFalse(invalid.valid());
		assertTrue(invalid.errors().stream().anyMatch(error -> error.contains("balcony deck")), invalid.errors().toString());
	}

	@Test
	void generatedLibraryUsesCompatibleManifestAndSplitWorkPackages(@TempDir Path temp) throws Exception {
		BuildingConcept large = new BuildingConcept(ArchitectureStyle.MEDIEVAL, "plains", "home", 18L,
			23, 24, 20, 20, 0, 0, 3, "rectangular", RoofType.GABLE, 3,
			false, false, false, 3, PALETTE, "large-round-trip");
		BuildManifest project = ArchitecturalPlanner.generate(large);
		assertTrue(project.blocks().size() > 1024);
		StructureLibrary.SavedProject saved = StructureLibrary.save(temp, project, 1024);
		assertEquals(project.id(), dev.nullcannon.CivilizationPackageStore.registerGeneratedManifest(saved.directory()).id());
		assertTrue(saved.packages().size() > 1);
		JsonObject manifest = JsonParser.parseString(Files.readString(saved.directory().resolve("manifest.json"))).getAsJsonObject();
		assertEquals("ai_architect", manifest.get("source").getAsString());
		assertEquals(project.fingerprint(), manifest.get("fingerprint").getAsString());
		assertEquals(project.blocks().size(), manifest.get("total_non_air_blocks").getAsInt());
		assertEquals(saved.packages().size(), manifest.getAsJsonArray("packages").size());
		int serializedBlocks = 0;
		for (String file : saved.packages()) {
			assertTrue(file.matches("wp_[0-9]{5}\\.json"));
			JsonObject workPackage = JsonParser.parseString(Files.readString(saved.directory().resolve(file))).getAsJsonObject();
			serializedBlocks += workPackage.getAsJsonArray("blocks").size();
		}
		assertEquals(project.blocks().size(), serializedBlocks);
		BuildManifest reusedGeometry = new BuildManifest(null, "Reused Alpine house", ArchitectureStyle.ALPINE,
			project.biome(), project.seed() + 1, project.composition(), project.roofType(), project.palette(),
			project.width(), project.height(), project.depth(), project.entry(), project.roofBaseY(), "recent-signature",
			null, project.blocks(), project.rooms(), project.features());
		BuildManifest otherProject = ArchitecturalPlanner.generate(concept("l-wing", RoofType.HIP, 1, 71L));
		StructureLibrary.SavedProject otherSaved = StructureLibrary.save(temp, otherProject, 1024);
		Files.setLastModifiedTime(saved.directory(), FileTime.fromMillis(1_000L));
		Files.setLastModifiedTime(otherSaved.directory(), FileTime.fromMillis(2_000L));
		assertEquals(project.id(), reusedGeometry.id(), "identical sparse geometry must have one stable catalog identity");
		assertNotEquals(project.fingerprint(), reusedGeometry.fingerprint(), "metadata remains in the content fingerprint");
		StructureLibrary.SavedProject deduplicated = StructureLibrary.save(temp, reusedGeometry, 1024);
		assertEquals(saved.directory(), deduplicated.directory());
		assertEquals(Set.of("recent-signature"), StructureLibrary.recentDiversitySignatures(temp, 1),
			"a geometry reuse must refresh the bounded recency history");
		JsonObject refreshed = JsonParser.parseString(Files.readString(saved.directory().resolve("manifest.json"))).getAsJsonObject();
		assertEquals("alpine", refreshed.get("style").getAsString());
		assertEquals("recent-signature", refreshed.get("diversity_signature").getAsString());
		assertEquals(ArchitectureStyle.ALPINE, StructureLibrary.preferredStyle(temp));
		assertEquals("alpine", dev.nullcannon.CivilizationPackageStore.registerGeneratedManifest(saved.directory()).style());
	}

	@Test
	void libraryDoesNotTreatCorruptExistingPackagesAsSuccessfulDedupe(@TempDir Path temp) throws Exception {
		BuildManifest project = ArchitecturalPlanner.generate(concept("rectangular", RoofType.GABLE, 1, 82L));
		StructureLibrary.SavedProject saved = StructureLibrary.save(temp, project, 1024);
		Files.writeString(saved.directory().resolve(saved.packages().getFirst()), "{\"blocks\":[]}\n");
		assertThrows(IOException.class, () -> StructureLibrary.save(temp, project, 1024));
		assertThrows(IOException.class, () -> dev.nullcannon.CivilizationPackageStore.registerGeneratedManifest(saved.directory()));
	}

	@Test
	void legacySixArgumentPackageManifestConstructorRemainsAvailable(@TempDir Path temp) {
		var legacy = new dev.nullcannon.CivilizationPackageStore.Manifest("legacy_house", "Legacy House", temp,
			List.of("wp_00000.json"), 12, null);
		assertEquals("imported", legacy.source());
		assertEquals("", legacy.style());
	}

	private static BuildingConcept concept(String composition, RoofType roof, int stories, long seed) {
		int width;
		int depth;
		int mainWidth;
		int mainDepth;
		int wingWidth;
		int wingDepth;
		switch (composition) {
			case "l-wing" -> { width = 19; depth = 16; mainWidth = 12; mainDepth = 10; wingWidth = 4; wingDepth = 6; }
			case "cross-wing" -> { width = 20; depth = 20; mainWidth = 12; mainDepth = 10; wingWidth = 4; wingDepth = 6; }
			case "t-wing" -> { width = 22; depth = 20; mainWidth = 12; mainDepth = 10; wingWidth = 4; wingDepth = 6; }
			case "courtyard" -> { width = 16; depth = 20; mainWidth = 14; mainDepth = 10; wingWidth = 3; wingDepth = 6; }
			case "towered" -> { width = 17; depth = 16; mainWidth = 14; mainDepth = 10; wingWidth = 0; wingDepth = 0; }
			default -> { width = 16; depth = 16; mainWidth = 14; mainDepth = 10; wingWidth = 0; wingDepth = 0; }
		}
		return new BuildingConcept(ArchitectureStyle.MEDIEVAL, "plains", "home", seed, width, depth,
			mainWidth, mainDepth, wingWidth, wingDepth, stories, composition, roof, 3,
			false, false, false, 3, PALETTE, "test-" + composition + '-' + roof + '-' + seed);
	}
}
