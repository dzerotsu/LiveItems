package dev.liveitems.render;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.liveitems.LiveConfig;
import dev.liveitems.anim.Animator;
import dev.liveitems.gui.LiveMenu;
import dev.liveitems.model.Pose;
import dev.liveitems.pack.LiveDef;
import dev.liveitems.pack.LiveModel;
import dev.liveitems.pack.PackLoader;
import dev.liveitems.pack.Profiles;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public final class LiveItemRenderer {
    private static final int FAR_FPS = 10;
    /** Normals that receive full brightness from the world lights and from both kinds of inventory lights. */
    private static final Vector3f WORLD_LIT = new Vector3f(0, 1, 0), GUI_LIT = new Vector3f(-0.55f, -0.8f, 0.2f).normalize();

    /** Set by a mixin around the big totem in the middle of the screen. */
    public static boolean totemActivation;

    private static float[] placed = {}, turned = {};

    private LiveItemRenderer() {}

    /** The game collects what it is going to draw; the ordinary item stays in the state in case the model is not drawn after all. */
    public static void prepare(ItemStackRenderState state, ItemStack stack, ItemDisplayContext context, ItemOwner owner) {
        if (!LiveConfig.SPEC.isLoaded() || !LiveConfig.ENABLED.get()) return;
        LiveDef def = Profiles.find(stack);
        if (def == null) return;
        boolean slot = context == ItemDisplayContext.GUI;
        if (slot && !(def.guiModel && LiveConfig.get().guiModels())) return;
        PackLoader.seen(def);
        if (def.model == null) return; // the ordinary item until the model has been read
        if (slot) {
            // pictures of items are kept between frames and only drawn again when this changes
            state.appendModelIdentityElement(def.id + "#" + def.model.number + "/" + LiveConfig.get().detail());
            if (Minecraft.getInstance().gui.screen() instanceof LiveMenu) state.setAnimated(); // its place is being adjusted
        }
        ((LiveState) state).liveitems$request(new LiveState.Request(def, context, owner == null ? null : owner.asLivingEntity()));
    }

    /** @return true when the model was drawn and vanilla must not draw its icon */
    public static boolean submit(LiveState.Request request, PoseStack stackPose, SubmitNodeCollector out, int light, int overlay) {
        LiveDef def = request.def();
        ItemDisplayContext context = request.context();
        LivingEntity holder = request.holder();
        boolean left = context.leftHand(), slot = context == ItemDisplayContext.GUI;
        LiveConfig.Settings settings = LiveConfig.get();
        if (def.model == null) return false;
        // the player figure in the inventory is drawn in pixels, not in blocks
        boolean screen = slot || totemActivation || stackPose.last().pose().getScale(new Vector3f()).y > 4;

        int fps = settings.fps();
        boolean animate = !slot;
        LiveConfig.Detail detail = settings.detail();
        // seen from the sun neither "down" nor the distance mean anything, so the shadow repeats the last frame of the real view
        boolean shadow = !screen && Iris.shadowPass();
        Animator.Shown last = shadow && holder != null && isHand(context) ? Animator.last(holder, left, context.firstPerson()) : null;
        if (shadow) {
            detail = LiveConfig.Detail.LOW;
        } else if (!screen && !context.firstPerson()) {
            // world rendering is camera-relative, so the translation is the distance to the camera
            float distance = stackPose.last().pose().getTranslation(new Vector3f()).length();
            if (distance > settings.modelDistance()) return false;
            animate = distance <= settings.animationDistance();
            if (distance > settings.animationDistance() / 2f) {
                fps = Math.min(fps, FAR_FPS);
                detail = LiveConfig.Detail.LOW;
            }
        }
        LiveModel model = last != null ? last.model() : def.model(detail);

        LiveDef.Display d = def.display(LiveDef.place(context));
        float mirror = left && isHand(context) ? -1 : 1;
        stackPose.pushPose();
        stackPose.translate(d.translation().x * mirror, d.translation().y, d.translation().z);
        stackPose.mulPose(new Quaternionf().rotationXYZ(
                d.rotation().x * Mth.DEG_TO_RAD, d.rotation().y * mirror * Mth.DEG_TO_RAD, d.rotation().z * mirror * Mth.DEG_TO_RAD));
        float scale = d.scale() * model.scale;
        stackPose.scale(scale, scale, scale);
        stackPose.translate(0, model.offsetY, 0);

        Pose.Skinned frame;
        if (last != null) {
            frame = last.frame();
        } else if (totemActivation) {
            frame = Animator.activation(def, model, fps);
        } else if (!animate) {
            frame = Animator.still(def, model);
        } else if (holder != null && isHand(context) && !screen && !shadow) {
            Matrix4f m = stackPose.last().pose();
            Camera view = Minecraft.getInstance().gameRenderer.mainCamera();
            Vec3 camera = view.position();
            // the item may be given in world axes or (Iris, first person) in screen axes; going through the screen is right for both
            m = new Matrix4f().rotation(view.rotation()).mul(RenderSystem.getModelViewMatrixCopy()).mul(m);
            // Only whole blocks may be dropped for precision; the difference between frames is what matters
            Vector3f origin = m.getTranslation(new Vector3f())
                    .add((float) (camera.x % 4096), (float) (camera.y % 4096), (float) (camera.z % 4096));
            frame = Animator.held(def, model, holder, left, context.firstPerson(), fps, settings,
                    m.getUnnormalizedRotation(new Quaternionf()), origin, m.getScale(new Vector3f()).y);
        } else {
            frame = Animator.ambient(def, model, fps);
        }

        long[] spent = holder != null && isHand(context) && !screen ? new long[2] : null;
        Vector3f flat = !def.flatLight ? null : screen ? GUI_LIT : WORLD_LIT;
        // what is drawn on the screen itself is not touched by the shader pack
        boolean rich = !screen && !shadow && ShaderTone.active();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < model.parts.length; i++) {
                LiveModel.Part part = model.parts[i];
                if (part.blend() == (pass == 1)) {
                    float[] pos = frame.pos()[i], nrm = frame.nrm()[i];
                    // transparent parts after everything solid
                    out.order(pass).submitCustomGeometry(stackPose, LiveRenderTypes.get(rich ? part.rich() : part.texture(), part.blend()), (pose, vertices) -> {
                        long start = System.nanoTime();
                        draw(part, pos, nrm, pose, vertices, flat, light, overlay);
                        if (spent == null) return;
                        spent[0] += System.nanoTime() - start;
                        if (++spent[1] == model.parts.length) Animator.drawMicros = Animator.smooth(Animator.drawMicros, spent[0]);
                    });
                }
            }
        }
        stackPose.popPose();
        return true;
    }

    private static boolean isHand(ItemDisplayContext c) {
        return c.firstPerson() || c == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || c == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    }

    private static void draw(LiveModel.Part part, float[] pos, float[] nrm, PoseStack.Pose pose, VertexConsumer out,
                             Vector3f flat, int light, int overlay) {
        Matrix4f m = pose.pose();
        Vector3f p = new Vector3f(), n = flat == null ? new Vector3f() : flat;
        float[] uv = part.primitive().uv();
        int color = part.color();
        // a vertex is shared by about six triangles, so transform each only once
        if (placed.length < pos.length) {
            placed = new float[pos.length];
            turned = new float[pos.length];
        }
        for (int i = 0; i < pos.length; i += 3) {
            m.transformPosition(pos[i], pos[i + 1], pos[i + 2], p);
            // "flat" lighting: all normals are equal, so the painted texture keeps its own shading
            if (flat == null) pose.transformNormal(nrm[i], nrm[i + 1], nrm[i + 2], n);
            placed[i] = p.x;
            placed[i + 1] = p.y;
            placed[i + 2] = p.z;
            turned[i] = n.x;
            turned[i + 1] = n.y;
            turned[i + 2] = n.z;
        }
        for (int v : part.primitive().indices()) {
            int i = v * 3;
            out.addVertex(placed[i], placed[i + 1], placed[i + 2], color, uv[v * 2], uv[v * 2 + 1], overlay, light,
                    turned[i], turned[i + 1], turned[i + 2]);
        }
    }
}
