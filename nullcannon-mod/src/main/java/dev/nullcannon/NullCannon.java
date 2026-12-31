package dev.nullcannon;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * NULL Cannon: a server-side orbital ender-pearl cannon that turns every landing pearl into a VexBot NULL soldier.
 * Works for Java and Bedrock (Geyser) players alike, because it only uses vanilla items, sounds and particles.
 */
public final class NullCannon implements ModInitializer {
	public static final String MOD_ID = "nullcannon";
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
			ServerTickEvents.END_SERVER_TICK.register(server -> {
				CannonManager.scanTotemHolders(server);
				CannonManager.tick(server);
				CivilizationExecutor.tick(server);
				ArchitectController.tick(server);
				CannonManager.refreshServerListStatus(server);
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer player && player.level() instanceof ServerLevel level) {
				CannonManager.onDeath(player, level.getServer());
			}
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, amount, protectedAmount, blocked) ->
			CannonManager.onDamage(entity, source));
		// Fallback only: the raw chat packet is handled by dev.nullcannon.mixin.ServerGamePacketListenerImplMixin,
		// which works even when chat decorators or other chat mods block CHAT_MESSAGE. CommanderChat de-duplicates.
		ServerMessageEvents.CHAT_MESSAGE.register((message, sender, type) ->
			CommanderChat.onBroadcastChat(sender, message.signedContent()));
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Config.load();
			CivilizationPackageStore.reload();
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> CannonManager.shutdown());
		LOG.info("[NULL Cannon] loaded (server side only)");
	}

	private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("nullsay")
			.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
			.then(Commands.argument("bot", StringArgumentType.word())
				.then(Commands.argument("request", StringArgumentType.greedyString())
					.executes(ctx -> CannonManager.handleNullSay(ctx.getSource(),
						StringArgumentType.getString(ctx, "bot"), StringArgumentType.getString(ctx, "request"))))));
				dispatcher.register(Commands.literal(MOD_ID)
					.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
					.executes(ctx -> give(ctx.getSource(), false, false, false))
						.then(Commands.literal("give")
							.executes(ctx -> give(ctx.getSource(), false, false, false))
							.then(Commands.literal("notview").executes(ctx -> give(ctx.getSource(), false, true, false)))
							.then(Commands.literal("super").executes(ctx -> give(ctx.getSource(), false, false, true)))
							.then(Commands.literal("civilization").executes(ctx -> give(ctx.getSource(), false, false, false, true))))
					.then(Commands.literal("civilization")
						.then(Commands.literal("list").executes(ctx -> listCivilizations(ctx.getSource())))
						.then(Commands.literal("build")
							.then(Commands.argument("id", StringArgumentType.word())
								.executes(ctx -> buildCivilization(ctx.getSource(), StringArgumentType.getString(ctx, "id"))))))
					.then(Commands.literal("test").executes(ctx -> give(ctx.getSource(), true)))
			.then(Commands.literal("stop").executes(ctx -> stop(ctx.getSource())))
			.then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
			.then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource()))));
	}

	// ------------------------------------------------------------------ commands

		private static int give(CommandSourceStack source, boolean test) {
			return give(source, test, false, false);
		}

		private static int give(CommandSourceStack source, boolean test, boolean notView) {
			return give(source, test, notView, false);
		}

		private static int give(CommandSourceStack source, boolean test, boolean notView, boolean superMode) {
			return give(source, test, notView, superMode, false);
		}

		private static int give(CommandSourceStack source, boolean test, boolean notView, boolean superMode, boolean civilizationMode) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only a player can receive the NULL rod and totem."));
			return 0;
		}
		MinecraftServer server = source.getServer();
		CannonSession running = CannonManager.get(player.getUUID());
		if (running != null && running.phase() != CannonSession.Phase.DONE) {
			source.sendFailure(Component.literal("You already have a cannon session running (" + running.phase() + "). Use /" + MOD_ID + " stop first."));
			return 0;
		}
		UUID owner = player.getUUID();
		Inventory inv = player.getInventory();
		int removed = 0;
		for (int i = inv.getContainerSize() - 1; i >= 0; i--) {
			ItemStack stack = inv.getItem(i);
			if (NullItems.matches(stack, NullItems.KIND_ROD, owner) || NullItems.matches(stack, NullItems.KIND_TOTEM, owner)) {
				removed += stack.getCount();
				inv.removeItem(i, stack.getCount());
			}
		}
		int free = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			if (inv.getItem(i).isEmpty()) {
				free++;
			}
		}
		if (free < 2) {
			source.sendFailure(Component.literal("Free at least 2 inventory slots to receive the rod and the totem."));
			return 0;
		}
		CannonSession session = new CannonSession(owner, player.getName().getString(), test, notView, superMode, civilizationMode, server.getTickCount());
		inv.add(NullItems.createRod(owner, session.sessionId()));
		inv.add(NullItems.createTotem(owner, session.sessionId()));
		CannonManager.put(session);
		LOG.info("[NULL Cannon] {} received the rod and totem (test={}, replaced {} old items)", session.ownerName(), test, removed);
		Config cfg = Config.get();
			int n = test ? cfg.testPearlCount : (civilizationMode ? cfg.civilizationPearlCount : (superMode ? cfg.superPearlCount : cfg.pearlCount));
			String modeNotice = civilizationMode
				? " Civilization NULL: 50 autonomous soldiers with the full Super NULL kit will build a settlement; only the leader's control totem ends the session."
				: superMode
				? " Super NULL: 8 surface, 7 artillery and 8 flying soldiers, plus Commander and Colonel."
				: notView
				? " Invisible NULL mode: soldiers stay unarmored and invisible until 'нулл заряжай'."
				: "";
			player.sendSystemMessage(Component.literal("[NULL Cannon] ").withStyle(ChatFormatting.DARK_PURPLE)
				.append(Component.literal("Rod and control totem received. Cast and reel the rod to fire " + n + (n == 1 ? " pearl" : " pearls") + "." + modeNotice).withStyle(ChatFormatting.LIGHT_PURPLE)));
		return 1;
	}

	private static int stop(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only a player can stop a session."));
			return 0;
		}
		CannonSession session = CannonManager.get(player.getUUID());
		if (session == null) {
			source.sendFailure(Component.literal("You have no cannon session."));
			return 0;
		}
		session.finish(source.getServer(), "operator stopped the session", source.getServer().getTickCount());
		source.sendSuccess(() -> Component.literal("Session stopped."), false);
		return 1;
	}

	private static int status(CommandSourceStack source) {
		if (CannonManager.size() == 0) {
			source.sendSuccess(() -> Component.literal("[NULL Cannon] No sessions running."), false);
			return 0;
		}
		for (CannonSession s : CannonManager.all()) {
			String line = s.ownerName() + ": " + s.phase() + ", soldiers " + s.soldierCount() + (s.isTest() ? ", test" : "");
			source.sendSuccess(() -> Component.literal("[NULL Cannon] " + line), false);
		}
		return CannonManager.size();
	}

	private static int reload(CommandSourceStack source) {
		Config.load();
		CivilizationPackageStore.reload();
		source.sendSuccess(() -> Component.literal("[NULL Cannon] Config and civilization manifests reloaded."), false);
		return 1;
	}

	private static int listCivilizations(CommandSourceStack source) {
		List<CivilizationPackageStore.Manifest> manifests = CivilizationPackageStore.civilizationManifests();
		if (manifests.isEmpty()) {
			source.sendSuccess(() -> Component.literal("[NULL Cannon] No validated civilization manifests loaded."), false);
			return 0;
		}
		for (CivilizationPackageStore.Manifest manifest : manifests) {
			source.sendSuccess(() -> Component.literal("[NULL Cannon] " + manifest.id() + " — " + manifest.packages().size() + " packages, " + manifest.totalNonAirBlocks() + " blocks"), false);
		}
		return manifests.size();
	}

	private static int buildCivilization(CommandSourceStack source, String id) {
		ServerPlayer player = source.getPlayer();
		if (player == null || !(player.level() instanceof ServerLevel level)) {
			source.sendFailure(Component.literal("Only an online player can start a civilization build."));
			return 0;
		}
		if (CivilizationPackageStore.civilizationManifest(id) == null) {
			source.sendFailure(Component.literal("Unknown or invalid civilization manifest: " + id));
			return 0;
		}
		boolean started = CivilizationExecutor.start(player.getUUID().toString(), level, player.blockPosition(), id);
		if (!started) {
			source.sendFailure(Component.literal("A NULL builder assignment is required. Start construction from an active civilization session with the leader chat order."));
			return 0;
		}
		source.sendSuccess(() -> Component.literal("[NULL Cannon] Executor started for " + id + " at your position. Default terrain protection is active."), true);
		return 1;
	}
}
