package dev.liveitems.model;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What hair and cloth have in common. Put together from what games use for this:
 * <ul>
 * <li>KawaiiPhysics (pafuhana1213, MIT): short steps of constant length, the head and the body move along evenly with them
 * instead of jumping once per picture;</li>
 * <li>"Fix Your Timestep!" (Fiedler): a picture between two steps shows the blend of both, so no step is seen twice at any frame rate.</li>
 * </ul>
 */
abstract class Strands {
    private static final float STEP = Springs.STEP;
    /** The farthest the whole model drags things along per step. */
    private static final float MAX_SHIFT = 0.03f;
    private static final int MAX_STEPS = 16;

    static final float GRAVITY = 9.8f * STEP * STEP;

    final Springs.Spec spec;
    final Vector3f[] now, before;
    /** Body parts in world axes at the last picture and, for the current short step, in between. */
    private final Vector3f[] lastA, lastB, nextA, nextB;
    final Vector3f[] capA, capB;
    final Matrix4f[] local, work;
    private final Matrix4f[] last;
    /** Directions of the strands after the last two steps. */
    final Vector3f[] way, wayBefore;
    boolean started;
    /** Time not simulated yet, in steps. */
    private float rest;

    Strands(Springs.Spec spec) {
        this.spec = spec;
        now = vectors(spec.count);
        before = vectors(spec.count);
        way = vectors(spec.count);
        wayBefore = vectors(spec.count);
        int c = spec.colliderNode.length, n = spec.parents.length;
        lastA = vectors(c);
        lastB = vectors(c);
        nextA = vectors(c);
        nextB = vectors(c);
        capA = vectors(c);
        capB = vectors(c);
        local = matrices(n);
        work = matrices(n);
        last = matrices(n);
    }

    static Vector3f[] vectors(int n) {
        Vector3f[] out = new Vector3f[n];
        for (int i = 0; i < n; i++) out[i] = new Vector3f();
        return out;
    }

    private static Matrix4f[] matrices(int n) {
        Matrix4f[] out = new Matrix4f[n];
        for (int i = 0; i < n; i++) out[i] = new Matrix4f();
        return out;
    }

    /** Parameters as in {@link Springs#apply}; weight is how much faster than life-sized things they fall. */
    void apply(Matrix4f[] globals, Quaternionf orientation, Vector3f shift, float seconds, float weight, float gravity) {
        int nodes = globals.length;
        Matrix4f turn = new Matrix4f().rotation(orientation);
        for (int i = 0; i < nodes; i++) if (spec.spring[i] != -2) new Matrix4f(globals[spec.parents[i]]).invert().mul(globals[i], local[i]);
        Matrix4f[] goal = new Matrix4f[nodes];
        for (int i = 0; i < nodes; i++) if (anchor(i)) goal[i] = turn.mul(globals[i], new Matrix4f());
        for (int c = 0; c < nextA.length; c++) {
            if (spec.colliderNode[c] < 0) continue;
            turn.transformPosition(globals[spec.colliderNode[c]].transformPosition(spec.colliderA[c], nextA[c]));
            turn.transformPosition(globals[spec.colliderNode[c]].transformPosition(spec.colliderB[c], nextB[c]));
        }
        Vector3f moved = new Vector3f(shift);
        float most = MAX_SHIFT * Math.max(1, seconds / STEP);
        if (moved.length() > most) moved.normalize(most);
        if (started) {
            for (int i = 0; i < spec.count; i++) {
                now[i].sub(moved);
                before[i].sub(moved);
            }
            for (int c = 0; c < lastA.length; c++) {
                lastA[c].sub(moved);
                lastB[c].sub(moved);
            }
            for (int i = 0; i < nodes; i++) if (goal[i] != null) last[i].setTranslation(last[i].m30() - moved.x, last[i].m31() - moved.y, last[i].m32() - moved.z);
        }

        float time = Math.max(1e-4f, Math.min(seconds * weight / STEP, MAX_STEPS));
        if (!started) rest = Math.max(0, 1 - time);
        int steps = (int) (rest + time + 1e-3f);
        boolean first = !started;
        for (int k = 1; k <= steps; k++) {
            float f = !first ? Math.clamp((k - rest) / time, 0f, 1f) : 1;
            for (int i = 0; i < nodes; i++) if (goal[i] != null) between(last[i], goal[i], f, work[i]);
            for (int c = 0; c < capA.length; c++) {
                lastA[c].lerp(nextA[c], f, capA[c]);
                lastB[c].lerp(nextB[c], f, capB[c]);
            }
            step(gravity);
            started = true;
        }
        rest = Math.max(0, rest + time - steps);
        show(goal, rest);
        for (int i = 0; i < nodes; i++) if (goal[i] != null) last[i].set(goal[i]);
        for (int c = 0; c < lastA.length; c++) {
            lastA[c].set(nextA[c]);
            lastB[c].set(nextB[c]);
        }
        turn.invert();
        for (int i = 0; i < nodes; i++) if (spec.spring[i] != -2) turn.mul(work[i], globals[i]);
    }

    /** Not simulated itself, but something simulated hangs from it. */
    private boolean anchor(int node) {
        return spec.spring[node] == -2 && spec.roots[node];
    }

    private static void between(Matrix4f a, Matrix4f b, float f, Matrix4f out) {
        if (f >= 1) {
            out.set(b);
            return;
        }
        Vector3f t = a.getTranslation(new Vector3f()).lerp(b.getTranslation(new Vector3f()), f), s = a.getScale(new Vector3f()).lerp(b.getScale(new Vector3f()), f);
        Quaternionf q = a.getUnnormalizedRotation(new Quaternionf()).slerp(b.getUnnormalizedRotation(new Quaternionf()), f);
        out.translationRotateScale(t, q, s);
    }

    /** Hangs the strands on the body of this picture. */
    private void show(Matrix4f[] goal, float ahead) {
        Vector3f from = new Vector3f(), to = new Vector3f();
        Quaternionf turn = new Quaternionf();
        for (int n = 0; n < work.length; n++) {
            int i = spec.spring[n];
            if (goal[n] != null) work[n].set(goal[n]);
            if (i == -2) continue;
            work[spec.parents[n]].mul(local[n], work[n]);
            if (i == -1) continue;
            wayBefore[i].lerp(way[i], ahead, to);
            if (to.lengthSquared() < 1e-8f) to.set(way[i]);
            aim(work[n], work[n].transformDirection(spec.tail[i], from).normalize(), to.normalize(), turn);
        }
    }

    static void aim(Matrix4f m, Vector3f from, Vector3f to, Quaternionf turn) {
        float x = m.m30(), y = m.m31(), z = m.m32();
        m.setTranslation(0, 0, 0);
        m.rotateLocal(turn.rotationTo(from, to)).setTranslation(x, y, z);
    }

    /** Advances everything by {@link Springs#STEP}; {@link #work} holds the body, {@link #capA} and {@link #capB} its collision shapes. */
    abstract void step(float gravity);
}
