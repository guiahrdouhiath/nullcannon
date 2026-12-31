package dev.nullcannon.architect;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Fail-closed geometry validator with one bounded repair pass and no retry loops. */
public final class StructureValidator {
	private static final int MAX_REPORTED_ERRORS = 32;
	private static final long MAX_WALKABILITY_VOLUME = 24L * 24 * 24;

	private StructureValidator() { }

	public static ValidationResult validate(BuildManifest manifest, Limits limits) {
		List<String> errors = new ArrayList<>();
		if (manifest == null) return new ValidationResult(false, List.of("manifest is null"), 0);
		long volume = (long) manifest.width() * manifest.height() * manifest.depth();
		if (manifest.width() > limits.maxWidth() || manifest.depth() > limits.maxDepth() || manifest.height() > limits.maxHeight()) add(errors, "dimensions exceed configured axes");
		if (volume > limits.maxVolume()) add(errors, "declared volume exceeds maximum");
		if (manifest.blocks().isEmpty()) add(errors, "structure has no blocks");
		if (manifest.blocks().size() > limits.maxBlocks()) add(errors, "block count exceeds maximum");
		if (!inside(manifest, manifest.entry())) add(errors, "entry coordinate is outside bounds");
		if (manifest.entry().y() + 1 >= manifest.height()) add(errors, "entry headroom is outside bounds");
		Set<GridPos> grounded = connectedFromFoundation(manifest);
		if (manifest.blocks().keySet().stream().noneMatch(p -> p.y() == 0 && inside(manifest, p))) add(errors, "structure has no foundation blocks");
		for (Map.Entry<GridPos, String> entry : manifest.blocks().entrySet()) {
			GridPos p = entry.getKey();
			String state = entry.getValue();
			if (!inside(manifest, p)) {
				add(errors, "block coordinate outside bounds: " + p);
				continue;
			}
			if (state == null || !state.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || !limits.allowedBlocks().contains(state)) {
				add(errors, "block state is not in the allowed full-block palette: " + state);
				continue;
			}
			if (p.y() > 0 && !grounded.contains(p)) add(errors, "unsupported/floating block disconnected from foundation at " + p);
			if (errors.size() >= MAX_REPORTED_ERRORS) break;
		}
		GridPos entry = manifest.entry();
		if (manifest.blocks().containsKey(entry) || manifest.blocks().containsKey(new GridPos(entry.x(), entry.y() + 1, entry.z()))) {
			add(errors, "entry doorway is obstructed");
		}
		if (inside(manifest, new GridPos(entry.x(), entry.y(), entry.z() + 1))
			&& (manifest.blocks().containsKey(new GridPos(entry.x(), entry.y(), entry.z() + 1))
			|| manifest.blocks().containsKey(new GridPos(entry.x(), entry.y() + 1, entry.z() + 1)))) {
			add(errors, "entry route into the interior is blocked");
		}
		if (manifest.blocks().keySet().stream().noneMatch(p -> p.y() >= manifest.roofBaseY())) add(errors, "roof layer is missing");
		if (manifest.rooms().isEmpty()) add(errors, "floor plan has no room records");
		else {
			validateRoomGraph(manifest, errors);
			if (volume > MAX_WALKABILITY_VOLUME) add(errors, "walkability analysis exceeds bounded voxel volume");
			else validateVoxelRoomReachability(manifest, errors);
		}
		if (manifest.height() > 4 && manifest.rooms().stream().anyMatch(r -> r.floor() > 0)
			&& !manifest.features().contains("full-block-stepped-stair-flight")) add(errors, "upper floor has no connecting stair flight");
		return new ValidationResult(errors.isEmpty(), errors, 0);
	}

	/** Performs at most one deterministic repair pass, then returns the final validation evidence. */
	public static RepairResult validateAndRepair(BuildManifest manifest, Limits limits) {
		ValidationResult initial = validate(manifest, limits);
		if (initial.valid()) return new RepairResult(manifest, initial, List.of(), 0);
		if (manifest == null || (long) manifest.width() * manifest.height() * manifest.depth() > limits.maxVolume()) {
			return new RepairResult(manifest, initial, List.of(), 0);
		}
		Map<GridPos, String> repaired = new LinkedHashMap<>();
		List<String> actions = new ArrayList<>();
		String fallback = limits.allowedBlocks().contains(manifest.palette().accent())
			? manifest.palette().accent() : limits.allowedBlocks().stream().sorted().findFirst().orElse("minecraft:stone_bricks");
		for (Map.Entry<GridPos, String> entry : manifest.blocks().entrySet()) {
			GridPos pos = entry.getKey();
			if (!inside(manifest, pos)) {
				actions.add("removed out-of-bounds block " + pos);
				continue;
			}
			String state = entry.getValue();
			if (state == null || !state.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || !limits.allowedBlocks().contains(state)) {
				state = fallback;
				actions.add("substituted unavailable block at " + pos);
			}
			repaired.put(pos, state);
		}
		GridPos entry = manifest.entry();
		if (repaired.remove(entry) != null) actions.add("cleared entry lower cell");
		if (repaired.remove(new GridPos(entry.x(), entry.y() + 1, entry.z())) != null) actions.add("cleared entry headroom");
		if (repaired.remove(new GridPos(entry.x(), entry.y(), entry.z() + 1)) != null) actions.add("cleared interior entry route");
		if (repaired.remove(new GridPos(entry.x(), entry.y() + 1, entry.z() + 1)) != null) actions.add("cleared interior entry headroom");
		Set<GridPos> grounded = connectedFromFoundation(manifest, repaired);
		for (GridPos pos : List.copyOf(repaired.keySet())) {
			if (pos.y() > 0 && !grounded.contains(pos)) {
				repaired.remove(pos);
				actions.add("removed block disconnected from foundation at " + pos);
			}
		}
		BuildManifest candidate = manifest.withBlocks(repaired, manifest.features());
		ValidationResult after = validate(candidate, limits);
		return new RepairResult(candidate, after, actions, 1);
	}

	private static boolean inside(BuildManifest manifest, GridPos p) {
		return p != null && p.x() >= 0 && p.x() < manifest.width() && p.y() >= 0 && p.y() < manifest.height() && p.z() >= 0 && p.z() < manifest.depth();
	}

	private static Set<GridPos> connectedFromFoundation(BuildManifest manifest) {
		return connectedFromFoundation(manifest, manifest.blocks());
	}

	private static Set<GridPos> connectedFromFoundation(BuildManifest manifest, Map<GridPos, String> blocks) {
		Set<GridPos> reached = new HashSet<>();
		ArrayDeque<GridPos> queue = new ArrayDeque<>();
		for (GridPos pos : blocks.keySet()) {
			if (pos.y() == 0 && inside(manifest, pos) && reached.add(pos)) queue.addLast(pos);
		}
		while (!queue.isEmpty()) {
			GridPos p = queue.removeFirst();
			for (GridPos neighbor : List.of(new GridPos(p.x() + 1, p.y(), p.z()), new GridPos(p.x() - 1, p.y(), p.z()),
				new GridPos(p.x(), p.y() + 1, p.z()), new GridPos(p.x(), p.y() - 1, p.z()),
				new GridPos(p.x(), p.y(), p.z() + 1), new GridPos(p.x(), p.y(), p.z() - 1))) {
				if (blocks.containsKey(neighbor) && inside(manifest, neighbor) && reached.add(neighbor)) queue.addLast(neighbor);
			}
		}
		return reached;
	}

	/** Player-sized walkability BFS: one-block steps are permitted, but walls and unsupported air are not. */
	private static void validateVoxelRoomReachability(BuildManifest manifest, List<String> errors) {
		GridPos start = manifest.entry();
		if (!canStandAt(manifest, start)) {
			add(errors, "entry has no supported two-block-tall standing space");
			return;
		}
		Set<GridPos> reached = new HashSet<>();
		ArrayDeque<GridPos> queue = new ArrayDeque<>();
		reached.add(start);
		queue.addLast(start);
		while (!queue.isEmpty()) {
			GridPos p = queue.removeFirst();
			for (int[] direction : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
				for (int rise : new int[]{0, 1, -1}) {
					GridPos next = new GridPos(p.x() + direction[0], p.y() + rise, p.z() + direction[1]);
					if (!reached.contains(next) && canStandAt(manifest, next)) {
						reached.add(next);
						queue.addLast(next);
					}
				}
			}
		}
			for (BuildManifest.Room room : manifest.rooms()) {
				int feetY = room.floor() * 4 + 1;
			boolean reachable = false;
			for (int x = Math.max(0, room.minX()); x <= Math.min(manifest.width() - 1, room.maxX()) && !reachable; x++) {
				for (int z = Math.max(0, room.minZ()); z <= Math.min(manifest.depth() - 1, room.maxZ()); z++) {
					if (reached.contains(new GridPos(x, feetY, z))) { reachable = true; break; }
				}
				}
				if (!reachable) add(errors, "room has no voxel-level walkable path from entry: " + room.id());
			}
			for (String feature : manifest.features()) {
				if (!feature.startsWith("balcony-exit:")) continue;
				try {
					String[] coordinates = feature.substring("balcony-exit:".length()).split(",", -1);
					if (coordinates.length != 3) throw new NumberFormatException("expected three coordinates");
					GridPos exit = new GridPos(Integer.parseInt(coordinates[0]), Integer.parseInt(coordinates[1]), Integer.parseInt(coordinates[2]));
					if (!reached.contains(exit)) add(errors, "balcony deck has no voxel-level walkable path from an upper-floor room: " + exit);
				} catch (NumberFormatException invalidFeature) {
					add(errors, "balcony exit metadata is invalid: " + feature);
				}
			}
		}

	private static boolean canStandAt(BuildManifest manifest, GridPos feet) {
		if (!inside(manifest, feet) || feet.y() + 1 >= manifest.height()) return false;
		GridPos head = new GridPos(feet.x(), feet.y() + 1, feet.z());
		GridPos support = new GridPos(feet.x(), feet.y() - 1, feet.z());
		return !manifest.blocks().containsKey(feet) && !manifest.blocks().containsKey(head)
			&& inside(manifest, support) && manifest.blocks().containsKey(support);
	}

	private static void validateRoomGraph(BuildManifest manifest, List<String> errors) {
		List<BuildManifest.Room> rooms = manifest.rooms();
		Set<String> ids = new HashSet<>();
		for (BuildManifest.Room room : rooms) if (!ids.add(room.id())) add(errors, "duplicate room id: " + room.id());
		Map<String, BuildManifest.Room> byId = new java.util.HashMap<>();
		for (BuildManifest.Room room : rooms) byId.put(room.id(), room);
		for (BuildManifest.Room room : rooms) {
			if (room.minX() > room.maxX() || room.minZ() > room.maxZ()) add(errors, "room has inverted bounds: " + room.id());
			if (room.floor() < 0 || room.floor() * 4 >= manifest.height() || room.minX() < 0 || room.minZ() < 0
				|| room.maxX() >= manifest.width() || room.maxZ() >= manifest.depth()) add(errors, "room exceeds structure bounds: " + room.id());
			if (room.connections().isEmpty()) add(errors, "room is isolated: " + room.id());
			for (String connection : room.connections()) {
				if (!ids.contains(connection) && !connection.equals("entry") && !connection.equals("stairs")) add(errors, "room connection is unresolved: " + room.id() + " -> " + connection);
			}
			String terminal = room.floor() == 0 ? "entry" : "stairs";
			if (!reachesTerminal(room.id(), terminal, byId, new HashSet<>())) add(errors, "room has no connected route to " + terminal + ": " + room.id());
		}
	}

	private static boolean reachesTerminal(String roomId, String terminal, Map<String, BuildManifest.Room> rooms, Set<String> visited) {
		if (roomId.equals(terminal)) return true;
		if (!visited.add(roomId)) return false;
		BuildManifest.Room room = rooms.get(roomId);
		if (room == null) return false;
		for (String connection : room.connections()) {
			if (connection.equals(terminal) || rooms.containsKey(connection) && reachesTerminal(connection, terminal, rooms, visited)) return true;
		}
		return false;
	}

	private static void add(List<String> errors, String error) {
		if (errors.size() < MAX_REPORTED_ERRORS && !errors.contains(error)) errors.add(error);
	}

	public record Limits(int maxWidth, int maxHeight, int maxDepth, long maxVolume, int maxBlocks, Set<String> allowedBlocks) {
		public Limits {
			if (maxWidth < 1 || maxHeight < 1 || maxDepth < 1 || maxVolume < 1 || maxBlocks < 1) throw new IllegalArgumentException("limits must be positive");
			allowedBlocks = Set.copyOf(allowedBlocks == null ? PaletteResolver.defaultVanillaMaterials() : allowedBlocks);
		}
		public static Limits architectDefaults() {
			return new Limits(24, 24, 24, 15_000L, ArchitecturalPlanner.MAX_BLOCKS, PaletteResolver.defaultVanillaMaterials());
		}
	}

	public record ValidationResult(boolean valid, List<String> errors, int repairPasses) {
		public ValidationResult { errors = List.copyOf(errors); }
	}
	public record RepairResult(BuildManifest manifest, ValidationResult validation, List<String> actions, int repairPasses) {
		public RepairResult { actions = List.copyOf(actions); }
	}
}
