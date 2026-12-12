package dev.liveitems.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.liveitems.render.LiveItemRenderer;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;

@Mixin(ScreenEffectRenderer.class)
abstract class ScreenEffectRendererMixin {
    @Inject(method = "renderItemActivationAnimation", at = @At("HEAD"))
    private void liveitems$beginActivation(PlayerRenderState player, PoseStack pose, float partialTick, SubmitNodeCollector out, CallbackInfo ci) {
        LiveItemRenderer.totemActivation = true;
    }

    @Inject(method = "renderItemActivationAnimation", at = @At("RETURN"))
    private void liveitems$endActivation(PlayerRenderState player, PoseStack pose, float partialTick, SubmitNodeCollector out, CallbackInfo ci) {
        LiveItemRenderer.totemActivation = false;
    }
}