package dev.nullcannon;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** Package-private runtime data structures owned and mutated by {@link CannonSession}. */


final class PortalBatch {
	final UUID targetUuid;
	final String targetName;
	final int total;
	final Set<BlockPos> targetSites = new HashSet<>();
	int finished;
	int succeeded;

	PortalBatch(UUID targetUuid, String targetName, int total) {
		this.targetUuid = targetUuid;
		this.targetName = targetName;
		this.total = total;
	}
}

final class PortalOrder {
	final Bot bot;
	final PortalBatch batch;
	final int index;
	/** True for portal recall: exit end must land right at the target player. */
	final boolean exactAtTarget;
	int siteAttempts;
	int noSiteCandidates;
	int outsideRangeCandidates;
	int tooCloseCandidates;

	PortalOrder(Bot bot, PortalBatch batch, int index) {
		this(bot, batch, index, false);
	}

	PortalOrder(Bot bot, PortalBatch batch, int index, boolean exactAtTarget) {
		this.bot = bot;
		this.batch = batch;
		this.index = index;
		this.exactAtTarget = exactAtTarget;
	}

	Bot bot() { return bot; }
	PortalBatch batch() { return batch; }
	int index() { return index; }
}

final class PortalTransit {
	final Bot bot;
	final PortalOrder order;
	final ResourceKey<Level> sourceDimension;
	final ResourceKey<Level> targetDimension;
	final BlockPos destination;
	final BlockPos sourceAnchor;
	final Direction approachDirection;
	final Vec3 routeTarget;
	final long deadline;
	final Vec3 initialPosition;
	double lastProgressRouteDistance;
	long lastProgressTick;
	int blocksBroken;
	int blocksPlaced;
	/** Consecutive ticks the bot has been under immediate combat pressure. */
	int combatPressureTicks;
	/** True once the bot has spent at least one tick inside the portal cell. */
	boolean portalContactStarted;
	/** True when this transit reuses another bot's already-open portal pair. */
	boolean sharedPortal;
	/** Anchor of the shared source end when {@link #sharedPortal} is set. */
	BlockPos sharedSourceAnchor;
	/** Movement direction of the shared source end when {@link #sharedPortal} is set. */
	Direction sharedApproachDirection;
	/** Last tick the own-portal integrity check ran (progress resets must not starve it). */
	long lastBrokenCheckTick;

	PortalTransit(Bot bot, PortalOrder order, ResourceKey<Level> sourceDimension,
		ResourceKey<Level> targetDimension, BlockPos destination, BlockPos sourceAnchor,
		Direction approachDirection, Vec3 routeTarget, long deadline,
		Vec3 initialPosition, long now) {
		this.bot = bot;
		this.order = order;
		this.sourceDimension = sourceDimension;
		this.targetDimension = targetDimension;
		this.destination = destination;
		this.sourceAnchor = sourceAnchor;
		this.approachDirection = approachDirection;
		this.routeTarget = routeTarget;
		this.deadline = deadline;
		this.initialPosition = initialPosition;
		this.lastProgressRouteDistance = initialPosition.distanceTo(routeTarget);
		this.lastProgressTick = now;
		this.lastBrokenCheckTick = now;
	}

	Bot bot() { return bot; }
	PortalOrder order() { return order; }
	ResourceKey<Level> sourceDimension() { return sourceDimension; }
	ResourceKey<Level> targetDimension() { return targetDimension; }
	BlockPos destination() { return destination; }
	long deadline() { return deadline; }
}

final class Pearl {
	final Entity entity;
	final ServerLevel level;
	Vec3 last;
	int age;

	Pearl(Entity entity, ServerLevel level, Vec3 last) {
		this.entity = entity;
		this.level = level;
		this.last = last;
	}
}

final class Landing {
	final ServerLevel level;
	final Vec3 pos;

	Landing(ServerLevel level, Vec3 pos) {
		this.level = level;
		this.pos = pos;
	}

	ServerLevel level() { return level; }
	Vec3 pos() { return pos; }
}

final class DeathLootRecord {
	final UUID playerUuid;
	final String playerName;
	final ResourceKey<Level> dimension;
	final Vec3 deathPosition;
	final long deathTick;
	final List<ItemEntity> drops;

	DeathLootRecord(UUID playerUuid, String playerName, ResourceKey<Level> dimension, Vec3 deathPosition, long deathTick, List<ItemEntity> drops) {
		this.playerUuid = playerUuid;
		this.playerName = playerName;
		this.dimension = dimension;
		this.deathPosition = deathPosition;
		this.deathTick = deathTick;
		this.drops = drops;
	}
}
enum BotRole {
		COMMANDER, COLONEL, SOLDIER
	}
enum SuperDivision {
		NONE, SURFACE, ARTILLERY, FLYER
	}
enum PersonalOrder {
	KILL, FIND, FOLLOW, MINE
}

record MineBlockKey(ResourceKey<Level> dimension, long pos) {
}

final class MineSpec {
	final Set<Item> items;
	final Set<Block> blocks;
	final String displayName;

	MineSpec(Set<Item> items, Set<Block> blocks, String displayName) {
		this.items = items;
		this.blocks = blocks;
		this.displayName = displayName;
	}

	Set<Item> items() { return items; }
	Set<Block> blocks() { return blocks; }
	String displayName() { return displayName; }
}

record MiningTool(int slot, Item item) {
}


final class PersonalTask {
	final PersonalOrder order;
	final UUID targetUuid;
	final String targetName;
	MineSpec mineSpec;
	String mineTeam;
	boolean mineUntilToolBreak;
	/** Boat preparation: per-bot completion notices would spam the commander, so they are silenced. */
	boolean suppressCompletionNotice;
	int mineToolSlot = -1;
	Item mineToolItem;
	long nextUpdateTick;
	int targetItemCount;
	int scanMinX;
	int scanMinY;
	int scanMinZ;
	int scanMaxY;
	int scanWidth;
	int scanDepth;
	int scanHeight;
	int scanVolume;
	int scanCursor;
	int scanPasses;
	boolean scanInitialized;
	/** Globally nearest matching block found by the current mining scan pass. */
	BlockPos scanBestBlock;
	double scanBestDistanceSq = Double.MAX_VALUE;
	final Set<Long> attemptedBlocks = new HashSet<>();
	BlockPos currentBlock;
	ResourceKey<Level> currentBlockDimension;
	long currentBlockStartedAt;

	PersonalTask(PersonalOrder order, UUID targetUuid, String targetName) {
		this.order = order;
		this.targetUuid = targetUuid;
		this.targetName = targetName;
	}
}

final class Bot {
	final String name;
	final BotRole role;
	final SuperDivision superDivision;
	UUID uuid;
	boolean joined;
	boolean equipped;
	boolean failed;
	long joinDeadline;
	long equipAt;
	PersonalTask personalTask;
	boolean returnToMainTeamPending;
	long teamRestoreRetryAt;
	String returnTeamNotice;
	/** Boat prep rescue: tick this sailor was first seen swimming without a boat. */
	long boatWaterStuckSince;
	/** Boat prep rescue: last tick a goto-to-shore was sent for this sailor. */
	long boatShoreGotoAt;
	/** Boat prep rescue: dry shore point this sailor is heading to. */
	Vec3 boatShoreTarget;
	boolean foodForaging;
	long foodForageNextAt;
	/** Auto-retreat (idea): bot broke off combat at low health and falls back to the commander. */
	boolean autoRetreating;
	/** Tick the current auto-retreat episode started (for timeout/logging). */
	long autoRetreatStartedAt;
	/** Bridge assist (idea): blocks this bot has placed while bridging this session. */
	int bridgeBlocksPlaced;
	/** Bridge assist: next tick this bot may place another bridge block. */
	long bridgeNextTick;
	final List<ItemStack> deliveryCargo = new ArrayList<>();
	String deliverySource;
	long deliveryNextTick;
	long deliveryRetryAfter;
	long deliveryLastCommandTick = Long.MIN_VALUE;
	Vec3 deliveryLastLeaderPosition;
		Vec3 idleWanderTarget;
		Vec3 idleWanderLastPosition;
		Vec3 idleWanderPreviousTarget;
		Vec3 idleWanderDirection;
		boolean idleCombatYield;
		boolean hostileMobNearby;
		boolean emergencyCombat;
		long hostileMobScanAt;
	long idleWanderNextCheckTick;
	int idleWanderNoProgressTicks;

	Bot(String name, BotRole role, SuperDivision superDivision, long joinDeadline) {
		this.name = name;
		this.role = role;
		this.superDivision = superDivision;
		this.joinDeadline = joinDeadline;
	}
}
