package dev.liveitems.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.liveitems.anim.Animator;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.item.ItemStack;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "displayItemActivation", at = @At("HEAD"))
    private void liveitems$activated(ItemStack stack, CallbackInfo ci) {
        Animator.totemActivated();
    }
}