package dev.nullcannon.mixin;

import dev.nullcannon.CannonManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DeathProtection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Observes the exact stack vanilla selected for its successful death-protection effect. */
@Mixin(LivingEntity.class)
public abstract class MarkedTotemUseMixin {
	@Redirect(
		method = "checkTotemDeathProtection(Lnet/minecraft/world/damagesource/DamageSource;)Z",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/world/item/component/DeathProtection;applyEffects(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;)V"
		)
	)
	private void nullcannon$afterDeathProtectionUse(DeathProtection protection, ItemStack consumedStack, LivingEntity user) {
		protection.applyEffects(consumedStack, user);
		CannonManager.onMarkedControlTotemUsed(consumedStack, user);
	}
}
