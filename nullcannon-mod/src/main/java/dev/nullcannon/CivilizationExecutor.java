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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.Direction;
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
		if (JOBS.containsKey(ownerKey)) return false;
		CivilizationPackageStore.Manifest manifest = CivilizationPackageStore.manifest(civilizationId);
		if (manifest == null || manifest.packages().isEmpty()) return false;
		JOBS.put(ownerKey, new Job(ownerKey, level, origin.immutable(), manifest, accelerated, builders));
		return true;
	}

	public static synchronized void setBuilders(String ownerKey, List<String> builders) {
		Job job = JOBS.get(ownerKey);
		if (job != null) job.builders = List.copyOf(builders);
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
			private final boolean accelerated;
			private List<String> builders;
		private final ArrayDeque<String> pending = new ArrayDeque<>();
		private List<ResolvedBlock> blocks = List.of();
		private int cursor;
		private int packageNumber;
		private long retryAt;
		private int failures;
		private int placed;
		private int skipped;

		private Job(String ownerKey, ServerLevel level, BlockPos origin, CivilizationPackageStore.Manifest manifest, boolean accelerated, List<String> builders) {
			this.ownerKey = ownerKey;
			this.level = level;
			this.origin = origin;
			this.manifest = manifest;
			this.accelerated = accelerated;
			this.builders = List.copyOf(builders);
			this.pending.addAll(manifest.packages());
		}

		private boolean tick(MinecraftServer server) throws IOException {
			long now = server.getTickCount();
			if (now < retryAt) return false;
			Config.Civilization config = Config.get().civilization;
			if (blocks.isEmpty() && !pending.isEmpty()) loadNextPackage();
			if (blocks.isEmpty()) {
				NullCannon.LOG.info("[NULL Cannon] civilization {} completed: placed {}, skipped {}", manifest.id(), placed, skipped);
				return true;
			}
			int budget = accelerated ? Math.max(1, Math.min(4096, Math.max(config.maxBlocksPerTick, 4096)))
				: Math.max(1, config.maxBlocksPerTick);
			while (budget-- > 0 && cursor < blocks.size()) {
				ResolvedBlock block = blocks.get(cursor++);
				BlockPos pos = origin.offset(block.x, block.y, block.z);
				if (!level.hasChunkAt(pos)) level.getChunkAt(pos);
				if (config.protectLiquids && !level.getFluidState(pos).isEmpty() && !block.state.getFluidState().isEmpty()) {
					skipped++;
					continue;
				}
				BlockState current = level.getBlockState(pos);
				if (current.equals(block.state)) {
					skipped++;
					continue;
				}
				if (config.protectPlayerBuilds && !current.isAir()) {
					skipped++;
					continue;
				}
					if (block.state.isAir()) {
						skipped++;
						continue;
					}
					if (placeAsBuilder(server, pos, block)) {
						placed++;
					} else {
						// A NULL may still be walking to the worksite or the support block may not exist yet.
						// Do not silently consume the schematic entry: retry it on a later tick.
						cursor--;
						return false;
					}
			}
			if (cursor >= blocks.size()) {
				blocks = List.of();
				cursor = 0;
				packageNumber++;
			}
			return false;
		}

			private boolean placeAsBuilder(MinecraftServer server, BlockPos pos, ResolvedBlock block) {
				if (builders.isEmpty()) return false;
				String builder = builders.get((placed + skipped) % builders.size());
				ServerPlayer player = server.getPlayerList().getPlayerByName(builder);
				if (player == null || player.level() != level || block.state.getBlock().asItem() == Items.AIR) return false;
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
				if (support == null) return false;
				ItemStack previous = player.getMainHandItem().copy();
				ItemStack material = new ItemStack(block.state.getBlock().asItem());
				player.setItemInHand(InteractionHand.MAIN_HAND, material);
				try {
					BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support), face, support, false);
					InteractionResult result = player.gameMode.useItemOn(player, level, material, InteractionHand.MAIN_HAND, hit);
					if (result instanceof InteractionResult.Fail) return false;
					if (level.getBlockState(pos).getBlock() != block.state.getBlock()) return false;
					if (!level.getBlockState(pos).equals(block.state)) level.setBlock(pos, block.state, 2, 512);
					return level.getBlockState(pos).equals(block.state);
				} finally {
					player.setItemInHand(InteractionHand.MAIN_HAND, previous);
				}
			}

			private void loadNextPackage() throws IOException {
			String packageName = pending.pollFirst();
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
		}
	}

	private record ResolvedBlock(int x, int y, int z, BlockState state, String stateText) {
	}
}
