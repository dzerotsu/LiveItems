package dev.liveitems.model;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Skirts, sleeves, ribbons. The order of work is that of KawaiiPhysics (pafuhana1213, MIT), which is made for such clothes:
 * everything moves freely, neighbouring strips pull each other, the body and other cloth push back, also in the middle between
 * the bones, the strips pull once more, and only then lengths and bend limits are restored from top to bottom.
 */
final class Cloth extends Strands {
    /** The fastest a point moves per step; how firmly neighbouring strips hold together; see {@link Hair} for the recoil. */
    private static final float MAX_SPEED = 0.04f, LINK = 0.4f, RECOIL = 0.9f;
    /** How far behind a piece of cloth something is still brought back out, the largest correction per step, and the rubbing. */
    private static final float DEPTH = 0.06f, MAX_PUSH = 0.015f, FRICTION = 0.15f;
    /** Share of an overlap of cloth with cloth that is undone per step; more makes things caught between cloth and body tremble. */
    private static final float SOFT = 0.2f;
    /** Body parts farther away than this from a point are not looked at until the next picture. */
    private static final float NEAR = 0.16f;

    private final Vector3f[] heads, rests, push;
    private final int[] pushes;
    /** For every spring the places in its list of colliders that are close enough to matter. */
    private final int[][] close;
    private final int[] closeCount;
    /** Also keep cloth out of other cloth. */
    boolean contacts;

    Cloth(Springs.Spec spec) {
        super(spec);
        heads = vectors(spec.count);
        rests = vectors(spec.count);
        push = vectors(spec.count);
        pushes = new int[spec.count];
        close = new int[spec.count][];
        for (int i = 0; i < spec.count; i++) close[i] = new int[spec.hits[i].length];
        closeCount = new int[spec.count];
    }

    @Override
    void step(float gravity) {
        Vector3f v = new Vector3f(), head = new Vector3f(), free = new Vector3f(), target = new Vector3f();
        Matrix4f m = new Matrix4f();
        Quaternionf turn = new Quaternionf();
        // the body has moved: the upper ends follow at once
        for (int i = 0; i < spec.count; i++) {
            int n = spec.node[i], p = spec.parents[n];
            if (spec.spring[p] != -2 && started) continue;
            work[p].mul(local[n], m);
            m.getTranslation(heads[i]);
            m.transformDirection(spec.tail[i], rests[i]).normalize();
        }
        if (started) {
            for (int i = 0; i < spec.count; i++) {
                Vector3f p = now[i];
                head.set(spec.above[i] >= 0 ? now[spec.above[i]] : heads[i]);
                p.sub(before[i], target).mul(1 - spec.drag[i]);
                float speed = target.length();
                if (speed > MAX_SPEED) target.mul(MAX_SPEED / speed);
                before[i].set(p);
                // the modelled shape, and gravity without what that shape already contains
                target.fma(spec.stiffness[i], v.set(rests[i]).mul(spec.length[i]).add(head).sub(p));
                work[spec.parents[spec.node[i]]].transformDirection(spec.sag[i], v).negate().add(0, -1, 0);
                p.add(target).fma(GRAVITY * gravity, v);
            }
            near();
            link();
            if (contacts) cloth();
            body();
            link();
        }
        for (int n = 0; n < work.length; n++) {
            int i = spec.spring[n];
            if (i == -2) continue;
            Matrix4f w = work[n];
            work[spec.parents[n]].mul(local[n], w);
            if (i == -1) continue;
            w.getTranslation(head);
            heads[i].set(head);
            Vector3f rest = w.transformDirection(spec.tail[i], rests[i]).normalize();
            float length = spec.length[i];
            if (!started) {
                now[i].set(rest).mul(length).add(head);
                before[i].set(now[i]);
                way[i].set(rest);
                wayBefore[i].set(rest);
                continue;
            }
            free.set(now[i]);
            target.set(free);
            for (int k = 0; k < closeCount[i]; k++) {
                int at = close[i][k], c = spec.hits[i][at];
                Springs.closest(target, capA[c], capB[c], v);
                float d = v.distance(target), r = spec.hitRadius[i][at];
                if (d < r && d > 1e-6f) target.sub(v).mul(r / d).add(v);
            }
            target.sub(head);
            if (target.lengthSquared() < 1e-12f) target.set(rest);
            target.normalize();
            if (target.dot(rest) < Math.cos(spec.limit[i])) {
                rest.cross(target, v);
                if (v.length() > 1e-6f) turn.rotationAxis(spec.limit[i], v.normalize()).transform(rest, target);
                else target.set(rest);
            }
            now[i].set(target).mul(length).add(head);
            if (spec.above[i] >= 0) before[spec.above[i]].add(now[i].sub(free, v).mul(RECOIL));
            wayBefore[i].set(way[i]);
            way[i].set(target);
            aim(w, rest, target, turn);
        }
    }

    private void near() {
        Vector3f q = new Vector3f();
        for (int i = 0; i < spec.count; i++) {
            int n = 0;
            for (int k = 0; k < spec.hits[i].length; k++) {
                int c = spec.hits[i][k];
                float r = spec.hitRadius[i][k] + spec.thick[i] + NEAR;
                if (Springs.closest(now[i], capA[c], capB[c], q).distanceSquared(now[i]) < r * r) close[i][n++] = k;
            }
            closeCount[i] = n;
        }
    }

    /** Neighbouring strips keep their distance. */
    private void link() {
        Vector3f v = new Vector3f();
        for (int i = 0; i < spec.count; i++) {
            for (int k = 0; k < spec.neighbours[i].length; k++) {
                int j = spec.neighbours[i][k];
                if (j < i) continue;
                now[j].sub(now[i], v);
                v.mul(LINK * (1 - spec.gaps[i][k] / Math.max(v.length(), 1e-6f)));
                now[i].add(v);
                now[j].sub(v);
            }
        }
    }

    /** Keeps the middle of cloth, between the bones, out of the body. */
    private void body() {
        Vector3f q = new Vector3f(), p = new Vector3f(), n = new Vector3f();
        for (int k = 0; k < spec.sampleA.length; k++) {
            int i = spec.sampleA[k], j = spec.sampleB[k];
            if (j < 0) j = spec.corner(i);
            float f = spec.sampleWeight[k], share = 1 / (f * f + (1 - f) * (1 - f));
            corner(j).lerp(now[i], f, p);
            for (int h = 0; h < closeCount[i]; h++) {
                int at = close[i][h], c = spec.sampleHits[k][at];
                float r = spec.sampleRadius[k][at];
                Springs.closest(p, capA[c], capB[c], q);
                float d = p.distanceSquared(q);
                if (d >= r * r || d < 1e-12f) continue;
                d = (float) Math.sqrt(d);
                p.sub(q, n).div(d);
                push(i, n, (r - d) * share * f);
                push(j, n, (r - d) * share * (1 - f));
            }
        }
        settle();
    }
    /** Keeps cloth out of other cloth. */
    private void cloth() {
        Vector3f q = new Vector3f(), w = new Vector3f(), n = new Vector3f(), v = new Vector3f();
        for (int k = 0; k < spec.points.length; k++) {
            int i = spec.points[k];
            Vector3f p = now[i];
            for (int t = 0; t < spec.cornerA.length; t++) {
                float gap = spec.triangleGap[k][t];
                if (gap <= 0) continue;
                Vector3f a = corner(spec.cornerA[t]);
                float far = spec.reach[t] + DEPTH;
                if (p.distanceSquared(a) > far * far) continue;
                Vector3f b = corner(spec.cornerB[t]), c = corner(spec.cornerC[t]);
                Springs.closest(p, a, b, c, w, q);
                p.sub(q, v);
                float d = v.length(), side = spec.outward[t], move;
                if (side != 0) {
                    v.set(b).sub(a);
                    c.sub(a, n);
                    v.cross(n, n).normalize(side);
                    float height = p.sub(q, v).dot(n);
                    if (height < 0 && d + height > 0.002f) continue; // beyond the edge of the cloth, not behind it
                    if (height >= gap || d >= gap && height > 0 || height < -DEPTH) continue;
                    move = SOFT * (gap - height);
                } else {
                    if (d >= gap || d < 1e-6f) continue;
                    n.set(v).div(d);
                    move = SOFT * (gap - d);
                }
                push(i, n, move * 0.5f);
                float share = -move * 0.5f / w.lengthSquared();
                push(spec.cornerA[t], n, share * w.x);
                push(spec.cornerB[t], n, share * w.y);
                push(spec.cornerC[t], n, share * w.z);
            }
            for (int o = 0; o < k; o++) {
                float gap = spec.pointGap[k][o];
                if (gap <= 0) continue;
                int j = spec.points[o];
                float d = p.distanceSquared(now[j]);
                if (d >= gap * gap || d < 1e-12f) continue;
                d = (float) Math.sqrt(d);
                p.sub(now[j], n).div(d);
                push(i, n, (gap - d) * 0.5f);
                push(j, n, (d - gap) * 0.5f);
            }
        }
        settle();
    }

    private Vector3f corner(int corner) {
        return corner >= 0 ? now[corner] : heads[~corner];
    }

    private void push(int i, Vector3f direction, float amount) {
        if (i < 0 || amount == 0) return;
        push[i].fma(amount, direction);
        pushes[i]++;
    }

    /** A push takes away the speed into the obstacle and some of the speed along it, but never throws anything back. */
    private void settle() {
        for (int i = 0; i < spec.count; i++) {
            if (pushes[i] == 0) continue;
            Vector3f p = push[i].div(pushes[i]);
            pushes[i] = 0;
            float l = p.length();
            if (l > 1e-7f) {
                p.div(l);
                l = Math.min(l, MAX_PUSH);
                now[i].fma(l, p);
                float away = (now[i].x - before[i].x) * p.x + (now[i].y - before[i].y) * p.y + (now[i].z - before[i].z) * p.z;
                if (away > 0) before[i].fma(Math.min(away, l), p);
                before[i].lerp(now[i], FRICTION);
            }
            p.zero();
        }
    }
}