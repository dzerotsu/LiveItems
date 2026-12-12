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
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;

/** Raises the arm so that a figure can stand upright in the fist. The angle matches the default "thirdperson" rotation. */
@Mixin(HumanoidModel.class)
abstract class HumanoidModelMixin {
    private static final float RAISED = (float) Math.toRadians(-70);

    @Shadow public ModelPart rightArm;
    @Shadow public ModelPart leftArm;
    @Shadow public HumanoidModel.ArmPose rightArmPose;
    @Shadow public HumanoidModel.ArmPose leftArmPose;

    @Inject(method = "poseRightArm", at = @At("RETURN"))
    private void liveitems$raiseRight(LivingEntity entity, CallbackInfo ci) {
        if (rightArmPose == HumanoidModel.ArmPose.ITEM && liveitems$holdsFigure(entity, HumanoidArm.RIGHT)) rightArm.xRot = RAISED;
    }

    @Inject(method = "poseLeftArm", at = @At("RETURN"))
    private void liveitems$raiseLeft(LivingEntity entity, CallbackInfo ci) {
        if (leftArmPose == HumanoidModel.ArmPose.ITEM && liveitems$holdsFigure(entity, HumanoidArm.LEFT)) leftArm.xRot = RAISED;
    }

    private static boolean liveitems$holdsFigure(LivingEntity entity, HumanoidArm arm) {
        if (!LiveConfig.SPEC.isLoaded() || !LiveConfig.ENABLED.get()) return false;
        LiveDef def = Profiles.find(entity.getMainArm() == arm ? entity.getMainHandItem() : entity.getOffhandItem());
        return def != null && def.model != null && def.inFist;
    }
}
