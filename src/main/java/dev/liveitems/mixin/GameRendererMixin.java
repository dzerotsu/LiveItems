package dev.liveitems.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.liveitems.anim.Animator;
import dev.liveitems.render.LiveItemRenderer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.item.ItemStack;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "displayItemActivation", at = @At("HEAD"))
    private void liveitems$activated(ItemStack stack, CallbackInfo ci) {
        Animator.totemActivated();
    }

    @Inject(method = "renderItemActivationAnimation", at = @At("HEAD"))
    private void liveitems$beginActivation(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
        LiveItemRenderer.totemActivation = true;
    }

    @Inject(method = "renderItemActivationAnimation", at = @At("RETURN"))
    private void liveitems$endActivation(GuiGraphics graphics, float partialTick, CallbackInfo ci) {
        LiveItemRenderer.totemActivation = false;
    }
}
