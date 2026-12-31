package dev.nullcannon;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nullcannon.architect.ArchitectureStyle;
import dev.nullcannon.architect.BuildManifest;
import dev.nullcannon.architect.BuildingConcept;
import dev.nullcannon.architect.BuildingConceptGenerator;
import dev.nullcannon.architect.PaletteResolver;
import dev.nullcannon.architect.StructureLibrary;
import dev.nullcannon.architect.StructureValidator;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/** Server-thread coordinator for pure background generation and the existing NULL-builder executor. */
public final class ArchitectController {
	private static final int MAX_ACTIVE_ARCHITECT_PROJECTS = 1;
	private static final int WORLD_CELLS_PER_TICK = 512;
	private static final int RECENT_DESIGN_LIMIT = 24;
	private static final Map<String, BuildJob> JOBS = new java.util.LinkedHashMap<>();
	private static ThreadPoolExecutor worker = newWorker();

	private ArchitectController() { }

	private static ThreadPoolExecutor newWorker() {
		return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), task -> {
			Thread thread = new Thread(task, "NULL-Cannon-AI-Architect");
			thread.setDaemon(true);
			return thread;
		}, new ThreadPoolExecutor.AbortPolicy());
	}

	private static synchronized ThreadPoolExecutor worker() {
		if (worker.isShutdown()) worker = newWorker();
		return worker;
	}

	public static boolean isPending(String ownerKey) {
		return JOBS.containsKey(ownerKey);
	}

	public static boolean isArchitectBuilder(String ownerKey, String builderName) {
		BuildJob job = JOBS.get(ownerKey);
		return job != null && job.state != State.CANCELLED && job.activeBuilders.contains(builderName);
	}

	/** Returns true only when the message belongs to the new, explicit AI Architect command family. */
	public static boolean handleCommanderOrder(MinecraftServer server, CannonSession session, String raw) {
		List<String> tokens = new ArrayList<>(CommanderChat.tokenize(raw == null ? "" : raw.strip()));
		if (tokens.isEmpty()) return false;
		if (tokens.getFirst().equalsIgnoreCase("null") || tokens.getFirst().equalsIgnoreCase("нулл")) tokens.removeFirst();
		if (tokens.isEmpty()) return false;
		List<String> lower = tokens.stream().map(value -> value.toLowerCase(java.util.Locale.ROOT)).toList();
		int styleIndex = -1;
		boolean command = false;
		if (startsWith(lower, "build", "architect") || startsWith(lower, "architect", "build")) {
			command = true;
			styleIndex = 2;
		} else if (startsWith(lower, "design", "house") || startsWith(lower, "спроектируй", "дом")
			|| startsWith(lower, "построй", "новый", "дом")) {
			command = true;
			styleIndex = 2;
		}
		if (!command) return false;
		ArchitectureStyle style = null;
		if (tokens.size() > styleIndex) {
			String candidate = tokens.getLast();
			style = ArchitectureStyle.parse(candidate);
			if (style == null && !candidate.equalsIgnoreCase("auto")
				&& !candidate.equalsIgnoreCase("дом") && !candidate.equalsIgnoreCase("house")) {
				message(server, session.ownerUuid(), "Unknown architecture style. Use medieval, alpine, nordic, fantasy, village, modern or auto.");
				return true;
			}
		}
		request(server, session, style);
		return true;
	}

	private static boolean startsWith(List<String> values, String... expected) {
		if (values.size() < expected.length) return false;
		for (int i = 0; i < expected.length; i++) if (!values.get(i).equals(expected[i])) return false;
		return true;
	}

	private static boolean request(MinecraftServer server, CannonSession session, ArchitectureStyle requestedStyle) {
		if (session.phase() != CannonSession.Phase.ACTIVE) {
			message(server, session.ownerUuid(), "Дождитесь полной высадки и экипировки строителей NULL перед проектированием.");
			return false;
		}
		String ownerKey = session.ownerUuid().toString();
		if (CivilizationExecutor.isActive(ownerKey) || JOBS.containsKey(ownerKey)) {
			message(server, session.ownerUuid(), "У этой армии уже есть активная или подготавливаемая стройка.");
			return false;
		}
		if (JOBS.size() >= MAX_ACTIVE_ARCHITECT_PROJECTS) {
			message(server, session.ownerUuid(), "AI Architect уже проектирует одно здание на сервере; повторите приказ позже.");
			return false;
		}
		ServerPlayer commander = server.getPlayerList().getPlayer(session.ownerUuid());
		if (commander == null || !(commander.level() instanceof ServerLevel level)) {
			message(server, session.ownerUuid(), "Не удалось найти владельца армии в текущем мире.");
			return false;
		}
		List<String> builders = session.architectBuilderNames(server);
		if (builders.isEmpty()) {
			message(server, session.ownerUuid(), "Пока нет экипированных NULL-строителей; дождитесь их входа и повторите приказ.");
			return false;
		}
		BlockPos origin = commander.blockPosition().immutable();
		String biome = level.getBiome(origin).unwrapKey().map(key -> key.identifier().getPath()).orElse("plains");
		long seed = level.getSeed() ^ origin.asLong() * 0x9E3779B97F4A7C15L ^ session.ownerUuid().getMostSignificantBits() ^ server.getTickCount();
		Path civilizationRoot = FabricLoader.getInstance().getConfigDir().resolve("nullcannon").resolve("civilizations");
		BuildJob job = new BuildJob(session, level, ownerKey, origin, requestedStyle, biome, seed, builders, civilizationRoot);
		try {
			job.generation = worker().submit(() -> generate(job));
		} catch (RuntimeException e) {
			message(server, session.ownerUuid(), "AI Architect не смог поставить проект в очередь: " + e.getMessage());
			return false;
		}
		JOBS.put(ownerKey, job);
		message(server, session.ownerUuid(), "AI Architect принят к работе: проектирование идёт отдельно от server tick; после проверки проекта NULL начнут физическую стройку.");
		return true;
	}

	private static BuildManifest generate(BuildJob job) throws IOException {
		Set<String> recent = StructureLibrary.recentDiversitySignatures(job.civilizationRoot, RECENT_DESIGN_LIMIT);
		ArchitectureStyle style = job.requestedStyle == null ? StructureLibrary.preferredStyle(job.civilizationRoot) : job.requestedStyle;
		BuildingConcept concept = BuildingConceptGenerator.generate(new BuildingConceptGenerator.Request(
			style, job.biome, job.seed, PaletteResolver.defaultVanillaMaterials(), recent));
		BuildManifest project = dev.nullcannon.architect.ArchitecturalPlanner.generate(concept);
		StructureValidator.RepairResult result = StructureValidator.validateAndRepair(project, StructureValidator.Limits.architectDefaults());
		if (!result.validation().valid()) {
			throw new IOException("generated geometry failed validation: " + String.join("; ", result.validation().errors()));
		}
		return result.manifest();
	}

	/** Runs on the server tick. Pure design and filesystem serialization run only on the single bounded worker. */
	public static void tick(MinecraftServer server) {
		if (!server.isSameThread() || JOBS.isEmpty()) return;
		for (Map.Entry<String, BuildJob> entry : List.copyOf(JOBS.entrySet())) {
			String key = entry.getKey();
			BuildJob job = entry.getValue();
			try {
				switch (job.state) {
					case GENERATING -> {
						if (!job.generation.isDone()) continue;
							job.project = job.generation.get();
							job.states = resolveStates(job.project);
							validateWorldBounds(job);
							job.projectVolume = Math.multiplyExact(Math.multiplyExact(job.project.width(), job.project.height()), job.project.depth());
							job.foundationCells = job.project.blocks().keySet().stream().filter(pos -> pos.y() == 0).sorted().toList();
							job.totalCells = Math.addExact(job.projectVolume, job.foundationCells.size());
						job.state = State.VALIDATING_WORLD;
						message(server, job.session.ownerUuid(), "Проект " + job.project.displayName() + " готов (" + job.project.blocks().size() + " блоков); проверяю участок и конфликты без изменения мира.");
					}
					case VALIDATING_WORLD -> {
						if (!validateWorldSlice(server, job)) {
						if (job.state == State.CANCELLED) finishFailure(server, key, job, job.failure);
						continue;
					}
					try {
						int packageLimit = Config.get().civilization.maxWorkPackageBlocks;
						job.persistence = worker().submit(() -> StructureLibrary.save(job.civilizationRoot, job.project, packageLimit));
						job.state = State.SAVING;
					} catch (RuntimeException e) {
						throw new IOException("could not queue library save", e);
					}
					}
						case SAVING -> {
							if (!job.persistence.isDone()) continue;
						StructureLibrary.SavedProject saved = job.persistence.get();
						job.manifest = CivilizationPackageStore.registerGeneratedManifest(saved.directory());
						List<String> builders = job.session.architectBuilderNames(server);
						if (job.session.phase() != CannonSession.Phase.ACTIVE || builders.isEmpty()) {
							throw new IOException("session ended or no assigned builders remain");
						}
						job.activeBuilders = List.copyOf(builders);
						job.scanIndex = 0;
						job.state = State.REVALIDATING_WORLD;
						message(server, job.session.ownerUuid(), "Проект сохранён; непосредственно перед передачей повторно проверяю участок, чтобы не перезаписать появившиеся блоки.");
					}
						case REVALIDATING_WORLD -> {
							if (!validateWorldSlice(server, job)) {
								if (job.state == State.CANCELLED) finishFailure(server, key, job, job.failure);
								continue;
							}
							List<String> builders = job.session.architectBuilderNames(server);
							if (job.session.phase() != CannonSession.Phase.ACTIVE || builders.isEmpty()) {
								throw new IOException("session ended or no assigned builders remain before handoff");
							}
							if (!CivilizationExecutor.start(key, job.level, job.origin, job.manifest.id(), false, builders)) {
								throw new IOException("existing CivilizationExecutor refused the generated work package");
							}
							job.activeBuilders = List.copyOf(builders);
							job.state = State.BUILDING;
							message(server, job.session.ownerUuid(), "Проект сохранён в библиотеке как " + job.manifest.id() + " и передан CivilizationExecutor: " + job.manifest.totalNonAirBlocks() + " блоков, " + builders.size() + " NULL-строителей. Строительство использует их обычные block interactions.");
						}
						case BUILDING -> {
							if (!CivilizationExecutor.isActive(key)) {
								JOBS.remove(key, job);
								message(server, job.session.ownerUuid(), "CivilizationExecutor завершил или остановил работу над проектом " + job.project.displayName() + ".");
							}
						}
						case CANCELLED -> JOBS.remove(key, job);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				finishFailure(server, key, job, "операция прервана");
			} catch (ExecutionException e) {
				Throwable cause = e.getCause() == null ? e : e.getCause();
				finishFailure(server, key, job, cause.getMessage() == null ? cause.toString() : cause.getMessage());
			} catch (Exception e) {
				finishFailure(server, key, job, e.getMessage() == null ? e.toString() : e.getMessage());
			}
		}
	}

	private static Map<String, BlockState> resolveStates(BuildManifest project) throws IOException {
		Map<String, BlockState> states = new HashMap<>();
		for (String state : project.blocks().values()) {
			if (states.containsKey(state)) continue;
			try {
				BlockStateParser.BlockResult parsed = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, state, false);
				if (parsed.blockState().isAir() || parsed.blockState().getBlock().asItem() == Items.AIR) throw new IOException("block has no usable item: " + state);
				states.put(state, parsed.blockState());
			} catch (CommandSyntaxException e) {
				throw new IOException("generated palette contains an unavailable block: " + state, e);
			}
		}
		return Map.copyOf(states);
	}

	private static void validateWorldBounds(BuildJob job) throws IOException {
		int minY = job.level.getMinY();
		int maxY = job.level.getMaxY();
		long topY = (long) job.origin.getY() + job.project.height() - 1L;
		if (job.origin.getY() <= minY || topY >= maxY) throw new IOException("generated building or its foundation support plane exceeds this dimension's vertical build range");
		long maxX = (long) job.origin.getX() + job.project.width() - 1L;
		long maxZ = (long) job.origin.getZ() + job.project.depth() - 1L;
		if (maxX > Integer.MAX_VALUE || maxZ > Integer.MAX_VALUE
			|| !job.level.getWorldBorder().isWithinBounds(new BlockPos(job.origin.getX(), job.origin.getY(), job.origin.getZ()))
			|| !job.level.getWorldBorder().isWithinBounds(new BlockPos((int) maxX, job.origin.getY(), (int) maxZ))) {
			throw new IOException("generated building exceeds the world border");
		}
	}

	/** Checks every occupied and empty cell over bounded tick slices; it never force-loads or changes chunks. */
	private static boolean validateWorldSlice(MinecraftServer server, BuildJob job) throws IOException {
		int stop = Math.min(job.totalCells, job.scanIndex + WORLD_CELLS_PER_TICK);
		int plane = job.project.width() * job.project.depth();
		for (; job.scanIndex < stop; job.scanIndex++) {
			if (job.scanIndex >= job.projectVolume) {
				dev.nullcannon.architect.GridPos foundation = job.foundationCells.get(job.scanIndex - job.projectVolume);
				BlockPos supportPos = job.origin.offset(foundation.x(), -1, foundation.z());
				if (!job.level.hasChunkAt(supportPos)) {
					job.state = State.CANCELLED;
					job.failure = "под проектом обнаружен незагруженный чанк; AI Architect не будет загружать чанки автоматически";
					return false;
				}
				if (!job.level.getBlockState(supportPos).isFaceSturdy(job.level, supportPos, Direction.UP)) {
					job.state = State.CANCELLED;
					job.failure = "участок не имеет устойчивой опоры под фундаментом в " + supportPos + "; AI Architect не будет менять ландшафт";
					return false;
				}
				continue;
			}
			int y = job.scanIndex / plane;
			int within = job.scanIndex % plane;
			int z = within / job.project.width();
			int x = within % job.project.width();
			BlockPos pos = job.origin.offset(x, y, z);
			if (!job.level.hasChunkAt(pos)) {
				job.state = State.CANCELLED;
				job.failure = "участок содержит незагруженный чанк; AI Architect не будет загружать чанки автоматически";
				return false;
			}
			BlockState current = job.level.getBlockState(pos);
			String targetId = job.project.blocks().get(new dev.nullcannon.architect.GridPos(x, y, z));
			if (targetId == null) {
				if (!current.isAir()) {
					job.state = State.CANCELLED;
					job.failure = "конфликт с существующим блоком в пустой ячейке проекта " + pos;
					return false;
				}
			} else {
				BlockState expected = job.states.get(targetId);
				if (!current.isAir() && !current.equals(expected)) {
					job.state = State.CANCELLED;
					job.failure = "конфликт проекта с существующей постройкой/блоком в " + pos;
					return false;
				}
			}
		}
		return job.scanIndex >= job.totalCells;
	}

	private static void finishFailure(MinecraftServer server, String key, BuildJob job, String reason) {
		JOBS.remove(key, job);
		if (job.generation != null && !job.generation.isDone()) job.generation.cancel(true);
		if (job.persistence != null && !job.persistence.isDone()) job.persistence.cancel(true);
		message(server, job.session.ownerUuid(), "AI Architect не передал проект строителям: " + reason + ". Мир этим этапом не изменён.");
	}

	private static void message(MinecraftServer server, UUID owner, String text) {
		ServerPlayer player = server.getPlayerList().getPlayer(owner);
		if (player != null) player.sendSystemMessage(Component.literal("[AI Architect] " + text));
		NullCannon.LOG.info("[NULL Cannon] AI Architect {}: {}", owner, text);
	}

	public static void transferOwner(String oldOwner, String newOwner) {
		if (oldOwner == null || newOwner == null || oldOwner.equals(newOwner)) return;
		BuildJob job = JOBS.remove(oldOwner);
		if (job == null) return;
		job.ownerKey = newOwner;
		JOBS.put(newOwner, job);
	}

	public static void transferOwner(java.util.UUID oldOwner, java.util.UUID newOwner) {
		if (oldOwner != null && newOwner != null) transferOwner(oldOwner.toString(), newOwner.toString());
	}

	public static void cancel(String ownerKey) {
		BuildJob job = JOBS.remove(ownerKey);
		if (job == null) return;
		job.state = State.CANCELLED;
		if (job.generation != null) job.generation.cancel(true);
		if (job.persistence != null) job.persistence.cancel(true);
		CivilizationExecutor.cancel(ownerKey);
	}

	public static synchronized void shutdown() {
		for (BuildJob job : JOBS.values()) {
			if (job.generation != null) job.generation.cancel(true);
			if (job.persistence != null) job.persistence.cancel(true);
		}
		JOBS.clear();
		worker.shutdownNow();
	}

	private enum State { GENERATING, VALIDATING_WORLD, SAVING, REVALIDATING_WORLD, BUILDING, CANCELLED }

	private static final class BuildJob {
		private final CannonSession session;
		private final ServerLevel level;
		private String ownerKey;
		private final BlockPos origin;
		private final ArchitectureStyle requestedStyle;
		private final String biome;
		private final long seed;
		private List<String> activeBuilders;
		private final Path civilizationRoot;
		private State state = State.GENERATING;
		private Future<BuildManifest> generation;
		private Future<StructureLibrary.SavedProject> persistence;
		private BuildManifest project;
		private CivilizationPackageStore.Manifest manifest;
		private Map<String, BlockState> states = Map.of();
		private int projectVolume;
		private List<dev.nullcannon.architect.GridPos> foundationCells = List.of();
		private int totalCells;
		private int scanIndex;
		private String failure;

		private BuildJob(CannonSession session, ServerLevel level, String ownerKey, BlockPos origin, ArchitectureStyle requestedStyle,
			String biome, long seed, List<String> builders, Path civilizationRoot) {
			this.session = session;
			this.level = level;
			this.ownerKey = ownerKey;
			this.origin = origin;
			this.requestedStyle = requestedStyle;
			this.biome = biome;
			this.seed = seed;
			this.activeBuilders = List.copyOf(builders);
			this.civilizationRoot = civilizationRoot;
		}
	}
}
