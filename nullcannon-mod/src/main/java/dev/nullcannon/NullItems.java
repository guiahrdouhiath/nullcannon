package dev.nullcannon;

import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** The two vanilla items the cannon uses: the one-shot fishing rod and the control totem. */
public final class NullItems {
	public static final String KIND_ROD = "rod";
	public static final String KIND_TOTEM = "totem";
	public static final String ROOT = "nullcannon";
	public static final String KEY_KIND = "kind";
	public static final String KEY_OWNER = "owner";
	public static final String KEY_SESSION = "session";

	private NullItems() {
	}

	/** Fishing rod with 1/64 durability left (damage = 63) and a unique mark in minecraft:custom_data. */
	public static ItemStack createRod(UUID owner, UUID sessionId) {
		ItemStack stack = new ItemStack(Items.FISHING_ROD);
		stack.set(DataComponents.DAMAGE, 63);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("NULL Orbital Rod").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
		stack.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Cast it, then reel it in (or let it land).").withStyle(ChatFormatting.GRAY),
			Component.literal("One orbital drop. It breaks after use.").withStyle(ChatFormatting.DARK_GRAY)
		)));
		mark(stack, KIND_ROD, owner, sessionId);
		return stack;
	}

	/** Control totem: losing or dropping it does not affect the session; activation triggers cleanup. */
	public static ItemStack createTotem(UUID owner, UUID sessionId) {
		ItemStack stack = new ItemStack(Items.TOTEM_OF_UNDYING);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("NULL Control Totem").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
		stack.set(DataComponents.LORE, new ItemLore(List.of(
			Component.literal("Dropping or losing it does not end the session.").withStyle(ChatFormatting.GRAY),
			Component.literal("Its activation triggers NULL army cleanup.").withStyle(ChatFormatting.DARK_GRAY)
		)));
		mark(stack, KIND_TOTEM, owner, sessionId);
		return stack;
	}

	private static void mark(ItemStack stack, String kind, UUID owner, UUID sessionId) {
		CompoundTag tag = new CompoundTag();
		tag.putString(KEY_KIND, kind);
		tag.putString(KEY_OWNER, owner.toString());
		tag.putString(KEY_SESSION, sessionId.toString());
		CompoundTag root = new CompoundTag();
		root.put(ROOT, tag);
		stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
	}

	public static boolean matchesSession(ItemStack stack, String kind, UUID sessionId) {
		if (stack == null || stack.isEmpty() || sessionId == null) return false;
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null) return false;
		CompoundTag root = data.copyTag();
		if (!root.contains(ROOT)) return false;
		CompoundTag tag = root.getCompoundOrEmpty(ROOT);
		return kind.equals(tag.getStringOr(KEY_KIND, ""))
			&& sessionId.toString().equals(tag.getStringOr(KEY_SESSION, ""));
	}

	public static UUID sessionId(ItemStack stack, String kind) {
		if (stack == null || stack.isEmpty()) return null;
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null) return null;
		CompoundTag root = data.copyTag();
		if (!root.contains(ROOT)) return null;
		CompoundTag tag = root.getCompoundOrEmpty(ROOT);
		if (!kind.equals(tag.getStringOr(KEY_KIND, ""))) return null;
		try {
			return UUID.fromString(tag.getStringOr(KEY_SESSION, ""));
		} catch (IllegalArgumentException ignored) {
			return null;
		}
	}

	public static boolean matches(ItemStack stack, String kind, UUID owner) {
		if (stack == null || stack.isEmpty() || owner == null) {
			return false;
		}
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null) {
			return false;
		}
		CompoundTag root = data.copyTag();
		if (!root.contains(ROOT)) {
			return false;
		}
		CompoundTag tag = root.getCompoundOrEmpty(ROOT);
		return kind.equals(tag.getStringOr(KEY_KIND, "")) && owner.toString().equals(tag.getStringOr(KEY_OWNER, ""));
	}
}
