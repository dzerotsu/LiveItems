package dev.liveitems.pack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.liveitems.model.AutoPhysics;
import dev.liveitems.model.GlbModel;
import dev.liveitems.model.Pose;
import dev.liveitems.model.Springs;
import net.minecraft.resources.Identifier;

/** A GLB plus its uploaded textures and a small cache of already deformed frames. */
public final class LiveModel {
    private static final int CACHED_FRAMES = 8;

    private record FrameKey(GlbModel.Clip clip, int frame, int fps) {}

    /** Same order as the arrays in {@link Pose.Skinned}. @param rich the texture for shader packs, often the same one */
    public record Part(GlbModel.Primitive primitive, Identifier texture, Identifier rich, int color, boolean blend) {}

    private static int numbers;

    /** Never the same twice. */
    public final int number = numbers++;
    public final GlbModel glb;
    public final Part[] parts;
    /** Null when nothing moves by itself: no .physics.json file and no rules in the profile. */
    public final Springs.Spec physics;
    /** Scales the resting model to a height of one block with its lowest point at y = 0. */
    public final float scale, offsetY;

    private final Map<FrameKey, Pose.Skinned> frames = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<FrameKey, Pose.Skinned> eldest) {
            return size() > CACHED_FRAMES;
        }
    };

    /** Changes whenever the files change. */
    final String stamp;
    /** Rough size in memory, textures included. */
    public final long bytes;

    /** What is wrong with the rules for the physics. */
    public final List<AutoPhysics.Problem> problems;

    LiveModel(GlbModel glb, Part[] parts, Springs.Spec physics, List<AutoPhysics.Problem> problems, String stamp, long bytes) {
        this.problems = problems;
        this.stamp = stamp;
        this.bytes = bytes;
        this.glb = glb;
        this.parts = parts;
        this.physics = physics;
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (float[] pos : new Pose(glb).skin().pos()) {
            for (int i = 1; i < pos.length; i += 3) {
                min = Math.min(min, pos[i]);
                max = Math.max(max, pos[i]);
            }
        }
        boolean valid = max - min > 1e-6f;
        scale = valid ? 1 / (max - min) : 1;
        offsetY = valid ? -min : 0;
    }

    public GlbModel.Clip clip(LiveDef.Action action) {
        return action == null ? null : glb.clips.get(action.clip());
    }

    /** A frame with the recorded hair and cloth movement, shared by everything that shows the same moment. */
    public Pose.Skinned frame(GlbModel.Clip clip, float time, int fps) {
        return frames.computeIfAbsent(new FrameKey(clip, clip == null ? 0 : (int) (time * fps), fps),
                k -> Pose.sample(glb, clip, k.frame / (float) fps, null).skin());
    }
}
