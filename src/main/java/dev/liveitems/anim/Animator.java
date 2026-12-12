package dev.liveitems.anim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import dev.liveitems.LiveConfig;
import dev.liveitems.model.GlbModel;
import dev.liveitems.model.Pose;
import dev.liveitems.model.Springs;
import dev.liveitems.pack.LiveDef;
import dev.liveitems.pack.LiveModel;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;

/** Decides what every visible held item is doing. Render thread only. */
public final class Animator {
    private static final long FORGET_AFTER_MS = 1000;
    /** Walking speed is huge next to a hand-sized figure; only this part of it reaches the hair. */
    private static final float SHIFT = 0.12f;

    /** First and third person are separate because the model is turned differently in them. */
    private record Key(int entity, boolean left, boolean firstPerson) {}

    public record Shown(LiveModel model, Pose.Skinned frame) {}

    private static final class State {
        LiveDef def;
        /** Full or simplified; poses of one cannot be blended with the other. */
        LiveModel model;
        LiveDef.Action action;
        /** Ordinal of the trigger being played, 0 when idle. */
        int priority;
        boolean repeat;
        long started;
        /** What was on screen when the current clip began, for cross-fading. */
        Pose from;
        long lastSeen;
        boolean swinging;
        int hurtTime;
        long lastUse;
        // live physics
        boolean live;
        Springs springs;
        Vector3f origin;
        // the last computed frame, reused until the next one is due
        Pose.Skinned skinned;
        long computed, computedNanos;
    }

    private static final Map<Key, State> STATES = new HashMap<>();
    /** Holding the button repeats the click every 200 ms, that is not a new one. */
    private static final long HELD_MS = 260;
    private static long popStarted = Long.MIN_VALUE;
    private static LiveDef.Action popAction;
    /** A random animation is never the same twice in a row. */
    private static String lastRandom;
    /** Smoothed cost of a held model per frame of the game, for the settings screen. Reused animation frames count as free. */
    public static float poseMicros, springMicros, skinMicros, drawMicros;

    private Animator() {}

    public static float smooth(float average, long nanos) {
        return average + (nanos / 1000f - average) * 0.02f;
    }

    private static void cost(long pose, long springs, long skin) {
        poseMicros = smooth(poseMicros, pose);
        springMicros = smooth(springMicros, springs);
        skinMicros = smooth(skinMicros, skin);
    }

    /** After loading: what is still there goes on moving without a jerk. */
    public static void keep(java.util.Collection<LiveModel> models) {
        STATES.values().removeIf(s -> !models.contains(s.model));
        popAction = null;
    }

    public static void tick() {
        long now = Util.getMillis();
        STATES.values().removeIf(s -> now - s.lastSeen > FORGET_AFTER_MS);
    }

    public static void localUse(InteractionHand hand) {
        LivingEntity player = Minecraft.getInstance().player;
        if (player == null) return;
        boolean left = (player.getMainArm() == HumanoidArm.LEFT) == (hand == InteractionHand.MAIN_HAND);
        long now = Util.getMillis();
        STATES.forEach((key, s) -> {
            if (key.entity != player.getId() || key.left != left) return;
            if (now - s.lastUse > HELD_MS) start(s, Trigger.USE, now);
            s.lastUse = now;
        });
    }

    /** Replaces {@link LiveDef#RANDOM} by a real clip. */
    private static LiveDef.Action resolve(LiveDef def, LiveModel model, LiveDef.Action action) {
        if (action == null || !action.clip().equals(LiveDef.RANDOM)) return action;
        LiveDef.Action idle = def.actions.get(Trigger.IDLE);
        List<String> clips = new ArrayList<>(model.glb.clips.keySet());
        if (idle != null) clips.remove(idle.clip());
        if (clips.size() > 1) clips.remove(lastRandom);
        if (clips.isEmpty()) return null;
        lastRandom = clips.get(ThreadLocalRandom.current().nextInt(clips.size()));
        return new LiveDef.Action(lastRandom, action.speed(), action.fade());
    }

    /** Name of the animation in the hand of the player, for the automatic test. */
    public static String playing() {
        LivingEntity player = Minecraft.getInstance().player;
        for (Map.Entry<Key, State> e : STATES.entrySet()) {
            if (player != null && e.getKey().entity == player.getId() && e.getValue().action != null) return e.getValue().action.clip();
        }
        return "none";
    }

    /** Plays any clip on the items in the player's hands, whatever it is bound to. */
    public static void emote(String clip, boolean repeat) {
        LivingEntity player = Minecraft.getInstance().player;
        if (player == null) return;
        long now = Util.getMillis();
        STATES.forEach((key, s) -> {
            if (key.entity != player.getId() || !s.model.glb.clips.containsKey(clip)) return;
            begin(s, new LiveDef.Action(clip, 1, 0.25f), Trigger.TOTEM_POP.ordinal(), repeat, now);
        });
    }

    public static void stopEmote() {
        long now = Util.getMillis();
        STATES.values().forEach(s -> begin(s, s.def.actions.get(Trigger.IDLE), 0, true, now));
    }

    /** The big totem shown in the middle of the screen. */
    public static void totemActivated() {
        popStarted = Util.getMillis();
        popAction = null;
    }

    /**
     * @param orientation model space to world axes
     * @param origin      world position of the model
     * @param size        blocks per model unit
     */
    public static Pose.Skinned held(LiveDef def, LiveModel model, LivingEntity entity, boolean left, boolean firstPerson, int fps,
                                    LiveConfig.Settings settings, Quaternionf orientation, Vector3f origin, float size) {
        long now = Util.getMillis();
        State s = STATES.computeIfAbsent(new Key(entity.getId(), left, firstPerson), k -> new State());
        boolean live = settings.livePhysics() && model.physics != null;
        if (s.model != model || s.live != live) {
            s.model = model;
            s.live = live;
            s.from = null;
            s.skinned = null;
            s.springs = live ? new Springs(model.physics) : null;
            s.origin = null;
        }
        boolean same = s.def != null && s.def.id.equals(def.id);
        s.def = def; // loading makes new objects for the same profiles
        if (!same) {
            s.from = null;
            s.skinned = null;
            s.swinging = entity.isSwinging();
            s.hurtTime = entity.hurtTime;
            begin(s, def.actions.get(Trigger.IDLE), 0, true, now);
            s.from = null;
            start(s, Trigger.EQUIP, now);
        }
        s.lastSeen = now;
        if (entity.getCurrentSwing() != null && !s.swinging) {
            InteractionHand hand = (entity.getMainArm() == HumanoidArm.LEFT) == left ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            if (entity.getCurrentSwing().hand() == hand) start(s, Trigger.SWING, now);
        }
        s.swinging = entity.isSwinging();
        if (entity.hurtTime > s.hurtTime) start(s, Trigger.HURT, now);
        s.hurtTime = entity.hurtTime;

        if (s.priority > 0 && !s.repeat) {
            GlbModel.Clip clip = model.clip(s.action);
            if (clip == null || (now - s.started) / 1000f * s.action.speed() >= clip.duration()) {
                begin(s, def.actions.get(Trigger.IDLE), 0, true, now);
            }
        }
        if (s.priority == 0) s.action = def.actions.get(Trigger.IDLE); // may have been changed in the menu

        // one millisecond of slack, otherwise 60 fps on a 60 Hz screen would skip every other frame
        if (s.skinned != null && now - s.computed < 1000 / fps - 1) {
            cost(0, 0, 0);
            return s.skinned;
        }
        long t0 = System.nanoTime();
        boolean fading = s.from != null && now - s.started < fade(s) * 1000;
        if (!fading) s.from = null;
        if (!live) {
            s.skinned = fading ? pose(s, now).skin() : model.frame(model.clip(s.action), time(s, now), fps);
            cost(0, 0, System.nanoTime() - t0);
        } else {
            Pose pose = pose(s, now);
            Matrix4f[] globals = pose.globals();
            long t1 = System.nanoTime();
            Vector3f shift = s.origin == null ? new Vector3f() : new Vector3f(origin).sub(s.origin).mul(SHIFT * settings.inertia() / size);
            s.origin = new Vector3f(origin);
            // whole milliseconds would be wrong by up to 6% at 120 fps, which shows as trembling
            float seconds = s.computed == 0 ? Springs.STEP : Math.min(0.2f, (t0 - s.computedNanos) / 1e9f);
            s.springs.apply(globals, orientation, shift, seconds, settings.weight(), settings.hairWeight(), settings.gravity(), settings.contacts());
            long t2 = System.nanoTime();
            s.skinned = pose.skin(globals);
            long t3 = System.nanoTime();
            cost(t1 - t0, t2 - t1, t3 - t2);
        }
        s.computed = now;
        s.computedNanos = t0;
        return s.skinned;
    }

    /** What {@link #held} returned most recently, or null. */
    public static Shown last(LivingEntity entity, boolean left, boolean firstPerson) {
        State s = STATES.get(new Key(entity.getId(), left, firstPerson));
        return s == null || s.skinned == null ? null : new Shown(s.model, s.skinned);
    }

    /** A looping model nobody holds: dropped items, frames. Shares its frames with every other copy. */
    public static Pose.Skinned ambient(LiveDef def, LiveModel model, int fps) {
        LiveDef.Action idle = def.actions.get(Trigger.IDLE);
        return model.frame(model.clip(idle), loopTime(idle, model, Util.getMillis()), fps);
    }

    public static Pose.Skinned activation(LiveDef def, LiveModel model, int fps) {
        if (popAction == null) popAction = resolve(def, model, def.actions.get(Trigger.TOTEM_POP));
        LiveDef.Action a = popAction;
        GlbModel.Clip clip = model.clip(a);
        if (clip == null) return ambient(def, model, fps);
        return model.frame(clip, Math.min(clip.duration(), (Util.getMillis() - popStarted) / 1000f * a.speed()), fps);
    }

    public static Pose.Skinned still(LiveDef def, LiveModel model) {
        return model.frame(model.clip(def.actions.get(Trigger.IDLE)), 0, 1);
    }

    private static void start(State s, Trigger trigger, long now) {
        LiveDef.Action action = s.def.actions.get(trigger);
        if (action == null || trigger.ordinal() < s.priority) return;
        if (trigger == Trigger.SWING && s.priority == trigger.ordinal()) return; // holding attack must not freeze the first frame
        action = resolve(s.def, s.model, action);
        if (s.model.clip(action) == null) return;
        begin(s, action, trigger.ordinal(), false, now);
    }

    private static void begin(State s, LiveDef.Action action, int priority, boolean repeat, long now) {
        s.from = s.model == null ? null : pose(s, now);
        s.action = action;
        s.priority = priority;
        s.repeat = repeat;
        s.started = now;
    }

    private static float fade(State s) {
        return s.action == null ? 0.25f : s.action.fade();
    }

    private static Pose pose(State s, long now) {
        Pose target = Pose.sample(s.model.glb, s.model.clip(s.action), time(s, now), s.live ? s.model.physics.simulated : null);
        float fade = fade(s);
        if (s.from == null || fade <= 0) return target;
        float f = Math.clamp((now - s.started) / 1000f / fade, 0f, 1f);
        return target.blend(s.from, 1 - f * f * (3 - 2 * f));
    }

    private static float time(State s, long now) {
        if (s.action == null) return 0;
        if (s.priority == 0) return loopTime(s.action, s.model, now);
        GlbModel.Clip clip = s.model.clip(s.action);
        if (clip == null || clip.duration() <= 0) return 0;
        float t = (now - s.started) / 1000f * s.action.speed();
        return s.repeat ? t % clip.duration() : Math.min(clip.duration(), t);
    }

    /** Idle loops run on one global clock so identical items can share the same computed frame. */
    private static float loopTime(LiveDef.Action action, LiveModel model, long now) {
        GlbModel.Clip clip = model.clip(action);
        if (clip == null || clip.duration() <= 0) return 0;
        return (float) ((now / 1000.0 * action.speed()) % clip.duration());
    }
}
