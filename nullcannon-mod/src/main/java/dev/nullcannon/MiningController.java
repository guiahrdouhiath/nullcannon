package dev.nullcannon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Pure mining predicates; TeamMine reflection and task ownership remain in CannonSession. */
final class MiningController {
	private MiningController() {
	}

	static boolean isSupportedLog(ServerLevel level, BlockPos pos) {
		BlockPos below = pos.below();
		if (!level.hasChunkAt(below)) return false;
		var belowState = level.getBlockState(below);
		if (belowState.isAir()) return false;
		var belowId = BuiltInRegistries.BLOCK.getKey(belowState.getBlock());
		if (belowId != null && (belowId.getPath().endsWith("_log") || belowId.getPath().endsWith("_wood")
			|| belowId.getPath().endsWith("_stem") || belowId.getPath().endsWith("_hyphae"))) return true;
		return belowState.isSolid() || belowState.isFaceSturdy(level, below, Direction.UP);
	}

	static boolean toolBroke(ServerPlayer soldier, PersonalTask task) {
		if (task.mineToolSlot < 0 || task.mineToolSlot >= soldier.getInventory().getContainerSize()) return true;
		ItemStack stack = soldier.getInventory().getItem(task.mineToolSlot);
		return stack.isEmpty() || stack.getItem() != task.mineToolItem;
	}
}
