package dev.nullcannon.mixin;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Counts VexBot fake players in the server-list ping.
 *
 * Vanilla builds the cached ServerStatus from PlayerList.getPlayers(), but
 * VexBot keeps its bots out of that list, so external tools that read the
 * status ping (Geyser, MCXboxBroadcast and similar server-list bridges)
 * never see NULL bots as online players. Rebuild the Players entry from
 * every ServerPlayer currently on the server, bots included, at the moment
 * vanilla builds its status.
 */
@Mixin(MinecraftServer.class)
public abstract class ServerStatusPlayersMixin {

	@Inject(method = "buildPlayerStatus", at = @At("RETURN"), cancellable = true)
	private void nullcannon$includeBotsInStatus(CallbackInfoReturnable<ServerStatus.Players> cir) {
		MinecraftServer server = (MinecraftServer) (Object) this;
		List<ServerPlayer> players = server.getPlayerList().getPlayers();
		if (players.isEmpty()) return;
		List<NameAndId> sample = new ArrayList<>(Math.min(12, players.size()));
		for (ServerPlayer player : players) {
			if (sample.size() >= 12) break;
			sample.add(new NameAndId(player.getUUID(), player.getName().getString()));
		}
		cir.setReturnValue(new ServerStatus.Players(server.getMaxPlayers(), players.size(), sample));
	}
}
