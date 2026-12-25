package dev.nullcannon;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

/** Name-to-block resolution and inventory helpers for personal mining orders. */
final class MiningCatalog {
	private MiningCatalog() {}

	static MineSpec resolveMineSpec(String rawName) {
		String requestedName = rawName.strip().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "_").replace('ё', 'е');
		if (requestedName.startsWith("minecraft:")) requestedName = requestedName.substring("minecraft:".length());
		boolean cobblestoneBlockOnly = Set.of("булыжник", "булыжники", "cobblestone").contains(requestedName);
		boolean allLogs = Set.of("дерево", "деревья", "древесина", "бревно", "бревна", "брёвно", "брёвна", "брёвна_дерева",
			"бревна_дерева", "ствол", "стволы", "log", "logs", "wood", "tree", "trees", "all_logs", "all_wood", "wood_logs").contains(requestedName);
		String name = allLogs ? "oak_log" : switch (requestedName) {
			case "земля", "землю", "грунт", "почва", "почву" -> "dirt";
			case "песок" -> "sand";
			case "гравий" -> "gravel";
			case "камень", "камни", "булыжник", "булыжники", "stone" -> "cobblestone";
			case "железо", "железная_руда", "железную_руду" -> "raw_iron";
			case "медь", "медная_руда", "медную_руду" -> "raw_copper";
			case "золото", "золотая_руда", "золотую_руду" -> "raw_gold";
			case "алмаз", "алмазы", "алмазную_руду" -> "diamond";
			case "уголь", "угольная_руда", "угольную_руду" -> "coal";
			case "редстоун", "редстоуновую_руду" -> "redstone";
			case "лазурит" -> "lapis_lazuli";
			case "изумруд", "изумрудную_руду" -> "emerald";
			case "колотый_глубинный_сланец", "колотого_глубинного_сланца", "cobbled_deepslate" -> "cobbled_deepslate";
			case "дуб", "дубовое_бревно", "дубовые_брёвна", "дубовые_бревна", "oak", "oak_log", "oak_logs", "oak_wood" -> "oak_log";
			case "ель", "еловое_бревно", "еловые_брёвна", "еловые_бревна", "spruce", "spruce_log", "spruce_logs", "spruce_wood" -> "spruce_log";
			case "берёза", "береза", "берёзовое_бревно", "березовое_бревно", "берёзовые_брёвна", "березовые_бревна", "birch", "birch_log", "birch_logs", "birch_wood" -> "birch_log";
			case "тропическое_дерево", "джунгли", "джунглевое_бревно", "jungle", "jungle_log", "jungle_logs", "jungle_wood" -> "jungle_log";
			case "акация", "акациевое_бревно", "acacia", "acacia_log", "acacia_logs", "acacia_wood" -> "acacia_log";
			case "тёмный_дуб", "темный_дуб", "бревно_тёмного_дуба", "бревно_темного_дуба", "dark_oak", "dark_oak_log", "dark_oak_logs", "dark_oak_wood" -> "dark_oak_log";
			case "мангр", "мангровое_дерево", "мангровое_бревно", "mangrove", "mangrove_log", "mangrove_logs", "mangrove_wood" -> "mangrove_log";
			case "вишня", "вишнёвое_дерево", "вишневое_дерево", "вишнёвое_бревно", "вишневое_бревно", "cherry", "cherry_log", "cherry_logs", "cherry_wood" -> "cherry_log";
			case "бледный_дуб", "pale_oak", "pale_oak_log", "pale_oak_logs", "pale_oak_wood" -> "pale_oak_log";
			case "багровое_дерево", "багровый_стебель", "crimson", "crimson_stem", "crimson_stems", "crimson_hyphae" -> "crimson_stem";
			case "искажённое_дерево", "искаженное_дерево", "искажённый_стебель", "искаженный_стебель", "warped", "warped_stem", "warped_stems", "warped_hyphae" -> "warped_stem";
			case "iron_ore", "deepslate_iron_ore" -> "raw_iron";
			case "copper_ore", "deepslate_copper_ore" -> "raw_copper";
			case "gold_ore", "deepslate_gold_ore" -> "raw_gold";
			case "nether_gold_ore" -> "gold_nugget";
			case "diamond_ore", "deepslate_diamond_ore" -> "diamond";
			case "coal_ore", "deepslate_coal_ore" -> "coal";
			case "emerald_ore", "deepslate_emerald_ore" -> "emerald";
			case "lapis_ore", "deepslate_lapis_ore" -> "lapis_lazuli";
			case "redstone_ore", "deepslate_redstone_ore" -> "redstone";
			case "grass_block" -> "dirt";
			default -> requestedName;
		};
		Identifier itemId;
		try {
			itemId = Identifier.parse("minecraft:" + name);
		} catch (RuntimeException e) {
			return null;
		}
		Item item = BuiltInRegistries.ITEM.getOptional(itemId).orElse(null);
		if (item == null || item == BuiltInRegistries.ITEM.getValue(Identifier.parse("minecraft:air"))) return null;
		List<String> blockIds = allLogs ? allLogBlockIds() : woodBlockIds(name);
		if (blockIds == null) {
			blockIds = switch (name) {
				case "cobblestone" -> cobblestoneBlockOnly ? List.of("cobblestone") : List.of("stone", "cobblestone");
				case "raw_iron" -> List.of("iron_ore", "deepslate_iron_ore");
				case "raw_copper" -> List.of("copper_ore", "deepslate_copper_ore");
				case "raw_gold" -> List.of("gold_ore", "deepslate_gold_ore");
				case "gold_nugget" -> List.of("nether_gold_ore");
				case "diamond" -> List.of("diamond_ore", "deepslate_diamond_ore");
				case "coal" -> List.of("coal_ore", "deepslate_coal_ore");
				case "emerald" -> List.of("emerald_ore", "deepslate_emerald_ore");
				case "lapis_lazuli" -> List.of("lapis_ore", "deepslate_lapis_ore");
				case "redstone" -> List.of("redstone_ore", "deepslate_redstone_ore");
				case "dirt" -> List.of("dirt", "grass_block");
				case "sand" -> List.of("sand");
				default -> List.of(name);
			};
		}
		Set<Block> blocks = new HashSet<>();
		Block air = BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:air"));
		for (String blockId : blockIds) {
			Block block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse("minecraft:" + blockId)).orElse(air);
			if (block != air) blocks.add(block);
		}
		if (blocks.isEmpty()) return null;
		Set<Item> items = new HashSet<>();
		if (allLogs || isWoodSpec(name)) {
			for (Block block : blocks) {
				Item blockItem = block.asItem();
				if (blockItem != Items.AIR) items.add(blockItem);
			}
		} else {
			items.add(item);
		}
		return new MineSpec(items, blocks, allLogs ? "logs" : name);
	}

	static List<String> allLogBlockIds() {
		return List.of(
			"oak_log", "stripped_oak_log", "oak_wood", "stripped_oak_wood",
			"spruce_log", "stripped_spruce_log", "spruce_wood", "stripped_spruce_wood",
			"birch_log", "stripped_birch_log", "birch_wood", "stripped_birch_wood",
			"jungle_log", "stripped_jungle_log", "jungle_wood", "stripped_jungle_wood",
			"acacia_log", "stripped_acacia_log", "acacia_wood", "stripped_acacia_wood",
			"dark_oak_log", "stripped_dark_oak_log", "dark_oak_wood", "stripped_dark_oak_wood",
			"mangrove_log", "stripped_mangrove_log", "mangrove_wood", "stripped_mangrove_wood",
			"cherry_log", "stripped_cherry_log", "cherry_wood", "stripped_cherry_wood",
			"pale_oak_log", "stripped_pale_oak_log", "pale_oak_wood", "stripped_pale_oak_wood",
			"crimson_stem", "stripped_crimson_stem", "crimson_hyphae", "stripped_crimson_hyphae",
			"warped_stem", "stripped_warped_stem", "warped_hyphae", "stripped_warped_hyphae",
			"bamboo_block", "stripped_bamboo_block");
	}

	static List<String> woodBlockIds(String name) {
		String suffix;
		if (name.endsWith("_log")) {
			suffix = name.substring(0, name.length() - 4);
		} else if (name.equals("crimson_stem") || name.equals("warped_stem")) {
			String base = name.substring(0, name.length() - 5);
			return List.of(name, "stripped_" + name, base + "_hyphae", "stripped_" + base + "_hyphae");
		} else {
			return null;
		}
		return List.of(suffix + "_log", "stripped_" + suffix + "_log", suffix + "_wood", "stripped_" + suffix + "_wood");
	}

	static boolean isWoodSpec(String name) {
		return name.endsWith("_log") || name.equals("crimson_stem") || name.equals("warped_stem");
	}

	static MiningTool findMiningTool(ServerPlayer soldier, MineSpec spec) {
		List<String> toolSuffixes = new ArrayList<>();
		for (Block block : spec.blocks) {
			var state = block.defaultBlockState();
			if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) toolSuffixes.add("_pickaxe");
			else if (state.is(BlockTags.MINEABLE_WITH_SHOVEL)) toolSuffixes.add("_shovel");
			else if (state.is(BlockTags.MINEABLE_WITH_AXE)) toolSuffixes.add("_axe");
			else if (state.is(BlockTags.MINEABLE_WITH_HOE)) toolSuffixes.add("_hoe");
		}
		if (toolSuffixes.isEmpty()) toolSuffixes.addAll(List.of("_pickaxe", "_shovel", "_axe", "_hoe"));
		Inventory inventory = soldier.getInventory();
		for (String suffix : toolSuffixes) {
			for (int slot = 0; slot < Math.min(4, inventory.getContainerSize()); slot++) {
				ItemStack stack = inventory.getItem(slot);
				if (stack.isEmpty()) continue;
				Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
				if (id != null && id.getPath().endsWith(suffix)) return new MiningTool(slot, stack.getItem());
			}
		}
		return null;
	}

	static int countItems(ServerPlayer player, Set<Item> items) {
		Inventory inventory = player.getInventory();
		int total = 0;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (!stack.isEmpty() && items.contains(stack.getItem())) total += stack.getCount();
		}
		return total;
	}
}
