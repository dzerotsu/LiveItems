package dev.liveitems.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.liveitems.render.LiveItemRenderer;
import dev.liveitems.render.LiveState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;

@Mixin(ItemStackRenderState.class)
abstract class ItemStackRenderStateMixin implements LiveState {
    @Unique private LiveState.Request liveitems$request;

    @Override
    public void liveitems$request(LiveState.Request request) {
        liveitems$request = request;
    }

    @Inject(method = "clear", at = @At("HEAD"))
    private void liveitems$clear(CallbackInfo ci) {
        liveitems$request = null;
    }

    @Inject(method = "submit", at = @At("HEAD"), cancellable = true)
    private void liveitems$submit(PoseStack pose, SubmitNodeCollector out, int light, int overlay, int outline, CallbackInfo ci) {
        if (liveitems$request != null && LiveItemRenderer.submit(liveitems$request, pose, out, light, overlay)) ci.cancel();
    }
}