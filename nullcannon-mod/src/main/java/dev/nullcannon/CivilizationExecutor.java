package dev.nullcannon;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Server-thread installer that gives each joined NULL builder a distinct sparse block task. */
public final class CivilizationExecutor {
	private static final Map<String, Job> JOBS = new HashMap<>();
	private static final int BUILDER_GOTO_COMMANDS_PER_TICK = 6;
	private static final int BLOCK_SCAN_BUDGET_PER_TICK = 8192;
	private static final long BUILDER_GOTO_INTERVAL_TICKS = 20L;
	private static final long BLOCK_RETRY_LIMIT = 160L;
	private static final long UNSUPPORTED_BLOCK_RETRY_LIMIT = 600L;
	private static final long BUILDER_REACH_NO_PROGRESS_TICKS = 100L;
	private static final int MAX_BUILDER_REACH_LEASES = 4;
	private static final double BUILDER_INTERACTION_REACH_SQR = 16.0;
	private static final long STALL_LOG_INTERVAL_TICKS = 100L;

	private CivilizationExecutor() {
	}

	public static synchronized List<String> activeJobs() {
		return List.copyOf(JOBS.keySet());
	}

	public static synchronized boolean isActive(String ownerKey) {
		return JOBS.containsKey(ownerKey);
	}

	public static synchronized void transferOwner(String oldOwnerKey, String newOwnerKey) {
		if (oldOwnerKey == null || newOwnerKey == null || oldOwnerKey.equals(newOwnerKey)) return;
		Job job = JOBS.remove(oldOwnerKey);
		if (job == null) return;
		Job replaced = JOBS.put(newOwnerKey, job);
		if (replaced != null && replaced != job) {
			NullCannon.LOG.warn("[NULL Cannon] replaced existing civilization job for new owner {} during totem transfer", newOwnerKey);
		}
		job.ownerKey = newOwnerKey;
		NullCannon.LOG.info("[NULL Cannon] transferred active civilization job from owner {} to {}", oldOwnerKey, newOwnerKey);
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
		Job job = JOBS.remove(ownerKey);
		if (job != null) job.rollbackTerrain();
	}

	public static synchronized void tick(MinecraftServer server) {
		if (JOBS.isEmpty()) return;
			for (Iterator<Job> iterator = JOBS.values().iterator(); iterator.hasNext();) {
				Job job = iterator.next();
				try {
					if (job.tick(server)) iterator.remove();
				} catch (UnsafeSiteException e) {
					NullCannon.LOG.warn("[NULL Cannon] refusing destructive AI Architect placement for {}: {}", job.manifest.id(), e.getMessage());
					job.rollbackTerrain();
					iterator.remove();
				} catch (Exception e) {
				NullCannon.LOG.warn("[NULL Cannon] civilization job {} paused after error: {}", job.ownerKey, e.toString());
					job.retryAt = server.getTickCount() + Config.get().civilization.retryBackoffTicks;
					job.failures++;
					if (job.failures >= Config.get().civilization.retryMaxAttempts) {
						job.rollbackTerrain();
						iterator.remove();
					}
			}
		}
	}

	private static final class Job {
		private String ownerKey;
		private final ServerLevel level;
		private final BlockPos origin;
			private final CivilizationPackageStore.Manifest manifest;
			private final boolean nonDestructive;
		private List<String> builders;
			private final ArrayDeque<String> pending = new ArrayDeque<>();
			private List<ResolvedBlock> blocks = List.of();
			private boolean sitePrepInitialized;
			private boolean sitePrepComplete;
			private int siteMinX;
			private int siteMaxX;
			private int siteMinZ;
			private int siteMaxZ;
			private int siteCursorX;
			private int siteCursorZ;
			private int siteFloorY;
			private int siteColumnsScanned;
			private int terrainChanged;
			private int terrainSkipped;
			private final Map<BlockPos, BlockState> terrainOriginals = new LinkedHashMap<>();
			private boolean packagePrepared;
		private int preparationIndex;
		private int preparedObstructions;
		private BitSet resolved = new BitSet();
		private BitSet assignedBlocks = new BitSet();
		private final Map<String, Integer> assignments = new HashMap<>();
		private final Map<Integer, Integer> placementAttempts = new HashMap<>();
		private final Map<Integer, Long> firstPlacementAttemptTick = new HashMap<>();
		private final Map<Integer, Long> firstUnsupportedAssignmentTick = new HashMap<>();
		private final Map<Integer, Long> lastReachProgressTick = new HashMap<>();
		private final Map<Integer, Double> bestReachDistance = new HashMap<>();
		private final Map<Integer, Integer> reachLeaseAttempts = new HashMap<>();
		private final Map<String, Long> builderDispatchTicks = new HashMap<>();
		private final Set<String> combatPausedBuilders = new HashSet<>();
		private int assignmentCursor;
		private int nextBuilderCursor;
		private int blockScansThisTick;
		private int failures;
		private int placed;
		private int skipped;
		private int scannedSinceStall;
		private int unloadedSinceStall;
		private int unsupportedSinceStall;
		private int alreadyPresentSinceStall;
		private int invalidSinceStall;
		private int waitingForSupport;
		private int waitingForLoadedChunks;
		private int waitingForReach;
		private BlockPos firstUnloadedSample;
		private BlockPos firstUnsupportedSample;
		private String firstReachSample;
		private long retryAt;
		private long dispatchBudgetTick = Long.MIN_VALUE;
		private int dispatchesThisTick;
		private long nextStallLogTick;

		private Job(String ownerKey, ServerLevel level, BlockPos origin, CivilizationPackageStore.Manifest manifest, List<String> builders) {
			this.ownerKey = ownerKey;
			this.level = level;
				this.origin = origin;
				this.manifest = manifest;
				this.nonDestructive = "ai_architect".equals(manifest.source());
				this.builders = List.copyOf(builders);
			this.pending.addAll(manifest.packages());
		}

		private boolean tick(MinecraftServer server) throws IOException {
			long now = server.getTickCount();
			if (now < retryAt) return false;
			if (builders.isEmpty()) {
				logStall(server, now, "no assigned NULL builders are currently available");
				return false;
			}
			if (dispatchBudgetTick != now) {
				dispatchBudgetTick = now;
				dispatchesThisTick = 0;
				blockScansThisTick = 0;
			}

			while (blocks.isEmpty() && !pending.isEmpty()) loadNextPackage();
				if (blocks.isEmpty()) {
					if (pending.isEmpty()) {
						NullCannon.LOG.info("[NULL Cannon] civilization {} completed: placed {}, skipped {}", manifest.id(), placed, skipped);
						terrainOriginals.clear();
						return true;
				}
				return false;
				}

				Config.Civilization config = Config.get().civilization;
				if (!nonDestructive && !sitePrepComplete && !prepareSite(config)) return false;
				if (!packagePrepared) {
					ServerPlayer prepBuilder = null;
					for (String name : builders) {
						ServerPlayer candidate = server.getPlayerList().getPlayerByName(name);
						if (candidate != null && candidate.level() == level) {
							prepBuilder = candidate;
							break;
						}
					}
					if (prepBuilder == null) return false;
					int scanBudget = Math.max(1, Math.min(config.maxBlocksPerTick, 1024));
					for (int scanned = 0; preparationIndex < blocks.size() && scanned < scanBudget; preparationIndex++, scanned++) {
						ResolvedBlock planned = blocks.get(preparationIndex);
						if (planned.state.isAir() || planned.state.getBlock().asItem() == Items.AIR) continue;
						BlockPos plannedPos = origin.offset(planned.x, planned.y, planned.z);
						if (!level.hasChunkAt(plannedPos)) continue;
						BlockState found = level.getBlockState(plannedPos);
						if (found.isAir() || found.equals(planned.state)) continue;
						if (nonDestructive) throw new UnsafeSiteException("target changed before package preparation at " + plannedPos);
						boolean broken = level.destroyBlock(plannedPos, true, prepBuilder);
						if (!broken && !level.getBlockState(plannedPos).isAir()) {
							level.setBlock(plannedPos, Blocks.AIR.defaultBlockState(), 3);
						}
						preparedObstructions++;
					}
					if (preparationIndex < blocks.size()) return false;
					packagePrepared = true;
					NullCannon.LOG.info("[NULL Cannon] civilization package preclear complete: {} obstructing block(s) removed before placement",
						preparedObstructions);
					preparedObstructions = 0;
					return false;
				}
				releaseUnavailableBuilders(server);
			waitingForSupport = 0;
			waitingForLoadedChunks = 0;
			waitingForReach = 0;
			int workBudget = Math.max(1, Math.min(Math.min(config.maxBlocksPerTick, builders.size()), 256));
			int workDone = 0;

			// Each builder leases at most one distinct block. This prevents the whole roster from
			// receiving the same current-cursor waypoint and stacking at one cell.
			for (int scannedBuilders = 0; scannedBuilders < builders.size(); scannedBuilders++) {
				if (workDone >= workBudget) break;
				int builderIndex = nextBuilderCursor;
				nextBuilderCursor = (nextBuilderCursor + 1) % builders.size();
				String builderName = builders.get(builderIndex);
					if (!assignments.containsKey(builderName)) {
						ServerPlayer builder = server.getPlayerList().getPlayerByName(builderName);
						if (builder == null || builder.level() != level) continue;
						if (hasNearbyHostileMob(builder)) {
							pauseBuilderForCombat(server, builder, builderName);
							continue;
						}
						combatPausedBuilders.remove(builderName);
						int blockIndex = claimNextAssignableBlock(config);
					if (blockIndex >= 0) assignments.put(builderName, blockIndex);
					else break;
				}
			}

			for (String builderName : new ArrayList<>(assignments.keySet())) {
				if (workDone >= workBudget) break;
				Integer blockIndex = assignments.get(builderName);
				if (blockIndex == null) continue;
					ServerPlayer builder = server.getPlayerList().getPlayerByName(builderName);
					if (builder == null || builder.level() != level) continue;
					if (hasNearbyHostileMob(builder)) {
						pauseBuilderForCombat(server, builder, builderName);
						continue;
					}
					combatPausedBuilders.remove(builderName);
					ResolvedBlock block = blocks.get(blockIndex);
				BlockPos pos = origin.offset(block.x, block.y, block.z);
				if (!level.hasChunkAt(pos)) {
					waitingForLoadedChunks++;
					dispatchBuilder(server, builder, builderName, pos, now);
					continue;
				}

				BlockState current = level.getBlockState(pos);
				if (current.equals(block.state)) {
					resolve(builderName, blockIndex, true);
					workDone++;
					continue;
				}
					if (!current.isAir()) {
						if (nonDestructive) throw new UnsafeSiteException("target changed before builder placement at " + pos);
						boolean broken = level.destroyBlock(pos, true, builder);
					if (!broken && !level.getBlockState(pos).isAir()) {
						level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
					}
					NullCannon.LOG.info("[NULL Cannon] cleared obstructing block at {} for civilization target {} (destroyBlock={})",
						pos, blockIndex, broken);
					workDone++;
					continue;
				}
				if (block.state.isAir() || block.state.getBlock().asItem() == Items.AIR) {
					resolve(builderName, blockIndex, false);
					workDone++;
					continue;
				}

				Support support = findSupport(pos, builder);
				if (support == null) {
					lastReachProgressTick.remove(blockIndex);
					bestReachDistance.remove(blockIndex);
					reachLeaseAttempts.remove(blockIndex);
					long firstUnsupportedTick = firstUnsupportedAssignmentTick.computeIfAbsent(blockIndex, ignored -> now);
					if (now - firstUnsupportedTick >= UNSUPPORTED_BLOCK_RETRY_LIMIT) {
						NullCannon.LOG.warn("[NULL Cannon] skipping unsupported block {} at {} after {} ticks without a sturdy adjacent support; builder {} at {}, expected {}",
							blockIndex, pos, now - firstUnsupportedTick, builderName, builder.blockPosition(), block.stateText);
						resolve(builderName, blockIndex, false);
						workDone++;
					} else {
						waitingForSupport++;
					}
					continue;
				}
				firstUnsupportedAssignmentTick.remove(blockIndex);
				Vec3 hitLocation = faceCenter(support);
				double eyeToHitDistanceSqr = builder.getEyePosition().distanceToSqr(hitLocation);
				if (eyeToHitDistanceSqr > BUILDER_INTERACTION_REACH_SQR) {
					double distance = Math.sqrt(eyeToHitDistanceSqr);
					double bestDistance = bestReachDistance.getOrDefault(blockIndex, Double.POSITIVE_INFINITY);
					if (distance + 0.5 < bestDistance) {
						bestReachDistance.put(blockIndex, distance);
						lastReachProgressTick.put(blockIndex, now);
						reachLeaseAttempts.remove(blockIndex);
					}
					long lastProgress = lastReachProgressTick.computeIfAbsent(blockIndex, ignored -> now);
					if (now - lastProgress >= BUILDER_REACH_NO_PROGRESS_TICKS) {
						int leases = reachLeaseAttempts.merge(blockIndex, 1, Integer::sum);
						if (leases >= MAX_BUILDER_REACH_LEASES) {
							NullCannon.LOG.warn("[NULL Cannon] skipping unreachable block {} at {} after {} builder reach leases; last builder {} at {}, eye-to-hit distance {} blocks",
								blockIndex, pos, leases, builderName, builder.blockPosition(), Math.sqrt(eyeToHitDistanceSqr));
							resolve(builderName, blockIndex, false);
							workDone++;
						} else {
							NullCannon.LOG.warn("[NULL Cannon] reassigning unreachable block {} at {} after {} ticks without approach progress; lease {}/{} was builder {} at {}, eye-to-hit distance {} blocks",
								blockIndex, pos, now - lastProgress, leases, MAX_BUILDER_REACH_LEASES,
								builderName, builder.blockPosition(), Math.sqrt(eyeToHitDistanceSqr));
							releaseReachLease(builderName, blockIndex, now);
							workDone++;
						}
					} else {
						waitingForReach++;
						if (firstReachSample == null) {
							firstReachSample = builderName + " at " + builder.blockPosition() + " to " + pos
								+ " hit " + hitLocation + " (" + Math.sqrt(eyeToHitDistanceSqr) + " blocks)";
						}
						dispatchBuilder(server, builder, builderName, pos, now);
					}
					continue;
				}
				lastReachProgressTick.remove(blockIndex);
				bestReachDistance.remove(blockIndex);
				reachLeaseAttempts.remove(blockIndex);

				workDone++;
				PlacementAttempt placement = placeFromBuilder(builder, support, pos, block, hitLocation, eyeToHitDistanceSqr);
				if (placement.placed) {
					resolve(builderName, blockIndex, true);
					continue;
				}
				int attempts = placementAttempts.merge(blockIndex, 1, Integer::sum);
				long firstAttempt = firstPlacementAttemptTick.computeIfAbsent(blockIndex, ignored -> now);
				if (attempts >= 100 && now - firstAttempt >= BLOCK_RETRY_LIMIT) {
					NullCannon.LOG.warn("[NULL Cannon] skipping unplaceable block {} at {} after {} builder interactions; builder {} at {}, eye-to-hit distance {} (squared {}), support {} face {}, interaction result {}, expected {}, found {}",
						blockIndex, pos, attempts, builderName, builder.blockPosition(), Math.sqrt(placement.eyeToHitDistanceSqr),
						placement.eyeToHitDistanceSqr, placement.supportPos, placement.face, placement.result,
						block.stateText, placement.foundState);
					resolve(builderName, blockIndex, false);
				}
			}

			if (resolved.cardinality() == blocks.size() && assignments.isEmpty()) {
				blocks = List.of();
				resolved = new BitSet();
				assignedBlocks = new BitSet();
				placementAttempts.clear();
				firstPlacementAttemptTick.clear();
				firstUnsupportedAssignmentTick.clear();
				lastReachProgressTick.clear();
				bestReachDistance.clear();
				reachLeaseAttempts.clear();
				assignmentCursor = 0;
				nextBuilderCursor = 0;
			}
			if (resolved.cardinality() < blocks.size()
				&& (assignments.isEmpty() || waitingForSupport > 0 || waitingForLoadedChunks > 0 || waitingForReach > 0)) {
				logStall(server, now, assignments.isEmpty()
					? "no ordinary block candidate found; NULL builders are assigned distinct unloaded/unsupported probe blocks when available"
					: "assigned builders are waiting for target chunks, sturdy support surfaces, or interaction reach");
			}
			return false;
		}

		private int claimNextAssignableBlock(Config.Civilization config) {
			int size = blocks.size();
			int scanLimit = Math.min(size, BLOCK_SCAN_BUDGET_PER_TICK - blockScansThisTick);
			if (scanLimit <= 0) return -1;
			int unsupportedCandidate = -1;
			int unloadedCandidate = -1;
			for (int scanned = 0; scanned < scanLimit; scanned++) {
				int index = (assignmentCursor + scanned) % size;
				blockScansThisTick++;
				scannedSinceStall++;
				if (resolved.get(index) || assignedBlocks.get(index)) continue;
				ResolvedBlock block = blocks.get(index);
				BlockPos pos = origin.offset(block.x, block.y, block.z);
				if (!level.hasChunkAt(pos)) {
					unloadedSinceStall++;
					if (firstUnloadedSample == null) firstUnloadedSample = pos.immutable();
					if (unloadedCandidate < 0) unloadedCandidate = index;
					continue;
				}
				BlockState current = level.getBlockState(pos);
				if (current.equals(block.state)) {
					alreadyPresentSinceStall++;
					resolve(null, index, false);
					continue;
				}
					if (block.state.isAir() || block.state.getBlock().asItem() == Items.AIR) {
					invalidSinceStall++;
					resolve(null, index, false);
					continue;
				}
				if (findSupport(pos) == null) {
					unsupportedSinceStall++;
					if (firstUnsupportedSample == null) firstUnsupportedSample = pos.immutable();
					if (unsupportedCandidate < 0) unsupportedCandidate = index;
					continue;
				}
				return claim(index, size);
			}
			assignmentCursor = (assignmentCursor + scanLimit) % Math.max(1, size);
			if (unsupportedCandidate >= 0) return claim(unsupportedCandidate, size);
			if (unloadedCandidate >= 0) return claim(unloadedCandidate, size);
			return -1;
		}

		private int claim(int index, int size) {
			assignedBlocks.set(index);
			assignmentCursor = (index + 1) % size;
			return index;
		}

		private void releaseUnavailableBuilders(MinecraftServer server) {
			Iterator<Map.Entry<String, Integer>> iterator = assignments.entrySet().iterator();
			while (iterator.hasNext()) {
				Map.Entry<String, Integer> assignment = iterator.next();
				ServerPlayer builder = server.getPlayerList().getPlayerByName(assignment.getKey());
				if (builders.contains(assignment.getKey()) && builder != null && builder.level() == level) continue;
				assignedBlocks.clear(assignment.getValue());
				lastReachProgressTick.remove(assignment.getValue());
				bestReachDistance.remove(assignment.getValue());
				reachLeaseAttempts.remove(assignment.getValue());
				iterator.remove();
			}
		}

		private void releaseReachLease(String builderName, int blockIndex, long now) {
			assignments.remove(builderName);
			assignedBlocks.clear(blockIndex);
			lastReachProgressTick.put(blockIndex, now);
		}

		private void dispatchBuilder(MinecraftServer server, ServerPlayer builder, String builderName, BlockPos pos, long now) {
			long lastDispatch = builderDispatchTicks.getOrDefault(builderName, Long.MIN_VALUE / 2);
			if (dispatchesThisTick >= BUILDER_GOTO_COMMANDS_PER_TICK || now - lastDispatch < BUILDER_GOTO_INTERVAL_TICKS) return;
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
				NullCannon.LOG.warn("[NULL Cannon] could not assign builder {} to distinct work block {} (goto returned {})", builderName, pos, result);
			} else {
				NullCannon.LOG.debug("[NULL Cannon] assigned builder {} to distinct civilization block {}", builderName, pos);
			}
		}

			private boolean hasNearbyHostileMob(ServerPlayer builder) {
				return !builder.level().getEntitiesOfClass(Mob.class, builder.getBoundingBox().inflate(12.0),
					mob -> mob.isAlive() && mob instanceof Enemy && mob.distanceToSqr(builder) <= 144.0).isEmpty();
			}

			private void pauseBuilderForCombat(MinecraftServer server, ServerPlayer builder, String builderName) {
				if (!combatPausedBuilders.add(builderName)) return;
				Map<String, String> vars = new HashMap<>();
				vars.put("name", builderName);
				vars.put("owner", ownerKey);
				vars.put("team", Config.get().team);
				vars.put("dim", level.dimension().identifier().toString());
				CommandRunner.run(server, level, builder.position(), vars, Config.get().commands.stopGoTo);
				NullCannon.LOG.info("[NULL Cannon] paused civilization builder {} for nearby hostile mob combat", builderName);
			}

		private PlacementAttempt placeFromBuilder(ServerPlayer builder, Support support, BlockPos pos, ResolvedBlock block,
				Vec3 hitLocation, double eyeToHitDistanceSqr) {
			ItemStack previous = builder.getMainHandItem().copy();
			ItemStack material = new ItemStack(block.state.getBlock().asItem());
			builder.setItemInHand(InteractionHand.MAIN_HAND, material);
			try {
				BlockHitResult hit = new BlockHitResult(hitLocation, support.face, support.pos, false);
				InteractionResult result = builder.gameMode.useItemOn(builder, level, material, InteractionHand.MAIN_HAND, hit);
				BlockState foundState = level.getBlockState(pos);
				return new PlacementAttempt(!(result instanceof InteractionResult.Fail) && foundState.equals(block.state),
					result.toString(), support.pos.immutable(),
					support.face, eyeToHitDistanceSqr, foundState);
			} finally {
				builder.setItemInHand(InteractionHand.MAIN_HAND, previous);
			}
		}

		private static Vec3 faceCenter(Support support) {
			return Vec3.atCenterOf(support.pos).add(
				support.face.getStepX() * 0.5,
				support.face.getStepY() * 0.5,
				support.face.getStepZ() * 0.5);
		}

		private Support findSupport(BlockPos pos) {
			return findSupport(pos, null);
		}

		private Support findSupport(BlockPos pos, ServerPlayer builder) {
			Support closest = null;
			double closestDistanceSqr = Double.MAX_VALUE;
			for (Direction candidate : Direction.values()) {
				BlockPos adjacent = pos.relative(candidate);
				Direction face = candidate.getOpposite();
				if (level.hasChunkAt(adjacent)
					&& level.getBlockState(adjacent).isFaceSturdy(level, adjacent, face)) {
					Support support = new Support(adjacent, face);
					if (builder == null) return support;
					double distanceSqr = builder.getEyePosition().distanceToSqr(faceCenter(support));
					if (distanceSqr < closestDistanceSqr) {
						closest = support;
						closestDistanceSqr = distanceSqr;
					}
				}
			}
			return closest;
		}

		private void resolve(String builderName, int index, boolean wasPlaced) {
			if (!resolved.get(index)) {
				resolved.set(index);
				if (wasPlaced) placed++;
				else skipped++;
			}
			assignedBlocks.clear(index);
			if (builderName != null) assignments.remove(builderName);
			placementAttempts.remove(index);
			firstPlacementAttemptTick.remove(index);
			firstUnsupportedAssignmentTick.remove(index);
			lastReachProgressTick.remove(index);
			bestReachDistance.remove(index);
			reachLeaseAttempts.remove(index);
		}

		private void logStall(MinecraftServer server, long now, String reason) {
			if (now < nextStallLogTick) return;
			NullCannon.LOG.warn("[NULL Cannon] civilization {} stalled: {}; active distinct builder tasks {}, placed {}, skipped {}; scan since last report: {} examined, {} already exact, {} invalid air targets, {} unloaded chunks (sample {}), {} unsupported targets (sample {}); waiting builder tasks: chunks {}, support {}, interaction reach {} (sample {})",
				manifest.id(), reason, assignments.size(), placed, skipped, scannedSinceStall, alreadyPresentSinceStall,
				invalidSinceStall, unloadedSinceStall, firstUnloadedSample,
				unsupportedSinceStall, firstUnsupportedSample, waitingForLoadedChunks, waitingForSupport, waitingForReach, firstReachSample);
			scannedSinceStall = 0;
			unloadedSinceStall = 0;
			unsupportedSinceStall = 0;
			alreadyPresentSinceStall = 0;
			invalidSinceStall = 0;
			waitingForReach = 0;
			firstUnloadedSample = null;
			firstUnsupportedSample = null;
			firstReachSample = null;
			nextStallLogTick = now + STALL_LOG_INTERVAL_TICKS;
		}

		private void loadNextPackage() throws IOException {
			String packageName = pending.peekFirst();
			if (packageName == null) return;
			CivilizationPackageStore.WorkPackage packageData = CivilizationPackageStore.readPackage(manifest.id(), packageName);
			List<ResolvedBlock> resolvedBlocks = new ArrayList<>(packageData.blocks().size());
			for (CivilizationPackageStore.BlockEntry entry : packageData.blocks()) {
				try {
					BlockStateParser.BlockResult parsed = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, entry.state(), false);
					resolvedBlocks.add(new ResolvedBlock(entry.x(), entry.y(), entry.z(), parsed.blockState(), entry.state()));
				} catch (CommandSyntaxException e) {
					throw new IOException("invalid block state in " + packageName + ": " + entry.state(), e);
				}
			}
				if (!resolvedBlocks.isEmpty()) {
					int minX = resolvedBlocks.stream().mapToInt(ResolvedBlock::x).min().orElse(0);
					int minZ = resolvedBlocks.stream().mapToInt(ResolvedBlock::z).min().orElse(0);
					// Work outward from the command anchor. Sorting whole layers by a
					// package-wide spatial key sent the entire 50-builder roster toward
					// distant edge chunks before the nearby footprint was complete.
					resolvedBlocks.sort(Comparator.comparingLong(CivilizationExecutor::horizontalDistanceSquared)
						.thenComparingInt(ResolvedBlock::y)
						.thenComparingLong(block -> spatialSpreadKey(block, minX, minZ)));
			}
				blocks = List.copyOf(resolvedBlocks);
				packagePrepared = false;
				preparationIndex = 0;
				resolved = new BitSet(blocks.size());
			assignedBlocks = new BitSet(blocks.size());
				assignmentCursor = 0;
				pending.removeFirst();
			}

			private boolean prepareSite(Config.Civilization config) throws IOException {
				if (!sitePrepInitialized) initializeSitePrep(config);
				if (sitePrepComplete) return true;
				int budget = Math.max(1, Math.min(config.maxBlocksPerTick, 32));
				for (int i = 0; i < budget && siteCursorZ <= siteMaxZ; i++) {
					prepareColumn(config, siteCursorX, siteCursorZ);
					siteColumnsScanned++;
					if (++siteCursorX > siteMaxX) {
						siteCursorX = siteMinX;
						siteCursorZ++;
					}
				}
				if (siteCursorZ > siteMaxZ) {
					sitePrepComplete = true;
					logSitePrepSummary();
				}
				return sitePrepComplete;
			}

			private void initializeSitePrep(Config.Civilization config) {
				sitePrepInitialized = true;
				CivilizationPackageStore.Bounds bounds = manifest.bounds();
				if (bounds == null) {
					sitePrepComplete = true;
					NullCannon.LOG.warn("[NULL Cannon] civilization {} has no manifest bounds; regenerate it with the updated converter to enable bounded site preparation", manifest.id());
					return;
				}
				long minX = (long) origin.getX() + bounds.minX() - 2L;
				long maxX = (long) origin.getX() + bounds.maxX() + 2L;
				long minZ = (long) origin.getZ() + bounds.minZ() - 2L;
				long maxZ = (long) origin.getZ() + bounds.maxZ() + 2L;
				long width = maxX - minX + 1L;
				long depth = maxZ - minZ + 1L;
				long floor = (long) origin.getY() + bounds.minY() - 1L;
				if (width < 1 || depth < 1 || width > 4096 || depth > 4096 || width * depth > 4096L
					|| minX < -29_999_984L || maxX > 29_999_984L || minZ < -29_999_984L || maxZ > 29_999_984L
					|| floor < level.getMinY() || floor >= level.getMaxY()) {
					sitePrepComplete = true;
					NullCannon.LOG.warn("[NULL Cannon] civilization {} bounds exceed the bounded site-preparation limit; terrain preparation disabled for safety", manifest.id());
					return;
				}
				siteMinX = (int) minX;
				siteMaxX = (int) maxX;
				siteMinZ = (int) minZ;
				siteMaxZ = (int) maxZ;
				siteCursorX = siteMinX;
				siteCursorZ = siteMinZ;
				siteFloorY = (int) floor;
			}

			private void prepareColumn(Config.Civilization config, int x, int z) throws IOException {
				BlockPos floor = new BlockPos(x, siteFloorY, z);
				if (!level.hasChunkAt(floor)) { terrainSkipped++; return; }
				int slope = Math.min(128, Math.max(1, config.maxSiteSlopeBlocks));
				int depth = Math.min(128, Math.max(0, config.maxFoundationDepth));
				int maxY = Math.min(level.getMaxY() - 1, siteFloorY + slope);
				int minY = Math.max(level.getMinY(), siteFloorY - depth);
				for (int y = maxY; y > siteFloorY; y--) {
					BlockPos pos = new BlockPos(x, y, z);
					BlockState state = level.getBlockState(pos);
					if (state.getFluidState().isEmpty() && isVegetationOrTree(state)) {
						changeTerrain(config, pos, state, Blocks.AIR.defaultBlockState());
					}
				}
				if ("adopt".equals(config.terrainModeDefault)) return;
				int surfaceY = Integer.MIN_VALUE;
				for (int y = maxY; y >= minY; y--) {
					BlockState state = level.getBlockState(new BlockPos(x, y, z));
					if (state.isAir()) continue;
					if (!state.getFluidState().isEmpty() || !isNaturalTerrain(state)) { terrainSkipped++; return; }
					surfaceY = y;
					break;
				}
				if (surfaceY == Integer.MIN_VALUE) { terrainSkipped++; return; }
				if (surfaceY > siteFloorY) {
					for (int y = surfaceY; y > siteFloorY; y--) {
						BlockPos pos = new BlockPos(x, y, z);
						BlockState state = level.getBlockState(pos);
						if (!isNaturalTerrain(state)) { terrainSkipped++; return; }
						changeTerrain(config, pos, state, Blocks.AIR.defaultBlockState());
					}
				} else if (surfaceY < siteFloorY) {
					if (siteFloorY - surfaceY > depth) { terrainSkipped++; return; }
					for (int y = surfaceY + 1; y <= siteFloorY; y++) {
						BlockPos pos = new BlockPos(x, y, z);
						BlockState current = level.getBlockState(pos);
						if (!current.isAir() && (!current.canBeReplaced() || !current.getFluidState().isEmpty())) { terrainSkipped++; return; }
						changeTerrain(config, pos, current, Blocks.DIRT.defaultBlockState());
					}
				}
			}

			private void changeTerrain(Config.Civilization config, BlockPos pos, BlockState original, BlockState replacement) throws IOException {
				if (original.equals(replacement)) return;
				if (terrainChanged >= config.maxTerrainChangePerWorkPackage || terrainChanged >= config.maxTotalTerrainChange) {
					throw new IOException("configured terrain change limit reached");
				}
				if (config.rollbackEnabled && !terrainOriginals.containsKey(pos)) {
					if (terrainOriginals.size() >= config.rollbackMaxBlocks) throw new IOException("configured terrain rollback limit reached");
					terrainOriginals.put(pos.immutable(), original);
				}
				level.setBlock(pos, replacement, 3);
				terrainChanged++;
			}

			private static boolean isVegetationOrTree(BlockState state) {
				return state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)
					|| state.is(BlockTags.SAPLINGS) || state.is(BlockTags.FLOWERS)
					|| state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS)
					|| state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.DEAD_BUSH);
			}

			private static boolean isNaturalTerrain(BlockState state) {
				return state.is(BlockTags.DIRT) || state.is(BlockTags.BASE_STONE_OVERWORLD)
					|| state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY);
			}

			private void rollbackTerrain() {
				if (terrainOriginals.isEmpty()) return;
				List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(terrainOriginals.entrySet());
				for (int i = entries.size() - 1; i >= 0; i--) {
					Map.Entry<BlockPos, BlockState> entry = entries.get(i);
					BlockPos pos = entry.getKey();
					if (!level.hasChunkAt(pos)) continue;
					BlockState original = entry.getValue();
					BlockState expected = original.isAir() ? Blocks.DIRT.defaultBlockState() : Blocks.AIR.defaultBlockState();
					if (level.getBlockState(pos).equals(expected)) level.setBlock(pos, original, 3);
				}
				terrainOriginals.clear();
			}

			private void logSitePrepSummary() {
				if (siteColumnsScanned > 0 || terrainChanged > 0) {
					NullCannon.LOG.info("[NULL Cannon] civilization {} bounded site preparation: {} column(s) scanned, {} terrain block change(s), {} column(s) skipped",
						manifest.id(), siteColumnsScanned, terrainChanged, terrainSkipped);
				}
			}

			private static long spatialSpreadKey(ResolvedBlock block, int minX, int minZ) {
			long morton = 0L;
			int localX = block.x - minX;
			int localZ = block.z - minZ;
			for (int bit = 0; bit < 31; bit++) {
				morton |= ((long) (localX >>> bit) & 1L) << (bit * 2 + 1);
				morton |= ((long) (localZ >>> bit) & 1L) << (bit * 2);
			}
			return Long.reverse(morton);
		}
	}

	private static long horizontalDistanceSquared(ResolvedBlock block) {
		long x = block.x;
		long z = block.z;
		return x * x + z * z;
	}

	private record PlacementAttempt(boolean placed, String result, BlockPos supportPos, Direction face,
		double eyeToHitDistanceSqr, BlockState foundState) {
	}

	private record ResolvedBlock(int x, int y, int z, BlockState state, String stateText) {
	}

	private record Support(BlockPos pos, Direction face) {
	}

	private static final class UnsafeSiteException extends IOException {
		private static final long serialVersionUID = 1L;

		private UnsafeSiteException(String message) { super(message); }
	}
}
