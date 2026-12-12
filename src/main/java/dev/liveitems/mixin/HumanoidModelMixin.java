package dev.liveitems.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.liveitems.LiveConfig;
import dev.liveitems.pack.LiveDef;
import dev.liveitems.pack.Profiles;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.item.ItemStack;

/** Raises the arm so that a figure can stand upright in the fist. The angle matches the default "thirdperson" rotation. */
@Mixin(HumanoidModel.class)
abstract class HumanoidModelMixin {
    private static final float RAISED = (float) Math.toRadians(-70);

    @Shadow public ModelPart rightArm;
    @Shadow public ModelPart leftArm;

    @Inject(method = "poseRightArm", at = @At("RETURN"))
    private void liveitems$raiseRight(HumanoidRenderState state, CallbackInfo ci) {
        if (state.rightArmPose == HumanoidModel.ArmPose.ITEM && liveitems$holdsFigure(state.rightHandItemStack)) rightArm.xRot = RAISED;
    }

    @Inject(method = "poseLeftArm", at = @At("RETURN"))
    private void liveitems$raiseLeft(HumanoidRenderState state, CallbackInfo ci) {
        if (state.leftArmPose == HumanoidModel.ArmPose.ITEM && liveitems$holdsFigure(state.leftHandItemStack)) leftArm.xRot = RAISED;
    }

    private static boolean liveitems$holdsFigure(ItemStack held) {
        if (!LiveConfig.SPEC.isLoaded() || !LiveConfig.ENABLED.get()) return false;
        LiveDef def = Profiles.find(held);
        return def != null && def.model != null && def.inFist;
    }
}
