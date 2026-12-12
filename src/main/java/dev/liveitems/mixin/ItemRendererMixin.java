package dev.liveitems.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.liveitems.render.LiveItemRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

@Mixin(ItemRenderer.class)
abstract class ItemRendererMixin {
    private static final String WITH_ENTITY = "renderStatic(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/level/Level;III)V";

    @Inject(method = WITH_ENTITY, at = @At("HEAD"))
    private void liveitems$rememberHolder(LivingEntity entity, ItemStack stack, ItemDisplayContext context, boolean left, PoseStack pose,
                                          MultiBufferSource buffers, Level level, int light, int overlay, int seed, CallbackInfo ci) {
        LiveItemRenderer.holder = entity;
    }

    @Inject(method = WITH_ENTITY, at = @At("RETURN"))
    private void liveitems$forgetHolder(LivingEntity entity, ItemStack stack, ItemDisplayContext context, boolean left, PoseStack pose,
                                        MultiBufferSource buffers, Level level, int light, int overlay, int seed, CallbackInfo ci) {
        LiveItemRenderer.holder = null;
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void liveitems$render(ItemStack stack, ItemDisplayContext context, boolean left, PoseStack pose, MultiBufferSource buffers,
                                  int light, int overlay, BakedModel model, CallbackInfo ci) {
        if (LiveItemRenderer.render(stack, context, left, pose, buffers, light, overlay)) ci.cancel();
    }
}
