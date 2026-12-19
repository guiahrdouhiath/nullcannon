package dev.nullcannon.mixin;

import dev.nullcannon.CommanderChat;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sees every chat message exactly as the player typed it, before the server applies chat decorators
 * (prefixes, ranks) or other chat mods cancel / replace the broadcast. Without this hook a chat format mod
 * can stop {@code ServerMessageEvents.CHAT_MESSAGE} from firing, which made the {@code null "..."} /
 * {@code нулл «...»} orders silently do nothing.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
	@Shadow
	public ServerPlayer player;

	@Inject(method = "handleChat(Lnet/minecraft/network/protocol/game/ServerboundChatPacket;)V", at = @At("HEAD"))
	private void nullcannon$handleChat(ServerboundChatPacket packet, CallbackInfo ci) {
		CommanderChat.onRawChat(this.player, packet.message());
	}
}
