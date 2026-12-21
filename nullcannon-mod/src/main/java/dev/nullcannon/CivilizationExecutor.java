package dev.nullcannon;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Server-thread, throttled installer for one sparse work package at a time. */
public final class CivilizationExecutor {
	private static final Map<String, Job> JOBS = new HashMap<>();
	private static final int BUILDER_GOTO_COMMANDS_PER_TICK = 6;
	private static final long BUILDER_GOTO_INTERVAL_TICKS = 20L;
	private static final long STALL_LOG_INTERVAL_TICKS = 100L;

	private CivilizationExecutor() {
	}

	public static synchronized List<String> activeJobs() {
		return List.copyOf(JOBS.keySet());
	}

	public static synchronized boolean isActive(String ownerKey) {
		return JOBS.containsKey(ownerKey);
	}

	public static synchronized boolean start(String ownerKey, ServerLevel level, BlockPos origin, String civilizationId) {
		return start(ownerKey, level, origin, civilizationId, false);
	}

	public static synchronized boolean start(String ownerKey, ServerLevel level, BlockPos origin, String civilizationId, boolean accelerated) {
		return start(ownerKey, level, origin, civilizationId, accelerated, List.of());
	}

	public static synchronized boolean start(String ownerKey, ServerLevel level, BlockPos origin, String civilizationId, boolean accelerated, List<String> builders) {
		if (JOBS.containsKey(ownerKey) || builders == null || builders.isEmpty()) return false;
		CivilizationPackageStore.Manifest manifest = CivilizationPackageStore.manifest(civilizationId);
		if (manifest == null || manifest.packages().isEmpty()) return false;
		JOBS.put(ownerKey, new Job(ownerKey, level, origin.immutable(), manifest, builders));
		NullCannon.LOG.info("[NULL Cannon] started civilization {} at {} with {} NULL builders", manifest.id(), origin, builders.size());
		return true;
	}

	public static synchronized void setBuilders(String ownerKey, List<String> builders) {
		Job job = JOBS.get(ownerKey);
		if (job != null) job.builders = builders == null ? List.of() : List.copyOf(builders);
	}

	public static synchronized void cancel(String ownerKey) {
		JOBS.remove(ownerKey);
	}

	public static synchronized void tick(MinecraftServer server) {
		if (JOBS.isEmpty()) return;
		for (Iterator<Job> iterator = JOBS.values().iterator(); iterator.hasNext();) {
			Job job = iterator.next();
			try {
				if (job.tick(server)) iterator.remove();
			} catch (Exception e) {
				NullCannon.LOG.warn("[NULL Cannon] civilization job {} paused after error: {}", job.ownerKey, e.toString());
				job.retryAt = server.getTickCount() + Config.get().civilization.retryBackoffTicks;
				job.failures++;
				if (job.failures >= Config.get().civilization.retryMaxAttempts) iterator.remove();
			}
		}
	}

	private static final class Job {
		private final String ownerKey;
		private final ServerLevel level;
		private final BlockPos origin;
		private final CivilizationPackageStore.Manifest manifest;
		private List<String> builders;
		private final ArrayDeque<String> pending = new ArrayDeque<>();
		private List<ResolvedBlock> blocks = List.of();
		private int cursor;
		private int packageNumber;
		private long retryAt;
		private int failures;
		private int placed;
		private int skipped;
		private final Map<String, Long> builderDispatchTicks = new HashMap<>();
		private long dispatchBudgetTick = Long.MIN_VALUE;
		private int dispatchesThisTick;
		private long nextStallLogTick;

		private Job(String ownerKey, ServerLevel level, BlockPos origin, CivilizationPackageStore.Manifest manifest, List<String> builders) {
			this.ownerKey = ownerKey;
			this.level = level;
			this.origin = origin;
			this.manifest = manifest;
			this.builders = List.copyOf(builders);
			this.pending.addAll(manifest.packages());
		}

		private boolean tick(MinecraftServer server) throws IOException {
			long now = server.getTickCount();
			if (now < retryAt) return false;
			if (builders.isEmpty()) {
				if (now >= nextStallLogTick) {
					NullCannon.LOG.warn("[NULL Cannon] civilization {} paused: no assigned NULL builders are currently available", manifest.id());
					nextStallLogTick = now + STALL_LOG_INTERVAL_TICKS;
				}
				return false;
			}
			if (dispatchBudgetTick != now) {
				dispatchBudgetTick = now;
				dispatchesThisTick = 0;
			}
			Config.Civilization config = Config.get().civilization;
			if (blocks.isEmpty() && !pending.isEmpty()) loadNextPackage();
			if (blocks.isEmpty()) {
				NullCannon.LOG.info("[NULL Cannon] civilization {} completed: placed {}, skipped {}", manifest.id(), placed, skipped);
				return true;
			}

			// Every attempted placement must be an action by a joined NULL builder. Creative mode
			// is a builder mode, not permission for the executor to bypass them with Level#setBlock.
			int budget = Math.max(1, Math.min(Math.min(config.maxBlocksPerTick, builders.size()), 256));
			while (budget-- > 0 && cursor < blocks.size()) {
				ResolvedBlock block = blocks.get(cursor);
				BlockPos pos = origin.offset(block.x, block.y, block.z);
				if (!level.hasChunkAt(pos)) {
					// Do not force-load a city-sized footprint. Wait for normal chunk loading.
					if (now >= nextStallLogTick) {
						NullCannon.LOG.warn("[NULL Cannon] civilization {} waits for target chunk at {}", manifest.id(), pos);
						nextStallLogTick = now + STALL_LOG_INTERVAL_TICKS;
					}
					return false;
				}
				if (config.protectLiquids && !level.getFluidState(pos).isEmpty() && !block.state.getFluidState().isEmpty()) {
					skipped++;
					cursor++;
					continue;
				}
				BlockState current = level.getBlockState(pos);
				if (current.equals(block.state)) {
					skipped++;
					cursor++;
					continue;
				}
				if (config.protectPlayerBuilds && !current.isAir()) {
					skipped++;
					cursor++;
					continue;
				}
				if (block.state.isAir() || block.state.getBlock().asItem() == Items.AIR) {
					skipped++;
					cursor++;
					continue;
				}

				if (!placeAsBuilder(server, pos, block, now)) {
					// Keep this exact package entry pending while NULL builders route to the worksite
					// or until a builder interaction actually places the requested block.
					if (now >= nextStallLogTick) {
						NullCannon.LOG.warn("[NULL Cannon] civilization {} waiting for builder placement at {} (assigned builders: {}, placed: {}, skipped: {})",
							manifest.id(), pos, builders.size(), placed, skipped);
						nextStallLogTick = now + STALL_LOG_INTERVAL_TICKS;
					}
					return false;
				}
				placed++;
				cursor++;
			}
			if (cursor >= blocks.size()) {
				blocks = List.of();
				cursor = 0;
				packageNumber++;
			}
			return false;
		}

		private boolean placeAsBuilder(MinecraftServer server, BlockPos pos, ResolvedBlock block, long now) {
			int start = Math.floorMod(placed + skipped, builders.size());
			for (int offset = 0; offset < builders.size(); offset++) {
				String builderName = builders.get((start + offset) % builders.size());
				ServerPlayer builder = server.getPlayerList().getPlayerByName(builderName);
				if (builder == null || builder.level() != level) continue;
				if (builder.distanceToSqr(Vec3.atCenterOf(pos)) > 25.0) {
					long lastDispatch = builderDispatchTicks.getOrDefault(builderName, Long.MIN_VALUE / 2);
					if (dispatchesThisTick < BUILDER_GOTO_COMMANDS_PER_TICK && now - lastDispatch >= BUILDER_GOTO_INTERVAL_TICKS) {
						Config cfg = Config.get();
						Map<String, String> vars = new HashMap<>();
						vars.put("name", builderName);
						vars.put("x", CommandRunner.coord(pos.getX() + 0.5));
						vars.put("y", CommandRunner.coord(pos.getY()));
						vars.put("z", CommandRunner.coord(pos.getZ() + 0.5));
						vars.put("team", cfg.team);
						vars.put("owner", ownerKey);
						vars.put("dim", level.dimension().identifier().toString());
						int result = CommandRunner.run(server, level, builder.position(), vars, cfg.commands.goToPosition);
						builderDispatchTicks.put(builderName, now);
						dispatchesThisTick++;
						if (result < 0) {
							NullCannon.LOG.warn("[NULL Cannon] could not assign builder {} to {} (goto returned {})", builderName, pos, result);
						} else {
							NullCannon.LOG.debug("[NULL Cannon] assigned builder {} to civilization worksite {}", builderName, pos);
						}
					}
					continue;
				}
				BlockPos support = null;
				Direction face = null;
				for (Direction candidate : Direction.values()) {
					BlockPos adjacent = pos.relative(candidate);
					if (!level.getBlockState(adjacent).isAir()) {
						support = adjacent;
						face = candidate.getOpposite();
						break;
					}
				}
				if (support == null) continue;

				ItemStack previous = builder.getMainHandItem().copy();
				ItemStack material = new ItemStack(block.state.getBlock().asItem());
				builder.setItemInHand(InteractionHand.MAIN_HAND, material);
				try {
					BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support), face, support, false);
						InteractionResult result = builder.gameMode.useItemOn(builder, level, material, InteractionHand.MAIN_HAND, hit);
						if (result instanceof InteractionResult.Fail) continue;
						// Accept only the state actually produced by the NULL's item interaction.
						// No server-side state correction or fallback placement is permitted.
						if (level.getBlockState(pos).equals(block.state)) return true;
				} finally {
					builder.setItemInHand(InteractionHand.MAIN_HAND, previous);
				}
			}
			return false;
		}

		private void loadNextPackage() throws IOException {
			String packageName = pending.peekFirst();
			if (packageName == null) return;
			CivilizationPackageStore.WorkPackage packageData = CivilizationPackageStore.readPackage(manifest.id(), packageName);
			List<ResolvedBlock> resolved = new ArrayList<>(packageData.blocks().size());
			for (CivilizationPackageStore.BlockEntry entry : packageData.blocks()) {
				try {
					BlockStateParser.BlockResult parsed = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, entry.state(), false);
					resolved.add(new ResolvedBlock(entry.x(), entry.y(), entry.z(), parsed.blockState(), entry.state()));
				} catch (CommandSyntaxException e) {
					throw new IOException("invalid block state in " + packageName + ": " + entry.state(), e);
				}
			}
			blocks = List.copyOf(resolved);
			pending.removeFirst();
		}
	}

	private record ResolvedBlock(int x, int y, int z, BlockState state, String stateText) {
	}
}
